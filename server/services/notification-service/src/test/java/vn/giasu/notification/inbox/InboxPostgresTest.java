package vn.giasu.notification.inbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.Filter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.notification.NotificationApplication;

/** Paging and marking as read, for an inbox longer than one page. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = NotificationApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "spring.kafka.listener.auto-startup=false", "events.relay.enabled=false"})
class InboxPostgresTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JwtIssuer issuer;
    MockMvc mvc;
    final UUID me = UUID.randomUUID();
    final UUID other = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(id, "LEARNER", "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType("application/json").content(json);
        return mvc.perform(req);
    }

    /** minute: age. Several notices of one minute have the same time, like two sent in one transaction. */
    UUID notice(UUID recipient, int minute) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO notifications (id, recipient_id, type, title, created_at) VALUES (?, ?, 'T', 't', date_trunc('hour', now()) - make_interval(mins => ?))")
                .params(id, recipient, minute).update();
        return id;
    }

    List<String> page(String query) throws Exception {
        return JsonPath.read(call(get("/api/v1/notifications/me" + query), me, null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$[*].id");
    }

    @Test
    void pagesGoThroughEveryNoticeOnce() throws Exception {
        for (int i = 0; i < 120; i++) notice(me, i / 3); // three share each time, also across the page borders
        notice(other, 0);
        List<String> seen = new ArrayList<>(page(""));
        assertEquals(50, seen.size());
        for (List<String> next = page("?before=" + seen.getLast()); !next.isEmpty(); next = page("?before=" + seen.getLast())) seen.addAll(next);
        assertEquals(120, seen.size());
        assertEquals(120, seen.stream().distinct().count());
        assertEquals(List.of(), page("?before=" + notice(other, 0))); // not a way to look around with somebody else's notice
    }

    @Test
    void readingMarksOnlyWhatWasAskedFor() throws Exception {
        List<UUID> mine = new ArrayList<>();
        for (int i = 0; i < 60; i++) mine.add(notice(me, i + 1));
        UUID foreign = notice(other, 30);
        call(post("/api/v1/notifications/me/read"), me, "{\"ids\":[\"" + mine.get(3) + "\",\"" + foreign + "\"]}")
                .andExpect(status().isOk()).andExpect(content().string("59"));
        call(get("/api/v1/notifications/me/unread-count"), other, null).andExpect(content().string("1"));

        UUID arrivedMeanwhile = notice(me, 0);
        call(post("/api/v1/notifications/me/read"), me, "{\"upTo\":\"" + mine.getFirst() + "\"}").andExpect(content().string("1")); // beyond the first page too
        assertEquals(List.of(arrivedMeanwhile.toString()), page("?unreadOnly=true"));
        call(post("/api/v1/notifications/me/read"), other, "{\"upTo\":\"" + arrivedMeanwhile + "\"}").andExpect(content().string("1"));

        for (String bad : List.of("{}", "{\"ids\":[]}", "{\"ids\":[\"" + foreign + "\"],\"upTo\":\"" + foreign + "\"}")) {
            call(post("/api/v1/notifications/me/read"), me, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").exists());
        }
    }
}
