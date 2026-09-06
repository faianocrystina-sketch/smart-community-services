package com.community;

import com.community.persistence.Db;
import org.junit.jupiter.api.*;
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
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties="logging.level.com.community.repair.RepairController=ERROR") @AutoConfigureMockMvc @ActiveProfiles("demo") @Testcontainers
class CommunityIntegrationTest {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4").withDatabaseName("community_test").withUsername("test").withPassword("test").withCommand("--ngram-token-size=2","--skip-log-bin");
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry){registry.add("spring.datasource.url",MYSQL::getJdbcUrl);registry.add("spring.datasource.username",MYSQL::getUsername);registry.add("spring.datasource.password",MYSQL::getPassword);registry.add("app.uploads",()->"target/test-uploads");}
    @Autowired MockMvc mvc;@Autowired Db db;@Autowired com.community.repair.AutoAssignment automatic;
    @Autowired com.community.repair.DispatchPolicy dispatchPolicy;
    private final JsonMapper json=JsonMapper.builder().build();
    private MockHttpSession login(String name) throws Exception {
        return (MockHttpSession)mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username",name,"password","Community123!")))).andExpect(status().isOk()).andReturn().getRequest().getSession();
    }
    private MvcResult postAs(MockHttpSession session,String path,Object body) throws Exception{return mvc.perform(post("/api/v1"+path).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();}
    private JsonNode node(MvcResult result){return json.readTree(result.getResponse().getContentAsByteArray());}
    private JsonNode ok(MvcResult result){assertThat(result.getResponse().getStatus()).withFailMessage(new String(result.getResponse().getContentAsByteArray(),java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(200);return node(result);}
    @Test void loginCsrfAndResidentIsolation() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"resident\",\"password\":\"Community123!\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        var resident=login("resident");var other=login("resident2");
        var created=ok(postAs(resident,"/repairs",Map.of("title","隔离测试","description","需要查看其他问题","location","课程测试位置","attachmentIds",List.of())));
        mvc.perform(get("/api/v1/repairs/"+created.path("id").asLong()).session(other)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/statistics").session(resident)).andExpect(status().isForbidden());
    }
    @Test void newResidentCanApplyAfterRejectionAndNeedsVerification() throws Exception {
        String username="resident_"+UUID.randomUUID().toString().replace("-","").substring(0,10);
        ok(postAs(new MockHttpSession(),"/auth/register",Map.of("username",username,"password","Community123!","displayName","认证测试居民","phone","")));
        var user=login(username);var admin=login("admin");
        assertThat(postAs(user,"/repairs",Map.of("title","未认证","description","漏水","location","测试","attachmentIds",List.of())).getResponse().getStatus()).isEqualTo(403);
        var application=ok(postAs(user,"/bindings",Map.of("houseId",1)));
        ok(postAs(admin,"/bindings/"+application.path("id").asLong()+"/review",Map.of("approved",false,"reason","请重新核对房号")));
        application=ok(postAs(user,"/bindings",Map.of("houseId",2)));
        ok(postAs(admin,"/bindings/"+application.path("id").asLong()+"/review",Map.of("approved",true,"reason","信息已核对")));
        mvc.perform(get("/api/v1/auth/me").session(user)).andExpect(status().isOk());
        assertThat(postAs(user,"/bindings",Map.of("houseId",3)).getResponse().getStatus()).isEqualTo(409);
    }
    @Test void repairLifecycleRejectsIllegalTransitionsAndDuplicateRating() throws Exception {
        var resident=login("resident");var staff=login("staff");
        long id=ok(postAs(resident,"/repairs",Map.of("title","水管检修测试","description","厨房水管漏水","location","测试厨房","attachmentIds",List.of()))).path("id").asLong();
        assertThat(postAs(resident,"/repairs/"+id+"/confirm",Map.of()).getResponse().getStatus()).isEqualTo(409);
        ok(postAs(staff,"/repairs/"+id+"/start",Map.of()));
        assertThat(postAs(resident,"/repairs/"+id+"/cancel",Map.of()).getResponse().getStatus()).isEqualTo(409);
        ok(postAs(staff,"/repairs/"+id+"/resolve",Map.of("note","已更换密封圈")));
        ok(postAs(resident,"/repairs/"+id+"/return",Map.of("reason","仍有少量渗水")));
        ok(postAs(staff,"/repairs/"+id+"/resolve",Map.of("note","再次检查并更换接头")));
        var completed=ok(postAs(resident,"/repairs/"+id+"/confirm",Map.of()));assertThat(completed.path("history").size()).isEqualTo(7);
        ok(postAs(resident,"/repairs/"+id+"/rate",Map.of("score",5,"comment","处理细致")));
        assertThat(postAs(resident,"/repairs/"+id+"/rate",Map.of("score",4)).getResponse().getStatus()).isEqualTo(409);
    }
    @Test void capacityOneAllowsOnlyOneConcurrentRegistration() throws Exception {
        var admin=login("admin");var first=login("resident");var second=login("resident2");var start=LocalDateTime.now().plusDays(5).withNano(0);
        long id=ok(postAs(admin,"/activities",Map.of("title","并发报名测试","content","仅有一个名额","location","测试教室","startsAt",start.toString(),"endsAt",start.plusHours(1).toString(),"registrationDeadline",start.minusDays(1).toString(),"capacity",1,"status","PUBLISHED"))).path("id").asLong();
        try(var executor=Executors.newFixedThreadPool(2)){
            var gate=new CountDownLatch(1);
            var a=executor.submit(()->{gate.await();return postAs(first,"/activities/"+id+"/register",Map.of());});
            var b=executor.submit(()->{gate.await();return postAs(second,"/activities/"+id+"/register",Map.of());});gate.countDown();
            var ar=a.get(10,TimeUnit.SECONDS);var br=b.get(10,TimeUnit.SECONDS);
            assertThat(List.of(ar.getResponse().getStatus(),br.getResponse().getStatus())).containsExactlyInAnyOrder(200,409);
            var winner=ar.getResponse().getStatus()==200?first:second;
            ok(postAs(winner,"/activities/"+id+"/unregister",Map.of()));
            assertThat(ok(postAs(winner,"/activities/"+id+"/unregister",Map.of())).path("registeredCount").asInt()).isZero();
            assertThat(ok(postAs(winner,"/activities/"+id+"/register",Map.of())).path("registeredCount").asInt()).isEqualTo(1);
        }
    }
    @Test void chineseFulltextAndOfflineFallbackAreRealDatabaseQueries() throws Exception {
        var user=login("resident");
        var response=ok(postAs(user,"/assistant/ask",Map.of("question","如何报修漏水问题")));
        assertThat(response.path("mode").asText()).isEqualTo("RETRIEVAL");assertThat(response.path("sources").size()).isBetween(1,3);
        assertThat(ok(postAs(user,"/assistant/ask",Map.of("question","ZXQVVVVVVV"))).path("mode").asText()).isEqualTo("NO_RESULT");
    }
    @Test void automaticAssignmentUsesWorkloadAndManualAssignmentWinsRace() throws Exception {
        var admin=login("admin");var resident=login("resident");
        long first=ok(postAs(admin,"/staff",Map.of("username","allocator_a","password","Community123!","displayName","派单测试甲","phone","","skills",List.of("OTHER")))).path("id").asLong();
        long second=ok(postAs(admin,"/staff",Map.of("username","allocator_b","password","Community123!","displayName","派单测试乙","phone","","skills",List.of("OTHER")))).path("id").asLong();
        var previous=db.list("SELECT id,enabled FROM users WHERE role='STAFF'");
        db.update("UPDATE users SET enabled=FALSE WHERE role='STAFF' AND id NOT IN (#{p.a},#{p.b})","a",first,"b",second);
        try{
            var body=Map.of("title","分派负载测试","description","其他咨询","location","测试位置","attachmentIds",List.of());
            var assigned = ok(postAs(resident,"/repairs",body));
            assertThat(assigned.path("assigneeId").asLong()).isEqualTo(first);
            assertThat(assigned.path("assignmentReason").asText()).contains(dispatchPolicy.header(),
                "OTHER 技能 2 人", "通过排班/区域 2 人", "未完成 0 单、处理中 0 单", "未配置排班：兼容全天、全区域");
            assertThat(assigned.path("history").toString()).contains(dispatchPolicy.header());
            assertThat(ok(postAs(resident,"/repairs",body)).path("assigneeId").asLong()).isEqualTo(second);
            var unmatched=ok(postAs(resident,"/repairs",Map.of("title","无人匹配测试","description","垃圾卫生清理","location","测试位置","attachmentIds",List.of())));
            assertThat(unmatched.path("status").asText()).isEqualTo("PENDING");assertThat(unmatched.path("assignmentReason").asText()).contains("暂无可用");
            db.update("INSERT INTO staff_duty(user_id,service_area,starts_at,ends_at,enabled) VALUES(#{p.a},'*','00:00','23:59',FALSE),(#{p.b},'*','00:00','23:59',FALSE)","a",first,"b",second);
            try {
                var unavailable = ok(postAs(resident,"/repairs",body));
                assertThat(unavailable.path("status").asText()).isEqualTo("PENDING");
                assertThat(unavailable.path("assignmentReason").asText()).contains(dispatchPolicy.header(),
                    "OTHER 技能 2 人", "通过排班/区域 0 人", "停用排班 2", "暂无可用");
            } finally {
                db.update("DELETE FROM staff_duty WHERE user_id IN (#{p.a},#{p.b})","a",first,"b",second);
            }
            long repair=ok(postAs(resident,"/repairs",Map.of("title","人工自动竞争","description","问题暂未描述清楚","location","测试位置","attachmentIds",List.of()))).path("id").asLong();
            db.update("UPDATE repairs SET description='其他咨询' WHERE id=#{p.id}","id",repair);
            try(var executor=Executors.newFixedThreadPool(2)){
                var gate=new CountDownLatch(1);
                var a=executor.submit(()->{gate.await();automatic.attempt(repair);return true;});
                var b=executor.submit(()->{gate.await();return postAs(admin,"/repairs/"+repair+"/assign",Map.of("assigneeId",second,"category","OTHER","reason","管理员确认指定测试乙"));});gate.countDown();
                a.get(10,TimeUnit.SECONDS);ok(b.get(10,TimeUnit.SECONDS));
            }
            var finalRow=db.one("SELECT * FROM repairs WHERE id=#{p.id}","id",repair);
            assertThat(finalRow.get("assignmentReason")).isEqualTo("管理员确认指定测试乙");assertThat(((Number)finalRow.get("assigneeId")).longValue()).isEqualTo(second);
            assertThat(db.list("SELECT id FROM repair_history WHERE repair_id=#{p.id} AND from_status='PENDING' AND to_status='ASSIGNED'","id",repair)).hasSize(1);
        }finally{
            for(var row:previous)db.update("UPDATE users SET enabled=#{p.enabled} WHERE id=#{p.id}","enabled",row.get("enabled"),"id",row.get("id"));
            db.update("UPDATE users SET enabled=FALSE WHERE id IN (#{p.a},#{p.b})","a",first,"b",second);
        }
    }
    @Test void automaticAssignmentFailureDoesNotRollBackResidentSubmission() throws Exception {
        var resident=login("resident");
        db.update("CREATE TRIGGER fail_automatic_history BEFORE INSERT ON repair_history FOR EACH ROW BEGIN IF NEW.actor_id IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Simulated automatic dispatch failure'; END IF; END");
        try{
            var repair=ok(postAs(resident,"/repairs",Map.of("title","独立事务容错测试","description","水管漏水","location","测试位置","attachmentIds",List.of())));
            assertThat(repair.path("status").asText()).isEqualTo("PENDING");assertThat(repair.path("assigneeId").isNull()).isTrue();assertThat(repair.path("history").size()).isEqualTo(1);
        }finally{db.update("DROP TRIGGER fail_automatic_history");}
    }
    @Test void concurrentBindingSubmissionsCreateOnlyOnePendingApplication() throws Exception {
        String username="binding_"+UUID.randomUUID().toString().replace("-","").substring(0,10);
        ok(postAs(new MockHttpSession(),"/auth/register",Map.of("username",username,"password","Community123!","displayName","并发认证测试","phone","")));
        var user=login(username);
        try(var executor=Executors.newFixedThreadPool(2)){
            var gate=new CountDownLatch(1);
            var a=executor.submit(()->{gate.await();return postAs(user,"/bindings",Map.of("houseId",1)).getResponse().getStatus();});
            var b=executor.submit(()->{gate.await();return postAs(user,"/bindings",Map.of("houseId",2)).getResponse().getStatus();});gate.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(db.list("SELECT b.id FROM bindings b JOIN users u ON u.id=b.user_id WHERE u.username=#{p.username} AND b.status='PENDING'","username",username)).hasSize(1);
    }
}
