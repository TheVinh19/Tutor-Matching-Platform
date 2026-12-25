package vn.giasu.ai;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.Clients.Faq;
import vn.giasu.ai.control.AiClient;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;
import vn.giasu.common.security.JwtIssuer;

/** Shared setup of the API tests: one real PostgreSQL, the other services and the model mocked. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = AiApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "ai.jobs.delay=86400000",
        "AI_OPENAI_API_KEY=k", "AI_GEMINI_API_KEY=k", "AI_CLAUDE_API_KEY=",
        "spring.datasource.hikari.connection-init-sql=SET TIME ZONE 'UTC'"}) // as in the containers, whatever the zone of this machine
public abstract class AiPostgresTest {
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static { postgres.start(); } // not @Container: that would stop it after the first class while the cached context still uses it

    protected static final UUID ADMIN = UUID.randomUUID();
    protected static final String CHAT_ANSWER = "{\"refusal\":\"NONE\",\"answer\":\"câu trả lời của AI\",\"sources\":[\"s1\"]}";
    static final UUID MEET_FAQ = UUID.fromString("10000000-0000-0000-0000-000000000003");

    @Autowired protected WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired protected JdbcClient jdbc;
    @MockitoBean protected Clients clients;
    @MockitoBean protected AiClient model;
    MockMvc mvc;

    @BeforeEach
    void reset() {
        for (String table : List.of("ai_config", "ai_logs", "ai_usage", "ai_operations", "ai_config_history", "ai_test_accounts", "ai_consents", "ai_model_prices",
                "ai_daily_cost", "ai_blocked_accounts", "chat_turns")) jdbc.sql("DELETE FROM " + table).update();
        for (String table : List.of("ai_features", "ai_provider_rules", "ai_prompts")) { // back to what the migrations put there
            jdbc.sql("CREATE TABLE IF NOT EXISTS first_" + table + " AS SELECT * FROM " + table).update();
            jdbc.sql("DELETE FROM " + table).update();
            jdbc.sql("INSERT INTO " + table + " SELECT * FROM first_" + table).update();
        }
        // For every class: the assistant keeps the first FAQ it loads for minutes, and the classes share it in any order.
        when(clients.faqs()).thenReturn(List.of(new Faq(MEET_FAQ, "Tôi xem link học online ở đâu?",
                "Link Google Meet nằm ở thẻ buổi học trong Lịch học (nút Vào lớp học).", "meet, link học, online, vào lớp"),
                // The word a hidden phone number is replaced with must not find this entry.
                new Faq(UUID.randomUUID(), "Cập nhật phone ở đâu?", "Ô Liên hệ có mục nhập phone của bạn.", "phone, id, email")));
        when(model.complete(any(), any())).thenAnswer(call -> {
            Prompt p = call.getArgument(0);
            if (p == null) return null; // a test is putting another answer in place
            return switch (p.step()) {
                case CHAT -> reply(CHAT_ANSWER);
                case CHAT_CLASSIFY -> reply("{\"refusal\":\"NONE\",\"scope\":\"PLATFORM\"}");
                default -> reply("câu trả lời của AI");
            };
        });
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
    }

    protected static Reply reply(String text) { return new Reply(text, Stop.DONE, "stop", 10, 5, null); }

    protected ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        if (id != null) req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    protected ResultActions admin(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, ADMIN, "ADMIN", json); }

    protected ResultActions configure(int limit, boolean enabled) throws Exception { return configure("dailyLimitPerUser", limit, "enabled", enabled); }

    /** Saves the mock provider's settings with some changed: name, value, name, value… */
    protected ResultActions configure(Object... changes) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("provider", "MOCK", "model", "", "temperature", 0.7, "maxTokens", 200, "dailyLimitPerUser", 100,
                "enabled", true, "rollout", "TEST_ACCOUNTS", "hasMinors", true));
        for (int i = 0; i < changes.length; i += 2) body.put((String) changes[i], changes[i + 1]);
        return admin(put("/api/v1/ai/admin/config"), new JsonMapper().writeValueAsString(body));
    }

    /** Lets an account reach the real provider. */
    protected void testAccount(UUID id) throws Exception {
        admin(post("/api/v1/ai/admin/test-accounts"), "{\"accountId\":\"" + id + "\",\"adult\":true}").andExpect(status().isOk());
    }

    /** Asks the assistant something it has a source for, so the model is called. */
    protected ResultActions chat(UUID who, String role) throws Exception {
        return call(post("/api/v1/ai/chat"), who, role, "{\"question\":\"Gia sư vào lớp trễ 15 phút thì sao?\"}");
    }

    protected static <T> T read(ResultActions r, String path) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), path);
    }

    /** Today's uses of one feature, by everyone. */
    protected int used(String feature) {
        return jdbc.sql("SELECT coalesce(sum(used), 0) FROM ai_usage WHERE feature = ?").param(feature).query(Integer.class).single();
    }
}
