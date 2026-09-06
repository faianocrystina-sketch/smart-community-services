package com.community.repair;

import com.community.auth.Access;
import com.community.auth.Actor;
import com.community.common.*;
import com.community.operations.InspectionService;
import com.community.operations.OperationsService;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class RepairService {
    private final Db db;
    private final Actor actor;
    private final Notifications notifications;
    private final Access access;
    private final InspectionService inspections;
    private static final String SELECT =
            "SELECT r.*,u.display_name resident_name,s.display_name assignee_name FROM repairs r"
                + " JOIN users u ON u.id=r.resident_id LEFT JOIN users s ON s.id=r.assignee_id ";

    public RepairService(
            Db db,
            Actor actor,
            Notifications notifications,
            Access access,
            InspectionService inspections) {
        this.db = db;
        this.actor = actor;
        this.notifications = notifications;
        this.access = access;
        this.inspections = inspections;
    }

    public List<Map<String, Object>> list(String q, String status) {
        var user = actor.current();
        String role = (String) user.get("role");
        return db.list(
                SELECT
                        + "WHERE (#{p.dispatch} OR r.resident_id=#{p.user} OR (#{p.role}='STAFF'"
                        + " AND r.assignee_id=#{p.user})) AND (#{p.status}='' OR"
                        + " r.status=#{p.status}) AND (#{p.q}='' OR r.title LIKE"
                        + " CONCAT('%',#{p.q},'%') OR r.description LIKE CONCAT('%',#{p.q},'%'))"
                        + " ORDER BY r.id DESC LIMIT 200",
                "role",
                role,
                "dispatch",
                access.has(user, "DISPATCH"),
                "user",
                Actor.id(user),
                "status",
                status,
                "q",
                q);
    }

    public Map<String, Object> detail(long id) {
        var row = Input.required(db.one(SELECT + "WHERE r.id=#{p.id}", "id", id));
        authorize(row, actor.current());
        row.put(
                "history",
                db.list(
                        "SELECT h.id,COALESCE(u.display_name,'系统自动派单')"
                            + " actor_name,h.from_status,h.to_status,h.note,h.created_at FROM"
                            + " repair_history h LEFT JOIN users u ON u.id=h.actor_id WHERE"
                            + " h.repair_id=#{p.id} ORDER BY h.id",
                        "id",
                        id));
        row.put(
                "attachments",
                db.list(
                        "SELECT id,original_name name,CONCAT('/api/v1/attachments/',id) url FROM"
                            + " attachments WHERE repair_id=#{p.id} ORDER BY id",
                        "id",
                        id));
        row.put(
                "rating",
                db.one(
                        "SELECT score,comment,created_at FROM repair_ratings WHERE"
                            + " repair_id=#{p.id}",
                        "id",
                        id));
        var pauses =
                db.list(
                        "SELECT * FROM repair_pauses WHERE repair_id=#{p.id} ORDER BY id",
                        "id",
                        id);
        row.put("pauses", pauses);
        LocalDateTime start = (LocalDateTime) row.get("createdAt"),
                end =
                        row.get("completedAt") instanceof LocalDateTime done
                                ? done
                                : LocalDateTime.now();
        long work = workingSeconds(start, end);
        for (var pause : pauses)
            work -=
                    workingSeconds(
                            (LocalDateTime) pause.get("startedAt"),
                            pause.get("endedAt") instanceof LocalDateTime until ? until : end);
        row.put("elapsedSeconds", Math.max(0, Duration.between(start, end).getSeconds()));
        row.put("workingSeconds", Math.max(0, work));
        return row;
    }

    public static void authorize(Map<String, Object> row, Map<String, Object> user) {
        long id = Actor.id(user);
        String role = (String) user.get("role");
        boolean dispatch =
                "STAFF".equals(role)
                        && user.get("permissions") instanceof Collection<?> permissions
                        && permissions.contains("DISPATCH");
        if ("ADMIN".equals(role)
                || dispatch
                || (Input.id(row, "residentId") == id)
                || ("STAFF".equals(role)
                        && row.get("assigneeId") instanceof Number n
                        && n.longValue() == id)) return;
        throw ApiException.forbidden();
    }

    @Transactional
    public long create(Map<String, Object> body) {
        var user = actor.verified();
        long userId = Actor.id(user);
        List<?> attachments = body.get("attachmentIds") instanceof List<?> ids ? ids : List.of();
        if (attachments.size() > 5) throw ApiException.bad("最多上传 5 张图片");
        var ids = new LinkedHashSet<Long>();
        for (Object value : attachments) {
            if (!(value instanceof Number n)
                    || n.longValue() < 1
                    || n.doubleValue() != n.longValue()
                    || !ids.add(n.longValue())) throw ApiException.bad("附件编号不正确或重复");
        }
        Long asset = body.get("assetId") instanceof Number ? Input.number(body, "assetId") : null;
        if (asset != null)
            Input.required(
                    db.one(
                            "SELECT id FROM assets WHERE id=#{p.id} AND status<>'RETIRED'",
                            "id",
                            asset));
        long id =
                db.insert(
                        "INSERT INTO"
                            + " repairs(title,description,location,resident_id,asset_id,due_at)"
                            + " VALUES(#{p.title},#{p.description},#{p.location},#{p.user},#{p.asset},DATE_ADD(CURRENT_TIMESTAMP,INTERVAL"
                            + " 72 HOUR))",
                        "title",
                        Input.text(body, "title", 120),
                        "description",
                        Input.text(body, "description", 5000),
                        "location",
                        Input.text(body, "location", 200),
                        "user",
                        userId,
                        "asset",
                        asset);
        for (long attachment : ids)
            Input.changed(
                    db.update(
                            "UPDATE attachments SET repair_id=#{p.repair} WHERE id=#{p.id} AND"
                                + " owner_id=#{p.user} AND repair_id IS NULL AND"
                                + " inspection_result_id IS NULL AND complaint_record_id IS NULL",
                            "repair",
                            id,
                            "id",
                            attachment,
                            "user",
                            userId));
        history(id, userId, null, "PENDING", "居民提交报修");
        return id;
    }

    @Transactional
    public Map<String, Object> action(long id, String action, Map<String, Object> body) {
        var user = actor.current();
        long userId = Actor.id(user);
        var row =
                Input.required(
                        db.one("SELECT * FROM repairs WHERE id=#{p.id} FOR UPDATE", "id", id));
        authorize(row, user);
        String from = (String) row.get("status"), to = from, note = "";
        if (row.get("pausedAt") != null && !"assign".equals(action))
            throw ApiException.conflict("工单已暂停计时，请先恢复处理");
        switch (action) {
            case "assign" -> {
                access.require("DISPATCH");
                expect(from, "PENDING", "ASSIGNED", "PROCESSING");
                long staffId = Input.number(body, "assigneeId");
                String category =
                        Input.choice(
                                body, "category", "PLUMBING", "FACILITY", "ENVIRONMENT", "OTHER");
                note = Input.text(body, "reason", 500);
                var staff =
                        db.one(
                                "SELECT id FROM users WHERE id=#{p.id} AND role='STAFF' AND"
                                    + " enabled=TRUE FOR UPDATE",
                                "id",
                                staffId);
                if (staff == null
                        || db.one(
                                        "SELECT user_id FROM staff_skills WHERE user_id=#{p.id} AND"
                                            + " category=#{p.category} FOR UPDATE",
                                        "id",
                                        staffId,
                                        "category",
                                        category)
                                == null) throw ApiException.bad("请选择启用且具备对应技能的工作人员");
                if (!AutoAssignment.available(db, staffId, (String) row.get("location")))
                    throw ApiException.conflict("人员当前不值班或不在该服务区域");
                Input.changed(
                        db.update(
                                "UPDATE repairs SET"
                                    + " assignee_id=#{p.staff},category=#{p.category},assignment_reason=#{p.note}"
                                    + " WHERE id=#{p.id} AND status=#{p.from}",
                                "id",
                                id,
                                "staff",
                                staffId,
                                "category",
                                category,
                                "note",
                                note,
                                "from",
                                from));
                db.update(
                        "UPDATE repairs SET due_at=DATE_ADD(DATE_ADD(created_at,INTERVAL #{p.hours}"
                            + " HOUR),INTERVAL paused_seconds SECOND) WHERE id=#{p.id} AND"
                            + " priority='NORMAL'",
                        "id",
                        id,
                        "hours",
                        OperationsService.normalHours(category));
                if (row.get("assigneeId") instanceof Number previous
                        && previous.longValue() != staffId)
                    notifications.send(
                            previous.longValue(), "报修已改派", row.get("title") + " 已转交其他工作人员处理。");
                notifications.send(staffId, "您有新的报修工单", row.get("title") + "；" + note);
                to = "ASSIGNED";
            }
            case "start" -> {
                assigned(row, user);
                expect(from, "ASSIGNED");
                to = "PROCESSING";
                note = "工作人员开始处理";
            }
            case "resolve" -> {
                assigned(row, user);
                expect(from, "PROCESSING");
                to = "CONFIRMING";
                note = Input.text(body, "note", 2000);
            }
            case "confirm" -> {
                owner(row, user);
                expect(from, "CONFIRMING");
                to = "COMPLETED";
                note = "居民确认问题已解决";
            }
            case "return" -> {
                owner(row, user);
                expect(from, "CONFIRMING");
                to = "PROCESSING";
                note = Input.text(body, "reason", 2000);
            }
            case "cancel" -> {
                owner(row, user);
                expect(from, "PENDING", "ASSIGNED");
                to = "CANCELLED";
                note = "居民取消报修";
            }
            case "rate" -> {
                owner(row, user);
                expect(from, "COMPLETED");
                long score = Input.number(body, "score");
                if (score > 5) throw ApiException.bad("评分应为 1—5 分");
                if (db.one("SELECT id FROM repair_ratings WHERE repair_id=#{p.id}", "id", id)
                        != null) throw ApiException.conflict("此工单已评价");
                db.insert(
                        "INSERT INTO repair_ratings(repair_id,score,comment)"
                            + " VALUES(#{p.id},#{p.score},#{p.comment})",
                        "id",
                        id,
                        "score",
                        score,
                        "comment",
                        Input.optional(body, "comment", 1000));
                return detail(id);
            }
            default -> throw ApiException.missing();
        }
        Input.changed(
                db.update(
                        "UPDATE repairs SET status=#{p.to},completed_at=CASE WHEN"
                            + " #{p.to}='COMPLETED' THEN CURRENT_TIMESTAMP ELSE completed_at END"
                            + " WHERE id=#{p.id} AND status=#{p.from}",
                        "id",
                        id,
                        "to",
                        to,
                        "from",
                        from));
        history(id, userId, from, to, note);
        if ("resolve".equals(action)) inspections.createRecheck(id);
        notifications.send(
                Input.id(row, "residentId"),
                "报修进度已更新",
                row.get("title") + "：" + statusLabel(to) + "。" + note);
        if (row.get("assigneeId") instanceof Number staff
                && Set.of("return", "cancel", "confirm").contains(action))
            notifications.send(
                    staff.longValue(),
                    "工单状态已更新",
                    row.get("title") + "：" + statusLabel(to) + "。" + note);
        return detail(id);
    }

    private void owner(Map<String, Object> row, Map<String, Object> user) {
        actor.role("RESIDENT");
        if (Input.id(row, "residentId") != Actor.id(user)) throw ApiException.forbidden();
    }

    private void assigned(Map<String, Object> row, Map<String, Object> user) {
        actor.role("STAFF");
        if (!(row.get("assigneeId") instanceof Number n) || n.longValue() != Actor.id(user))
            throw ApiException.forbidden();
    }

    private static long workingSeconds(LocalDateTime start, LocalDateTime end) {
        if (!end.isAfter(start)) return 0;
        long seconds = 0;
        for (LocalDate date = start.toLocalDate();
                !date.isAfter(end.toLocalDate());
                date = date.plusDays(1)) {
            var from = date.atTime(8, 0);
            var until = date.atTime(18, 0);
            if (from.isBefore(start)) from = start;
            if (until.isAfter(end)) until = end;
            if (until.isAfter(from)) seconds += Duration.between(from, until).getSeconds();
        }
        return seconds;
    }

    private void expect(String actual, String... allowed) {
        if (!Arrays.asList(allowed).contains(actual)) throw ApiException.conflict("当前工单状态不允许此操作");
    }

    private void history(long id, long actorId, String from, String to, String note) {
        db.insert(
                "INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note)"
                    + " VALUES(#{p.id},#{p.actor},#{p.from},#{p.to},#{p.note})",
                "id",
                id,
                "actor",
                actorId,
                "from",
                from,
                "to",
                to,
                "note",
                note);
    }

    private String statusLabel(String status) {
        return switch (status) {
            case "ASSIGNED" -> "已分派";
            case "PROCESSING" -> "处理中";
            case "CONFIRMING" -> "待确认";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            default -> "待分派";
        };
    }
}
