package com.community.operations;

import com.community.auth.*;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class OperationsService {
    private final Db db;
    private final Actor actor;
    private final Access access;
    private final Notifications notifications;
    private final OperationsRules rules;
    private final RepairSimilarity similarity;

    public OperationsService(
            Db db,
            Actor actor,
            Access access,
            Notifications notifications,
            OperationsRules rules,
            RepairSimilarity similarity) {
        this.db = db;
        this.actor = actor;
        this.access = access;
        this.notifications = notifications;
        this.rules = rules;
        this.similarity = similarity;
    }

    public Map<String, Object> incidents(int page, int size) {
        var user = actor.current();
        boolean dispatch = access.has(user, "DISPATCH");
        int offset = Pages.offset(page, size);
        var rows =
                db.list(
                        "SELECT"
                            + " id,title,summary,asset_id,public_visible,status,result,created_at,closed_at"
                            + " FROM service_incidents WHERE public_visible=TRUE OR #{p.dispatch}"
                            + " ORDER BY id DESC LIMIT #{p.size} OFFSET #{p.offset}",
                        "dispatch",
                        dispatch,
                        "size",
                        size,
                        "offset",
                        offset);
        if (dispatch)
            rows.forEach(
                    i ->
                            i.put(
                                    "repairs",
                                    db.list(
                                            "SELECT r.id,r.title,r.status,r.resident_id FROM"
                                                + " incident_repairs ir JOIN repairs r ON"
                                                + " r.id=ir.repair_id WHERE ir.incident_id=#{p.id}",
                                            "id",
                                            i.get("id"))));
        return Pages.of(
                rows,
                Input.id(
                        db.one(
                                "SELECT COUNT(*) total FROM service_incidents WHERE"
                                        + " public_visible=TRUE OR #{p.dispatch}",
                                "dispatch",
                                dispatch),
                        "total"),
                page,
                size);
    }

    @Transactional
    public Map<String, Object> createIncident(Map<String, Object> body) {
        long user = Actor.id(access.require("DISPATCH"));
        Long asset = body.get("assetId") instanceof Number ? Input.number(body, "assetId") : null;
        if (asset != null)
            Input.required(db.one("SELECT id FROM assets WHERE id=#{p.id}", "id", asset));
        long id =
                db.insert(
                        "INSERT INTO"
                            + " service_incidents(title,summary,asset_id,public_visible,created_by)"
                            + " VALUES(#{p.title},#{p.summary},#{p.asset},#{p.visible},#{p.user})",
                        "title",
                        Input.text(body, "title", 120),
                        "summary",
                        Input.text(body, "summary", 5000),
                        "asset",
                        asset,
                        "visible",
                        Input.bool(body, "publicVisible"),
                        "user",
                        user);
        link(id, body);
        return Input.required(db.one("SELECT * FROM service_incidents WHERE id=#{p.id}", "id", id));
    }

    @Transactional
    public Map<String, Object> link(long id, Map<String, Object> body) {
        long user = Actor.id(access.require("DISPATCH"));
        var incident =
                Input.required(
                        db.one(
                                "SELECT * FROM service_incidents WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        if (!"OPEN".equals(incident.get("status"))) throw ApiException.conflict("已关闭事件不能继续关联");
        if (!(body.get("repairIds") instanceof List<?> ids) || ids.isEmpty() || ids.size() > 100)
            throw ApiException.bad("请选择 1—100 条关联工单");
        for (Object raw : ids) {
            if (!(raw instanceof Number n) || n.longValue() != n.doubleValue())
                throw ApiException.bad("工单编号不正确");
            var repair =
                    Input.required(
                            db.one(
                                    "SELECT * FROM repairs WHERE id=#{p.id} FOR UPDATE",
                                    "id",
                                    n.longValue()));
            var previous =
                    db.one(
                            "SELECT incident_id FROM incident_repairs WHERE repair_id=#{p.id}",
                            "id",
                            n.longValue());
            if (previous != null) {
                if (Input.id(previous, "incidentId") != id)
                    throw ApiException.conflict("工单已关联其他事件");
                continue;
            }
            db.update(
                    "INSERT INTO incident_repairs(incident_id,repair_id,linked_by)"
                            + " VALUES(#{p.incident},#{p.repair},#{p.user})",
                    "incident",
                    id,
                    "repair",
                    n.longValue(),
                    "user",
                    user);
            notifications.send(
                    Input.id(repair, "residentId"),
                    "您的工单已关联公共事件",
                    incident.get("title") + "：将统一跟进，您的工单记录会继续保留。");
        }
        return Map.of("id", id, "linked", true);
    }

    @Transactional
    public Map<String, Object> closeIncident(long id, Map<String, Object> body) {
        access.require("DISPATCH");
        var row =
                Input.required(
                        db.one(
                                "SELECT * FROM service_incidents WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        if ("CLOSED".equals(row.get("status"))) return row;
        String result = Input.text(body, "result", 5000);
        db.update(
                "UPDATE service_incidents SET"
                        + " status='CLOSED',result=#{p.result},closed_at=CURRENT_TIMESTAMP WHERE"
                        + " id=#{p.id}",
                "id",
                id,
                "result",
                result);
        for (var repair :
                db.list(
                        "SELECT r.resident_id FROM repairs r JOIN incident_repairs i ON"
                                + " i.repair_id=r.id WHERE i.incident_id=#{p.id}",
                        "id",
                        id))
            notifications.send(
                    Input.id(repair, "residentId"), "公共事件已处理", row.get("title") + "：" + result);
        return Input.required(db.one("SELECT * FROM service_incidents WHERE id=#{p.id}", "id", id));
    }

    public List<Map<String, Object>> similar(long id) {
        return similarity.candidates(id);
    }

    @Transactional
    public Map<String, Object> sla(long id, String action, Map<String, Object> body) {
        var user = actor.current();
        var repair =
                Input.required(
                        db.one("SELECT * FROM repairs WHERE id=#{p.id} FOR UPDATE", "id", id));
        boolean dispatch = access.has(user, "DISPATCH");
        if (!dispatch
                && !(repair.get("assigneeId") instanceof Number n
                        && n.longValue() == Actor.id(user))) throw ApiException.forbidden();
        if (Set.of("COMPLETED", "CANCELLED").contains(repair.get("status")))
            throw ApiException.conflict("工单已结束，不能修改处理时限");
        String reason = Input.text(body, "reason", 1000);
        if ("priority".equals(action)) {
            if (!dispatch) throw ApiException.forbidden();
            String priority = Input.choice(body, "priority", "NORMAL", "URGENT");
            int hours =
                    "URGENT".equals(priority) ? 4 : normalHours((String) repair.get("category"));
            db.update(
                    "UPDATE repairs SET"
                            + " priority=#{p.priority},due_at=DATE_ADD(DATE_ADD(created_at,INTERVAL"
                            + " #{p.hours} HOUR),INTERVAL paused_seconds SECOND) WHERE id=#{p.id}",
                    "id",
                    id,
                    "priority",
                    priority,
                    "hours",
                    hours);
        } else if ("pause".equals(action)) {
            if (repair.get("pausedAt") != null) return repair;
            db.update("UPDATE repairs SET paused_at=CURRENT_TIMESTAMP WHERE id=#{p.id}", "id", id);
            db.insert(
                    "INSERT INTO repair_pauses(repair_id,actor_id,reason)"
                            + " VALUES(#{p.id},#{p.user},#{p.reason})",
                    "id",
                    id,
                    "user",
                    Actor.id(user),
                    "reason",
                    reason);
        } else {
            if (repair.get("pausedAt") == null) return repair;
            db.update(
                    "UPDATE repair_pauses SET ended_at=CURRENT_TIMESTAMP,resume_reason=#{p.reason}"
                            + " WHERE repair_id=#{p.id} AND ended_at IS NULL",
                    "id",
                    id,
                    "reason",
                    reason);
            db.update(
                    "UPDATE repairs SET due_at=DATE_ADD(due_at,INTERVAL"
                        + " TIMESTAMPDIFF(SECOND,paused_at,CURRENT_TIMESTAMP)"
                        + " SECOND),paused_seconds=paused_seconds+TIMESTAMPDIFF(SECOND,paused_at,CURRENT_TIMESTAMP),paused_at=NULL"
                        + " WHERE id=#{p.id}",
                    "id",
                    id);
        }
        db.insert(
                "INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note)"
                        + " VALUES(#{p.id},#{p.user},#{p.status},#{p.status},#{p.note})",
                "id",
                id,
                "user",
                Actor.id(user),
                "status",
                repair.get("status"),
                "note",
                switch (action) {
                            case "priority" -> "调整优先级";
                            case "pause" -> "暂停计时";
                            default -> "恢复计时";
                        }
                        + "："
                        + reason);
        return Input.required(db.one("SELECT * FROM repairs WHERE id=#{p.id}", "id", id));
    }

    public static int normalHours(String category) {
        return switch (category) {
            case "PLUMBING" -> 24;
            case "ENVIRONMENT" -> 24;
            case "FACILITY" -> 48;
            default -> 72;
        };
    }

    public List<Map<String, Object>> duty() {
        access.require("DISPATCH");
        return db.list(
                "SELECT u.id,u.display_name,d.service_area,d.starts_at,d.ends_at,d.enabled FROM"
                    + " users u LEFT JOIN staff_duty d ON d.user_id=u.id WHERE u.role='STAFF' ORDER"
                    + " BY u.id");
    }

    @Transactional
    public Map<String, Object> saveDuty(long id, Map<String, Object> body) {
        access.require("DISPATCH");
        Input.required(
                db.one(
                        "SELECT id FROM users WHERE id=#{p.id} AND role='STAFF' FOR UPDATE",
                        "id",
                        id));
        LocalTime start, end;
        try {
            start = LocalTime.parse(Input.text(body, "startsAt", 10));
            end = LocalTime.parse(Input.text(body, "endsAt", 10));
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.bad("值班时间格式不正确");
        }
        if (!end.isAfter(start)) throw ApiException.bad("本期值班时间须在同一天内");
        db.update(
                "INSERT INTO staff_duty(user_id,service_area,starts_at,ends_at,enabled)"
                    + " VALUES(#{p.id},#{p.area},#{p.start},#{p.end},#{p.enabled}) ON DUPLICATE KEY"
                    + " UPDATE"
                    + " service_area=#{p.area},starts_at=#{p.start},ends_at=#{p.end},enabled=#{p.enabled}",
                "id",
                id,
                "area",
                Input.text(body, "serviceArea", 200),
                "start",
                start,
                "end",
                end,
                "enabled",
                Input.bool(body, "enabled"));
        return Input.required(db.one("SELECT * FROM staff_duty WHERE user_id=#{p.id}", "id", id));
    }

    public Map<String, Object> alerts(String status, int page, int size) {
        var user = actor.current();
        if (!access.has(user, "DISPATCH") && !access.has(user, "INSPECTION"))
            throw ApiException.forbidden();
        int offset = Pages.offset(page, size);
        return Pages.of(
                db.list(
                        "SELECT * FROM operation_alerts WHERE (#{p.dispatch} OR"
                            + " type<>'OVERDUE_REPAIR') AND (#{p.status}='' OR status=#{p.status})"
                            + " ORDER BY id DESC LIMIT #{p.size} OFFSET #{p.offset}",
                        "dispatch",
                        access.has(user, "DISPATCH"),
                        "status",
                        status,
                        "size",
                        size,
                        "offset",
                        offset),
                Input.id(
                        db.one(
                                "SELECT COUNT(*) total FROM operation_alerts WHERE (#{p.dispatch}"
                                        + " OR type<>'OVERDUE_REPAIR') AND (#{p.status}='' OR"
                                        + " status=#{p.status})",
                                "dispatch",
                                access.has(user, "DISPATCH"),
                                "status",
                                status),
                        "total"),
                page,
                size);
    }

    @Transactional
    public Map<String, Object> refresh() {
        var user = actor.current();
        if (!access.has(user, "DISPATCH") && !access.has(user, "INSPECTION"))
            throw ApiException.forbidden();
        return Map.of("created", refreshSystem());
    }

    @Transactional
    public int refreshSystem() {
        int count = 0;
        for (var r :
                db.list(
                        "SELECT id,title,due_at FROM repairs WHERE status NOT IN"
                            + " ('COMPLETED','CANCELLED') AND paused_at IS NULL AND"
                            + " due_at<DATE_SUB(CURRENT_TIMESTAMP,INTERVAL #{p.grace} MINUTE)",
                        "grace",
                        rules.overdueGraceMinutes))
            count +=
                    alert(
                            "repair:" + r.get("id"),
                            "OVERDUE_REPAIR",
                            "工单超时 · " + r.get("title"),
                            "工单 #"
                                    + r.get("id")
                                    + "；应完成时间："
                                    + r.get("dueAt")
                                    + "；宽限 "
                                    + rules.overdueGraceMinutes
                                    + " 分钟",
                            Input.id(r, "id"),
                            rules.overdueGraceMinutes);
        for (var t :
                db.list(
                        "SELECT t.id,a.name,t.cycle_date FROM inspection_tasks t JOIN assets a ON"
                            + " a.id=t.asset_id WHERE t.status='PENDING' AND"
                            + " t.cycle_date<DATE_SUB(CURRENT_DATE,INTERVAL #{p.grace} DAY)",
                        "grace",
                        rules.missedGraceDays))
            count +=
                    alert(
                            "inspection:" + t.get("id"),
                            "MISSED_INSPECTION",
                            "巡检逾期 · " + t.get("name"),
                            "任务 #"
                                    + t.get("id")
                                    + "；计划日期："
                                    + t.get("cycleDate")
                                    + "；宽限 "
                                    + rules.missedGraceDays
                                    + " 天",
                            Input.id(t, "id"),
                            rules.missedGraceDays);
        for (var a :
                db.list(
                        "SELECT a.id,a.name,COUNT(r.id) count,GROUP_CONCAT(r.id ORDER BY r.id)"
                            + " repairs FROM assets a JOIN repairs r ON r.asset_id=a.id AND"
                            + " r.created_at>=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL #{p.days} DAY)"
                            + " GROUP BY a.id,a.name HAVING COUNT(r.id)>=#{p.threshold}",
                        "days",
                        rules.repeatWindowDays,
                        "threshold",
                        rules.repeatThreshold))
            count +=
                    alert(
                            "asset:" + a.get("id") + ":" + LocalDate.now().withDayOfMonth(1),
                            "REPEAT_ASSET",
                            "设施重复报修 · " + a.get("name"),
                            "近 "
                                    + rules.repeatWindowDays
                                    + " 天共 "
                                    + a.get("count")
                                    + " 条；工单编号："
                                    + a.get("repairs")
                                    + "；阈值 "
                                    + rules.repeatThreshold
                                    + " 条，仅为重复问题分析。",
                            Input.id(a, "id"),
                            rules.repeatThreshold);
        return count;
    }

    private int alert(
            String key, String type, String title, String evidence, long related, int threshold) {
        return db.update(
                "INSERT IGNORE INTO"
                    + " operation_alerts(alert_key,type,title,evidence,related_id,threshold_value)"
                    + " VALUES(#{p.key},#{p.type},#{p.title},#{p.evidence},#{p.related},#{p.threshold})",
                "key",
                key,
                "type",
                type,
                "title",
                title.length() > 200 ? title.substring(0, 200) : title,
                "evidence",
                evidence,
                "related",
                related,
                "threshold",
                threshold);
    }

    @Transactional
    public Map<String, Object> closeAlert(long id, Map<String, Object> body) {
        var user = actor.current();
        if (!access.has(user, "DISPATCH") && !access.has(user, "INSPECTION"))
            throw ApiException.forbidden();
        var row =
                Input.required(
                        db.one(
                                "SELECT * FROM operation_alerts WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        if ("OVERDUE_REPAIR".equals(row.get("type")) && !access.has(user, "DISPATCH"))
            throw ApiException.forbidden();
        if ("CLOSED".equals(row.get("status"))) return row;
        db.update(
                "UPDATE operation_alerts SET"
                    + " status='CLOSED',result=#{p.result},handled_by=#{p.user},closed_at=CURRENT_TIMESTAMP"
                    + " WHERE id=#{p.id}",
                "id",
                id,
                "result",
                Input.text(body, "result", 5000),
                "user",
                Actor.id(user));
        return Input.required(db.one("SELECT * FROM operation_alerts WHERE id=#{p.id}", "id", id));
    }

    public List<Map<String, Object>> todos() {
        var user = actor.current();
        long id = Actor.id(user);
        var rows = new ArrayList<Map<String, Object>>();
        for (var r :
                db.list(
                        "SELECT id,title,status,due_at FROM repairs WHERE status NOT IN"
                                + " ('COMPLETED','CANCELLED') AND (#{p.dispatch} OR"
                                + " resident_id=#{p.user} OR assignee_id=#{p.user}) ORDER BY due_at"
                                + " LIMIT 100",
                        "dispatch",
                        access.has(user, "DISPATCH"),
                        "user",
                        id)) rows.add(todo("REPAIR", r, "/repairs/" + r.get("id")));
        if (access.has(user, "INSPECTION"))
            for (var r :
                    db.list(
                            "SELECT t.id,a.name title,t.status,t.cycle_date due_at FROM"
                                + " inspection_tasks t JOIN assets a ON a.id=t.asset_id WHERE"
                                + " t.status='PENDING' AND (#{p.admin} OR t.assignee_id=#{p.user})"
                                + " ORDER BY t.cycle_date LIMIT 100",
                            "admin",
                            "ADMIN".equals(user.get("role")),
                            "user",
                            id))
                rows.add(todo("INSPECTION", r, "/inspections?task=" + r.get("id")));
        if ("RESIDENT".equals(user.get("role")))
            for (var r :
                    db.list(
                            "SELECT id,purpose title,status,expires_at due_at FROM"
                                    + " reservation_waitlists WHERE resident_id=#{p.user} AND"
                                    + " status='OFFERED'",
                            "user",
                            id)) rows.add(todo("WAITLIST", r, "/reservations?tab=waitlist"));
        if (access.has(user, "DISPATCH") || access.has(user, "INSPECTION"))
            for (var r :
                    db.list(
                            "SELECT id,title,status,created_at due_at FROM operation_alerts WHERE"
                                    + " status='OPEN' AND (#{p.dispatch} OR type<>'OVERDUE_REPAIR')"
                                    + " ORDER BY id DESC LIMIT 100",
                            "dispatch",
                            access.has(user, "DISPATCH")))
                rows.add(todo("ALERT", r, "/operations?tab=alerts"));
        if (access.has(user, "RESOURCE"))
            for (var r :
                    db.list(
                            "SELECT DISTINCT r.id,r.purpose title,r.status,s.starts_at due_at FROM"
                                + " reservations r JOIN reservation_slots rs ON"
                                + " rs.reservation_id=r.id JOIN resource_slots s ON s.id=rs.slot_id"
                                + " WHERE r.status='CONFIRMED' AND DATE(s.starts_at)=CURRENT_DATE"
                                + " ORDER BY s.starts_at LIMIT 100"))
                rows.add(todo("RESERVATION", r, "/reservations"));
        if (access.has(user, "FINANCE")) {
            for (var r :
                    db.list(
                            "SELECT id,CONCAT('收款待复核 · 凭据 ',reference) title,status,created_at"
                                    + " due_at FROM payment_records WHERE status='PENDING' AND"
                                    + " registered_by<>#{p.user} ORDER BY id LIMIT 100",
                            "user",
                            id)) rows.add(todo("PAYMENT", r, "/finance?tab=payments"));
            for (var r :
                    db.list(
                            "SELECT id,CONCAT('账单异议 · #',bill_id) title,status,created_at due_at"
                                    + " FROM bill_disputes WHERE status='PENDING' ORDER BY id LIMIT"
                                    + " 100"))
                rows.add(todo("BILL_DISPUTE", r, "/finance?tab=disputes"));
        }
        return rows;
    }

    private Map<String, Object> todo(String type, Map<String, Object> r, String url) {
        var result = new LinkedHashMap<>(r);
        result.put("type", type);
        result.put("url", url);
        return result;
    }
}
