package com.community.knowledge;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class KnowledgeCatalog {
    public static final String ACTIVE =
            "status='PUBLISHED' AND (valid_from IS NULL OR valid_from<=CURRENT_TIMESTAMP) AND"
                    + " (valid_until IS NULL OR valid_until>CURRENT_TIMESTAMP)";
    private final Db db;
    private final Actor actor;

    public KnowledgeCatalog(Db db, Actor actor) {
        this.db = db;
        this.actor = actor;
    }

    public List<Map<String, Object>> list(String q, String status) {
        boolean admin = "ADMIN".equals(actor.current().get("role"));
        return db.list(
                "SELECT * FROM knowledge WHERE (#{p.admin} OR ("
                        + ACTIVE
                        + ")) AND (#{p.status}='' OR status=#{p.status}) AND (#{p.q}='' OR title"
                        + " LIKE CONCAT('%',#{p.q},'%') OR content LIKE CONCAT('%',#{p.q},'%'))"
                        + " ORDER BY id DESC LIMIT 200",
                "admin",
                admin,
                "status",
                status,
                "q",
                q);
    }

    public Map<String, Object> detail(long id) {
        boolean admin = "ADMIN".equals(actor.current().get("role"));
        return Input.required(
                db.one(
                        "SELECT * FROM knowledge WHERE id=#{p.id} AND (#{p.admin} OR ("
                                + ACTIVE
                                + "))",
                        "id",
                        id,
                        "admin",
                        admin));
    }

    @Transactional
    public Map<String, Object> save(Long id, Map<String, Object> body) {
        long user = Actor.id(actor.role("ADMIN"));
        String title = Input.text(body, "title", 120),
                content = Input.text(body, "content", 20000),
                keywords = Input.optional(body, "keywords", 400);
        String status = Input.choice(body, "status", "DRAFT", "PUBLISHED"),
                scope = Input.optional(body, "scope", 200);
        if (scope.isBlank()) scope = "全社区";
        LocalDateTime from = date(body, "validFrom"), until = date(body, "validUntil");
        if (from != null && until != null && !until.isAfter(from))
            throw ApiException.bad("有效结束时间必须晚于开始时间");
        if (id == null) {
            id =
                    db.insert(
                            "INSERT INTO"
                                + " knowledge(title,content,keywords,status,scope,valid_from,valid_until)"
                                + " VALUES(#{p.title},#{p.content},#{p.keywords},#{p.status},#{p.scope},#{p.from},#{p.until})",
                            "title",
                            title,
                            "content",
                            content,
                            "keywords",
                            keywords,
                            "status",
                            status,
                            "scope",
                            scope,
                            "from",
                            from,
                            "until",
                            until);
        } else {
            Input.required(
                    db.one("SELECT id FROM knowledge WHERE id=#{p.id} FOR UPDATE", "id", id));
            snapshot(id, user);
            db.update(
                    "UPDATE knowledge SET"
                        + " title=#{p.title},content=#{p.content},keywords=#{p.keywords},status=#{p.status},scope=#{p.scope},valid_from=#{p.from},valid_until=#{p.until},version=version+1"
                        + " WHERE id=#{p.id}",
                    "id",
                    id,
                    "title",
                    title,
                    "content",
                    content,
                    "keywords",
                    keywords,
                    "status",
                    status,
                    "scope",
                    scope,
                    "from",
                    from,
                    "until",
                    until);
        }
        snapshot(id, user);
        var row = detail(id);
        ensureChunks(row);
        return row;
    }

    private void snapshot(long id, long user) {
        db.update(
                "INSERT IGNORE INTO"
                    + " knowledge_revisions(knowledge_id,version,title,keywords,content,status,scope,valid_from,valid_until,created_by)"
                    + " SELECT"
                    + " id,version,title,keywords,content,status,scope,valid_from,valid_until,#{p.user}"
                    + " FROM knowledge WHERE id=#{p.id}",
                "id",
                id,
                "user",
                user);
    }

    public List<Map<String, Object>> revisions(long id) {
        actor.role("ADMIN");
        detail(id);
        return db.list(
                "SELECT * FROM knowledge_revisions WHERE knowledge_id=#{p.id} ORDER BY version"
                        + " DESC",
                "id",
                id);
    }

    public List<Map<String, Object>> chunks(long id) {
        return ensureChunks(detail(id));
    }

    @Transactional
    public Map<String, Object> resetIndex(long id, Map<String, Object> body) {
        long user = Actor.id(actor.role("ADMIN"));
        String key = Input.text(body, "requestKey", 36).toLowerCase(Locale.ROOT);
        if (!key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw ApiException.bad("重建请求编号须为 UUID");
        var document =
                Input.required(
                        db.one("SELECT * FROM knowledge WHERE id=#{p.id} FOR UPDATE", "id", id));
        ensureChunks(document);
        var existing =
                db.one(
                        "SELECT request_key FROM knowledge_rebuild_requests WHERE"
                            + " knowledge_id=#{p.id} AND version=#{p.version} AND"
                            + " request_key=#{p.key} FOR UPDATE",
                        "id",
                        id,
                        "version",
                        document.get("version"),
                        "key",
                        key);
        if (existing != null) {
            long pending =
                    db.list(
                                    "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                        + " version=#{p.version} AND indexed=FALSE FOR UPDATE",
                                    "id",
                                    id,
                                    "version",
                                    document.get("version"))
                            .size();
            return Map.of(
                    "reset",
                    0,
                    "pending",
                    pending,
                    "version",
                    document.get("version"),
                    "requestKey",
                    key,
                    "message",
                    "此重建请求已处理，保留后台续建进度");
        }
        db.update(
                "INSERT INTO"
                    + " knowledge_rebuild_requests(knowledge_id,version,request_key,requested_by)"
                    + " VALUES(#{p.id},#{p.version},#{p.key},#{p.user})",
                "id",
                id,
                "version",
                document.get("version"),
                "key",
                key,
                "user",
                user);
        int count =
                db.update(
                        "UPDATE knowledge_chunks SET indexed=FALSE,embedding_model=NULL WHERE"
                            + " knowledge_id=#{p.id} AND version=#{p.version}",
                        "id",
                        id,
                        "version",
                        document.get("version"));
        return Map.of(
                "reset",
                count,
                "pending",
                count,
                "version",
                document.get("version"),
                "requestKey",
                key,
                "message",
                "当前版本全部分段已标记待重建；后台会分批继续，也可使用继续索引按钮");
    }

    public List<Map<String, Object>> ensureChunks(Map<String, Object> row) {
        long id = Input.id(row, "id");
        int version = ((Number) row.get("version")).intValue();
        String content = String.valueOf(row.get("content"));
        for (var chunk : split(content))
            db.update(
                    "INSERT IGNORE INTO knowledge_chunks(knowledge_id,version,position,content)"
                            + " VALUES(#{p.id},#{p.version},#{p.position},#{p.content})",
                    "id",
                    id,
                    "version",
                    version,
                    "position",
                    chunk.get("position"),
                    "content",
                    chunk.get("content"));
        return db.list(
                "SELECT id,knowledge_id,version,position,content,indexed,embedding_model FROM"
                    + " knowledge_chunks WHERE knowledge_id=#{p.id} AND version=#{p.version} ORDER"
                    + " BY position",
                "id",
                id,
                "version",
                version);
    }

    /** Identical overlapping windows for lexical snippets and the persistent vector index. */
    public static List<Map<String, Object>> split(String content) {
        var result = new ArrayList<Map<String, Object>>();
        for (int start = 0, position = 0; start < content.length(); start += 800, position++) {
            result.add(
                    Map.of(
                            "position",
                            position,
                            "content",
                            content.substring(start, Math.min(start + 1000, content.length()))));
            if (start + 1000 >= content.length()) break;
        }
        return result;
    }

    private LocalDateTime date(Map<String, Object> body, String field) {
        return body.get(field) == null || "".equals(body.get(field))
                ? null
                : Input.date(body, field);
    }
}
