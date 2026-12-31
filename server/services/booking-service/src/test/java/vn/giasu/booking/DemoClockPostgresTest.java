package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;

/** Demo clock (profile demo): one shift moves SQL app_now(), column defaults and Java AppTime together. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class DemoClockPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @MockitoBean TutorClient tutors;
    @MockitoBean Notifier notifier;
    @MockitoBean IdentityClient identity;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
    }

    ResultActions call(MockHttpServletRequestBuilder req, String role, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(UUID.randomUUID(), role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    @Test
    void shiftMovesSqlJavaAndDefaultsTogether() throws Exception {
        call(get("/api/v1/bookings/demo/clock"), "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.shiftSeconds").value(0));
        call(put("/api/v1/bookings/internal/demo/clock"), "ADMIN", "{\"shiftMillis\":172800000}").andExpect(status().isForbidden());

        call(put("/api/v1/bookings/internal/demo/clock"), "SERVICE", "{\"shiftMillis\":172800000}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.shiftSeconds").value(172800));

        long sqlShift = jdbc.sql("SELECT extract(epoch FROM app_now() - now())::bigint").query(Long.class).single();
        assertEquals(172800, sqlShift);
        long javaShift = Duration.between(Instant.now(), AppTime.instant()).toSeconds();
        assertTrue(Math.abs(javaShift - 172800) <= 1, "AppTime shifted by " + javaShift);
        assertEquals(java.time.LocalDate.now(AppTime.VN).plusDays(2), Schedule.today());
        assertEquals("app_now()", jdbc.sql("""
                SELECT column_default FROM information_schema.columns WHERE table_name = 'plans' AND column_name = 'created_at'""")
                .query(String.class).single());

        call(post("/api/v1/bookings/internal/demo/jobs/run?last=true"), "SERVICE", null).andExpect(status().isOk());
        call(put("/api/v1/bookings/internal/demo/clock"), "SERVICE", "{\"shiftMillis\":0}").andExpect(status().isOk());
    }

    /** R__demo_courses.sql: three periods in a row and a refused renewal, whichever weekday the demo starts on. */
    void demoCourse() {
        assertEquals(List.of("HOAN_TAT_NGHIA_VU 8 0", "HOAN_TAT_NGHIA_VU 8 0", "CONFIRMED 8 0", "REJECTED 0 0"), jdbc.sql("""
                SELECT p.status || ' ' || count(s.id) || ' ' || count(*) FILTER (WHERE s.start_at < app_now() - interval '3 hours' AND s.status <> 'CONFIRMED')
                FROM plans p LEFT JOIN sessions s ON s.plan_id = p.id WHERE p.tutor_id = '00000000-0000-0000-0000-000000000103' GROUP BY p.id ORDER BY p.start_date""")
                .query(String.class).list());
        assertEquals(3, jdbc.sql("SELECT count(*) FROM plans n JOIN plans o ON o.id = n.renewed_from WHERE n.start_date = o.end_date + 1").query(Integer.class).single());
    }

    @Test
    void resetDeletesNonSeedDataAndGoesBackToRealTime() throws Exception {
        UUID tutor = UUID.randomUUID();
        call(put("/api/v1/bookings/internal/demo/clock"), "SERVICE", "{\"shiftMillis\":3600000}").andExpect(status().isOk());
        mvc.perform(post("/api/v1/bookings/availability")
                        .header("Authorization", "Bearer " + issuer.issue(tutor, "TUTOR", "x@t.vn", Duration.ofHours(1)).getTokenValue())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"dayOfWeek":1,"startTime":"08:00","endTime":"12:00","mode":"FLEX","effectiveFrom":"%s"}""".formatted(Schedule.today())))
                .andExpect(status().isCreated());

        call(post("/api/v1/bookings/internal/demo/reset"), "ADMIN", null).andExpect(status().isForbidden());
        call(post("/api/v1/bookings/internal/demo/reset"), "SERVICE", null).andExpect(status().isOk()).andExpect(jsonPath("$.shiftSeconds").value(0));

        assertEquals(0, jdbc.sql("SELECT count(*) FROM availability_slots WHERE tutor_id = ?").param(tutor).query(Long.class).single());
        demoCourse();
        assertEquals(0, jdbc.sql("SELECT extract(epoch FROM app_now() - now())::bigint").query(Long.class).single());
    }
}
