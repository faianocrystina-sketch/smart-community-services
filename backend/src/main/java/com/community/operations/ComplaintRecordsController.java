package com.community.operations;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/complaints")
public class ComplaintRecordsController {
    private final Db db;
    private final Actor actor;
    private final Notifications notifications;

    public ComplaintRecordsController(Db db, Actor actor, Notifications notifications) {
        this.db = db;
        this.actor = actor;
        this.notifications = notifications;
    }

    private void authorize(Map<String, Object> row, Map<String, Object> user) {
        if (!"ADMIN".equals(user.get("role"))
                && !("RESIDENT".equals(user.get("role"))
                        && Input.id(row, "residentId") == Actor.id(user)))
            throw ApiException.forbidden();
    }

    @GetMapping("/{id}/records")
    public Object records(@PathVariable long id) {
        var user = actor.current();
        var complaint =
                Input.required(db.one("SELECT * FROM complaints WHERE id=#{p.id}", "id", id));
        authorize(complaint, user);
        var rows =
                new ArrayList<>(
                        db.list(
                                "SELECT r.*,u.display_name actor_name FROM complaint_records r JOIN"
                                    + " users u ON u.id=r.actor_id WHERE r.complaint_id=#{p.id}"
                                    + " ORDER BY r.id",
                                "id",
                                id));
        for (var row : rows)
            row.put(
                    "attachments",
                    db.list(
                            "SELECT id,original_name name,CONCAT('/api/v1/attachments/',id) url"
                                + " FROM attachments WHERE complaint_record_id=#{p.id}",
                            "id",
                            row.get("id")));
        if (complaint.get("reply") instanceof String reply) {
            var finalReply = new LinkedHashMap<String, Object>();
            finalReply.put("id", "final-" + id);
            finalReply.put("kind", "CLOSURE");
            finalReply.put("content", reply);
            finalReply.put("actorName", "物业管理员");
            finalReply.put("createdAt", complaint.get("closedAt"));
            finalReply.put("attachments", List.of());
            rows.add(finalReply);
        }
        rows.sort(Comparator.comparing(r -> r.get("createdAt").toString()));
        return rows;
    }

    @PostMapping("/{id}/{action:supplement|message|followup}")
    @Transactional
    public Object create(
            @PathVariable long id,
            @PathVariable String action,
            @RequestBody Map<String, Object> body) {
        var user = actor.current();
        var complaint =
                Input.required(
                        db.one("SELECT * FROM complaints WHERE id=#{p.id} FOR UPDATE", "id", id));
        authorize(complaint, user);
        boolean admin = "ADMIN".equals(user.get("role"));
        if ("message".equals(action)) {
            if (!admin) throw ApiException.forbidden();
            if ("CLOSED".equals(complaint.get("status")))
                throw ApiException.conflict("已办结投诉不能再发处理回复");
        } else {
            if (admin || Input.id(complaint, "residentId") != Actor.id(user))
                throw ApiException.forbidden();
            if ("supplement".equals(action) && "CLOSED".equals(complaint.get("status")))
                throw ApiException.conflict("投诉已办结，请使用回访功能");
        }
        Boolean satisfied = null;
        if ("followup".equals(action)) {
            if (!"CLOSED".equals(complaint.get("status"))) throw ApiException.conflict("投诉办结后可回访");
            if (db.one(
                            "SELECT id FROM complaint_records WHERE complaint_id=#{p.id} AND"
                                + " kind='FOLLOWUP' FOR UPDATE",
                            "id",
                            id)
                    != null) throw ApiException.conflict("此投诉已提交回访");
            satisfied = Input.bool(body, "satisfied");
        }
        String content = Input.text(body, "content", 5000);
        long record =
                db.insert(
                        "INSERT INTO"
                            + " complaint_records(complaint_id,actor_id,kind,content,satisfied)"
                            + " VALUES(#{p.id},#{p.user},#{p.kind},#{p.content},#{p.satisfied})",
                        "id",
                        id,
                        "user",
                        Actor.id(user),
                        "kind",
                        action.toUpperCase(Locale.ROOT),
                        "content",
                        content,
                        "satisfied",
                        satisfied);
        List<?> attachments = body.get("attachmentIds") instanceof List<?> ids ? ids : List.of();
        if (!attachments.isEmpty() && !"supplement".equals(action) || attachments.size() > 5)
            throw ApiException.bad("仅补充材料可包含最多 5 张照片");
        var seen = new HashSet<Long>();
        for (Object raw : attachments) {
            if (!(raw instanceof Number n)
                    || n.longValue() != n.doubleValue()
                    || !seen.add(n.longValue())) throw ApiException.bad("附件编号不正确");
            Input.changed(
                    db.update(
                            "UPDATE attachments SET complaint_record_id=#{p.record} WHERE"
                                + " id=#{p.id} AND owner_id=#{p.user} AND repair_id IS NULL AND"
                                + " inspection_result_id IS NULL AND complaint_record_id IS NULL",
                            "id",
                            n.longValue(),
                            "user",
                            Actor.id(user),
                            "record",
                            record));
        }
        if (admin)
            notifications.send(
                    Input.id(complaint, "residentId"),
                    "投诉处理进度更新",
                    complaint.get("title") + "：" + content);
        else
            for (var manager : db.list("SELECT id FROM users WHERE role='ADMIN' AND enabled=TRUE"))
                notifications.send(
                        Input.id(manager, "id"),
                        "投诉有新的补充或回访",
                        complaint.get("title") + "：" + content);
        return records(id);
    }
}
