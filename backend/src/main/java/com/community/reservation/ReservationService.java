package com.community.reservation;

import com.community.auth.*;
import com.community.common.*;
import com.community.operations.Pages;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

/** The resource row is the serialization boundary; slots are additionally locked in time order. */
@Service
public class ReservationService {
    private final Db db;
    private final Actor actor;
    private final Access access;
    private final Notifications notifications;

    public ReservationService(Db db, Actor actor, Access access, Notifications notifications) {
        this.db = db;
        this.actor = actor;
        this.access = access;
        this.notifications = notifications;
    }

    private static final String SUMMARY =
            "SELECT r.*,s.name resource_name,s.location,u.display_name resident_name FROM"
                + " reservations r JOIN resources s ON s.id=r.resource_id JOIN users u ON"
                + " u.id=r.resident_id ";

    public Map<String, Object> resources(String q, int people, int page, int size) {
        actor.current();
        int offset = Pages.offset(page, size);
        String where =
                "WHERE (#{p.q}='' OR name LIKE CONCAT('%',#{p.q},'%')) AND"
                    + " people_capacity>=#{p.people}";
        return Pages.of(
                db.list(
                        "SELECT * FROM resources "
                                + where
                                + " ORDER BY id LIMIT #{p.size} OFFSET #{p.offset}",
                        "q",
                        q,
                        "people",
                        people,
                        "size",
                        size,
                        "offset",
                        offset),
                Input.id(
                        db.one(
                                "SELECT COUNT(*) total FROM resources " + where,
                                "q",
                                q,
                                "people",
                                people),
                        "total"),
                page,
                size);
    }

    @Transactional
    public Map<String, Object> save(Long id, Map<String, Object> body) {
        access.require("RESOURCE");
        String name = Input.text(body, "name", 120),
                location = Input.text(body, "location", 200),
                description = Input.optional(body, "description", 10000);
        long people = Input.number(body, "peopleCapacity"),
                minutes = Input.number(body, "slotMinutes"),
                capacity = Input.number(body, "capacity");
        if (people > 10000 || capacity > 1000 || (minutes != 30 && minutes != 60))
            throw ApiException.bad("容量或时段长度不正确");
        LocalTime opens = time(body, "openTime"), closes = time(body, "closeTime");
        boolean enabled = Input.bool(body, "enabled");
        if (!closes.isAfter(opens)
                || opens.getSecond() != 0
                || closes.getSecond() != 0
                || Duration.between(opens, closes).toMinutes() % minutes != 0)
            throw ApiException.bad("开放时间须能按固定时段完整划分");
        if (id == null)
            id =
                    db.insert(
                            "INSERT INTO"
                                + " resources(name,location,description,people_capacity,slot_minutes,capacity,open_time,close_time,enabled)"
                                + " VALUES(#{p.name},#{p.location},#{p.description},#{p.people},#{p.minutes},#{p.capacity},#{p.opens},#{p.closes},#{p.enabled})",
                            "name",
                            name,
                            "location",
                            location,
                            "description",
                            description,
                            "people",
                            people,
                            "minutes",
                            minutes,
                            "capacity",
                            capacity,
                            "opens",
                            opens,
                            "closes",
                            closes,
                            "enabled",
                            enabled);
        else {
            var old = lockResource(id);
            // JDBC TIME may contain seconds; compare as LocalTime instead of formatted text.
            boolean changed =
                    Input.id(old, "slotMinutes") != minutes
                            || Input.id(old, "capacity") != capacity
                            || !LocalTime.parse(old.get("openTime").toString()).equals(opens)
                            || !LocalTime.parse(old.get("closeTime").toString()).equals(closes);
            if (changed
                    && db.one(
                                    "SELECT id FROM resource_slots WHERE resource_id=#{p.id} AND"
                                        + " ends_at>CURRENT_TIMESTAMP LIMIT 1 FOR UPDATE",
                                    "id",
                                    id)
                            != null) throw ApiException.conflict("已有未来日历，请新建资源或保留当前时段和容量设置");
            if (people < Input.id(old, "peopleCapacity")
                    && db.one(
                                    "SELECT r.id FROM reservations r JOIN reservation_slots rs ON"
                                        + " rs.reservation_id=r.id JOIN resource_slots s ON"
                                        + " s.id=rs.slot_id WHERE r.resource_id=#{p.id} AND"
                                        + " r.status IN ('CONFIRMED','CHECKED_IN') AND"
                                        + " s.ends_at>CURRENT_TIMESTAMP AND r.people>#{p.people}"
                                        + " LIMIT 1 FOR UPDATE",
                                    "id",
                                    id,
                                    "people",
                                    people)
                            != null) throw ApiException.conflict("新人数上限低于已有预约人数");
            if (!enabled && Input.truth(old.get("enabled"))) closeLocked(id, List.of(), "资源维护停用");
            db.update(
                    "UPDATE resources SET"
                        + " name=#{p.name},location=#{p.location},description=#{p.description},people_capacity=#{p.people},slot_minutes=#{p.minutes},capacity=#{p.capacity},open_time=#{p.opens},close_time=#{p.closes},enabled=#{p.enabled}"
                        + " WHERE id=#{p.id}",
                    "id",
                    id,
                    "name",
                    name,
                    "location",
                    location,
                    "description",
                    description,
                    "people",
                    people,
                    "minutes",
                    minutes,
                    "capacity",
                    capacity,
                    "opens",
                    opens,
                    "closes",
                    closes,
                    "enabled",
                    enabled);
        }
        return Input.required(db.one("SELECT * FROM resources WHERE id=#{p.id}", "id", id));
    }

