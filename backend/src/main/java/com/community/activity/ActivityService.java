package com.community.activity;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;
import com.community.reservation.ReservationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class ActivityService {
    private final Db db;
    private final Actor actor;
    private final Notifications notifications;
    private final ReservationService resources;

    public ActivityService(
            Db db, Actor actor, Notifications notifications, ReservationService resources) {
        this.db = db;
        this.actor = actor;
        this.notifications = notifications;
        this.resources = resources;
    }

    private static final String SELECT =
            "SELECT a.*,EXISTS(SELECT 1 FROM activity_registrations r WHERE r.activity_id=a.id AND"
                + " r.resident_id=#{p.user} AND r.active=TRUE) registered FROM activities a ";

    public List<Map<String, Object>> list(String q, String status) {
        var user = actor.current();
        return db
                .list(
                        SELECT
                                + "WHERE (#{p.admin} OR a.status IN ('PUBLISHED','CANCELLED')) AND"
                                + " (#{p.status}='' OR a.status=#{p.status}) AND (#{p.q}='' OR"
                                + " a.title LIKE CONCAT('%',#{p.q},'%')) ORDER BY a.id DESC LIMIT"
                                + " 200",
                        "user",
                        Actor.id(user),
                        "admin",
                        "ADMIN".equals(user.get("role")),
                        "q",
                        q,
                        "status",
                        status)
                .stream()
                .map(this::normalize)
                .toList();
    }

    public Map<String, Object> detail(long id) {
        var user = actor.current();
        return normalize(
                Input.required(
                        db.one(
                                SELECT
                                        + "WHERE a.id=#{p.id} AND (#{p.admin} OR a.status IN"
                                        + " ('PUBLISHED','CANCELLED'))",
                                "user",
                                Actor.id(user),
                                "id",
                                id,
                                "admin",
                                "ADMIN".equals(user.get("role")))));
    }

    private Map<String, Object> normalize(Map<String, Object> row) {
        row.put("registered", Input.truth(row.get("registered")));
        row.put("resourceSlots", resources.activitySlots(Input.id(row, "id")));
        return row;
    }

    @Transactional
    public Map<String, Object> save(Long id, Map<String, Object> body) {
        actor.role("ADMIN");
        var starts = Input.date(body, "startsAt");
        var ends = Input.date(body, "endsAt");
        var deadline = Input.date(body, "registrationDeadline");
        if (!ends.isAfter(starts) || deadline.isAfter(starts))
            throw ApiException.bad("活动结束时间须晚于开始时间，报名截止不能晚于活动开始");
        long capacity = Input.number(body, "capacity");
        if (capacity > 100000) throw ApiException.bad("活动人数不能超过 100000");
        String title = Input.text(body, "title", 120),
                content = Input.text(body, "content", 10000),
                location = Input.text(body, "location", 200),
                status = Input.choice(body, "status", "DRAFT", "PUBLISHED");
        if (id == null) {
            if (!deadline.isAfter(LocalDateTime.now())) throw ApiException.bad("报名截止时间须晚于当前时间");
            id =
                    db.insert(
                            "INSERT INTO"
                                + " activities(title,content,location,starts_at,ends_at,registration_deadline,capacity,status)"
                                + " VALUES(#{p.title},#{p.content},#{p.location},#{p.starts},#{p.ends},#{p.deadline},#{p.capacity},#{p.status})",
                            "title",
                            title,
                            "content",
                            content,
                            "location",
                            location,
                            "starts",
                            starts,
                            "ends",
                            ends,
                            "deadline",
                            deadline,
                            "capacity",
                            capacity,
                            "status",
                            status);
        } else {
            var row =
                    Input.required(
                            db.one(
                                    "SELECT * FROM activities WHERE id=#{p.id} FOR UPDATE",
                                    "id",
                                    id));
            if ("CANCELLED".equals(row.get("status"))) throw ApiException.conflict("已取消活动不能重新开放");
            if (capacity < Input.id(row, "registeredCount"))
                throw ApiException.conflict("活动容量不能小于已报名人数");
            if ("PUBLISHED".equals(row.get("status")) && "DRAFT".equals(status))
                throw ApiException.conflict("已发布活动请使用取消操作");
            db.update(
                    "UPDATE activities SET"
                        + " title=#{p.title},content=#{p.content},location=#{p.location},starts_at=#{p.starts},ends_at=#{p.ends},registration_deadline=#{p.deadline},capacity=#{p.capacity},status=#{p.status}"
                        + " WHERE id=#{p.id}",
                    "id",
                    id,
                    "title",
                    title,
                    "content",
                    content,
                    "location",
                    location,
                    "starts",
                    starts,
                    "ends",
                    ends,
                    "deadline",
                    deadline,
                    "capacity",
                    capacity,
                    "status",
                    status);
        }
        if (body.containsKey("resourceId") || body.containsKey("slotIds"))
            resources.bookActivity(
                    id,
                    body.get("resourceId") instanceof Number
                            ? Input.number(body, "resourceId")
                            : null,
                    body.get("slotIds"),
                    starts,
                    ends,
                    "PUBLISHED".equals(status));
        else {
            var existing = db.one("SELECT resource_id FROM activities WHERE id=#{p.id}", "id", id);
            if (existing.get("resourceId") instanceof Number n) {
                var slots = resources.activitySlots(id);
                resources.bookActivity(
                        id,
                        n.longValue(),
                        slots.stream().map(s -> s.get("id")).toList(),
                        starts,
                        ends,
                        "PUBLISHED".equals(status));
            }
        }
        return detail(id);
    }

    @Transactional
    public Map<String, Object> cancel(long id) {
        actor.role("ADMIN");
        var row =
                Input.required(
                        db.one("SELECT * FROM activities WHERE id=#{p.id} FOR UPDATE", "id", id));
        if ("CANCELLED".equals(row.get("status"))) return detail(id);
        db.update("UPDATE activities SET status='CANCELLED' WHERE id=#{p.id}", "id", id);
        resources.releaseActivity(id);
        for (var registration :
                db.list(
                        "SELECT resident_id FROM activity_registrations WHERE activity_id=#{p.id}"
                            + " AND active=TRUE FOR UPDATE",
                        "id",
                        id))
            notifications.send(
                    Input.id(registration, "residentId"),
                    "活动已取消",
                    row.get("title") + " 已取消，感谢您的理解。");
        return detail(id);
    }

    @Transactional
    public Map<String, Object> register(long id, boolean joining) {
        long userId = Actor.id(joining ? actor.verified() : actor.role("RESIDENT"));
        var activity =
                Input.required(
                        db.one("SELECT * FROM activities WHERE id=#{p.id} FOR UPDATE", "id", id));
        if (!"PUBLISHED".equals(activity.get("status")))
            throw ApiException.conflict("活动当前不开放报名或取消报名");
        if (!((LocalDateTime) activity.get("registrationDeadline")).isAfter(LocalDateTime.now()))
            throw ApiException.conflict("报名已截止");
        var current =
                db.one(
                        "SELECT * FROM activity_registrations WHERE activity_id=#{p.activity} AND"
                            + " resident_id=#{p.user} FOR UPDATE",
                        "activity",
                        id,
                        "user",
                        userId);
        boolean active = current != null && Input.truth(current.get("active"));
        if (active == joining) return detail(id);
        if (joining) {
            if (Input.id(activity, "registeredCount") >= Input.id(activity, "capacity"))
                throw ApiException.conflict("活动名额已满");
            if (current == null)
                db.insert(
                        "INSERT INTO activity_registrations(activity_id,resident_id)"
                            + " VALUES(#{p.activity},#{p.user})",
                        "activity",
                        id,
                        "user",
                        userId);
            else
                db.update(
                        "UPDATE activity_registrations SET active=TRUE,created_at=CURRENT_TIMESTAMP"
                            + " WHERE id=#{p.id}",
                        "id",
                        current.get("id"));
            Input.changed(
                    db.update(
                            "UPDATE activities SET registered_count=registered_count+1 WHERE"
                                + " id=#{p.id} AND registered_count<capacity",
                            "id",
                            id));
        } else {
            db.update(
                    "UPDATE activity_registrations SET active=FALSE WHERE id=#{p.id}",
                    "id",
                    current.get("id"));
            Input.changed(
                    db.update(
                            "UPDATE activities SET registered_count=registered_count-1 WHERE"
                                + " id=#{p.id} AND registered_count>0",
                            "id",
                            id));
        }
        return detail(id);
    }
}
