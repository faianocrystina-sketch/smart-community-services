package com.community;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.community.assistant.ModelGateway;
import com.community.knowledge.*;
import com.community.persistence.Db;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

@SpringBootTest(
        properties = {
            "app.operations.scheduler-enabled=false",
            "app.ai.index-scheduler-enabled=false"
        })
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Testcontainers
class KnowledgeRetrievalIntegrationTest {
    @Container
    static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>("mysql:8.4")
                    .withDatabaseName("retrieval_test")
                    .withUsername("test")
                    .withPassword("test")
                    .withCommand("--ngram-token-size=2");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", MYSQL::getJdbcUrl);
        r.add("spring.datasource.username", MYSQL::getUsername);
        r.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired Db db;
    @Autowired MockMvc mvc;
    @Autowired KnowledgeCatalog catalog;
    @Autowired KnowledgeRetrieval retrieval;
    @MockitoBean ModelGateway model;
    @MockitoBean VectorIndex vectors;
    private final JsonMapper json = JsonMapper.builder().build();
    private static final String FACT = "紫藤温室备用钥匙领取地点是西门园艺值班室，领取需登记归还时间。";

    private long document() {
        return db.insert(
                "INSERT INTO knowledge(title,keywords,content,status) VALUES(#{p.title},'紫藤 温室 钥匙"
                        + " 领取 地点',#{p.content},'PUBLISHED')",
                "title",
                "长文片段验收 " + UUID.randomUUID(),
                "content",
                "常规社区公开材料。".repeat(1000) + FACT);
    }

    private MockHttpSession login() throws Exception {
        return login("resident");
    }