    private LocalTime time(Map<String, Object> body, String field) {
        try {
            return LocalTime.parse(Input.text(body, field, 10));
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.bad(field + " 时间格式不正确");
        }
    }

    private LocalDate day(String date) {
        try {
            LocalDate d = LocalDate.parse(date);
            if (d.isBefore(LocalDate.now().minusDays(30))
                    || d.isAfter(LocalDate.now().plusDays(90)))
                throw ApiException.bad("请选择过去30天至未来90天日期");
            return d;
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.bad("日期格式应为 yyyy-MM-dd");
        }
    }

    @Transactional
    public List<Map<String, Object>> slots(long resourceId, String date) {
        actor.current();
        var r = lockResource(resourceId);
        generate(r, day(date));
        promote(resourceId);
        return slotRows(resourceId, day(date));
    }

    @Transactional
    public List<Map<String, Object>> available(String date, int people, String q) {
        actor.current();
        if (people < 1 || people > 10000) throw ApiException.bad("人数须为 1—10000");
        LocalDate d = day(date);
        var result = new ArrayList<Map<String, Object>>();
        for (var resource :
                db.list(
                        "SELECT * FROM resources WHERE enabled=TRUE AND"
                            + " people_capacity>=#{p.people} AND (#{p.q}='' OR name LIKE"
                            + " CONCAT('%',#{p.q},'%') OR description LIKE CONCAT('%',#{p.q},'%'))"
                            + " ORDER BY id LIMIT 100 FOR UPDATE",
                        "people", people, "q", q)) {
            long id = Input.id(resource, "id");
            generate(resource, d);
            promote(id);
            var free =
                    slotRows(id, d).stream()
                            .filter(
                                    s ->
                                            "OPEN".equals(s.get("status"))
                                                    && Input.id(s, "available") > 0
                                                    && ((LocalDateTime) s.get("startsAt"))
                                                            .isAfter(LocalDateTime.now()))
                            .toList();
            if (!free.isEmpty()) {
                resource.put("slots", free);
                result.add(resource);
            }
        }
        return result;
    }

