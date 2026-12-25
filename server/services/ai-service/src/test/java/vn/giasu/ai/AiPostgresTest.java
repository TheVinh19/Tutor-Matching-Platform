package vn.giasu.ai;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.List;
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
import vn.giasu.ai.control.AiClient;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;
import vn.giasu.common.security.JwtIssuer;

/** Shared setup of the API tests: one real PostgreSQL, the other services and the model mocked. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = AiApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "ai.jobs.delay=86400000"})
public abstract class AiPostgresTest {
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static { postgres.start(); } // not @Container: that would stop it after the first class while the cached context still uses it

    protected static final UUID ADMIN = UUID.randomUUID();

    @Autowired protected WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired protected JdbcClient jdbc;
    @MockitoBean protected Clients clients;
    @MockitoBean protected AiClient model;
    MockMvc mvc;

    @BeforeEach
    void reset() {
        for (String table : List.of("ai_config", "ai_logs", "ai_usage", "ai_operations")) jdbc.sql("DELETE FROM " + table).update();
        jdbc.sql("CREATE TABLE IF NOT EXISTS features_at_first AS SELECT * FROM ai_features").update();
        jdbc.sql("DELETE FROM ai_features").update();
        jdbc.sql("INSERT INTO ai_features SELECT * FROM features_at_first").update();
        when(model.complete(any(), any())).thenReturn(reply("câu trả lời của AI"));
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

    protected ResultActions configure(int limit, boolean enabled) throws Exception {
        return admin(put("/api/v1/ai/admin/config"), "{\"provider\":\"MOCK\",\"model\":\"\",\"temperature\":0.7,\"maxTokens\":200,\"dailyLimitPerUser\":"
                + limit + ",\"enabled\":" + enabled + "}");
    }

    protected static <T> T read(ResultActions r, String path) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), path);
    }

    /** Today's uses of one feature, by everyone. */
    protected int used(String feature) {
        return jdbc.sql("SELECT coalesce(sum(used), 0) FROM ai_usage WHERE feature = ?").param(feature).query(Integer.class).single();
    }
}
