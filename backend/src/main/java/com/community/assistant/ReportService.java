package com.community.assistant;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ReportService {
    private final Db db;
    private final Actor actor;
    private final ModelGateway model;
    private final TransactionTemplate tx;
    private final JsonMapper json = JsonMapper.builder().build();
    private static final Map<String, String> LABELS =
            Map.of(
                    "repairsCreated",
                    "新增工单",
                    "repairsCompleted",
                    "确认完成工单",
                    "inspectionsCompleted",
                    "完成巡检",
                    "reservationsCreated",
                    "新增预约",
                    "billsPublished",
                    "发布账单",
                    "openAlertsAtGeneration",
                    "生成报告时未关闭预警");

    public ReportService(Db db, Actor actor, ModelGateway model, TransactionTemplate tx) {
        this.db = db;
        this.actor = actor;
        this.model = model;
        this.tx = tx;
    }

    public Object list() {
        actor.role("ADMIN");
        return db.list(
                "SELECT id,title,period_start,period_end,status,mode,created_at,published_at FROM"
                        + " operation_reports ORDER BY id DESC LIMIT 100");
    }

    public Map<String, Object> create(Map<String, Object> body) {
        long user = Actor.id(actor.role("ADMIN"));
        LocalDate from, until;
        try {
            from = LocalDate.parse(Input.text(body, "periodStart", 10));
            until = LocalDate.parse(Input.text(body, "periodEnd", 10));
        } catch (DateTimeException error) {
            throw ApiException.bad("请选择正确的报告日期");
        }
        if (until.isBefore(from)
                || ChronoUnit.DAYS.between(from, until) > 90
                || until.isAfter(LocalDate.now())) throw ApiException.bad("报告区间不能超过90天或包含未来日期");
        final var start = from.atStartOfDay();
        final var end = until.plusDays(1).atStartOfDay();
        var sources =
                tx.execute(
                        status -> {
                            Map<String, Object> rows = new LinkedHashMap<>();
                            rows.put(
                                    "repairsCreated",
                                    db.list(
                                            "SELECT id,title,status,created_at FROM repairs WHERE"
                                                + " created_at>=#{p.start} AND created_at<#{p.end}"
                                                + " ORDER BY id",
                                            "start",
                                            start,
                                            "end",
                                            end));
                            rows.put(
                                    "repairsCompleted",
                                    db.list(
                                            "SELECT id,title,status,completed_at FROM repairs WHERE"
                                                + " status='COMPLETED' AND completed_at>=#{p.start}"
                                                + " AND completed_at<#{p.end} ORDER BY id",
                                            "start",
                                            start,
                                            "end",
                                            end));
                            rows.put(
                                    "inspectionsCompleted",
                                    db.list(
                                            "SELECT id,asset_id,status,completed_at FROM"
                                                + " inspection_tasks WHERE status='COMPLETED' AND"
                                                + " completed_at>=#{p.start} AND"
                                                + " completed_at<#{p.end} ORDER BY id",
                                            "start",
                                            start,
                                            "end",
                                            end));
                            rows.put(
                                    "reservationsCreated",
                                    db.list(
                                            "SELECT id,resource_id,status,created_at FROM"
                                                + " reservations WHERE created_at>=#{p.start} AND"
                                                + " created_at<#{p.end} ORDER BY id",
                                            "start",
                                            start,
                                            "end",
                                            end));
                            rows.put(
                                    "billsPublished",
                                    db.list(
                                            "SELECT id,period,status,total_amount,created_at FROM"
                                                    + " bills WHERE created_at>=#{p.start} AND"
                                                    + " created_at<#{p.end} ORDER BY id",
                                            "start",
                                            start,
                                            "end",
                                            end));
                            rows.put(
                                    "openAlertsAtGeneration",
                                    db.list(
                                            "SELECT id,title,type,created_at FROM operation_alerts"
                                                    + " WHERE status='OPEN' ORDER BY id"));
                            return rows;
                        });
        Map<String, Object> metrics = new LinkedHashMap<>();
        sources.forEach((key, value) -> metrics.put(key, ((List<?>) value).size()));
        StringBuilder content = new StringBuilder("统计区间：" + from + " 至 " + until + "（北京时间）\n");
        metrics.forEach(
                (key, value) ->
                        content.append(LABELS.get(key)).append("：").append(value).append(" 条\n"));
        String mode = "RULES";
        var outcome =
                model.generate(
                        "WEEKLY_REPORT",
                        "根据社区汇总指标提出下一周工作建议，输出JSON"
                            + " {\"suggestions\":[{\"metric\":\"指标键\",\"text\":\"建议\"}]}。只引用给定指标键，最多三条。text不包含任何数字，不编造原因、不宣称预测，不声称措施已执行。不能执行任何操作。",
                        json.writeValueAsString(metrics),
                        List.of(),
                        true);
        if (outcome.success()) {
            var result = read(outcome.content());
            int accepted = 0;
            if (result.get("suggestions") instanceof List<?> suggestions)
                for (var suggestion : suggestions) {
                    if (!(suggestion instanceof Map<?, ?> item)) continue;
                    String metric = String.valueOf(item.get("metric")),
                            text = String.valueOf(item.get("text"));
                    if (!LABELS.containsKey(metric)
                            || text.isBlank()
                            || text.length() > 400
                            || text.matches("(?s).*[0-9].*")) continue;
                    content.append("\n模型建议（需核实，依据：")
                            .append(LABELS.get(metric))
                            .append("）：")
                            .append(text);
                    if (++accepted == 3) break;
                }
            if (accepted > 0) mode = "MODEL";
        }
        if (mode.equals("RULES"))
            content.append("\n工作建议：优先核对未关闭预警，复查重复报事设施，跟进巡检和预约异常。以上为规则提示，请管理员补充原因与措施。");
        long id =
                db.insert(
                        "INSERT INTO"
                            + " operation_reports(title,period_start,period_end,content,metrics_json,source_json,mode,created_by)"
                            + " VALUES(#{p.title},#{p.start},#{p.end},#{p.content},#{p.metrics},#{p.sources},#{p.mode},#{p.user})",
                        "title",
                        "社区运营周报 · " + from,
                        "start",
                        from,
                        "end",
                        until,
                        "content",
                        content.toString(),
                        "metrics",
                        json.writeValueAsString(metrics),
                        "sources",
                        json.writeValueAsString(sources),
                        "mode",
                        mode,
                        "user",
                        user);
        return detail(id);
    }

    public Map<String, Object> detail(long id) {
        var user = actor.role("ADMIN", "STAFF");
        var report =
                Input.required(
                        db.one(
                                "SELECT * FROM operation_reports WHERE id=#{p.id} AND (#{p.admin}"
                                        + " OR status='PUBLISHED')",
                                "id",
                                id,
                                "admin",
                                "ADMIN".equals(user.get("role"))));
        report.put("metrics", read(report.remove("metricsJson")));
        report.remove("sourceJson");
        Map<String, Object> links = new LinkedHashMap<>();
        LABELS.forEach(
                (key, label) ->
                        links.put(
                                key,
                                "/api/v1/operations/reports/" + id + "/sources?metric=" + key));
        report.put("sourceLinks", links);
        return report;
    }

    public Object sources(long id, String metric, int page, int size) {
        actor.role("ADMIN");
        if (!LABELS.containsKey(metric) || page < 1 || size < 1 || size > 100)
            throw ApiException.bad("指标或分页参数无效");
        var report =
                Input.required(
                        db.one(
                                "SELECT source_json FROM operation_reports WHERE id=#{p.id}",
                                "id",
                                id));
        var all = (List<?>) read(report.get("sourceJson")).get(metric);
        int offset = (int) Math.min((long) (page - 1) * size, all.size());
        return Map.of(
                "items",
                all.subList(offset, Math.min(offset + size, all.size())),
                "total",
                all.size(),
                "page",
                page,
                "size",
                size);
    }

    @Transactional
    public Map<String, Object> edit(long id, Map<String, Object> body) {
        actor.role("ADMIN");
        var row =
                Input.required(
                        db.one(
                                "SELECT status FROM operation_reports WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        if (!"DRAFT".equals(row.get("status"))) throw ApiException.conflict("已发布报告不能覆盖，需新建报告");
        db.update(
                "UPDATE operation_reports SET title=#{p.title},content=#{p.content} WHERE"
                        + " id=#{p.id}",
                "id",
                id,
                "title",
                Input.text(body, "title", 120),
                "content",
                Input.text(body, "content", 20000));
        return detail(id);
    }

    @Transactional
    public Map<String, Object> publish(long id) {
        actor.role("ADMIN");
        Input.required(
                db.one("SELECT id FROM operation_reports WHERE id=#{p.id} FOR UPDATE", "id", id));
        db.update(
                "UPDATE operation_reports SET status='PUBLISHED',published_at=CURRENT_TIMESTAMP"
                        + " WHERE id=#{p.id} AND status='DRAFT'",
                "id",
                id);
        return detail(id);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> read(Object value) {
        return json.readValue(String.valueOf(value), Map.class);
    }
}