    private void generate(Map<String, Object> r, LocalDate date) {
        if (!Input.truth(r.get("enabled"))) return;
        LocalDateTime start = date.atTime(LocalTime.parse(r.get("openTime").toString())),
                end = date.atTime(LocalTime.parse(r.get("closeTime").toString()));
        long minutes = Input.id(r, "slotMinutes");
        while (start.plusMinutes(minutes).compareTo(end) <= 0) {
            db.update(
                    "INSERT IGNORE INTO resource_slots(resource_id,starts_at,ends_at,capacity)"
                        + " VALUES(#{p.resource},#{p.start},#{p.end},#{p.capacity})",
                    "resource",
                    r.get("id"),
                    "start",
                    start,
                    "end",
                    start.plusMinutes(minutes),
                    "capacity",
                    r.get("capacity"));
            start = start.plusMinutes(minutes);
        }
    }

    private List<Map<String, Object>> slotRows(long id, LocalDate date) {
        return db.list(
                "SELECT *,GREATEST(0,capacity-occupied) available FROM resource_slots WHERE"
                    + " resource_id=#{p.id} AND starts_at>=#{p.start} AND starts_at<#{p.end} ORDER"
                    + " BY starts_at FOR UPDATE",
                "id",
                id,
                "start",
                date.atStartOfDay(),
                "end",
                date.plusDays(1).atStartOfDay());
    }

    private Map<String, Object> lockResource(long id) {
        return Input.required(
                db.one("SELECT * FROM resources WHERE id=#{p.id} FOR UPDATE", "id", id));
    }

    private List<Long> ids(Object value) {
        if (!(value instanceof List<?> list) || list.isEmpty() || list.size() > 8)
            throw ApiException.bad("请选择 1—8 个连续时段");
        var set = new TreeSet<Long>();
        for (Object item : list) {
            if (!(item instanceof Number n)
                    || n.longValue() < 1
                    || n.doubleValue() != n.longValue()
                    || !set.add(n.longValue())) throw ApiException.bad("时段编号重复或不正确");
        }
        return new ArrayList<>(set);
    }

    private List<Map<String, Object>> lockSlots(long resource, List<Long> ids) {
        var rows = new ArrayList<Map<String, Object>>();
        for (long id : ids) {
            var slot =
                    Input.required(
                            db.one(
                                    "SELECT * FROM resource_slots WHERE id=#{p.id} AND"
                                        + " resource_id=#{p.resource} FOR UPDATE",
                                    "id",
                                    id,
                                    "resource",
                                    resource));
            rows.add(slot);
        }
        rows.sort(Comparator.comparing(s -> (LocalDateTime) s.get("startsAt")));
        for (int i = 1; i < rows.size(); i++)
            if (!rows.get(i - 1).get("endsAt").equals(rows.get(i).get("startsAt")))
                throw ApiException.bad("必须选择连续时段");
        return rows;
    }

    private void validate(
            Map<String, Object> resource, List<Map<String, Object>> slots, long people) {
        if (!Input.truth(resource.get("enabled"))) throw ApiException.conflict("资源已停用");
        if (people > Input.id(resource, "peopleCapacity")) throw ApiException.bad("人数超过场地上限");
        for (var slot : slots)
            if (!"OPEN".equals(slot.get("status"))
                    || !((LocalDateTime) slot.get("startsAt")).isAfter(LocalDateTime.now()))
                throw ApiException.conflict("所选时段已关闭或已开始");
    }

    private boolean fits(List<Map<String, Object>> slots) {
        return slots.stream().allMatch(s -> Input.id(s, "occupied") < Input.id(s, "capacity"));
    }

    private void noDuplicate(long user, List<Map<String, Object>> slots) {
        for (var slot : slots)
            if (db.one(
                            "SELECT r.id FROM reservations r JOIN reservation_slots rs ON"
                                + " rs.reservation_id=r.id WHERE r.resident_id=#{p.user} AND"
                                + " rs.slot_id=#{p.slot} AND r.status IN ('CONFIRMED','CHECKED_IN')"
                                + " LIMIT 1 FOR UPDATE",
                            "user",
                            user,
                            "slot",
                            slot.get("id"))
                    != null) throw ApiException.conflict("您已预约所选时段");
    }

