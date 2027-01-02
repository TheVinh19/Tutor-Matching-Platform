package vn.giasu.booking;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.security.JwtIssuer;

/** What other services are told about a class, and what they read. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
class ClassChangesPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    MockMvc mvc;

    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    UUID plan;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        plan = plan("CONFIRMED", null);
    }

    UUID plan(String status, UUID renewedFrom) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, renewed_from) VALUES (?, ?, ?, 'TOAN', 'THPT', 'ONLINE', ?, ?)")
                .params(id, learner, tutor, status, renewedFrom).update();
        return id;
    }

    private int shift;

    /** A lesson of two hours that starts `hours` from now. */
    UUID session(UUID plan, int hours, String status, String started, String completed) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, started_at, completed_at)
                SELECT ?, ?, ?, ?, t, t + interval '2 hours', t + interval '3 hours', ?, t + CAST(? AS interval), t + CAST(? AS interval)
                FROM (SELECT now() + ? * interval '1 hour' AS t) x""").params(id, plan, tutor, learner, status, started, completed, hours).update();
        return id;
    }

    long events() {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE topic = 'booking.classes' AND event_key = ?").param("class:" + plan).query(Long.class).single();
    }

    void sent() { jdbc.sql("UPDATE outbox SET sent_at = now()").update(); }

    ResultActions view(UUID id, String role) throws Exception {
        return mvc.perform(get("/api/v1/bookings/internal/plans/" + id + "/class")
                .header("Authorization", "Bearer " + issuer.issue(UUID.randomUUID(), role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    @Test
    void movingEveryLessonReportsTheClassOnce() {
        for (int i = 1; i <= 8; i++) session(plan, i * 24, "SCHEDULED", null, null);
        sent();
        long before = events();
        tx.executeWithoutResult(s -> jdbc.sql("SELECT id FROM sessions WHERE plan_id = ?").param(plan).query(UUID.class).list().forEach(id ->
                jdbc.sql("UPDATE sessions SET start_at = start_at + interval '30 minutes', end_at = end_at + interval '30 minutes' WHERE id = ?").param(id).update()));
        assertEquals(before + 1, events());
        jdbc.sql("UPDATE plans SET status = 'HOAN_TAT_NGHIA_VU', closed_at = now() WHERE id = ?").param(plan).update();
        assertEquals(before + 2, events());
    }

    @Test
    void whatIsRolledBackOrNotAboutTheScheduleReportsNothing() {
        UUID session = session(plan, 24, "SCHEDULED", null, null);
        long before = events();
        tx.executeWithoutResult(s -> {
            jdbc.sql("UPDATE sessions SET status = 'CANCELLED' WHERE id = ?").param(session).update();
            s.setRollbackOnly();
        });
        jdbc.sql("UPDATE sessions SET meet_link = 'https://meet.google.com/abc', status = status WHERE id = ?").param(session).update();
        assertEquals(before, events());

        long all = jdbc.sql("SELECT count(*) FROM outbox WHERE topic = 'booking.classes'").query(Long.class).single();
        session(plan("PROPOSED", null), 48, "HELD", null, null); // nobody agreed to it yet
        assertEquals(all, jdbc.sql("SELECT count(*) FROM outbox WHERE topic = 'booking.classes'").query(Long.class).single());
    }

    @Test
    void theViewNamesTheFirstPeriodAndIsForServicesOnly() throws Exception {
        UUID third = plan("CONFIRMED", plan("CONFIRMED", plan));
        session(third, 24, "SCHEDULED", null, null);
        session(third, 48, "HELD", null, null);
        view(third, "SERVICE").andExpect(status().isOk()).andExpect(jsonPath("$.courseId").value(plan.toString()))
                .andExpect(jsonPath("$.planId").value(third.toString())).andExpect(jsonPath("$.caseOpen").value(false))
                .andExpect(jsonPath("$.sessions", hasSize(1)));
        view(third, "TUTOR").andExpect(status().isForbidden());
        view(UUID.randomUUID(), "SERVICE").andExpect(status().isNotFound());
    }

    void assertTaught(boolean expected, String status, String started, String completed) throws Exception {
        UUID p = plan("CONFIRMED", null);
        session(p, -5 - 4 * shift++, status, started, completed);
        view(p, "SERVICE").andExpect(jsonPath("$.sessions[0].taught").value(expected));
    }

    @Test
    void taughtMeansTheLessonWasReported() throws Exception {
        assertTaught(true, "COMPLETED_PENDING_CONFIRM", "1 minute", "2 hours");
        assertTaught(true, "COMPLETED_PENDING_CONFIRM", null, "4 hours"); // the start button was forgotten
        assertTaught(true, "DISPUTED", "1 minute", "2 hours");
        assertTaught(true, "CONFIRMED", "1 minute", "2 hours");
        assertTaught(false, "DISPUTED", "1 minute", null); // started, then did not find the address
        assertTaught(false, "DISPUTED", "1 minute", "-7 days"); // the report was about the lesson this makeup replaces
        assertTaught(false, "LEARNER_ABSENT_PENDING", "1 minute", null);
        assertTaught(false, "SCHEDULED", null, null);
    }
}
