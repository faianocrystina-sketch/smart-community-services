package com.community.billing;

import com.community.persistence.Db;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Testcontainers
class HouseholdBillingIntegrationTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
        .withDatabaseName("household_billing_test").withUsername("test").withPassword("test")
        .withCommand("--ngram-token-size=2", "--skip-log-bin");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("app.uploads", () -> "target/billing-test-uploads");
    }

    @Autowired MockMvc mvc;
    @Autowired Db db;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void permissionsAndHouseOwnershipAreCheckedByBackend() throws Exception {
        var staff = login("staff");
        var finance = login("finance");
        var admin = login("admin");
        var owner = login("resident");
        var other = login("resident2");
        assertThat(ok(getAs(staff, "/auth/me")).path("permissions").toString()).contains("INSPECTION").doesNotContain("DISPATCH");
        assertStatus(getAs(staff, "/bills"), 403);
        assertStatus(getAs(staff, "/billing/payments"), 403);
        assertStatus(getAs(staff, "/staff"), 403);
        assertThat(ok(getAs(finance, "/auth/me")).path("permissions").toString()).isEqualTo("[\"FINANCE\"]");
        assertThat(ok(getAs(owner, "/auth/me")).path("canManageBills").asBoolean()).isTrue();
        long bill = createBill(finance, 1, "100.00");
        ok(getAs(owner, "/bills/" + bill));
        assertStatus(getAs(other, "/bills/" + bill), 403);
        assertStatus(postAs(other, "/bills/" + bill + "/disputes", Map.of("content", "越权异议")), 403);
        assertStatus(getAs(other, "/bills?houseId=1"), 403);
        assertStatus(getAs(owner, "/bills?size=101"), 400);
        var page = ok(getAs(admin, "/bills?size=1&page=1"));
        assertThat(page.path("items").size()).isEqualTo(1);
        assertThat(page.path("total").asInt()).isGreaterThan(1);
        var created = ok(postAs(admin, "/staff", Map.of("username", unique("staff"), "password", "Community123!", "displayName", "默认维修岗位", "phone", "", "skills", List.of("OTHER"))));
        assertThat(created.path("permissions").toString()).isEqualTo("[\"INSPECTION\"]");
    }

    @Test
    void invitationsNeedReviewAndBillPermissionExpiresImmediately() throws Exception {
        String name = register();
        var person = login(name);
        var admin = login("admin");
        var owner = login("resident");
        long bill = createBill(admin, 1, "20.00");
        long invite = ok(postAs(owner, "/households/invitations", Map.of("username", name, "identity", "FAMILY"))).path("id").asLong();
        long member = ok(postAs(person, "/households/invitations/" + invite + "/respond", Map.of("accept", true))).path("memberId").asLong();
        assertThat(ok(getAs(person, "/auth/me")).path("houseId").isNull()).isTrue();
        assertStatus(getAs(person, "/bills/" + bill), 403);
        ok(postAs(admin, "/households/members/" + member + "/review", Map.of("approved", true, "reason", "审核家庭成员", "canManageBills", false)));
        assertThat(ok(getAs(person, "/auth/me")).path("householdIdentity").asText()).isEqualTo("FAMILY");
        assertStatus(getAs(person, "/bills/" + bill), 403);
        ok(putAs(admin, "/households/members/" + member, Map.of("identity", "FAMILY", "canManageBills", true, "reason", "指定账单管理", "expiresAt", LocalDateTime.now().plusDays(1).withNano(0).toString())));
        ok(getAs(person, "/bills/" + bill));
        db.update("UPDATE household_members SET expires_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 SECOND) WHERE id=#{p.id}", "id", member);
        assertStatus(getAs(person, "/bills/" + bill), 403);
        assertThat(ok(getAs(person, "/auth/me")).path("houseId").isNull()).isTrue();
        var next = ok(postAs(person, "/households/applications", Map.of("houseId", 4, "identity", "TENANT")));
        assertThat(db.one("SELECT status FROM household_members WHERE id=#{p.id}", "id", member).get("status")).isEqualTo("EXPIRED");
        long nextId = next.path("id").asLong();
        ok(postAs(admin, "/households/members/" + nextId + "/review", Map.of("approved", true, "canManageBills", true)));
        ok(postAs(person, "/households/members/" + nextId + "/leave", Map.of("reason", "租约结束")));
        ok(postAs(person, "/households/members/" + nextId + "/leave", Map.of("reason", "重复请求")));
        assertStatus(getAs(person, "/bills"), 403);
        assertThat(ok(getAs(person, "/households/members/" + nextId + "/history")).size()).isEqualTo(3);
        assertStatus(getAs(login("resident"), "/households/members/" + nextId + "/history"), 403);
    }

    @Test
    void competingLegacyAndHouseholdApplicationsKeepOnePendingRequest() throws Exception {
        String name = register();
        var first = login(name);
        var second = login(name);
        var results = race(
            () -> postAs(first, "/households/applications", Map.of("houseId", 1, "identity", "TENANT")),
            () -> postAs(second, "/bindings", Map.of("houseId", 4)));
        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        var user = db.one("SELECT id FROM users WHERE username=#{p.name}", "name", name);
        long count = ((Number) db.one("SELECT (SELECT COUNT(*) FROM household_members WHERE user_id=#{p.user} AND status='PENDING')+(SELECT COUNT(*) FROM bindings WHERE user_id=#{p.user} AND status='PENDING') total", "user", user.get("id")).get("total")).longValue();
        assertThat(count).isEqualTo(1);
    }

    @Test
    void previewUsesExactDecimalsRejectsChangedRulesAndPreventsDuplicatePublication() throws Exception {
        var finance = login("finance");
        long rule = rule(finance, "0.10", "3.000");
        var body = previewBody(1, rule);
        var a = ok(postAs(finance, "/billing/batches/preview", body));
        var b = ok(postAs(finance, "/billing/batches/preview", body));
        assertThat(a.path("totalAmount").asText()).isEqualTo("0.30");
        var results = race(
            () -> postAs(login("finance"), "/billing/batches/" + a.path("id").asLong() + "/publish", Map.of()),
            () -> postAs(login("admin"), "/billing/batches/" + b.path("id").asLong() + "/publish", Map.of()));
        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        JsonNode winner = results.stream().filter(r -> r.getResponse().getStatus() == 200).map(this::ok).findFirst().orElseThrow();
        var repeat = ok(postAs(finance, "/billing/batches/" + winner.path("id").asLong() + "/publish", Map.of()));
        assertThat(repeat.path("bills").size()).isEqualTo(1);
        assertThat(repeat.path("bills").get(0).path("totalAmount").asText()).isEqualTo("0.30");
        var duplicates = ok(postAs(finance, "/billing/batches/preview", body));
        assertThat(duplicates.path("duplicateItemCount").asInt()).isEqualTo(1);
        assertThat(duplicates.path("newItemCount").asInt()).isZero();
        assertStatus(postAs(finance, "/billing/batches/" + duplicates.path("id").asLong() + "/publish", Map.of()), 409);

        long staleRule = rule(finance, "1.00", "2.000");
        var stale = ok(postAs(finance, "/billing/batches/preview", previewBody(4, staleRule)));
        var existing = db.one("SELECT code FROM fee_rules WHERE id=#{p.id}", "id", staleRule);
        ok(putAs(finance, "/billing/rules/" + staleRule, ruleBody((String) existing.get("code"), "1.01", "2.000")));
        assertStatus(postAs(finance, "/billing/batches/" + stale.path("id").asLong() + "/publish", Map.of()), 409);
        assertStatus(postAs(finance, "/billing/rules", ruleBody(unique("BAD"), "0.001", "1.000")), 400);
    }

    @Test
    void disputesBlockFinancialChangesAndOriginalItemsRemainImmutable() throws Exception {
        var finance = login("finance");
        var admin = login("admin");
        var resident = login("resident");
        long bill = createBill(finance, 1, "100.00");
        long payment = payment(finance, bill, "100.00");
        long dispute = ok(postAs(resident, "/bills/" + bill + "/disputes", Map.of("content", "请核对本期金额依据"))).path("id").asLong();
        assertStatus(postAs(resident, "/bills/" + bill + "/disputes", Map.of("content", "重复提交")), 409);
        assertStatus(postAs(finance, "/bills/" + bill + "/adjustments", Map.of("amount", "-10.00", "reason", "核查更正")), 409);
        assertStatus(postAs(admin, "/billing/payments/" + payment + "/review", Map.of("approved", true)), 409);
        ok(postAs(finance, "/billing/disputes/" + dispute + "/reply", Map.of("reply", "已核对，减免重复计算部分 10 元")));
        assertStatus(postAs(finance, "/billing/disputes/" + dispute + "/reply", Map.of("reply", "覆盖回复")), 409);
        var adjusted = ok(postAs(finance, "/bills/" + bill + "/adjustments", Map.of("amount", "-10.00", "reason", "依据审核结果更正")));
        assertThat(adjusted.path("originalAmount").asText()).isEqualTo("100.00");
        assertThat(adjusted.path("totalAmount").asText()).isEqualTo("90.00");
        assertThat(adjusted.path("items").get(0).path("amount").asText()).isEqualTo("100.00");
        assertThat(adjusted.path("adjustments").get(0).path("amount").asText()).isEqualTo("-10.00");
        assertStatus(postAs(admin, "/billing/payments/" + payment + "/review", Map.of("approved", true)), 409);
        ok(postAs(admin, "/billing/payments/" + payment + "/review", Map.of("approved", false, "reason", "金额调整，重新登记")));
    }

    @Test
    void offlineReceiptReviewIsSeparatedIdempotentAndReversalPreservesHistory() throws Exception {
        var finance = login("finance");
        var admin = login("admin");
        long bill = createBill(finance, 1, "80.00");
        String reference = unique("RECEIPT");
        var receipt = ok(postAs(finance, "/bills/" + bill + "/payments", paymentBody(reference, "80.00")));
        long id = receipt.path("id").asLong();
        assertStatus(postAs(finance, "/billing/payments/" + id + "/review", Map.of("approved", true)), 403);
        assertStatus(postAs(admin, "/bills/" + bill + "/payments", paymentBody(reference, "80.00")), 409);
        var results = race(
            () -> postAs(login("admin"), "/billing/payments/" + id + "/review", Map.of("approved", true)),
            () -> postAs(login("admin"), "/billing/payments/" + id + "/review", Map.of("approved", true)));
        results.forEach(result -> assertThat(ok(result).path("status").asText()).isEqualTo("APPROVED"));
        var settled = ok(getAs(finance, "/bills/" + bill));
        assertThat(settled.path("paidAmount").asText()).isEqualTo("80.00");
        assertThat(settled.path("status").asText()).isEqualTo("SETTLED");
        assertStatus(postAs(finance, "/bills/" + bill + "/adjustments", Map.of("amount", "-1.00", "reason", "须先冲正")), 409);
        for (int attempt = 0; attempt < 2; attempt++) ok(postAs(admin, "/bills/" + bill + "/reversals", Map.of("paymentId", id, "reason", "凭据核查更正")));
        var reversed = ok(getAs(finance, "/bills/" + bill));
        assertThat(reversed.path("paidAmount").asText()).isEqualTo("0.00");
        assertThat(reversed.path("payments").get(0).path("status").asText()).isEqualTo("REVERSED");
        assertThat(reversed.path("payments").get(0).path("reviewedBy").isNull()).isFalse();
        assertThat(reversed.path("adjustments").size()).isEqualTo(1);
        ok(postAs(finance, "/bills/" + bill + "/adjustments", Map.of("amount", "-1.00", "reason", "冲正后更正金额")));
        assertStatus(postAs(admin, "/billing/payments/" + id + "/review", Map.of("approved", true)), 409);
    }

    @Test
    void concurrentDifferentReceiptsCannotOverpayBill() throws Exception {
        var finance = login("finance");
        long bill = createBill(finance, 1, "50.00");
        long first = payment(finance, bill, "50.00");
        long second = payment(finance, bill, "50.00");
        var results = race(
            () -> postAs(login("admin"), "/billing/payments/" + first + "/review", Map.of("approved", true)),
            () -> postAs(login("admin"), "/billing/payments/" + second + "/review", Map.of("approved", true)));
        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        assertThat(ok(getAs(finance, "/bills/" + bill)).path("paidAmount").asText()).isEqualTo("50.00");
        assertThat(db.list("SELECT id FROM payment_records WHERE bill_id=#{p.bill} AND status='APPROVED'", "bill", bill)).hasSize(1);
    }

    @Test
    void adjustmentAndReceiptReviewSerializeWithoutChangingOriginalAmount() throws Exception {
        var finance = login("finance");
        long bill = createBill(finance, 1, "100.00");
        long payment = payment(finance, bill, "100.00");
        var results = race(
            () -> postAs(login("finance"), "/bills/" + bill + "/adjustments", Map.of("amount", "-10.00", "reason", "并发核对调整")),
            () -> postAs(login("admin"), "/billing/payments/" + payment + "/review", Map.of("approved", true)));
        assertThat(results.stream().map(r -> r.getResponse().getStatus())).containsExactlyInAnyOrder(200, 409);
        var actual = ok(getAs(finance, "/bills/" + bill));
        assertThat(actual.path("originalAmount").asText()).isEqualTo("100.00");
        assertThat(new BigDecimal(actual.path("paidAmount").asText())).isLessThanOrEqualTo(new BigDecimal(actual.path("totalAmount").asText()));
        if (actual.path("status").asText().equals("SETTLED")) {
            assertThat(actual.path("totalAmount").asText()).isEqualTo("100.00");
            assertThat(actual.path("adjustments").size()).isZero();
        } else {
            assertThat(actual.path("totalAmount").asText()).isEqualTo("90.00");
            assertThat(actual.path("paidAmount").asText()).isEqualTo("0.00");
        }
    }

    @Test
    void concurrentSameBatchPublicationReturnsTheCommittedBillOnce() throws Exception {
        var finance = login("finance");
        long rule = rule(finance, "1.00", "1.005");
        long batch = ok(postAs(finance, "/billing/batches/preview", previewBody(1, rule))).path("id").asLong();
        var results = race(
            () -> postAs(login("finance"), "/billing/batches/" + batch + "/publish", Map.of()),
            () -> postAs(login("admin"), "/billing/batches/" + batch + "/publish", Map.of()));
        for (var result : results) {
            var published = ok(result);
            assertThat(published.path("status").asText()).isEqualTo("PUBLISHED");
            assertThat(published.path("bills").size()).isEqualTo(1);
            assertThat(published.path("bills").get(0).path("totalAmount").asText()).isEqualTo("1.01");
        }
        assertThat(db.list("SELECT id FROM bill_items WHERE rule_id=#{p.rule}", "rule", rule)).hasSize(1);
        assertStatus(postAs(finance, "/billing/rules", ruleBody(unique("BIG"), "1e999999999", "1.000")), 400);
    }

    @Test
    void billComparisonUsesDatabaseAmountsAndIncludesAdjustments() throws Exception {
        var finance = login("finance");
        long previous = createBill(finance, 1, "10.01");
        long current = createBill(finance, 1, "12.03");
        ok(postAs(finance, "/bills/" + current + "/adjustments", Map.of("amount", "-0.02", "reason", "舍入核对")));
        var result = ok(getAs(login("resident"), "/bills/" + current + "/compare?previousBillId=" + previous));
        assertThat(result.path("difference").asText()).isEqualTo("2.00");
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode item : result.path("items")) sum = sum.add(new BigDecimal(item.path("difference").asText()));
        assertThat(sum).isEqualByComparingTo("2.00");
        long other = createBill(finance, 4, "12.00");
        assertStatus(getAs(login("resident"), "/bills/" + current + "/compare?previousBillId=" + other), 403);
    }

    private String register() throws Exception {
        String username = unique("resident");
        ok(postAs(new MockHttpSession(), "/auth/register", Map.of("username", username, "password", "Community123!", "displayName", "家庭授权测试", "phone", "")));
        return username;
    }

    private long createBill(MockHttpSession session, long house, String amount) throws Exception {
        long rule = rule(session, amount, "1.000");
        long batch = ok(postAs(session, "/billing/batches/preview", previewBody(house, rule))).path("id").asLong();
        return ok(postAs(session, "/billing/batches/" + batch + "/publish", Map.of())).path("bills").get(0).path("id").asLong();
    }

    private long rule(MockHttpSession session, String price, String quantity) throws Exception {
        return ok(postAs(session, "/billing/rules", ruleBody(unique("FEE"), price, quantity))).path("id").asLong();
    }

    private Map<String, Object> ruleBody(String code, String price, String quantity) {
        return Map.of("code", code, "name", "测试费用", "unit", "份", "unitPrice", price, "quantity", quantity, "description", "仅用于自动化测试的收费依据", "status", "APPROVED");
    }

    private Map<String, Object> previewBody(long house, long rule) {
        return Map.of("period", "2030-01", "dueDate", "2030-01-31", "houseIds", List.of(house), "ruleIds", List.of(rule));
    }

    private long payment(MockHttpSession session, long bill, String amount) throws Exception {
        return ok(postAs(session, "/bills/" + bill + "/payments", paymentBody(unique("RECEIPT"), amount))).path("id").asLong();
    }

    private Map<String, Object> paymentBody(String reference, String amount) {
        return Map.of("reference", reference, "amount", amount, "method", "CASH", "receivedAt", LocalDateTime.now().minusMinutes(1).withNano(0).toString(), "note", "虚构线下登记测试");
    }

    private MockHttpSession login(String username) throws Exception {
        var result = postAs(new MockHttpSession(), "/auth/login", Map.of("username", username, "password", "Community123!"));
        ok(result);
        return (MockHttpSession) result.getRequest().getSession();
    }

    private MvcResult getAs(MockHttpSession session, String path) throws Exception {
        return mvc.perform(get("/api/v1" + path).session(session)).andReturn();
    }

    private MvcResult postAs(MockHttpSession session, String path, Object body) throws Exception {
        return mvc.perform(post("/api/v1" + path).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
    }

    private MvcResult putAs(MockHttpSession session, String path, Object body) throws Exception {
        return mvc.perform(put("/api/v1" + path).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
    }

    private JsonNode ok(MvcResult result) {
        assertStatus(result, 200);
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private void assertStatus(MvcResult result, int expected) {
        assertThat(result.getResponse().getStatus()).withFailMessage(new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(expected);
    }

    private String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    @SafeVarargs
    private List<MvcResult> race(Callable<MvcResult>... calls) throws Exception {
        try (var executor = Executors.newFixedThreadPool(calls.length)) {
            var gate = new CountDownLatch(1);
            var futures = new ArrayList<java.util.concurrent.Future<MvcResult>>();
            for (var call : calls) futures.add(executor.submit(() -> { gate.await(); return call.call(); }));
            gate.countDown();
            var results = new ArrayList<MvcResult>();
            for (var future : futures) results.add(future.get(20, TimeUnit.SECONDS));
            return results;
        }
    }
}