    @Transactional
    public Map<String, Object> create(Map<String, Object> body) {
        long user = Actor.id(actor.verified()),
                resource = Input.number(body, "resourceId"),
                people = Input.number(body, "people");
        String purpose = Input.text(body, "purpose", 500);
        var row = lockResource(resource);
        promote(resource);
        var slots = lockSlots(resource, ids(body.get("slotIds")));
        validate(row, slots, people);
        noDuplicate(user, slots);
        if (!fits(slots)) throw ApiException.conflict("时段已满，可选择其他时间或加入候补");
        long id = insertReservation(resource, user, people, purpose, slots, false);
        return detail(id);
    }

    private long insertReservation(
            long resource,
            long user,
            long people,
            String purpose,
            List<Map<String, Object>> slots,
            boolean alreadyHeld) {
        long id =
                db.insert(
                        "INSERT INTO reservations(resource_id,resident_id,people,purpose)"
                            + " VALUES(#{p.resource},#{p.user},#{p.people},#{p.purpose})",
                        "resource",
                        resource,
                        "user",
                        user,
                        "people",
                        people,
                        "purpose",
                        purpose);
        for (var slot : slots) {
            if (!alreadyHeld) occupy(Input.id(slot, "id"));
            db.update(
                    "INSERT INTO reservation_slots(reservation_id,slot_id)"
                        + " VALUES(#{p.id},#{p.slot})",
                    "id",
                    id,
                    "slot",
                    slot.get("id"));
        }
        notifications.send(user, "预约已确认", purpose + "；预约编号 #" + id + "，请按时到场。");
        return id;
    }

    private void occupy(long id) {
        Input.changed(
                db.update(
                        "UPDATE resource_slots SET occupied=occupied+1 WHERE id=#{p.id} AND"
                            + " occupied<capacity AND status='OPEN'",
                        "id",
                        id));
    }

    private void release(List<Map<String, Object>> slots) {
        for (var slot : slots)
            Input.changed(
                    db.update(
                            "UPDATE resource_slots SET occupied=occupied-1 WHERE id=#{p.id} AND"
                                + " occupied>0",
                            "id",
                            slot.get("id")));
    }

    private List<Map<String, Object>> reservationSlots(long id) {
        return db.list(
                "SELECT s.* FROM resource_slots s JOIN reservation_slots rs ON rs.slot_id=s.id"
                    + " WHERE rs.reservation_id=#{p.id} ORDER BY s.starts_at",
                "id",
                id);
    }

    private List<Map<String, Object>> waitSlots(long id) {
        return db.list(
                "SELECT s.* FROM resource_slots s JOIN waitlist_slots ws ON ws.slot_id=s.id WHERE"
                    + " ws.waitlist_id=#{p.id} ORDER BY s.starts_at FOR UPDATE",
                "id",
                id);
    }

    public Map<String, Object> list(String status, int page, int size) {
        var user = actor.current();
        boolean manager = access.has(user, "RESOURCE");
        int offset = Pages.offset(page, size);
        String where =
                "WHERE (#{p.manager} OR r.resident_id=#{p.user}) AND (#{p.status}='' OR"
                    + " r.status=#{p.status})";
        var rows =
                db.list(
                        SUMMARY + where + " ORDER BY r.id DESC LIMIT #{p.size} OFFSET #{p.offset}",
                        "manager",
                        manager,
                        "user",
                        Actor.id(user),
                        "status",
                        status,
                        "size",
                        size,
                        "offset",
                        offset);
        rows.forEach(r -> r.put("slots", reservationSlots(Input.id(r, "id"))));
        return Pages.of(
                rows,
                Input.id(
                        db.one(
                                "SELECT COUNT(*) total FROM reservations r " + where,
                                "manager",
                                manager,
                                "user",
                                Actor.id(user),
                                "status",
                                status),
                        "total"),
                page,
                size);
    }

    public Map<String, Object> detail(long id) {
        var user = actor.current();
        var row = Input.required(db.one(SUMMARY + "WHERE r.id=#{p.id}", "id", id));
        authorize(row, user);
        row.put("slots", reservationSlots(id));
        row.put(
                "checkin",
                db.one(
                        "SELECT * FROM reservation_checkins WHERE reservation_id=#{p.id}",
                        "id",
                        id));
        return row;
    }

