package com.community.repair;

import com.community.auth.Access;
import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/attachments")
public class AttachmentController {
    private final Db db;
    private final Actor actor;
    private final Access access;
    private final Path directory;

    public AttachmentController(
            Db db, Actor actor, Access access, @Value("${app.uploads}") String directory) {
        this.db = db;
        this.actor = actor;
        this.access = access;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object upload(@RequestParam("file") MultipartFile file) throws IOException {
        var user = actor.current();
        long userId =
                Actor.id(
                        "RESIDENT".equals(user.get("role"))
                                ? actor.verified()
                                : access.require("INSPECTION"));
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024)
            throw ApiException.bad("请选择不超过 5 MB 的图片");
        byte[] bytes = file.getBytes();
        String type = detect(bytes);
        if (type == null) throw ApiException.bad("仅支持真实 JPEG、PNG 或 WebP 图片");
        String original =
                file.getOriginalFilename() == null
                        ? "图片"
                        : file.getOriginalFilename().replace('\\', '/');
        original = original.substring(original.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        if (original.isBlank()) original = "图片";
        if (original.length() > 200) original = original.substring(original.length() - 200);
        String stored =
                UUID.randomUUID()
                        + switch (type) {
                            case "image/jpeg" -> ".jpg";
                            case "image/png" -> ".png";
                            default -> ".webp";
                        };
        Files.createDirectories(directory);
        Path target = directory.resolve(stored);
        Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
        try {
            long id =
                    db.insert(
                            "INSERT INTO"
                                + " attachments(owner_id,original_name,storage_name,content_type,size_bytes)"
                                + " VALUES(#{p.user},#{p.name},#{p.stored},#{p.type},#{p.size})",
                            "user",
                            userId,
                            "name",
                            original,
                            "stored",
                            stored,
                            "type",
                            type,
                            "size",
                            file.getSize());
            return Map.of("id", id, "name", original, "url", "/api/v1/attachments/" + id);
        } catch (RuntimeException exception) {
            Files.deleteIfExists(target);
            throw exception;
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<FileSystemResource> download(@PathVariable long id) {
        var user = actor.current();
        var file = Input.required(db.one("SELECT * FROM attachments WHERE id=#{p.id}", "id", id));
        if (file.get("complaintRecordId") instanceof Number record) {
            var complaint =
                    Input.required(
                            db.one(
                                    "SELECT c.resident_id FROM complaints c JOIN complaint_records"
                                        + " r ON r.complaint_id=c.id WHERE r.id=#{p.id}",
                                    "id",
                                    record.longValue()));
            if (!"ADMIN".equals(user.get("role"))
                    && Input.id(complaint, "residentId") != Actor.id(user))
                throw ApiException.forbidden();
        } else if (file.get("inspectionResultId") instanceof Number result
                && file.get("repairId") == null) {
            var task =
                    Input.required(
                            db.one(
                                    "SELECT t.assignee_id FROM inspection_tasks t JOIN"
                                        + " inspection_results r ON r.task_id=t.id WHERE"
                                        + " r.id=#{p.id}",
                                    "id",
                                    result.longValue()));
            if (!"ADMIN".equals(user.get("role"))
                    && (!access.has(user, "INSPECTION")
                            || Input.id(task, "assigneeId") != Actor.id(user)))
                throw ApiException.forbidden();
        } else if (file.get("repairId") instanceof Number repairId) {
            RepairService.authorize(
                    Input.required(
                            db.one(
                                    "SELECT resident_id,assignee_id FROM repairs WHERE id=#{p.id}",
                                    "id",
                                    repairId.longValue())),
                    user);
        } else if (Input.id(file, "ownerId") != Actor.id(user)) throw ApiException.forbidden();
        Path target = directory.resolve((String) file.get("storageName")).normalize();
        if (!target.startsWith(directory) || !Files.isRegularFile(target))
            throw ApiException.missing();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType((String) file.get("contentType")))
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline()
                                .filename(
                                        (String) file.get("originalName"),
                                        java.nio.charset.StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .body(new FileSystemResource(target));
    }

    static String detect(byte[] b) {
        if (b.length < 12) return null;
        if ((b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255) {
            return decodable(b) ? "image/jpeg" : null;
        }
        if (Arrays.equals(
                Arrays.copyOf(b, 8), new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10})) {
            return decodable(b) ? "image/png" : null;
        }
        if (b[0] == 'R'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == 'F'
                && b[8] == 'W'
                && b[9] == 'E'
                && b[10] == 'B'
                && b[11] == 'P') {
            long size =
                    (b[4] & 255L)
                            | ((b[5] & 255L) << 8)
                            | ((b[6] & 255L) << 16)
                            | ((b[7] & 255L) << 24);
            if (size + 8 != b.length || b.length < 30) return null;
            String chunk = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (chunk.equals("VP8 ") || chunk.equals("VP8L") || chunk.equals("VP8X"))
                return decodable(b) ? "image/webp" : null;
        }
        return null;
    }

    private static boolean decodable(byte[] bytes) {
        try (var stream =
                new javax.imageio.stream.MemoryCacheImageInputStream(
                        new ByteArrayInputStream(bytes))) {
            var readers = javax.imageio.ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                reader.setInput(stream);
                long width = reader.getWidth(0), height = reader.getHeight(0);
                return width > 0
                        && height > 0
                        && width <= 8192
                        && height <= 8192
                        && width * height <= 20000000
                        && reader.read(0) != null;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }
}
