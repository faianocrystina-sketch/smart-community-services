package com.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.community.persistence.Db;
import com.community.reservation.ReservationService;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;

@SpringBootTest(properties = "app.operations.scheduler-enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Testcontainers
class OperationsIntegrationTest {
    @Container
    static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>("mysql:8.4")
                    .withDatabaseName("operations_test")
                    .withUsername("test")
                    .withPassword("test")
                    .withCommand("--ngram-token-size=2");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("app.uploads", () -> "target/operations-uploads");
    }

    @Autowired MockMvc mvc;
    @Autowired Db db;
    @Autowired ReservationService reservations;
    private final JsonMapper json = JsonMapper.builder().build();

    private MockHttpSession login(String name) throws Exception {
        return (MockHttpSession)
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                json.writeValueAsString(
                                                        Map.of(
                                                                "username",
                                                                name,
                                                                "password",
                                                                "Community123!"))))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getRequest()
                        .getSession();
    }

    private MvcResult postAs(MockHttpSession session, String path, Object body) throws Exception {
        return mvc.perform(
                        post("/api/v1" + path)
                                .session(session)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(body)))
                .andReturn();
    }

    private JsonNode getAs(MockHttpSession session, String path) throws Exception {
        return ok(mvc.perform(get("/api/v1" + path).session(session)).andReturn());
    }

    private JsonNode ok(MvcResult result) {
        assertThat(result.getResponse().getStatus())
                .withFailMessage(
                        new String(
                                result.getResponse().getContentAsByteArray(),
                                java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private long resource(MockHttpSession admin) throws Exception {
        return ok(postAs(
                        admin,
                        "/resources",
                        Map.of(
                                "name",
                                "并发验收场地 " + UUID.randomUUID(),
                                "location",
                                "课程测试区",
                                "description",
                                "仅测试",
                                "peopleCapacity",
                                20,
                                "slotMinutes",
                                60,
                                "capacity",
                                1,
                                "openTime",
                                "08:00",
                                "closeTime",
                                "20:00",
                                "enabled",
                                true)))
                .path("id")
                .asLong();
    }

    private List<Long> slots(MockHttpSession user, long resource, int count) throws Exception {
        var values =
                getAs(
                        user,
                        "/resources/" + resource + "/slots?date=" + LocalDate.now().plusDays(7));
        var ids = new ArrayList<Long>();
        for (int i = 0; i < count; i++) ids.add(values.get(i).path("id").asLong());
        return ids;
    }

    private Map<String, Object> booking(long resource, List<Long> slots) {
        return Map.of("resourceId", resource, "slotIds", slots, "people", 3, "purpose", "真实事务验收");
    }

    private MockHttpSession newResident() throws Exception {
        String name = "reserve_" + UUID.randomUUID().toString().substring(0, 8);
        long id =
                db.insert(
                        "INSERT INTO users(username,password_hash,display_name,role,house_id)"
                            + " SELECT #{p.name},password_hash,'预约并发居民','RESIDENT',1 FROM users"
                            + " WHERE username='resident'",
                        "name",
                        name);
        db.update(
                "INSERT INTO household_members(user_id,house_id,identity,status)"
                    + " VALUES(#{p.id},1,'FAMILY','ACTIVE')",
                "id",
                id);
        return login(name);
    }

    @Test
    void twentyResidentsCompeteForOneSlotAndReleaseIsIdempotent() throws Exception {
        var admin = login("admin");
        long resource = resource(admin);
        var slots = slots(admin, resource, 1);
        var users = new ArrayList<MockHttpSession>();
        for (int i = 0; i < 20; i++) users.add(newResident());
        var body = booking(resource, slots);
        try (var executor = Executors.newFixedThreadPool(20)) {
            var gate = new CountDownLatch(1);
            var futures = new ArrayList<Future<MvcResult>>();
            for (var user : users)
                futures.add(
                        executor.submit(
                                () -> {
                                    gate.await();
                                    return postAs(user, "/reservations", body);
                                }));
            gate.countDown();
            int wins = 0;
            long reservation = 0;
            MockHttpSession winner = null;
            for (int i = 0; i < futures.size(); i++) {
                var result = futures.get(i).get(30, TimeUnit.SECONDS);
                assertThat(result.getResponse().getStatus()).isIn(200, 409);
                if (result.getResponse().getStatus() == 200) {
                    wins++;
                    reservation = ok(result).path("id").asLong();
                    winner = users.get(i);
                }
            }
            assertThat(wins).isEqualTo(1);
            ok(postAs(winner, "/reservations/" + reservation + "/cancel", Map.of()));
            ok(postAs(winner, "/reservations/" + reservation + "/cancel", Map.of()));
            assertThat(
                            ((Number)
                                            db.one(
                                                            "SELECT occupied FROM resource_slots"
                                                                + " WHERE id=#{p.id}",
                                                            "id",
                                                            slots.getFirst())
                                                    .get("occupied"))
                                    .intValue())
                    .isZero();
        }
    }

    @Test
    void multipleSlotsRollbackAndWaitlistExpiresOnceThenPromotesNext() throws Exception {
        var admin = login("admin");
        var first = login("resident");
        var second = login("resident2");
        var third = newResident();
        long resource = resource(admin);
        var slots = slots(admin, resource, 2);
        long reservation =
                ok(postAs(first, "/reservations", booking(resource, List.of(slots.get(1)))))
                        .path("id")
                        .asLong();
        assertThat(
                        postAs(second, "/reservations", booking(resource, slots))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(
                        ((Number)
                                        db.one(
                                                        "SELECT occupied FROM resource_slots WHERE"
                                                            + " id=#{p.id}",
                                                        "id",
                                                        slots.getFirst())
                                                .get("occupied"))
                                .intValue())
                .isZero();
        long
                w1 =
                        ok(postAs(second, "/reservations/waitlist", booking(resource, slots)))
                                .path("id")
                                .asLong(),
                w2 =
                        ok(postAs(third, "/reservations/waitlist", booking(resource, slots)))
                                .path("id")
                                .asLong();
        ok(postAs(first, "/reservations/" + reservation + "/cancel", Map.of()));
        assertThat(
                        db.one(
                                        "SELECT status FROM reservation_waitlists WHERE id=#{p.id}",
                                        "id",
                                        w1)
                                .get("status"))
                .isEqualTo("OFFERED");
        db.update(
                "UPDATE reservation_waitlists SET expires_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1"
                    + " SECOND) WHERE id=#{p.id}",
                "id",
                w1);
        reservations.tick();
        reservations.tick();
        assertThat(
                        db.one(
                                        "SELECT status FROM reservation_waitlists WHERE id=#{p.id}",
                                        "id",
                                        w1)
                                .get("status"))
                .isEqualTo("EXPIRED");
        assertThat(
                        db.one(
                                        "SELECT status FROM reservation_waitlists WHERE id=#{p.id}",
                                        "id",
                                        w2)
                                .get("status"))
                .isEqualTo("OFFERED");
        long confirmed =
                ok(postAs(third, "/reservations/waitlist/" + w2 + "/confirm", Map.of()))
                        .path("id")
                        .asLong();
        assertThat(
                        ok(postAs(third, "/reservations/waitlist/" + w2 + "/confirm", Map.of()))
                                .path("id")
                                .asLong())
                .isEqualTo(confirmed);
        for (long slot : slots)
            assertThat(
                            ((Number)
                                            db.one(
                                                            "SELECT occupied FROM resource_slots"
                                                                + " WHERE id=#{p.id}",
                                                            "id",
                                                            slot)
                                                    .get("occupied"))
                                    .intValue())
                    .isEqualTo(1);
        mvc.perform(get("/api/v1/reservations/" + confirmed).session(first))
                .andExpect(status().isForbidden());
    }

    @Test
    void publishedActivityUsesSameCalendarAndClosureNotifiesOnlyOnce() throws Exception {
        var admin = login("admin");
        var resident = login("resident");
        long resource = resource(admin);
        var slots = slots(admin, resource, 1);
        var slot = db.one("SELECT * FROM resource_slots WHERE id=#{p.id}", "id", slots.getFirst());
        LocalDateTime start = (LocalDateTime) slot.get("startsAt"),
                end = (LocalDateTime) slot.get("endsAt");
        var body =
                new LinkedHashMap<String, Object>(
                        Map.of(
                                "title",
                                "同日历活动",
                                "content",
                                "活动占用公共场地",
                                "location",
                                "课程测试区",
                                "startsAt",
                                start.toString(),
                                "endsAt",
                                end.toString(),
                                "registrationDeadline",
                                start.minusDays(1).toString(),
                                "capacity",
                                10,
                                "status",
                                "PUBLISHED"));
        body.put("resourceId", resource);
        body.put("slotIds", slots);
        long activity = ok(postAs(admin, "/activities", body)).path("id").asLong();
        assertThat(
                        postAs(resident, "/reservations", booking(resource, slots))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        ok(postAs(resident, "/activities/" + activity + "/register", Map.of()));
        ok(
                postAs(
                        admin,
                        "/resources/" + resource + "/close",
                        Map.of("slotIds", slots, "reason", "设备维护")));
        ok(
                postAs(
                        admin,
                        "/resources/" + resource + "/close",
                        Map.of("slotIds", slots, "reason", "设备维护")));
        assertThat(
                        db.one("SELECT status FROM activities WHERE id=#{p.id}", "id", activity)
                                .get("status"))
                .isEqualTo("CANCELLED");
        assertThat(
                        ((Number)
                                        db.one(
                                                        "SELECT COUNT(*) count FROM notifications"
                                                            + " WHERE title='活动因场地关闭而取消' AND"
                                                            + " content LIKE '同日历活动%' ")
                                                .get("count"))
                                .intValue())
                .isEqualTo(1);
    }

    @Test
    void inspectionCycleAndAbnormalSubmissionAreIdempotentAndRecheckIsReal() throws Exception {
        var admin = login("admin");
        var staff = login("staff");
        long staffId =
                ((Number) db.one("SELECT id FROM users WHERE username='staff'").get("id"))
                        .longValue();
        long asset =
                ok(postAs(
                                admin,
                                "/assets",
                                Map.of(
                                        "code",
                                        "TEST-" + UUID.randomUUID().toString().substring(0, 8),
                                        "name",
                                        "复检水阀",
                                        "category",
                                        "PLUMBING",
                                        "location",
                                        "1 号楼",
                                        "status",
                                        "ACTIVE",
                                        "description",
                                        "测试设施")))
                        .path("id")
                        .asLong();
        long template =
                ok(postAs(
                                admin,
                                "/inspections/templates",
                                Map.of(
                                        "name",
                                        "单项检查",
                                        "items",
                                        List.of(Map.of("label", "无漏水", "requiredPhoto", false)))))
                        .path("id")
                        .asLong();
        long plan =
                ok(postAs(
                                admin,
                                "/inspections/plans",
                                Map.of(
                                        "name",
                                        "复检闭环",
                                        "assetId",
                                        asset,
                                        "templateId",
                                        template,
                                        "assigneeId",
                                        staffId,
                                        "startDate",
                                        LocalDate.now().toString(),
                                        "intervalDays",
                                        1)))
                        .path("id")
                        .asLong();
        ok(postAs(admin, "/inspections/generate", Map.of()));
        ok(postAs(admin, "/inspections/generate", Map.of()));
        assertThat(
                        ((Number)
                                        db.one(
                                                        "SELECT COUNT(*) count FROM"
                                                            + " inspection_tasks WHERE"
                                                            + " plan_id=#{p.id}",
                                                        "id",
                                                        plan)
                                                .get("count"))
                                .intValue())
                .isEqualTo(1);
        long task =
                ((Number)
                                db.one(
                                                "SELECT id FROM inspection_tasks WHERE"
                                                    + " plan_id=#{p.id}",
                                                "id",
                                                plan)
                                        .get("id"))
                        .longValue();
        var imageBytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(
                new java.awt.image.BufferedImage(3, 3, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "png",
                imageBytes);
        byte[] png = imageBytes.toByteArray();
        var file = new MockMultipartFile("file", "check.png", "image/png", png);
        long attachment =
                ok(mvc.perform(
                                        multipart("/api/v1/attachments")
                                                .file(file)
                                                .session(staff)
                                                .with(csrf()))
                                .andReturn())
                        .path("id")
                        .asLong();
        var result =
                Map.of(
                        "results",
                        List.of(
                                Map.of(
                                        "itemIndex",
                                        0,
                                        "outcome",
                                        "ABNORMAL",
                                        "note",
                                        "水阀出现渗漏",
                                        "attachmentIds",
                                        List.of(attachment))));
        long repair =
                ok(postAs(staff, "/inspections/tasks/" + task + "/submit", result))
                        .path("results")
                        .get(0)
                        .path("repairId")
                        .asLong();
        assertThat(
                        ok(postAs(staff, "/inspections/tasks/" + task + "/submit", result))
                                .path("results")
                                .size())
                .isEqualTo(1);
        ok(
                postAs(
                        admin,
                        "/repairs/" + repair + "/assign",
                        Map.of("assigneeId", staffId, "category", "PLUMBING", "reason", "维修闭环测试")));
        ok(postAs(staff, "/repairs/" + repair + "/start", Map.of()));
        ok(postAs(staff, "/repairs/" + repair + "/resolve", Map.of("note", "更换阀门，等待实际复检")));
        long recheck =
                ((Number)
                                db.one(
                                                "SELECT id FROM inspection_tasks WHERE"
                                                    + " source_repair_id=#{p.id} AND"
                                                    + " kind='RECHECK'",
                                                "id",
                                                repair)
                                        .get("id"))
                        .longValue();
        assertThat(
                        db.one("SELECT status FROM repairs WHERE id=#{p.id}", "id", repair)
                                .get("status"))
                .isEqualTo("CONFIRMING");
        ok(
                postAs(
                        staff,
                        "/inspections/tasks/" + recheck + "/submit",
                        Map.of(
                                "results",
                                List.of(
                                        Map.of(
                                                "itemIndex",
                                                0,
                                                "outcome",
                                                "NORMAL",
                                                "note",
                                                "复检无渗漏",
                                                "attachmentIds",
                                                List.of())))));
        assertThat(
                        db.one("SELECT status FROM repairs WHERE id=#{p.id}", "id", repair)
                                .get("status"))
                .isEqualTo("COMPLETED");
        mvc.perform(get("/api/v1/attachments/" + attachment).session(login("resident")))
                .andExpect(status().isForbidden());
    }

    @Test
    void pauseNeedsReasonAndCannotHideStateChanges() throws Exception {
        var resident = login("resident");
        var staff = login("staff");
        var admin = login("admin");
        long id =
                ok(postAs(
                                resident,
                                "/repairs",
                                Map.of("title", "时限测试", "description", "水管漏水", "location", "1 号楼")))
                        .path("id")
                        .asLong();
        assertThat(
                        postAs(staff, "/repairs/" + id + "/pause", Map.of("reason", ""))
                                .getResponse()
                                .getStatus())
                .isEqualTo(400);
        ok(postAs(staff, "/repairs/" + id + "/pause", Map.of("reason", "等待配件")));
        assertThat(postAs(staff, "/repairs/" + id + "/start", Map.of()).getResponse().getStatus())
                .isEqualTo(409);
        db.update(
                "UPDATE repairs SET paused_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 120 SECOND) WHERE"
                    + " id=#{p.id}",
                "id",
                id);
        ok(postAs(staff, "/repairs/" + id + "/resume", Map.of("reason", "配件到位")));
        ok(postAs(staff, "/repairs/" + id + "/resume", Map.of("reason", "重复恢复")));
        assertThat(
                        ((Number)
                                        db.one(
                                                        "SELECT paused_seconds FROM repairs WHERE"
                                                            + " id=#{p.id}",
                                                        "id",
                                                        id)
                                                .get("pausedSeconds"))
                                .longValue())
                .isGreaterThanOrEqualTo(120);
        ok(
                postAs(
                        admin,
                        "/repairs/" + id + "/priority",
                        Map.of("priority", "URGENT", "reason", "公共区域持续漏水")));
        assertThat(getAs(resident, "/repairs/" + id).path("priority").asText()).isEqualTo("URGENT");
    }

    @Test
    void complaintRecordsArePrivateAndFollowupOnlyOnce() throws Exception {
        var resident = login("resident");
        var other = login("resident2");
        var admin = login("admin");
        long id =
                ok(postAs(resident, "/complaints", Map.of("title", "回访测试", "content", "公共区域噪音")))
                        .path("id")
                        .asLong();
        ok(postAs(resident, "/complaints/" + id + "/supplement", Map.of("content", "补充夜间时间信息")));
        mvc.perform(get("/api/v1/complaints/" + id + "/records").session(other))
                .andExpect(status().isForbidden());
        ok(postAs(admin, "/complaints/" + id + "/accept", Map.of()));
        ok(postAs(admin, "/complaints/" + id + "/message", Map.of("content", "已联系活动负责人")));
        ok(postAs(admin, "/complaints/" + id + "/reply", Map.of("reply", "已调整活动时间")));
        ok(
                postAs(
                        resident,
                        "/complaints/" + id + "/followup",
                        Map.of("content", "问题已解决", "satisfied", true)));
        assertThat(
                        postAs(
                                        resident,
                                        "/complaints/" + id + "/followup",
                                        Map.of("content", "重复回访", "satisfied", true))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(getAs(resident, "/complaints/" + id + "/records").size()).isEqualTo(4);
    }

    @Test
    void sharedIncidentDoesNotExposeOtherResidentPrivateDescription() throws Exception {
        var admin = login("admin");
        var resident = login("resident");
        var other = login("resident2");
        long
                a =
                        ok(postAs(
                                        resident,
                                        "/repairs",
                                        Map.of(
                                                "title",
                                                "一号反馈",
                                                "description",
                                                "仅第一户可见私密描述",
                                                "location",
                                                "共享通道")))
                                .path("id")
                                .asLong(),
                b =
                        ok(postAs(
                                        other,
                                        "/repairs",
                                        Map.of(
                                                "title",
                                                "二号反馈",
                                                "description",
                                                "仅第二户可见私密描述",
                                                "location",
                                                "共享通道")))
                                .path("id")
                                .asLong();
        long event =
                ok(postAs(
                                admin,
                                "/operations/incidents",
                                Map.of(
                                        "title",
                                        "通道照明维护",
                                        "summary",
                                        "物业正在统一检修公共通道",
                                        "publicVisible",
                                        true,
                                        "repairIds",
                                        List.of(a, b))))
                        .path("id")
                        .asLong();
        String response = getAs(resident, "/operations/incidents").toString();
        assertThat(response).contains("通道照明维护").doesNotContain("仅第二户").doesNotContain("residentId");
        ok(postAs(admin, "/operations/incidents/" + event + "/close", Map.of("result", "公共照明已恢复")));
        assertThat(db.one("SELECT status FROM repairs WHERE id=#{p.id}", "id", a).get("status"))
                .isEqualTo("PENDING");
    }

    @Test
    void checkinIsIdempotentAndDoesNotReleaseCapacity() throws Exception {
        var admin = login("admin");
        var resident = login("resident");
        long resource = resource(admin);
        var ids = slots(admin, resource, 1);
        long id = ok(postAs(resident, "/reservations", booking(resource, ids))).path("id").asLong();
        assertThat(
                        postAs(admin, "/reservations/" + id + "/checkin", Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        db.update(
                "UPDATE resource_slots SET starts_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 10"
                    + " MINUTE),ends_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 70 MINUTE) WHERE"
                    + " id=#{p.id}",
                "id",
                ids.getFirst());
        ok(postAs(admin, "/reservations/" + id + "/checkin", Map.of()));
        ok(postAs(admin, "/reservations/" + id + "/checkin", Map.of()));
        assertThat(
                        postAs(resident, "/reservations/" + id + "/cancel", Map.of())
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(
                        ((Number)
                                        db.one(
                                                        "SELECT occupied FROM resource_slots WHERE"
                                                            + " id=#{p.id}",
                                                        "id",
                                                        ids.getFirst())
                                                .get("occupied"))
                                .intValue())
                .isEqualTo(1);
        assertThat(
                        ((Number)
                                        db.one(
                                                        "SELECT COUNT(*) count FROM"
                                                            + " reservation_checkins WHERE"
                                                            + " reservation_id=#{p.id}",
                                                        "id",
                                                        id)
                                                .get("count"))
                                .intValue())
                .isEqualTo(1);
    }

    @Test
    void dutyFiltersAssignmentAndAlertsKeepEvidenceAndCloseResult() throws Exception {
        var admin = login("admin");
        var resident = login("resident");
        long staff =
                ((Number) db.one("SELECT id FROM users WHERE username='staff'").get("id"))
                        .longValue();
        db.update(
                "INSERT INTO staff_duty(user_id,service_area,starts_at,ends_at,enabled)"
                    + " VALUES(#{p.id},'绝不匹配区域','00:00','23:59',TRUE)",
                "id",
                staff);
        try {
            long id =
                    ok(postAs(
                                    resident,
                                    "/repairs",
                                    Map.of(
                                            "title",
                                            "值班区域筛选",
                                            "description",
                                            "公共水管漏水",
                                            "location",
                                            "1 号楼")))
                            .path("id")
                            .asLong();
            assertThat(getAs(resident, "/repairs/" + id).path("status").asText())
                    .isEqualTo("PENDING");
            assertThat(
                            postAs(
                                            admin,
                                            "/repairs/" + id + "/assign",
                                            Map.of(
                                                    "assigneeId",
                                                    staff,
                                                    "category",
                                                    "PLUMBING",
                                                    "reason",
                                                    "尝试越区派单"))
                                    .getResponse()
                                    .getStatus())
                    .isEqualTo(409);
            db.update(
                    "UPDATE repairs SET due_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 HOUR) WHERE"
                        + " id=#{p.id}",
                    "id",
                    id);
            ok(postAs(admin, "/operations/alerts/refresh", Map.of()));
            ok(postAs(admin, "/operations/alerts/refresh", Map.of()));
            long alert =
                    ((Number)
                                    db.one(
                                                    "SELECT id FROM operation_alerts WHERE"
                                                        + " alert_key=#{p.key}",
                                                    "key",
                                                    "repair:" + id)
                                            .get("id"))
                            .longValue();
            ok(
                    postAs(
                            admin,
                            "/operations/alerts/" + alert + "/close",
                            Map.of("result", "已联系值班外协人员，并人工跟进")));
            ok(postAs(admin, "/operations/alerts/" + alert + "/close", Map.of("result", "重复关闭")));
            assertThat(
                            db.one(
                                            "SELECT result FROM operation_alerts WHERE id=#{p.id}",
                                            "id",
                                            alert)
                                    .get("result"))
                    .isEqualTo("已联系值班外协人员，并人工跟进");
        } finally {
            db.update("DELETE FROM staff_duty WHERE user_id=#{p.id}", "id", staff);
        }
    }
}
