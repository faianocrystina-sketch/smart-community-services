package com.community.assistant;

import com.community.auth.Actor;
import com.community.billing.BillingService;
import com.community.common.*;
import com.community.persistence.Db;
import com.community.repair.*;
import com.community.reservation.ReservationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;

import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class DraftService {
    private final Db db;
    private final Actor actor;
    private final RepairService repairs;
    private final ReservationService reservations;
    private final BillingService billing;
    private final AutoAssignment assignment;
    private final JsonMapper json = JsonMapper.builder().build();

    public DraftService(
            Db db,
            Actor actor,
            RepairService repairs,
            ReservationService reservations,
            BillingService billing,
            AutoAssignment assignment) {
        this.db = db;
        this.actor = actor;
        this.repairs = repairs;
        this.reservations = reservations;
        this.billing = billing;
        this.assignment = assignment;
    }

    @Transactional
    public Map<String, Object> create(Map<String, Object> body) {
        long user = Actor.id(actor.verified());
        String kind = Input.choice(body, "kind", "REPAIR", "RESERVATION", "BILL_DISPUTE");
        if (!(body.get("payload") instanceof Map<?, ?> source)) throw ApiException.bad("办理参数不能为空");
        Map<String, Object> input = new LinkedHashMap<>();
        source.forEach((key, value) -> input.put(String.valueOf(key), value));
        var payload = validated(kind, input);
        Long session = body.get("sessionId") == null ? null : Input.number(body, "sessionId");
        if (session != null)
            Input.required(
                    db.one(
                            "SELECT id FROM assistant_sessions WHERE id=#{p.id} AND"
                                    + " user_id=#{p.user}",
                            "id",
                            session,
                            "user",
                            user));
        long id =
                db.insert(
                        "INSERT INTO action_drafts(user_id,session_id,kind,payload_json,expires_at)"
                            + " VALUES(#{p.user},#{p.session},#{p.kind},#{p.payload},#{p.expires})",
                        "user",
                        user,
                        "session",
                        session,
                        "kind",
                        kind,
                        "payload",
                        json.writeValueAsString(payload),
                        "expires",
                        LocalDateTime.now().plusMinutes(15));
        return detail(id);
    }

    public Map<String, Object> detail(long id) {
        return decoded(
                Input.required(
                        db.one(
                                "SELECT * FROM action_drafts WHERE id=#{p.id} AND"
                                        + " user_id=#{p.user}",
                                "id",
                                id,
                                "user",
                                Actor.id(actor.current()))));
    }

    @Transactional
    public Map<String, Object> confirm(long id, Map<String, Object> body) {
        long user = Actor.id(actor.verified());
        var draft =
                Input.required(
                        db.one(
                                "SELECT * FROM action_drafts WHERE id=#{p.id} AND user_id=#{p.user}"
                                        + " FOR UPDATE",
                                "id",
                                id,
                                "user",
                                user));
        if (Input.number(body, "version") != ((Number) draft.get("version")).longValue())
            throw ApiException.conflict("草稿版本已变化，请重新核对");
        if ("CONFIRMED".equals(draft.get("status"))) return decoded(draft);
        if (!((LocalDateTime) draft.get("expiresAt")).isAfter(LocalDateTime.now()))
            throw ApiException.conflict("草稿已过期，请重新查询并生成");
        String kind = String.valueOf(draft.get("kind"));
        Map<String, Object> payload = validated(kind, read(draft.get("payloadJson")));
        Map<String, Object> result;
        switch (kind) {
            case "REPAIR" -> {
                long repairId = repairs.create(payload);
                result =
                        Map.of(
                                "id",
                                repairId,
                                "title",
                                payload.get("title"),
                                "url",
                                "/repairs/" + repairId);
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                try {
                                    assignment.attempt(repairId);
                                } catch (RuntimeException ignored) {
                                    /* Initial order remains safely pending. */
                                }
                            }
                        });
            }
            case "RESERVATION" -> {
                result = new LinkedHashMap<>(reservations.create(payload));
                result.put("url", "/reservations");
            }
            case "BILL_DISPUTE" -> {
                long billId = Input.number(payload, "billId");
                result = new LinkedHashMap<>(billing.dispute(billId, payload));
                result.put("url", "/bills");
            }
            default -> throw ApiException.bad("不支持的办理类型");
        }
        Input.changed(
                db.update(
                        "UPDATE action_drafts SET status='CONFIRMED',result_json=#{p.result} WHERE"
                                + " id=#{p.id} AND status='PENDING'",
                        "id",
                        id,
                        "result",
                        json.writeValueAsString(result)));
        return detail(id);
    }

    private Map<String, Object> validated(String kind, Map<String, Object> input) {
        Map<String, Object> data = new LinkedHashMap<>();
        switch (kind) {
            case "REPAIR" -> {
                data.put("title", Input.text(input, "title", 120));
                data.put("description", Input.text(input, "description", 5000));
                data.put("location", Input.text(input, "location", 200));
                data.put("attachmentIds", ids(input.get("attachmentIds"), 5));
                if (input.get("assetId") != null)
                    data.put("assetId", Input.number(input, "assetId"));
            }
            case "RESERVATION" -> {
                data.put("resourceId", Input.number(input, "resourceId"));
                var slots = ids(input.get("slotIds"), 8);
                if (slots.isEmpty()) throw ApiException.bad("请选择预约时段");
                data.put("slotIds", slots);
                long people = Input.number(input, "people");
                if (people > 1000) throw ApiException.bad("预约人数超出范围");
                data.put("people", people);
                data.put("purpose", Input.text(input, "purpose", 500));
            }
            case "BILL_DISPUTE" -> {
                long billId = Input.number(input, "billId");
                billing.detail(billId);
                data.put("billId", billId);
                data.put("content", Input.text(input, "content", 3000));
            }
            default -> throw ApiException.bad("不支持的办理类型");
        }
        return data;
    }

    public static List<Long> ids(Object value, int maximum) {
        if (value == null) return List.of();
        if (!(value instanceof List<?> list) || list.size() > maximum)
            throw ApiException.bad("编号列表超过允许数量");
        LinkedHashSet<Long> result = new LinkedHashSet<>();
        for (var item : list) {
            if (!(item instanceof Number n)
                    || n.longValue() < 1
                    || n.doubleValue() != n.longValue()
                    || !result.add(n.longValue())) throw ApiException.bad("编号必须为不重复的正整数");
        }
        return List.copyOf(result);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> read(Object value) {
        return json.readValue(String.valueOf(value), Map.class);
    }

    private Map<String, Object> decoded(Map<String, Object> draft) {
        var payload = read(draft.remove("payloadJson"));
        draft.put("payload", payload);
        if ("BILL_DISPUTE".equals(draft.get("kind")))
            billing.detail(Input.number(payload, "billId"));
        Object result = draft.remove("resultJson");
        draft.put("result", result == null ? null : read(result));
        if ("RESERVATION".equals(draft.get("kind"))) {
            var resource =
                    db.one(
                            "SELECT name FROM resources WHERE id=#{p.id}",
                            "id",
                            payload.get("resourceId"));
            List<Map<String, Object>> slots = new ArrayList<>();
            for (long id : ids(payload.get("slotIds"), 8)) {
                var slot =
                        db.one(
                                "SELECT id,starts_at,ends_at FROM resource_slots WHERE id=#{p.id}"
                                        + " AND resource_id=#{p.resource}",
                                "id",
                                id,
                                "resource",
                                payload.get("resourceId"));
                if (slot != null) slots.add(slot);
            }
            draft.put(
                    "display",
                    Map.of(
                            "resourceName",
                            resource == null ? "资源已不可用" : resource.get("name"),
                            "slots",
                            slots,
                            "people",
                            payload.get("people"),
                            "purpose",
                            payload.get("purpose")));
        }
        return draft;
    }
}
