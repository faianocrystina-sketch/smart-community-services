package com.community.knowledge;

import com.community.auth.Actor;
import com.community.common.*;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeManagementController {
    private final KnowledgeCatalog catalog;
    private final KnowledgeRetrieval retrieval;
    private final Actor actor;

    public KnowledgeManagementController(
            KnowledgeCatalog catalog, KnowledgeRetrieval retrieval, Actor actor) {
        this.catalog = catalog;
        this.retrieval = retrieval;
        this.actor = actor;
    }

    @GetMapping("/{id}/revisions")
    public Object revisions(@PathVariable long id) {
        return catalog.revisions(id);
    }

    @GetMapping("/{id}/chunks")
    public Object chunks(@PathVariable long id) {
        return catalog.chunks(id);
    }

    @PostMapping("/{id}/index")
    public Object index(@PathVariable long id) {
        return retrieval.index(id);
    }

    @PostMapping("/{id}/reindex")
    public Object reindex(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return catalog.resetIndex(id, body);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object importText(@RequestParam("file") MultipartFile file) throws Exception {
        actor.role("ADMIN");
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("");
        if (file.isEmpty()
                || file.getSize() > 1024 * 1024
                || !name.toLowerCase(Locale.ROOT).matches(".*\\.(txt|md)$"))
            throw ApiException.bad("支持 UTF-8 的 .txt/.md 文件，最大 1 MB");
        String content;
        try {
            content =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(file.getBytes()))
                            .toString()
                            .replace("\uFEFF", "");
        } catch (CharacterCodingException error) {
            throw ApiException.bad("文件必须采用 UTF-8 编码");
        }
        if (content.length() > 20000) throw ApiException.bad("单篇知识最多 20000 字符，请按主题分为多篇");
        name = name.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\.[^.]+$", "");
        return catalog.save(
                null,
                Map.of(
                        "title",
                        name.substring(0, Math.min(name.length(), 120)),
                        "content",
                        content,
                        "keywords",
                        "",
                        "status",
                        "DRAFT",
                        "scope",
                        "全社区"));
    }
}