    private MockHttpSession login(String username) throws Exception {
        return (MockHttpSession)
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                json.writeValueAsString(
                                                        Map.of(
                                                                "username",
                                                                username,
                                                                "password",
                                                                "Community123!"))))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getRequest()
                        .getSession();
    }

    private JsonNode ask(String question) throws Exception {
        return json.readTree(
                mvc.perform(
                                post("/api/v1/assistant/ask")
                                        .session(login())
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                json.writeValueAsString(
                                                        Map.of("question", question))))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray());
    }

    @BeforeEach
    void fallback() {
        when(model.generate(anyString(), anyString(), anyString(), anyList(), anyBoolean()))
                .thenReturn(
                        new ModelGateway.Outcome(false, "", "RULES", "测试未启用模型", "stub", 0, 0, 0));
        when(model.embeddingModel()).thenReturn("test-embedding");
    }

    @Test
    void fulltextHitAfterEightThousandCharactersIsPreservedInFallbackAndEvidence()
            throws Exception {
        long id = document();
        var result = ask("紫藤温室钥匙领取地点");
        assertThat(result.path("mode").asText()).isEqualTo("RETRIEVAL");
        assertThat(result.path("answer").asText()).contains(FACT);
        var source =
                java.util.stream.StreamSupport.stream(result.path("sources").spliterator(), false)
                        .filter(s -> s.path("id").asLong() == id)
                        .findFirst()
                        .orElseThrow();
        assertThat(source.path("excerpt").asText()).contains(FACT);
        assertThat(source.path("fragments").get(0).path("position").asInt()).isGreaterThan(7);
        verify(model)
                .generate(
                        eq("KNOWLEDGE_ANSWER"),
                        anyString(),
                        contains(FACT),
                        eq(List.of()),
                        eq(false));
    }

    @Test
    void semanticHitUsesActualMatchedChunkAndRejectsForgedChunkPayload() throws Exception {
        long id = document();
        var chunks =
                catalog.ensureChunks(db.one("SELECT * FROM knowledge WHERE id=#{p.id}", "id", id));
        var last = chunks.getLast();
        when(vectors.configured()).thenReturn(true);
        when(model.embeddingConfigured()).thenReturn(true);
        when(model.embed(anyString())).thenReturn(Optional.of(List.of(.1, .2, .3)));
        when(vectors.search(anyString(), anyList()))
                .thenReturn(
                        List.of(
                                Map.of(
                                        "knowledgeId",
                                        id,
                                        "version",
                                        1,
                                        "chunkId",
                                        last.get("id"),
                                        "score",
                                        .9)));
        var results = retrieval.search("ZXQVVVVZXQ");
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().get("excerpt").toString()).contains(FACT);
        when(vectors.search(anyString(), anyList()))
                .thenReturn(
                        List.of(
                                Map.of(
                                        "knowledgeId",
                                        id,
                                        "version",
                                        1,
                                        "chunkId",
                                        99999999L,
                                        "score",
                                        .99)));
        assertThat(retrieval.search("ZXQVVVVZXQ")).isEmpty();
    }

    @Test
    void pendingIndexIsBoundedResumesAfterFailureAndSkipsWithdrawnVersion() {
        db.update("UPDATE knowledge SET status='DRAFT'");
        long id = document();
        var chunks =
                catalog.ensureChunks(db.one("SELECT * FROM knowledge WHERE id=#{p.id}", "id", id));
        when(vectors.configured()).thenReturn(true);
        when(model.embeddingConfigured()).thenReturn(true);
        when(model.embed(anyString())).thenReturn(Optional.of(List.of(.1, .2, .3)));
        when(vectors.upsert(anyLong(), anyLong(), anyInt(), anyString(), anyList()))
                .thenReturn(false);
        assertThatThrownBy(retrieval::indexPending).isInstanceOf(IllegalStateException.class);
        assertThat(
                        db.list(
                                "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                        + " indexed=TRUE",
                                "id",
                                id))
                .isEmpty();
        when(vectors.upsert(anyLong(), anyLong(), anyInt(), anyString(), anyList()))
                .thenReturn(true);
        retrieval.indexPending();
        assertThat(
                        db.list(
                                "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                        + " indexed=TRUE",
                                "id",
                                id))
                .hasSize(2);
        retrieval.indexPending();
        assertThat(
                        db.list(
                                "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                        + " indexed=TRUE",
                                "id",
                                id))
                .hasSize(4);
        db.update("UPDATE knowledge SET status='DRAFT' WHERE id=#{p.id}", "id", id);
        clearInvocations(model);
        retrieval.indexPending();
        verify(model, never()).embed(anyString());
        assertThat(chunks.size()).isGreaterThan(4);
    }

    @Test
    void disabledIndexDoesNotRegisterAJobOrCallAnyProvider() {
        var jobs = mock(com.community.assistant.BackgroundJobs.class);
        var scheduler = new KnowledgeIndexScheduler(retrieval, jobs);
        scheduler.tick();
        verifyNoInteractions(jobs);
        verify(model, never()).embed(anyString());
    }

    @Test
    void lostVectorIndexCanBeResetWithoutRepeatedlyErasingProgress() throws Exception {
        db.update("UPDATE knowledge SET status='DRAFT'");
        long id = document();
        catalog.ensureChunks(db.one("SELECT * FROM knowledge WHERE id=#{p.id}", "id", id));
        db.update(
                "UPDATE knowledge_chunks SET indexed=TRUE,embedding_model='test-embedding' WHERE"
                        + " knowledge_id=#{p.id} AND position<3",
                "id",
                id);
        String request =
                json.writeValueAsString(Map.of("requestKey", UUID.randomUUID().toString()));
        mvc.perform(
                        post("/api/v1/knowledge/" + id + "/reindex")
                                .session(login())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                .andExpect(status().isForbidden());
        var admin = login("admin");
        mvc.perform(
                        post("/api/v1/knowledge/" + id + "/reindex")
                                .session(admin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                .andExpect(status().isOk());
        assertThat(
                        db.list(
                                "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                    + " indexed=TRUE",
                                "id",
                                id))
                .isEmpty();
        when(vectors.configured()).thenReturn(true);
        when(model.embeddingConfigured()).thenReturn(true);
        when(model.embed(anyString())).thenReturn(Optional.of(List.of(.1, .2)));
        when(vectors.upsert(anyLong(), anyLong(), anyInt(), anyString(), anyList()))
                .thenReturn(true);
        retrieval.indexPending();
        assertThat(
                        db.list(
                                "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                        + " indexed=TRUE",
                                "id",
                                id))
                .hasSize(2);
        var response =
                json.readTree(
                        mvc.perform(
                                        post("/api/v1/knowledge/" + id + "/reindex")
                                                .session(admin)
                                                .with(csrf())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(request))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsByteArray());
        assertThat(response.path("reset").asInt()).isZero();
        assertThat(
                        db.list(
                                "SELECT id FROM knowledge_chunks WHERE knowledge_id=#{p.id} AND"
                                        + " indexed=TRUE",
                                "id",
                                id))
                .hasSize(2);
        mvc.perform(
                        post("/api/v1/knowledge/" + id + "/reindex")
                                .session(admin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"requestKey\":\"invalid\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void privateRepairSimilarityRequiresExplicitConsentAndNeverWritesKnowledgeIndex()
            throws Exception {
        long user =
                ((Number) db.one("SELECT id FROM users WHERE username='resident'").get("id"))
                        .longValue();
        long source = repair(user, "语义候选当前水管", "公共水管接头渗漏", "语义比较测试位置");
        repair(user, "语义候选维修水管", "公共水管接头持续渗漏", "语义比较测试位置");
        repair(user, "语义候选夜间渗水", "水管管道周边发现渗水", "语义比较测试位置");
        when(model.embeddingConfigured()).thenReturn(true);
        when(model.embed(anyString())).thenReturn(Optional.of(List.of(1d, 0d)));
        var admin = login("admin");
        String path = "/api/v1/repairs/" + source + "/similar";
        mvc.perform(get(path).session(admin)).andExpect(status().isOk());
        verify(model, never()).embed(anyString());
        mvc.perform(
                        post(path)
                                .session(admin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"consent\":false}"))
                .andExpect(status().isBadRequest());
        verify(model, never()).embed(anyString());
        mvc.perform(
                        post(path)
                                .session(login())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"consent\":true}"))
                .andExpect(status().isForbidden());
        long chunks =
                ((Number) db.one("SELECT COUNT(*) n FROM knowledge_chunks").get("n")).longValue();
        var result =
                json.readTree(
                        mvc.perform(
                                        post(path)
                                                .session(admin)
                                                .with(csrf())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"consent\":true}"))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsByteArray());
        assertThat(result.size()).isEqualTo(2);
        assertThat(result.get(0).path("mode").asText()).isEqualTo("EMBEDDING");
        verify(model, times(3)).embed(anyString());
        assertThat(
                        ((Number) db.one("SELECT COUNT(*) n FROM knowledge_chunks").get("n"))
                                .longValue())
                .isEqualTo(chunks);
    }

    private long repair(long user, String title, String description, String location) {
        return db.insert(
                "INSERT INTO repairs(title,description,location,resident_id)"
                        + " VALUES(#{p.title},#{p.description},#{p.location},#{p.user})",
                "title",
                title,
                "description",
                description,
                "location",
                location,
                "user",
                user);
    }

    @Test
    void configuredAlertWindowAndThresholdArePreservedInEvidence() {
        long user =
                ((Number) db.one("SELECT id FROM users WHERE username='resident'").get("id"))
                        .longValue();
        long asset =
                db.insert(
                        "INSERT INTO assets(code,name,category,location,description)"
                                + " VALUES(#{p.code},'阈值验收设施','FACILITY','测试','')",
                        "code",
                        "RULE-" + UUID.randomUUID().toString().substring(0, 8));
        long a = repair(user, "窗口内故障", "灯具故障", "测试"), b = repair(user, "窗口外故障", "灯具故障", "测试");
        db.update(
                "UPDATE repairs SET"
                    + " asset_id=#{p.asset},created_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 DAY)"
                    + " WHERE id=#{p.id}",
                "asset",
                asset,
                "id",
                a);
        db.update(
                "UPDATE repairs SET"
                    + " asset_id=#{p.asset},created_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 10 DAY)"
                    + " WHERE id=#{p.id}",
                "asset",
                asset,
                "id",
                b);
        var rules = new com.community.operations.OperationsRules(7, 2, 15, 1);
        var service =
                new com.community.operations.OperationsService(
                        db,
                        mock(com.community.auth.Actor.class),
                        mock(com.community.auth.Access.class),
                        mock(com.community.common.Notifications.class),
                        rules,
                        mock(com.community.operations.RepairSimilarity.class));
        service.refreshSystem();
        assertThat(
                        db.one(
                                "SELECT * FROM operation_alerts WHERE type='REPEAT_ASSET' AND"
                                        + " related_id=#{p.id}",
                                "id",
                                asset))
                .isNull();
        db.update(
                "UPDATE repairs SET created_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 DAY) WHERE"
                        + " id=#{p.id}",
                "id",
                b);
        service.refreshSystem();
        var alert =
                db.one(
                        "SELECT * FROM operation_alerts WHERE type='REPEAT_ASSET' AND"
                                + " related_id=#{p.id}",
                        "id",
                        asset);
        assertThat(((Number) alert.get("thresholdValue")).intValue()).isEqualTo(2);
        assertThat(alert.get("evidence").toString()).contains("近 7 天", "阈值 2 条");
    }
}
