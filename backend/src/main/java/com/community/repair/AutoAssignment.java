package com.community.repair;

import com.community.common.*;
import com.community.operations.OperationsService;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;

@Service
public class AutoAssignment {
    private final Db db;
    private final RepairClassifier classifier;
    private final Notifications notifications;
    private final DispatchPolicy policy;

    public AutoAssignment(Db db, RepairClassifier classifier, Notifications notifications, DispatchPolicy policy) {
        this.db = db;
        this.classifier = classifier;
        this.notifications = notifications;
        this.policy = policy;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void attempt(long repairId) {
        var repair = db.one("SELECT * FROM repairs WHERE id=#{p.id} FOR UPDATE", "id", repairId);
        if (repair == null || !"PENDING".equals(repair.get("status"))) return;
        var result = classifier.classify((String) repair.get("description"));
        String classificationReason = policy.header() + "；" + result.reason();
        db.update(
                "UPDATE repairs SET category=#{p.category},assignment_reason=#{p.reason} WHERE"
                    + " id=#{p.id} AND status='PENDING'",
                "id",
                repairId,
                "category",
                result.category(),
                "reason",
                classificationReason);
        db.update(
                "UPDATE repairs SET due_at=DATE_ADD(DATE_ADD(created_at,INTERVAL #{p.hours}"
                    + " HOUR),INTERVAL paused_seconds SECOND) WHERE id=#{p.id} AND"
                    + " priority='NORMAL'",
                "id",
                repairId,
                "hours",
                OperationsService.normalHours(result.category()));
        if (!result.confident()) return;
        // Lock matching staff in stable order so concurrent automatic assignments observe updated
        // workload.
        var matchingStaff = db.list(
                "SELECT u.id FROM users u JOIN staff_skills s ON s.user_id=u.id"
                        + " WHERE u.role='STAFF' AND u.enabled=TRUE AND"
                        + " s.category=#{p.category} ORDER BY u.id FOR UPDATE",
                "category", result.category());
        var eligible = new LinkedHashMap<Long, String>();
        int disabled = 0, outsideDuty = 0, outsideArea = 0;
        LocalTime checkedAt = LocalTime.now(ZoneId.of("Asia/Shanghai"));
        for (var person : matchingStaff) {
            long id = Input.id(person, "id");
            var availability = availability(db, id, (String) repair.get("location"), checkedAt);
            switch (availability.exclusion()) {
                case NONE -> eligible.put(id, availability.reason());
                case DISABLED -> disabled++;
                case OUTSIDE_DUTY -> outsideDuty++;
                case OUTSIDE_AREA -> outsideArea++;
            }
        }
        String filters = "启用且具备 " + result.category() + " 技能 " + matchingStaff.size()
                + " 人；通过排班/区域 " + eligible.size() + " 人（排除：停用排班 " + disabled
                + "、不在班 " + outsideDuty + "、区域不符 " + outsideArea + "）";
        if (eligible.isEmpty()) {
            db.update(
                    "UPDATE repairs SET assignment_reason=#{p.reason} WHERE id=#{p.id}",
                    "id",
                    repairId,
                    "reason",
                    classificationReason + "；" + filters + "；暂无可用工作人员，等待人工分派");
            return;
        }
        var candidates = new ArrayList<DispatchPolicy.Candidate>();
        for (long id : eligible.keySet()) {
            // Locking read avoids an old REPEATABLE READ snapshot when another allocator just
            // committed.
            var open = db.list(
                    "SELECT id,status FROM repairs WHERE assignee_id=#{p.id} AND status IN"
                            + " ('ASSIGNED','PROCESSING','CONFIRMING') FOR UPDATE",
                    "id", id);
            long processing = open.stream().filter(row -> "PROCESSING".equals(row.get("status"))).count();
            candidates.add(new DispatchPolicy.Candidate(id, open.size(), processing));
        }
        var selected = policy.choose(candidates);
        long chosen = selected.id();
        String reason =
                classificationReason + "；" + filters + "；" + policy.ordering()
                        + "；选择人员 #" + chosen + "：未完成 " + selected.openCount()
                        + " 单、处理中 " + selected.processingCount() + " 单；"
                        + eligible.get(chosen);
        Input.changed(
                db.update(
                        "UPDATE repairs SET"
                            + " status='ASSIGNED',assignee_id=#{p.staff},assignment_reason=#{p.reason}"
                            + " WHERE id=#{p.id} AND status='PENDING'",
                        "id",
                        repairId,
                        "staff",
                        chosen,
                        "reason",
                        reason));
        db.insert(
                "INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note)"
                    + " VALUES(#{p.id},NULL,'PENDING','ASSIGNED',#{p.note})",
                "id",
                repairId,
                "note",
                reason);
        notifications.send(chosen, "您有新的报修工单", repair.get("title") + "，请及时处理。");
        notifications.send(
                Input.id(repair, "residentId"), "报修已分派", repair.get("title") + " 已分派给物业工作人员。");
    }

    public static boolean available(Db db, long staff, String location) {
        return availability(db, staff, location, LocalTime.now(ZoneId.of("Asia/Shanghai"))).exclusion() == Exclusion.NONE;
    }

    private enum Exclusion { NONE, DISABLED, OUTSIDE_DUTY, OUTSIDE_AREA }
    private record Availability(Exclusion exclusion, String reason) {}

    private static Availability availability(Db db, long staff, String location, LocalTime now) {
        var duty = db.one("SELECT * FROM staff_duty WHERE user_id=#{p.id} FOR UPDATE", "id", staff);
        if (duty == null) return new Availability(Exclusion.NONE, "未配置排班：兼容全天、全区域");
        if (!Input.truth(duty.get("enabled"))) return new Availability(Exclusion.DISABLED, "排班已停用");
        LocalTime start = LocalTime.parse(duty.get("startsAt").toString());
        LocalTime end = LocalTime.parse(duty.get("endsAt").toString());
        if (now.isBefore(start) || !now.isBefore(end)) return new Availability(Exclusion.OUTSIDE_DUTY, "不在值班时段");
        String area = (String) duty.get("serviceArea");
        if (!"*".equals(area) && !location.contains(area)) return new Availability(Exclusion.OUTSIDE_AREA, "服务区域不符");
        String label = "*".equals(area) ? "全区域" : area.length() > 80 ? area.substring(0, 80) + "…" : area;
        return new Availability(Exclusion.NONE, "北京时间 " + now.withNano(0) + " 在班（" + start + "—" + end + "）；区域 " + label + " 匹配");
    }
}