    private void authorize(Map<String, Object> row, Map<String, Object> user) {
        if (!access.has(user, "RESOURCE") && Input.id(row, "residentId") != Actor.id(user))
            throw ApiException.forbidden();
    }

    @Transactional
    public Map<String, Object> cancel(long id) {
        var user = actor.current();
        var original =
                Input.required(db.one("SELECT * FROM reservations WHERE id=#{p.id}", "id", id));
        authorize(original, user);
        long resource = Input.id(original, "resourceId");
        lockResource(resource);
        var r =
                Input.required(
                        db.one("SELECT * FROM reservations WHERE id=#{p.id} FOR UPDATE", "id", id));
        if (Set.of("CANCELLED", "CLOSED").contains(r.get("status"))) return detail(id);
        var slots = reservationSlots(id);
        if (!"CONFIRMED".equals(r.get("status"))
                || !((LocalDateTime) slots.getFirst().get("startsAt")).isAfter(LocalDateTime.now()))
            throw ApiException.conflict("预约已开始或已签到，不能取消");
        release(slots);
        db.update(
                "UPDATE reservations SET status='CANCELLED',cancelled_at=CURRENT_TIMESTAMP WHERE"
                    + " id=#{p.id}",
                "id",
                id);
        notifications.send(Input.id(r, "residentId"), "预约已取消", r.get("purpose") + " 已取消，时段已释放。");
        promote(resource);
        return detail(id);
    }

    @Transactional
    public Map<String, Object> checkin(long id) {
        var user = access.require("RESOURCE");
        var r =
                Input.required(
                        db.one("SELECT * FROM reservations WHERE id=#{p.id} FOR UPDATE", "id", id));
        if ("CHECKED_IN".equals(r.get("status"))) return detail(id);
        var slots = reservationSlots(id);
        LocalDateTime now = LocalDateTime.now();
        if (!"CONFIRMED".equals(r.get("status"))
                || now.isBefore(((LocalDateTime) slots.getFirst().get("startsAt")).minusMinutes(30))
                || !now.isBefore((LocalDateTime) slots.getLast().get("endsAt")))
            throw ApiException.conflict("请在预约开始前 30 分钟至结束前核销");
        db.update(
                "INSERT INTO reservation_checkins(reservation_id,checked_by)"
                    + " VALUES(#{p.id},#{p.user})",
                "id",
                id,
                "user",
                Actor.id(user));
        db.update("UPDATE reservations SET status='CHECKED_IN' WHERE id=#{p.id}", "id", id);
        return detail(id);
    }

    @Transactional
    public List<Map<String, Object>> waitlist() {
        long user = Actor.id(actor.role("RESIDENT"));
        tick();
        return db
                .list(
                        "SELECT w.*,r.name resource_name FROM reservation_waitlists w JOIN"
                            + " resources r ON r.id=w.resource_id WHERE w.resident_id=#{p.user}"
                            + " ORDER BY w.id DESC LIMIT 100",
                        "user",
                        user)
                .stream()
                .map(
                        w -> {
                            w.put("slots", waitSlots(Input.id(w, "id")));
                            return w;
                        })
                .toList();
    }

