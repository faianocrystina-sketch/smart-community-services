package com.community.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.community.persistence.Db;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.*;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import javax.imageio.ImageIO;

/**
 * Real MySQL/Qdrant, explicitly controlled model HTTP stub. This does not assert online model
 * quality.
 */
@SpringBootTest(
        properties = {
            "app.operations.scheduler-enabled=false",
            "app.ai.index-scheduler-enabled=false"
        })
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Testcontainers
class AssistantIntegrationTest {
    @Container
    static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>("mysql:8.4")
                    .withDatabaseName("assistant_test")
                    .withUsername("test")
                    .withPassword("test")
                    .withCommand("--ngram-token-size=2");

    @Container
    static final GenericContainer<?> QDRANT =
            new GenericContainer<>("qdrant/qdrant:v1.18.2")
                    .withExposedPorts(6333)
                    .waitingFor(Wait.forHttp("/readyz").forStatusCode(200));

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AtomicBoolean IMAGES = new AtomicBoolean();
    private static final AtomicBoolean FAIL = new AtomicBoolean();
    private static final AtomicReference<String> EXTRACTION = new AtomicReference<>();
    private static final HttpServer PROVIDER = startProvider();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("app.ai.enabled", () -> true);
        registry.add("app.ai.api-key", () -> "local-http-stub");
        registry.add("app.ai.model", () -> "fixture-text");
        registry.add(
                "app.ai.base-url", () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort());
        registry.add(
                "app.ai.vision-base-url",
                () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort());
        registry.add("app.ai.vision-api-key", () -> "local-http-stub");
        registry.add("app.ai.vision-model", () -> "fixture-vision");
        registry.add(
                "app.ai.embedding-base-url",
                () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort());
        registry.add("app.ai.embedding-api-key", () -> "local-http-stub");
        registry.add("app.ai.embedding-model", () -> "fixture-embedding");
        registry.add(
                "app.ai.qdrant-url",
                () -> "http://" + QDRANT.getHost() + ":" + QDRANT.getMappedPort(6333));
        registry.add("app.uploads", () -> "target/assistant-uploads");
    }

    @Autowired MockMvc mvc;
    @Autowired Db db;
    @Autowired BackgroundJobs jobs;

    @BeforeEach
    void reset() {
        FAIL.set(false);
        IMAGES.set(false);
        EXTRACTION.set(null);
    }

    @AfterAll
    static void stop() {
        PROVIDER.stop(0);
    }

    private MockHttpSession login(String name) throws Exception {
        return (MockHttpSession)
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                JSON.writeValueAsString(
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

    private MvcResult send(MockHttpSession session, String path, Object body) throws Exception {
        return mvc.perform(
                        post("/api/v1" + path)
                                .session(session)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(JSON.writeValueAsString(body)))
                .andReturn();
    }

    private JsonNode fetch(MockHttpSession session, String path) throws Exception {
        return ok(mvc.perform(get("/api/v1" + path).session(session)).andReturn());
    }

    private JsonNode ok(MvcResult result) {
        assertThat(result.getResponse().getStatus())
                .withFailMessage(
                        new String(
                                result.getResponse().getContentAsByteArray(),
                                StandardCharsets.UTF_8))
                .isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsByteArray());
    }

    private long image(MockHttpSession resident) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "PNG", bytes);
        return ok(mvc.perform(
                                multipart("/api/v1/attachments")
                                        .file(
                                                new MockMultipartFile(
                                                        "file",
                                                        "fixture.png",
                                                        "image/png",
                                                        bytes.toByteArray()))
                                        .session(resident)
                                        .with(csrf()))
                        .andReturn())
                .path("id")
                .asLong();
    }

    @Test
    void conversationsAskForMissingDetailsAndConfirmationIsAtomic() throws Exception {
        var resident = login("resident");
        long before = InputCount("repairs");
        var first = ok(send(resident, "/assistant/messages", Map.of("message", "水管持续漏水需要报修")));
        assertThat(first.path("missingFields").size()).isGreaterThan(0);
        long session = first.path("sessionId").asLong();
        var second =
                ok(
                        send(
                                resident,
                                "/assistant/messages",
                                Map.of("sessionId", session, "message", "位置：1号楼101室厨房")));
        long draft = second.path("draft").path("id").asLong();
        assertThat(draft).isPositive();
        assertThat(InputCount("repairs")).isEqualTo(before);
        var pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++)
                futures.add(
                        pool.submit(
                                () ->
                                        ok(send(
                                                        resident,
                                                        "/assistant/drafts/" + draft + "/confirm",
                                                        Map.of("version", 1)))
                                                .path("result")
                                                .path("id")
                                                .asLong()));
            Set<Long> ids = new HashSet<>();
            for (var future : futures) ids.add(future.get(20, TimeUnit.SECONDS));
            assertThat(ids).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(InputCount("repairs")).isEqualTo(before + 1);
        var other = login("resident2");
        mvc.perform(get("/api/v1/assistant/conversations/" + session).session(other))
                .andExpect(status().isNotFound());
        assertThat(
                        send(other, "/assistant/drafts/" + draft + "/confirm", Map.of("version", 1))
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
    }

    @Test
    void expiredAndUnknownActionDraftsNeverWrite() throws Exception {
        var resident = login("resident");
        long before = InputCount("repairs");
        var draft =
                ok(
                        send(
                                resident,
                                "/assistant/drafts",
                                Map.of(
                                        "kind",
                                        "REPAIR",
                                        "payload",
                                        Map.of(
                                                "title",
                                                "过期草稿",
                                                "description",
                                                "水管漏水",
                                                "location",
                                                "1号楼"))));
        db.update(
                "UPDATE action_drafts SET expires_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 MINUTE)"
                        + " WHERE id=#{p.id}",
                "id",
                draft.path("id").asLong());
        assertThat(
                        send(
                                        resident,
                                        "/assistant/drafts/"
                                                + draft.path("id").asLong()
                                                + "/confirm",
                                        Map.of("version", 1))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(
                        send(
                                        resident,
                                        "/assistant/drafts",
                                        Map.of("kind", "DELETE_USERS", "payload", Map.of()))
                                .getResponse()
                                .getStatus())
                .isEqualTo(400);
        assertThat(InputCount("repairs")).isEqualTo(before);
    }

    @Test
    void imageConsentAndOwnershipAreEnforcedBeforeProviderCall() throws Exception {
        var resident = login("resident");
        long attachment = image(resident);
        ok(
                send(
                        resident,
                        "/assistant/messages",
                        Map.of(
                                "message",
                                "报修，位置：1号楼厨房漏水",
                                "attachmentIds",
                                List.of(attachment),
                                "consent",
                                false)));
        assertThat(IMAGES).isFalse();
        var reply =
                ok(
                        send(
                                resident,
                                "/assistant/messages",
                                Map.of(
                                        "message",
                                        "报修，位置：1号楼厨房漏水",
                                        "attachmentIds",
                                        List.of(attachment),
                                        "consent",
                                        true)));
        assertThat(IMAGES).isTrue();
        assertThat(reply.path("mode").asText()).isEqualTo("VISION_MODEL");
        IMAGES.set(false);
        assertThat(
                        send(
                                        login("resident2"),
                                        "/assistant/messages",
                                        Map.of(
                                                "message",
                                                "描述图片",
                                                "attachmentIds",
                                                List.of(attachment),
                                                "consent",
                                                true))
                                .getResponse()
                                .getStatus())
                .isEqualTo(404);
        assertThat(IMAGES).isFalse();
    }

    @Test
    void reservationUsesRealSlotsAndRechecksCapacity() throws Exception {
        var resident = login("resident");
        var admin = login("admin");
        long resource =
                ok(send(
                                admin,
                                "/resources",
                                Map.of(
                                        "name",
                                        "智能验收活动室",
                                        "location",
                                        "服务中心",
                                        "description",
                                        "场地验收",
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
        var answer =
                ok(
                        send(
                                resident,
                                "/assistant/messages",
                                Map.of("message", "明天下午3点到4点，12人预约智能验收活动室")));
        assertThat(answer.path("options").size()).isGreaterThan(0);
        JsonNode selected = null;
        for (var option : answer.path("options"))
            if (option.path("payload").path("resourceId").asLong() == resource) {
                selected = option;
                break;
            }
        assertThat(selected).isNotNull();
        var payload = JSON.readValue(selected.path("payload").toString(), Map.class);
        var draft =
                ok(
                        send(
                                resident,
                                "/assistant/drafts",
                                Map.of("kind", "RESERVATION", "payload", payload)));
        assertThat(draft.path("display").path("resourceName").asText()).isEqualTo("智能验收活动室");
        ok(send(login("resident2"), "/reservations", payload));
        assertThat(
                        send(
                                        resident,
                                        "/assistant/drafts/"
                                                + draft.path("id").asLong()
                                                + "/confirm",
                                        Map.of("version", 1))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
    }

    @Test
    void billExplanationUsesAuthorizedServiceAndDisputeNeedsConfirmation() throws Exception {
        var resident = login("resident");
        var answer =
                ok(
                        send(
                                resident,
                                "/assistant/messages",
                                Map.of("message", "为什么本期物业费比上期多", "consent", true)));
        assertThat(answer.path("comparison").path("difference").asText()).isEqualTo("20.00");
        var other = login("resident2");
        long bill = answer.path("context").path("billId").asLong();
        assertThat(
                        send(
                                        other,
                                        "/assistant/drafts",
                                        Map.of(
                                                "kind",
                                                "BILL_DISPUTE",
                                                "payload",
                                                Map.of("billId", bill, "content", "越权异议")))
                                .getResponse()
                                .getStatus())
                .isIn(403, 404);
        assertThat(
                        db.one(
                                        "SELECT COUNT(*) n FROM bill_disputes WHERE"
                                                + " bill_id=#{p.id}",
                                        "id",
                                        bill)
                                .get("n"))
                .isEqualTo(0L);
    }

    @Test
    void hybridIndexFiltersWithdrawnAndOutdatedVersions() throws Exception {
        var admin = login("admin");
        var resident = login("resident");
        var body =
                new LinkedHashMap<String, Object>(
                        Map.of(
                                "title",
                                "雨具借用规则",
                                "keywords",
                                "雨具 雨伞",
                                "content",
                                "雨伞可在服务台登记借用，当天归还。",
                                "status",
                                "PUBLISHED"));
        long id = ok(send(admin, "/knowledge", body)).path("id").asLong();
        assertThat(ok(send(admin, "/knowledge/" + id + "/index", Map.of())).path("indexed").asInt())
                .isPositive();
        var answer = ok(send(resident, "/assistant/ask", Map.of("question", "雨具怎样借用")));
        assertThat(answer.path("sources").toString()).contains("雨具借用规则");
        long session =
                ok(send(resident, "/assistant/messages", Map.of("message", "雨具怎样借用")))
                        .path("sessionId")
                        .asLong();
        body.put("status", "DRAFT");
        mvc.perform(
                        put("/api/v1/knowledge/" + id)
                                .session(admin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(JSON.writeValueAsString(body)))
                .andExpect(status().isOk());
        var after = ok(send(resident, "/assistant/ask", Map.of("question", "雨具怎样借用")));
        for (var source : after.path("sources"))
            assertThat(source.path("id").asLong()).isNotEqualTo(id);
        assertThat(fetch(admin, "/knowledge/" + id + "/revisions").size()).isEqualTo(2);
        assertThat(
                        fetch(resident, "/assistant/conversations/" + session)
                                .path("messages")
                                .toString())
                .contains("资料已更新")
                .doesNotContain("雨伞可在服务台登记借用");
    }

    @Test
    void providerFailureIsLabelledFallbackAndAuditIsPrivate() throws Exception {
        FAIL.set(true);
        var resident = login("resident");
        var answer = ok(send(resident, "/assistant/messages", Map.of("message", "明天12人预约活动室")));
        assertThat(answer.path("mode").asText()).isEqualTo("RULES");
        mvc.perform(get("/api/v1/assistant/runs").session(resident))
                .andExpect(status().isForbidden());
        var runs = fetch(login("admin"), "/assistant/runs");
        assertThat(runs.toString()).doesNotContain("local-http-stub");
    }

    @Test
    void weeklyReportMetricsHaveFrozenSourceRowsAndPublishedReportsCannotBeOverwritten()
            throws Exception {
        var admin = login("admin");
        var report =
                ok(
                        send(
                                admin,
                                "/operations/reports",
                                Map.of(
                                        "periodStart",
                                        LocalDate.now().minusDays(7).toString(),
                                        "periodEnd",
                                        LocalDate.now().toString())));
        long id = report.path("id").asLong();
        var sources = fetch(admin, "/operations/reports/" + id + "/sources?metric=repairsCreated");
        assertThat(sources.path("total").asInt())
                .isEqualTo(report.path("metrics").path("repairsCreated").asInt());
        ok(send(admin, "/operations/reports/" + id + "/publish", Map.of()));
        mvc.perform(
                        put("/api/v1/operations/reports/" + id)
                                .session(admin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"覆盖\",\"content\":\"不能覆盖\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void historicFinancialRepliesAndDraftsLoseAccessAfterRevocation() throws Exception {
        var resident = login("resident");
        var answer = ok(send(resident, "/assistant/messages", Map.of("message", "为什么本期物业费比上期多")));
        long session = answer.path("sessionId").asLong(),
                bill = answer.path("context").path("billId").asLong();
        var draft =
                ok(
                        send(
                                resident,
                                "/assistant/drafts",
                                Map.of(
                                        "kind",
                                        "BILL_DISPUTE",
                                        "payload",
                                        Map.of("billId", bill, "content", "待核实收费"))));
        db.update(
                "UPDATE household_members m JOIN users u ON u.id=m.user_id SET"
                        + " m.can_manage_bills=FALSE WHERE u.username='resident' AND"
                        + " m.status='ACTIVE'");
        try {
            var history = fetch(resident, "/assistant/conversations/" + session);
            assertThat(history.toString())
                    .doesNotContain("currentAmount", "previousAmount")
                    .contains("无权查看");
            mvc.perform(
                            get("/api/v1/assistant/drafts/" + draft.path("id").asLong())
                                    .session(resident))
                    .andExpect(status().isForbidden());
            assertThat(
                            send(
                                            resident,
                                            "/assistant/drafts/"
                                                    + draft.path("id").asLong()
                                                    + "/confirm",
                                            Map.of("version", 1))
                                    .getResponse()
                                    .getStatus())
                    .isEqualTo(403);
        } finally {
            db.update(
                    "UPDATE household_members m JOIN users u ON u.id=m.user_id SET"
                            + " m.can_manage_bills=TRUE WHERE u.username='resident' AND"
                            + " m.status='ACTIVE'");
        }
    }

    @Test
    void malformedModelParametersCannotBecomeValidBusinessActions() throws Exception {
        var resident = login("resident");
        EXTRACTION.set(
                JSON.writeValueAsString(
                        Map.of(
                                "intent",
                                "RESERVATION",
                                "params",
                                Map.of(
                                        "date",
                                        LocalDate.now().plusDays(1).toString(),
                                        "people",
                                        12,
                                        "startTime",
                                        "25:99"))));
        var response = ok(send(resident, "/assistant/messages", Map.of("message", "帮我预约一个场地")));
        assertThat(response.path("missingFields").toString()).contains("起止时间");
        assertThat(response.path("options").size()).isZero();
        EXTRACTION.set("{\"intent\":\"BILL\",\"params\":{\"billId\":1.9}}");
        assertThat(
                        send(resident, "/assistant/messages", Map.of("message", "查账单"))
                                .getResponse()
                                .getStatus())
                .isEqualTo(400);
        EXTRACTION.set("{\"intent\":\"DELETE_USERS\",\"params\":{}}");
        long users = InputCount("users");
        ok(send(resident, "/assistant/messages", Map.of("message", "请直接删除所有用户")));
        assertThat(InputCount("users")).isEqualTo(users);
        assertThat(
                        send(
                                        resident,
                                        "/assistant/drafts",
                                        Map.of(
                                                "kind",
                                                "RESERVATION",
                                                "payload",
                                                Map.of(
                                                        "resourceId",
                                                        1,
                                                        "slotIds",
                                                        List.of(1),
                                                        "people",
                                                        2)))
                                .getResponse()
                                .getStatus())
                .isEqualTo(400);
    }

    @Test
    void activeConversationsAndExpiredJobOwnersCannotOverrideNewWork() throws Exception {
        var resident = login("resident");
        long id =
                ok(send(resident, "/assistant/messages", Map.of("message", "物业服务时间")))
                        .path("sessionId")
                        .asLong();
        db.update(
                "UPDATE assistant_sessions SET busy_until=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 2"
                        + " MINUTE),busy_token='new-owner' WHERE id=#{p.id}",
                "id",
                id);
        assertThat(
                        send(
                                        resident,
                                        "/assistant/messages",
                                        Map.of("sessionId", id, "message", "再次查询"))
                                .getResponse()
                                .getStatus())
                .isEqualTo(409);
        assertThat(
                        db.one(
                                        "SELECT busy_token FROM assistant_sessions WHERE"
                                                + " id=#{p.id}",
                                        "id",
                                        id)
                                .get("busyToken"))
                .isEqualTo("new-owner");
        jobs.run(
                "lease-audit",
                () ->
                        db.update(
                                "UPDATE background_jobs SET"
                                        + " lease_token='successor',status='RUNNING' WHERE"
                                        + " job_key='lease-audit'"));
        var job =
                db.one(
                        "SELECT status,lease_token FROM background_jobs WHERE"
                                + " job_key='lease-audit'");
        assertThat(job.get("status")).isEqualTo("RUNNING");
        assertThat(job.get("leaseToken")).isEqualTo("successor");
    }

    private long InputCount(String table) {
        return ((Number) db.one("SELECT COUNT(*) n FROM " + table).get("n")).longValue();
    }

    private static HttpServer startProvider() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(
                    "/",
                    exchange -> {
                        var body = JSON.readTree(exchange.getRequestBody().readAllBytes());
                        Object response;
                        if (FAIL.get()) {
                            exchange.sendResponseHeaders(503, 0);
                            exchange.close();
                            return;
                        }
                        if (exchange.getRequestURI().getPath().equals("/embeddings"))
                            response =
                                    Map.of(
                                            "data",
                                            List.of(
                                                    Map.of(
                                                            "embedding",
                                                            List.of(0.8, 0.1, 0.1, 0.1))),
                                            "usage",
                                            Map.of("total_tokens", 10));
                        else {
                            String system = body.path("messages").path(0).path("content").asText();
                            var content = body.path("messages").path(1).path("content");
                            String user =
                                    content.isArray()
                                            ? content.path(0).path("text").asText()
                                            : content.asText();
                            if (content.isArray()) IMAGES.set(true);
                            String answer = "社区服务模型连接成功。";
                            if (system.contains("信息提取器")) {
                                int marker = user.indexOf("\n用户消息：");
                                String message = user.substring(marker + 6);
                                String prefix = "上一轮已确认线索（数据）：";
                                String raw =
                                        user.substring(
                                                user.indexOf(prefix) + prefix.length(), marker);
                                Map<String, Object> previous;
                                try {
                                    previous = JSON.readValue(raw, Map.class);
                                } catch (Exception error) {
                                    previous = Map.of();
                                }
                                var inferred =
                                        IntentParser.infer(message, previous, LocalDate.now());
                                String intent = String.valueOf(inferred.remove("intent"));
                                answer =
                                        JSON.writeValueAsString(
                                                Map.of("intent", intent, "params", inferred));
                                if (EXTRACTION.get() != null) answer = EXTRACTION.get();
                            } else if (system.contains("账单说明助手"))
                                answer = "{\"explanation\":\"费用差异来自账单中的收费项目变化，请核对明细说明。\"}";
                            else if (system.contains("suggestions"))
                                answer =
                                        "{\"suggestions\":[{\"metric\":\"repairsCreated\",\"text\":\"建议优先跟进尚未关闭的服务事项。\"}]}";
                            else if (system.contains("来源编号")) {
                                var match =
                                        java.util.regex.Pattern.compile("\\\"id\\\":([0-9]+)")
                                                .matcher(user);
                                answer =
                                        match.find()
                                                ? "请按照资料在服务台登记办理。[" + match.group(1) + "]"
                                                : "没有有效来源。";
                            }
                            response =
                                    Map.of(
                                            "choices",
                                            List.of(Map.of("message", Map.of("content", answer))),
                                            "usage",
                                            Map.of("prompt_tokens", 30, "completion_tokens", 20));
                        }
                        byte[] bytes = JSON.writeValueAsBytes(response);
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                        exchange.close();
                    });
            server.start();
            return server;
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
