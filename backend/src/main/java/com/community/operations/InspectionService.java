package com.community.operations;

import com.community.auth.*;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class InspectionService {
    private final Db db;
    private final Actor actor;
    private final Access access;
    private final Notifications notifications;

    public InspectionService(Db db, Actor actor, Access access, Notifications notifications) {
        this.db = db;
        this.actor = actor;
        this.access = access;
        this.notifications = notifications;
    }

    public Map<String, Object> assets(String q, int page, int size) {
        actor.current();
        int offset = Pages.offset(page, size);
        String where =
                "WHERE (#{p.q}='' OR name LIKE CONCAT('%',#{p.q},'%') OR code LIKE"
                    + " CONCAT('%',#{p.q},'%') OR location LIKE CONCAT('%',#{p.q},'%'))";
        return Pages.of(
                db.list(
                        "SELECT * FROM assets "
                                + where
                                + " ORDER BY id DESC LIMIT #{p.size} OFFSET #{p.offset}",
                        "q",
                        q,
                        "size",
                        size,
                        "offset",
                        offset),
                Input.id(db.one("SELECT COUNT(*) total FROM assets " + where, "q", q), "total"),
                page,
                size);
    }

    public Map<String, Object> asset(long id) {
        var user = actor.current();
        var asset = Input.required(db.one("SELECT * FROM assets WHERE id=#{p.id}", "id", id));
        boolean inspector = access.has(user, "INSPECTION"), dispatch = access.has(user, "DISPATCH");
        asset.put(
                "inspections",
                inspector
                        ? db.list(
                                "SELECT t.*,u.display_name assignee_name FROM inspection_tasks t"
                                    + " JOIN users u ON u.id=t.assignee_id WHERE t.asset_id=#{p.id}"
                                    + " AND (#{p.admin} OR t.assignee_id=#{p.user}) ORDER BY t.id"
                                    + " DESC LIMIT 100",
                                "id",
                                id,
                                "admin",
                                "ADMIN".equals(user.get("role")),
                                "user",
                                Actor.id(user))
                        : List.of());
        asset.put(
                "repairs",
                db.list(
                        "SELECT id,title,status,source,created_at,completed_at FROM repairs WHERE"
                            + " asset_id=#{p.id} AND (#{p.dispatch} OR resident_id=#{p.user} OR"
                            + " assignee_id=#{p.user}) ORDER BY id DESC LIMIT 100",
                        "id",
                        id,
                        "dispatch",
                        dispatch,
                        "user",
                        Actor.id(user)));
        asset.put(
                "incidents",
                db.list(
                        "SELECT id,title,summary,status,result FROM service_incidents WHERE"
                            + " asset_id=#{p.id} AND (public_visible=TRUE OR #{p.dispatch}) ORDER"
                            + " BY id DESC",
                        "id",
                        id,
                        "dispatch",
                        dispatch));
        return asset;
    }

    @Transactional
    public Map<String, Object> saveAsset(Long id, Map<String, Object> body) {
        access.require("INSPECTION");
        String code = Input.text(body, "code", 40),
                name = Input.text(body, "name", 120),
                category =
                        Input.choice(
                                body, "category", "PLUMBING", "FACILITY", "ENVIRONMENT", "OTHER"),
                location = Input.text(body, "location", 200),
                status = Input.choice(body, "status", "ACTIVE", "MAINTENANCE", "RETIRED"),
                description = Input.optional(body, "description", 10000);
        if (id == null)
            id =
                    db.insert(
                            "INSERT INTO assets(code,name,category,location,status,description)"
                                + " VALUES(#{p.code},#{p.name},#{p.category},#{p.location},#{p.status},#{p.description})",
                            "code",
                            code,
                            "name",
                            name,
                            "category",
                            category,
                            "location",
                            location,
                            "status",
                            status,
                            "description",
                            description);
        else {
            Input.required(db.one("SELECT id FROM assets WHERE id=#{p.id} FOR UPDATE", "id", id));
            db.update(
                    "UPDATE assets SET"
                        + " code=#{p.code},name=#{p.name},category=#{p.category},location=#{p.location},status=#{p.status},description=#{p.description}"
                        + " WHERE id=#{p.id}",
                    "id",
                    id,
                    "code",
                    code,
                    "name",
                    name,
                    "category",
                    category,
                    "location",
                    location,
                    "status",
                    status,
                    "description",
                    description);
        }
        return asset(id);
    }

    public List<Map<String, Object>> assignees() {
        access.require("INSPECTION");
        return db.list(
                "SELECT DISTINCT u.id,u.display_name FROM users u LEFT JOIN staff_permissions p ON"
                    + " p.user_id=u.id WHERE u.enabled=TRUE AND (u.role='ADMIN' OR (u.role='STAFF'"
                    + " AND p.permission='INSPECTION')) ORDER BY u.id");
    }

    public List<Map<String, Object>> templates() {
        access.require("INSPECTION");
        return db.list("SELECT * FROM inspection_templates ORDER BY id DESC").stream()
                .map(
                        t -> {
                            t.put("items", items(Input.id(t, "id")));
                            return t;
                        })
                .toList();
    }

    private List<Map<String, Object>> items(long template) {
        return db.list(
                "SELECT item_index,label,required_photo FROM inspection_template_items WHERE"
                    + " template_id=#{p.id} ORDER BY item_index",
                "id",
                template);
    }

    @Transactional
    public Map<String, Object> createTemplate(Map<String, Object> body) {
        access.require("INSPECTION");
        String name = Input.text(body, "name", 120);
        if (!(body.get("items") instanceof List<?> items) || items.isEmpty() || items.size() > 30)
            throw ApiException.bad("模板需包含 1—30 个检查项");
        long id =
                db.insert("INSERT INTO inspection_templates(name) VALUES(#{p.name})", "name", name);
        int index = 0;
        for (Object raw : items) {
            if (!(raw instanceof Map<?, ?> rawMap)) throw ApiException.bad("检查项格式不正确");
            @SuppressWarnings("unchecked")
            var item = (Map<String, Object>) rawMap;
            db.update(
                    "INSERT INTO"
                        + " inspection_template_items(template_id,item_index,label,required_photo)"
                        + " VALUES(#{p.id},#{p.index},#{p.label},#{p.photo})",
                    "id",
                    id,
                    "index",
                    index++,
                    "label",
                    Input.text(item, "label", 200),
                    "photo",
                    Input.bool(item, "requiredPhoto"));
        }
        return Map.of("id", id, "name", name, "items", items(id));
    }

    public List<Map<String, Object>> plans() {
        access.require("INSPECTION");
        return db.list(
                "SELECT p.*,a.name asset_name,t.name template_name,u.display_name assignee_name"
                    + " FROM inspection_plans p JOIN assets a ON a.id=p.asset_id JOIN"
                    + " inspection_templates t ON t.id=p.template_id JOIN users u ON"
                    + " u.id=p.assignee_id ORDER BY p.id DESC");
    }

    @Transactional
    public Map<String, Object> createPlan(Map<String, Object> body) {
        access.require("INSPECTION");
        long asset = Input.number(body, "assetId"),
                template = Input.number(body, "templateId"),
                assignee = Input.number(body, "assigneeId"),
                interval = Input.number(body, "intervalDays");
        if (interval > 365) throw ApiException.bad("巡检周期须为 1—365 天");
        var assetRow =
                Input.required(
                        db.one("SELECT * FROM assets WHERE id=#{p.id} FOR UPDATE", "id", asset));
        if ("RETIRED".equals(assetRow.get("status"))) throw ApiException.conflict("已退役设施不能安排巡检");
        Input.required(
                db.one("SELECT id FROM inspection_templates WHERE id=#{p.id}", "id", template));
        if (assignees().stream().noneMatch(a -> Input.id(a, "id") == assignee))
            throw ApiException.bad("负责人须为启用且具备巡检权限的工作人员");
        LocalDate start = parseDate(Input.text(body, "startDate", 10));
        if (start.isBefore(LocalDate.now().minusDays(365))
                || start.isAfter(LocalDate.now().plusDays(365)))
            throw ApiException.bad("计划起始日应在一年范围内");
        long id =
                db.insert(
                        "INSERT INTO"
                            + " inspection_plans(name,asset_id,template_id,assignee_id,start_date,interval_days)"
                            + " VALUES(#{p.name},#{p.asset},#{p.template},#{p.assignee},#{p.start},#{p.interval})",
                        "name",
                        Input.text(body, "name", 120),
                        "asset",
                        asset,
                        "template",
                        template,
                        "assignee",
                        assignee,
                        "start",
                        start,
                        "interval",
                        interval);
        generateSystem(LocalDate.now());
        return Input.required(db.one("SELECT * FROM inspection_plans WHERE id=#{p.id}", "id", id));
    }

    @Transactional
    public Map<String, Object> toggle(long id, Map<String, Object> body) {
        access.require("INSPECTION");
        Input.required(
                db.one("SELECT id FROM inspection_plans WHERE id=#{p.id} FOR UPDATE", "id", id));
        db.update(
                "UPDATE inspection_plans SET enabled=#{p.enabled} WHERE id=#{p.id}",
                "id",
                id,
                "enabled",
                Input.bool(body, "enabled"));
        return Input.required(db.one("SELECT * FROM inspection_plans WHERE id=#{p.id}", "id", id));
    }

    private LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text);
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.bad("日期格式应为 yyyy-MM-dd");
        }
    }

    @Transactional
    public Map<String, Object> generate(Map<String, Object> body) {
        access.require("INSPECTION");
        LocalDate date =
                body.get("throughDate") instanceof String s ? parseDate(s) : LocalDate.now();
        if (date.isAfter(LocalDate.now())) throw ApiException.bad("不能提前生成未来周期任务");
        return Map.of("generated", generateSystem(date));
    }

    @Transactional
    public int generateSystem(LocalDate through) {
        int count = 0;
        for (var plan :
                db.list(
                        "SELECT p.* FROM inspection_plans p JOIN users u ON u.id=p.assignee_id JOIN"
                            + " assets a ON a.id=p.asset_id WHERE p.enabled=TRUE AND u.enabled=TRUE"
                            + " AND a.status<>'RETIRED' ORDER BY p.id FOR UPDATE")) {
            LocalDate start = LocalDate.parse(plan.get("startDate").toString());
            long interval = Input.id(plan, "intervalDays");
            if (through.isBefore(start)) continue;
            // A plan older than one year is still processed incrementally without an unbounded
            // catch-up loop.
            var latest =
                    db.one(
                            "SELECT MAX(cycle_date) latest FROM inspection_tasks WHERE"
                                + " plan_id=#{p.id} AND kind='ROUTINE'",
                            "id",
                            plan.get("id"));
            LocalDate next =
                    latest != null && latest.get("latest") != null
                            ? LocalDate.parse(latest.get("latest").toString()).plusDays(interval)
                            : start;
            for (int budget = 0;
                    !next.isAfter(through) && budget < 366;
                    budget++, next = next.plusDays(interval))
                count +=
                        db.update(
                                "INSERT IGNORE INTO"
                                    + " inspection_tasks(plan_id,asset_id,template_id,assignee_id,cycle_date,generation_key)"
                                    + " VALUES(#{p.plan},#{p.asset},#{p.template},#{p.assignee},#{p.date},#{p.key})",
                                "plan",
                                plan.get("id"),
                                "asset",
                                plan.get("assetId"),
                                "template",
                                plan.get("templateId"),
                                "assignee",
                                plan.get("assigneeId"),
                                "date",
                                next,
                                "key",
                                "plan:" + plan.get("id") + ":" + next);
        }
        return count;
    }

    private static final String TASK =
            "SELECT t.*,a.name asset_name,a.location,p.name plan_name,u.display_name assignee_name"
                + " FROM inspection_tasks t JOIN assets a ON a.id=t.asset_id JOIN inspection_plans"
                + " p ON p.id=t.plan_id JOIN users u ON u.id=t.assignee_id ";

    public Map<String, Object> tasks(String status, int page, int size) {
        var user = access.require("INSPECTION");
        boolean admin = "ADMIN".equals(user.get("role"));
        int offset = Pages.offset(page, size);
        String where =
                "WHERE (#{p.admin} OR t.assignee_id=#{p.user}) AND (#{p.status}='' OR"
                    + " t.status=#{p.status})";
        return Pages.of(
                db.list(
                        TASK
                                + where
                                + " ORDER BY t.cycle_date DESC,t.id DESC LIMIT #{p.size} OFFSET"
                                + " #{p.offset}",
                        "admin",
                        admin,
                        "user",
                        Actor.id(user),
                        "status",
                        status,
                        "size",
                        size,
                        "offset",
                        offset),
                Input.id(
                        db.one(
                                "SELECT COUNT(*) total FROM inspection_tasks t " + where,
                                "admin",
                                admin,
                                "user",
                                Actor.id(user),
                                "status",
                                status),
                        "total"),
                page,
                size);
    }

    private void authorize(Map<String, Object> task, Map<String, Object> user) {
        if (!"ADMIN".equals(user.get("role")) && Input.id(task, "assigneeId") != Actor.id(user))
            throw ApiException.forbidden();
    }

    public Map<String, Object> task(long id) {
        var user = access.require("INSPECTION");
        var row = Input.required(db.one(TASK + "WHERE t.id=#{p.id}", "id", id));
        authorize(row, user);
        row.put("items", items(Input.id(row, "templateId")));
        var results =
                db.list(
                        "SELECT * FROM inspection_results WHERE task_id=#{p.id} ORDER BY"
                            + " item_index",
                        "id",
                        id);
        for (var result : results)
            result.put(
                    "attachments",
                    db.list(
                            "SELECT id,original_name name,CONCAT('/api/v1/attachments/',id) url"
                                + " FROM attachments WHERE inspection_result_id=#{p.id}",
                            "id",
                            result.get("id")));
        row.put("results", results);
        return row;
    }

    @Transactional
    public Map<String, Object> skip(long id, Map<String, Object> body) {
        var user = access.require("INSPECTION");
        var task =
                Input.required(
                        db.one(
                                "SELECT * FROM inspection_tasks WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        authorize(task, user);
        if ("SKIPPED".equals(task.get("status"))) return task(id);
        if (!"PENDING".equals(task.get("status"))) throw ApiException.conflict("只有待巡检任务可以跳过");
        db.update(
                "UPDATE inspection_tasks SET"
                    + " status='SKIPPED',skip_reason=#{p.reason},completed_at=CURRENT_TIMESTAMP"
                    + " WHERE id=#{p.id}",
                "id",
                id,
                "reason",
                Input.text(body, "reason", 1000));
        return task(id);
    }

    @Transactional
    public Map<String, Object> submit(long id, Map<String, Object> body) {
        var user = access.require("INSPECTION");
        long userId = Actor.id(user);
        var task =
                Input.required(
                        db.one(
                                "SELECT * FROM inspection_tasks WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        authorize(task, user);
        if ("COMPLETED".equals(task.get("status"))) return task(id);
        if (!"PENDING".equals(task.get("status"))) throw ApiException.conflict("任务当前不允许提交");
        var definitions = items(Input.id(task, "templateId"));
        if (!(body.get("results") instanceof List<?> results)
                || results.size() != definitions.size()) throw ApiException.bad("请逐项填写全部巡检结果");
        var seen = new HashSet<Integer>();
        boolean normal = true;
        var asset =
                Input.required(
                        db.one("SELECT * FROM assets WHERE id=#{p.id}", "id", task.get("assetId")));
        for (Object raw : results) {
            if (!(raw instanceof Map<?, ?> rawMap)) throw ApiException.bad("结果格式不正确");
            @SuppressWarnings("unchecked")
            var result = (Map<String, Object>) rawMap;
            Object number = result.get("itemIndex");
            if (!(number instanceof Number n)
                    || n.intValue() != n.doubleValue()
                    || n.intValue() < 0
                    || n.intValue() >= definitions.size()
                    || !seen.add(n.intValue())) throw ApiException.bad("检查项编号缺失或重复");
            int index = n.intValue();
            var definition = definitions.get(index);
            String outcome = Input.choice(result, "outcome", "NORMAL", "ABNORMAL"),
                    note = Input.optional(result, "note", 2000);
            boolean abnormal = "ABNORMAL".equals(outcome);
            if (abnormal && note.isBlank()) throw ApiException.bad("异常检查项须填写说明");
            normal &= !abnormal;
            List<?> attachments =
                    result.get("attachmentIds") instanceof List<?> values ? values : List.of();
            if (attachments.size() > 5
                    || (abnormal || Input.truth(definition.get("requiredPhoto")))
                            && attachments.isEmpty()) throw ApiException.bad("请上传要求的现场照片，每项最多 5 张");
            Long repair = null;
            if (abnormal) {
                if ("RECHECK".equals(task.get("kind"))) repair = Input.id(task, "sourceRepairId");
                else {
                    repair =
                            db.insert(
                                    "INSERT INTO"
                                        + " repairs(title,description,location,category,resident_id,asset_id,source,due_at)"
                                        + " VALUES(#{p.title},#{p.description},#{p.location},#{p.category},#{p.user},#{p.asset},'INSPECTION',DATE_ADD(CURRENT_TIMESTAMP,INTERVAL"
                                        + " 48 HOUR))",
                                    "title",
                                    ("巡检异常 · "
                                                    + asset.get("name")
                                                    + " · "
                                                    + definition.get("label"))
                                            .substring(
                                                    0,
                                                    Math.min(
                                                            120,
                                                            ("巡检异常 · "
                                                                            + asset.get("name")
                                                                            + " · "
                                                                            + definition.get(
                                                                                    "label"))
                                                                    .length())),
                                    "description",
                                    note,
                                    "location",
                                    asset.get("location"),
                                    "category",
                                    asset.get("category"),
                                    "user",
                                    task.get("assigneeId"),
                                    "asset",
                                    asset.get("id"));
                    db.insert(
                            "INSERT INTO repair_history(repair_id,actor_id,to_status,note)"
                                + " VALUES(#{p.repair},#{p.actor},'PENDING',#{p.note})",
                            "repair",
                            repair,
                            "actor",
                            userId,
                            "note",
                            "巡检 #" + id + " 第 " + (index + 1) + " 项异常：" + note);
                    for (var admin :
                            db.list("SELECT id FROM users WHERE role='ADMIN' AND enabled=TRUE"))
                        notifications.send(
                                Input.id(admin, "id"), "巡检发现异常待派单", asset.get("name") + "：" + note);
                }
            }
            long resultId =
                    db.insert(
                            "INSERT INTO"
                                + " inspection_results(task_id,item_index,outcome,note,repair_id)"
                                + " VALUES(#{p.task},#{p.index},#{p.outcome},#{p.note},#{p.repair})",
                            "task",
                            id,
                            "index",
                            index,
                            "outcome",
                            outcome,
                            "note",
                            note,
                            "repair",
                            repair);
            var attachmentIds = new HashSet<Long>();
            for (Object value : attachments) {
                if (!(value instanceof Number attachment)
                        || attachment.doubleValue() != attachment.longValue()
                        || !attachmentIds.add(attachment.longValue()))
                    throw ApiException.bad("附件编号不正确或重复");
                Input.changed(
                        db.update(
                                "UPDATE attachments SET"
                                    + " inspection_result_id=#{p.result},repair_id=#{p.repair}"
                                    + " WHERE id=#{p.id} AND owner_id=#{p.user} AND repair_id IS"
                                    + " NULL AND inspection_result_id IS NULL AND"
                                    + " complaint_record_id IS NULL",
                                "id",
                                attachment.longValue(),
                                "user",
                                userId,
                                "result",
                                resultId,
                                "repair",
                                repair));
            }
        }
        db.update(
                "UPDATE inspection_tasks SET status='COMPLETED',completed_at=CURRENT_TIMESTAMP"
                    + " WHERE id=#{p.id}",
                "id",
                id);
        if ("RECHECK".equals(task.get("kind"))) {
            long repair = Input.id(task, "sourceRepairId");
            var r =
                    Input.required(
                            db.one(
                                    "SELECT * FROM repairs WHERE id=#{p.id} FOR UPDATE",
                                    "id",
                                    repair));
            if (!"CONFIRMING".equals(r.get("status"))) throw ApiException.conflict("关联工单当前不在待复检状态");
            String next = normal ? "COMPLETED" : "PROCESSING";
            db.update(
                    "UPDATE repairs SET status=#{p.status},completed_at=CASE WHEN"
                        + " #{p.status}='COMPLETED' THEN CURRENT_TIMESTAMP ELSE NULL END WHERE"
                        + " id=#{p.id}",
                    "id",
                    repair,
                    "status",
                    next);
            db.insert(
                    "INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note)"
                        + " VALUES(#{p.id},#{p.actor},'CONFIRMING',#{p.to},#{p.note})",
                    "id",
                    repair,
                    "actor",
                    userId,
                    "to",
                    next,
                    "note",
                    normal ? "巡检负责人复检合格，确认维修完成" : "复检仍有异常，退回工作人员继续处理");
            if (r.get("assigneeId") instanceof Number staff)
                notifications.send(
                        staff.longValue(), normal ? "复检合格" : "复检未通过", r.get("title") + "：" + next);
        }
        return task(id);
    }

    /**
     * Repair resolution creates a fresh recheck per resolution history entry; completion never
     * fabricates inspection results.
     */
    @Transactional
    public void createRecheck(long repairId) {
        var repair = db.one("SELECT * FROM repairs WHERE id=#{p.id}", "id", repairId);
        if (repair == null || !"INSPECTION".equals(repair.get("source"))) return;
        var original =
                db.one(
                        "SELECT t.* FROM inspection_tasks t JOIN inspection_results r ON"
                            + " r.task_id=t.id WHERE r.repair_id=#{p.id} AND t.kind='ROUTINE' ORDER"
                            + " BY t.id LIMIT 1",
                        "id",
                        repairId);
        if (original == null) return;
        var history =
                db.one(
                        "SELECT MAX(id) latest FROM repair_history WHERE repair_id=#{p.id}",
                        "id",
                        repairId);
        String key = "recheck:" + repairId + ":" + history.get("latest");
        int created =
                db.update(
                        "INSERT IGNORE INTO"
                            + " inspection_tasks(plan_id,asset_id,template_id,assignee_id,cycle_date,kind,source_repair_id,generation_key)"
                            + " VALUES(#{p.plan},#{p.asset},#{p.template},#{p.assignee},CURRENT_DATE,'RECHECK',#{p.repair},#{p.key})",
                        "plan",
                        original.get("planId"),
                        "asset",
                        original.get("assetId"),
                        "template",
                        original.get("templateId"),
                        "assignee",
                        original.get("assigneeId"),
                        "repair",
                        repairId,
                        "key",
                        key);
        if (created == 1)
            notifications.send(
                    Input.id(original, "assigneeId"),
                    "设施维修完成，请复检",
                    repair.get("title") + " 已处理，需填写实际复检结果。");
    }
}