    @Transactional
    public Map<String, Object> joinWaitlist(Map<String, Object> body) {
        long user = Actor.id(actor.verified()),
                resource = Input.number(body, "resourceId"),
                people = Input.number(body, "people");
        String purpose = Input.text(body, "purpose", 500);
        var r = lockResource(resource);
        promote(resource);
        var slots = lockSlots(resource, ids(body.get("slotIds")));
        validate(r, slots, people);
        noDuplicate(user, slots);
        if (fits(slots)) throw ApiException.conflict("当前有空余时段，请直接预约");
        for (var slot : slots)
            if (db.one(
                            "SELECT w.id FROM reservation_waitlists w JOIN waitlist_slots ws ON"
                                + " ws.waitlist_id=w.id WHERE w.resident_id=#{p.user} AND"
                                + " ws.slot_id=#{p.slot} AND w.status IN ('WAITING','OFFERED')"
                                + " LIMIT 1 FOR UPDATE",
                            "user",
                            user,
                            "slot",
                            slot.get("id"))
                    != null) throw ApiException.conflict("您已加入这些时段的候补");
        long id =
                db.insert(
                        "INSERT INTO reservation_waitlists(resource_id,resident_id,people,purpose)"
                            + " VALUES(#{p.resource},#{p.user},#{p.people},#{p.purpose})",
                        "resource",
                        resource,
                        "user",
                        user,
                        "people",
                        people,
                        "purpose",
                        purpose);
        for (var slot : slots)
            db.update(
                    "INSERT INTO waitlist_slots(waitlist_id,slot_id) VALUES(#{p.id},#{p.slot})",
                    "id",
                    id,
                    "slot",
                    slot.get("id"));
        return Input.required(
                db.one("SELECT * FROM reservation_waitlists WHERE id=#{p.id}", "id", id));
    }

    @Transactional
    public Map<String, Object> waitAction(long id, boolean confirm) {
        long user = Actor.id(actor.role("RESIDENT"));
        var original =
                Input.required(
                        db.one(
                                "SELECT * FROM reservation_waitlists WHERE id=#{p.id} AND"
                                    + " resident_id=#{p.user}",
                                "id",
                                id,
                                "user",
                                user));
        long resource = Input.id(original, "resourceId");
        lockResource(resource);
        promote(resource);
        var w =
                Input.required(
                        db.one(
                                "SELECT * FROM reservation_waitlists WHERE id=#{p.id} FOR UPDATE",
                                "id",
                                id));
        var slots = waitSlots(id);
        if (confirm) {
            if ("CONFIRMED".equals(w.get("status"))) return detail(Input.id(w, "reservationId"));
            if (!"OFFERED".equals(w.get("status")))
                throw ApiException.conflict("当前没有有效的候补占位，请重新查询");
            actor.verified();
            noDuplicate(user, slots);
            long reservation =
                    insertReservation(
                            resource,
                            user,
                            Input.id(w, "people"),
                            (String) w.get("purpose"),
                            slots,
                            true);
            db.update(
                    "UPDATE reservation_waitlists SET"
                        + " status='CONFIRMED',reservation_id=#{p.reservation} WHERE id=#{p.id}",
                    "id",
                    id,
                    "reservation",
                    reservation);
            return detail(reservation);
        }
        if ("OFFERED".equals(w.get("status"))) release(slots);
        if (Set.of("WAITING", "OFFERED").contains(w.get("status")))
            db.update(
                    "UPDATE reservation_waitlists SET status='CANCELLED' WHERE id=#{p.id}",
                    "id",
                    id);
        promote(resource);
        return Input.required(
                db.one("SELECT * FROM reservation_waitlists WHERE id=#{p.id}", "id", id));
    }

    /**
     * Called under the resource lock; each released hold is transitioned before another worker can
     * see it.
     */
    private void promote(long resource) {
        var waiting =
                db.list(
                        "SELECT * FROM reservation_waitlists WHERE resource_id=#{p.id} AND status"
                            + " IN ('WAITING','OFFERED') ORDER BY id FOR UPDATE",
                        "id",
                        resource);
        LocalDateTime now = LocalDateTime.now();
        for (var w : waiting) {
            var slots = waitSlots(Input.id(w, "id"));
            boolean began = !((LocalDateTime) slots.getFirst().get("startsAt")).isAfter(now);
            boolean closed = slots.stream().anyMatch(s -> !"OPEN".equals(s.get("status")));
            boolean expired =
                    "OFFERED".equals(w.get("status"))
                            && !((LocalDateTime) w.get("expiresAt")).isAfter(now);
            if (began || closed || expired) {
                if ("OFFERED".equals(w.get("status"))) release(slots);
                String status = closed ? "CLOSED" : "EXPIRED";
                db.update(
                        "UPDATE reservation_waitlists SET status=#{p.status} WHERE id=#{p.id}",
                        "id",
                        w.get("id"),
                        "status",
                        status);
                w.put("status", status);
                notifications.send(
                        Input.id(w, "residentId"), "候补已结束", w.get("purpose") + "：时段关闭、已开始或确认时间已过。");
            }
        }
        var blocked = new HashSet<Long>();
        for (var w : waiting) {
            if (!"WAITING".equals(w.get("status"))) continue;
            var slots = waitSlots(Input.id(w, "id"));
            boolean earlier = slots.stream().anyMatch(s -> blocked.contains(Input.id(s, "id")));
            if (!earlier && fits(slots)) {
                for (var slot : slots) occupy(Input.id(slot, "id"));
                var expiry = now.plusMinutes(15);
                var start = (LocalDateTime) slots.getFirst().get("startsAt");
                if (expiry.isAfter(start)) expiry = start;
                db.update(
                        "UPDATE reservation_waitlists SET status='OFFERED',expires_at=#{p.expiry}"
                            + " WHERE id=#{p.id}",
                        "id",
                        w.get("id"),
                        "expiry",
                        expiry);
                notifications.send(
                        Input.id(w, "residentId"),
                        "候补有空位，请确认",
                        w.get("purpose") + " 已为您临时保留，请在 " + expiry + " 前确认。");
            } else for (var slot : slots) blocked.add(Input.id(slot, "id"));
        }
    }

    @Transactional
    public void tick() {
        for (var r :
                db.list(
                        "SELECT DISTINCT resource_id id FROM reservation_waitlists WHERE status IN"
                            + " ('WAITING','OFFERED') ORDER BY resource_id")) {
            lockResource(Input.id(r, "id"));
            promote(Input.id(r, "id"));
        }
    }

    @Transactional
    public Map<String, Object> close(long resource, Map<String, Object> body) {
        access.require("RESOURCE");
        lockResource(resource);
        List<Long> slots =
                body.get("slotIds") instanceof List<?> list && !list.isEmpty()
                        ? ids(list)
                        : List.of();
        closeLocked(resource, slots, Input.text(body, "reason", 1000));
        return Map.of("closed", true);
    }

    private void closeLocked(long resource, List<Long> selected, String reason) {
        if (selected.isEmpty())
            db.update("UPDATE resources SET enabled=FALSE WHERE id=#{p.id}", "id", resource);
        var targets =
                selected.isEmpty()
                        ? db.list(
                                "SELECT * FROM resource_slots WHERE resource_id=#{p.id} AND"
                                    + " ends_at>CURRENT_TIMESTAMP ORDER BY id FOR UPDATE",
                                "id",
                                resource)
                        : lockSlots(resource, selected);
        var targetIds = new HashSet<Long>();
        targets.forEach(s -> targetIds.add(Input.id(s, "id")));
        for (var slot : targets)
            db.update(
                    "UPDATE resource_slots SET status='CLOSED',close_reason=#{p.reason} WHERE"
                        + " id=#{p.id}",
                    "id",
                    slot.get("id"),
                    "reason",
                    reason);
        for (var r :
                db.list(
                        "SELECT * FROM reservations WHERE resource_id=#{p.id} AND status IN"
                            + " ('CONFIRMED','CHECKED_IN') ORDER BY id FOR UPDATE",
                        "id",
                        resource)) {
            var slots = reservationSlots(Input.id(r, "id"));
            if (slots.stream().anyMatch(s -> targetIds.contains(Input.id(s, "id")))) {
                release(slots);
                db.update(
                        "UPDATE reservations SET status='CLOSED',cancelled_at=CURRENT_TIMESTAMP"
                            + " WHERE id=#{p.id}",
                        "id",
                        r.get("id"));
                notifications.send(
                        Input.id(r, "residentId"), "预约因场地关闭而取消", r.get("purpose") + "：" + reason);
            }
        }
        for (var activity :
                db.list(
                        "SELECT * FROM activities WHERE resource_id=#{p.id} AND status<>'CANCELLED'"
                            + " ORDER BY id FOR UPDATE",
                        "id",
                        resource)) {
            long activityId = Input.id(activity, "id");
            var used = activitySlots(activityId);
            if (used.stream().anyMatch(s -> targetIds.contains(Input.id(s, "id")))) {
                releaseActivityLocked(activityId);
                db.update(
                        "UPDATE activities SET status='CANCELLED' WHERE id=#{p.id}",
                        "id",
                        activityId);
                for (var registration :
                        db.list(
                                "SELECT resident_id FROM activity_registrations WHERE"
                                    + " activity_id=#{p.id} AND active=TRUE FOR UPDATE",
                                "id",
                                activityId))
                    notifications.send(
                            Input.id(registration, "residentId"),
                            "活动因场地关闭而取消",
                            activity.get("title") + "：" + reason);
            }
        }
        promote(resource);
    }

    public List<Map<String, Object>> activitySlots(long id) {
        return db.list(
                "SELECT s.*,a.occupied activity_occupied FROM resource_slots s JOIN"
                    + " activity_resource_slots a ON a.slot_id=s.id WHERE a.activity_id=#{p.id}"
                    + " ORDER BY s.starts_at",
                "id",
                id);
    }

    @Transactional
    public void bookActivity(
            long activity,
            Long resource,
            Object selected,
            LocalDateTime starts,
            LocalDateTime ends,
            boolean published) {
        var old = db.one("SELECT resource_id FROM activities WHERE id=#{p.id}", "id", activity);
        Long oldResource =
                old != null && old.get("resourceId") instanceof Number n ? n.longValue() : null;
        var resourceIds = new TreeSet<Long>();
        if (oldResource != null) resourceIds.add(oldResource);
        if (resource != null) resourceIds.add(resource);
        for (long id : resourceIds) lockResource(id);
        releaseActivityLocked(activity);
        if (resource != null) {
            var r = lockResource(resource);
            var slots = lockSlots(resource, ids(selected));
            validate(r, slots, 1);
            if (!slots.getFirst().get("startsAt").equals(starts)
                    || !slots.getLast().get("endsAt").equals(ends))
                throw ApiException.bad("活动时间必须与所选资源时段完全一致");
            for (var slot : slots) {
                if (published) {
                    if (Input.id(slot, "occupied") != 0)
                        throw ApiException.conflict("活动场地已有预约或候补占位");
                    Input.changed(
                            db.update(
                                    "UPDATE resource_slots SET occupied=capacity WHERE id=#{p.id}"
                                        + " AND occupied=0 AND status='OPEN'",
                                    "id",
                                    slot.get("id")));
                }
                db.update(
                        "INSERT INTO activity_resource_slots(activity_id,slot_id,occupied)"
                            + " VALUES(#{p.activity},#{p.slot},#{p.occupied})",
                        "activity",
                        activity,
                        "slot",
                        slot.get("id"),
                        "occupied",
                        published);
            }
        }
        db.update(
                "UPDATE activities SET resource_id=#{p.resource} WHERE id=#{p.id}",
                "id",
                activity,
                "resource",
                resource);
        for (long id : resourceIds) promote(id);
    }

    @Transactional
    public void releaseActivity(long id) {
        var activity = db.one("SELECT resource_id FROM activities WHERE id=#{p.id}", "id", id);
        if (activity != null && activity.get("resourceId") instanceof Number resource) {
            lockResource(resource.longValue());
            releaseActivityLocked(id);
            promote(resource.longValue());
        }
    }

    private void releaseActivityLocked(long id) {
        for (var slot : activitySlots(id))
            if (Input.truth(slot.get("activityOccupied")))
                db.update(
                        "UPDATE resource_slots SET occupied=0 WHERE id=#{p.id}",
                        "id",
                        slot.get("id"));
        db.update("DELETE FROM activity_resource_slots WHERE activity_id=#{p.id}", "id", id);
    }
}
