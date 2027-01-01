package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.booking.deadlines.NoticeResults;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.DemoJob;

/** Phase 3: what a tutor is told about getting from one lesson to the next. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class TravelPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired DemoJob jobs;
    @Autowired NoticeResults notices;
    @MockitoBean TutorClient tutors;
    @MockitoBean Notifier notifier;
    @MockitoBean IdentityClient identity;
    @MockitoBean PaymentClient prices;
    MockMvc mvc;

    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();
    /** Hoàn Kiếm, and Hà Đông about 11 km from it, and Sóc Sơn about 27 km away. */
    static final double[] CENTRE = {21.0285, 105.8542}, NEAR = {20.9710, 105.7790}, FAR = {21.2570, 105.8480};
    final OffsetDateTime day = LocalDate.now(Schedule.ZONE).plusDays(3).atTime(8, 0).atZone(Schedule.ZONE).toOffsetDateTime();

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE plans, sessions, study_places CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
    }

    UUID place(UUID plan, double[] at) {
        return jdbc.sql("INSERT INTO study_places (id, plan_id, line, ward, province, lat, lng) VALUES (gen_random_uuid(), ?, '12 Láng Hạ', 'Láng Hạ', 'Hà Nội', ?, ?) RETURNING id")
                .params(plan, at[0], at[1]).query(UUID.class).single();
    }

    UUID plan(UUID who, String mode, String status, double[] at) {
        UUID id = jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, payment_status, start_date, end_date, confirmed_at)
                VALUES (gen_random_uuid(), ?, ?, 'TOAN', 'THPT', ?, ?, 'PAID_HELD', ?, ?, app_now()) RETURNING id""")
                .params(who, tutor, mode, status, day.toLocalDate(), day.toLocalDate().plusDays(27)).query(UUID.class).single();
        if (at != null) jdbc.sql("UPDATE plans SET place_id = ? WHERE id = ?").params(place(id, at), id).update();
        return id;
    }

    /** A lesson this many hours after 08:00 of that day. */
    UUID lesson(UUID plan, UUID who, int hours) {
        return jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, place_id)
                SELECT gen_random_uuid(), id, tutor_id, ?, ?, ?, ?, 'SCHEDULED', place_id FROM plans WHERE id = ? RETURNING id""")
                .params(who, day.plusHours(hours), day.plusHours(hours + 2), day.plusHours(hours + 3), plan).query(UUID.class).single();
    }

    ResultActions mine() throws Exception { return call(get("/api/v1/bookings/travel/me?from=" + day.toLocalDate() + "&to=" + day.toLocalDate()), tutor, "TUTOR", null); }

    ResultActions check(UUID plan, String json) throws Exception { return call(post("/api/v1/bookings/plans/" + plan + "/travel"), tutor, "TUTOR", json); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    static ResultMatcher code(int status, String code) {
        return r -> { status().is(status).match(r); jsonPath("$.code").value(code).match(r); };
    }

    @Test
    void onlyTwoPlacesInPersonCanBeEstimated() throws Exception {
        UUID other = UUID.randomUUID();
        UUID here = plan(learner, "OFFLINE", "CONFIRMED", CENTRE);
        lesson(here, learner, 0);
        UUID second = lesson(plan(other, "OFFLINE", "CONFIRMED", FAR), other, 3);
        // An hour between them, and 27 km: both lessons say so, without saying where the other one is.
        String said = mine().andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[1].sessionId").value(second.toString())).andExpect(jsonPath("$[1].verdict").value("TIGHT"))
                .andExpect(jsonPath("$[1].gapMinutes").value(60)).andReturn().getResponse().getContentAsString();
        assertFalse(said.contains("Láng Hạ") || said.contains(other.toString()) || said.contains("lat"), said);
        for (String change : List.of("UPDATE study_places SET lat = 20.9710, lng = 105.7790 WHERE lat > 21.2", "UPDATE sessions SET mode = 'ONLINE' WHERE id = '" + second + "'",
                "UPDATE sessions SET mode = 'ONLINE'", "UPDATE sessions SET mode = NULL, place_id = CASE WHEN id = '" + second + "' THEN NULL ELSE place_id END")) {
            jdbc.sql(change).update();
            ResultActions now = mine();
            if (change.contains("lat =") || change.endsWith("'ONLINE'")) now.andExpect(jsonPath("$.length()").value(0));
            else now.andExpect(jsonPath("$[0].verdict").value("UNKNOWN")).andExpect(jsonPath("$[0].needMinutes").doesNotExist());
        }
        jdbc.sql("UPDATE sessions SET start_at = start_at + interval '3 hours', end_at = end_at + interval '3 hours', block_until = block_until + interval '3 hours' WHERE id = ?").param(second).update();
        mine().andExpect(jsonPath("$.length()").value(0)); // hours to get there
    }

    @Test
    void aRequestAChangeAndAMakeupAreMeasuredOnTheCalendarTheyWouldMake() throws Exception {
        UUID other = UUID.randomUUID();
        UUID here = plan(learner, "OFFLINE", "CONFIRMED", CENTRE);
        UUID first = lesson(here, learner, 0);
        lesson(plan(other, "OFFLINE", "CONFIRMED", FAR), other, 6);
        int weekday = day.getDayOfWeek().getValue();

        UUID asked = plan(UUID.randomUUID(), "OFFLINE", "REQUESTED", FAR);
        jdbc.sql("UPDATE plans SET confirmed_at = NULL WHERE id = ?").param(asked).update();
        jdbc.sql("INSERT INTO plan_preferred_slots (plan_id, day_of_week, start_time) VALUES (?, ?, '11:00')").params(asked, weekday).update();
        check(asked, "{}").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].verdict").value("TIGHT")).andExpect(jsonPath("$[0].otherStart").exists());
        check(asked, "{\"slots\":[{\"dayOfWeek\":" + (weekday % 7 + 1) + ",\"startTime\":\"11:00\"}]}").andExpect(jsonPath("$.length()").value(0));

        // Answered late: the period begins today and lasts 28 days, so the lesson of a week after the asked ones counts too.
        LocalDate today = LocalDate.now(Schedule.ZONE);
        jdbc.sql("UPDATE plans SET sessions_per_week = 1, start_date = ?, end_date = ? WHERE id = ?").params(today.minusDays(20), today.plusDays(1), asked).update();
        check(asked, "{}").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].verdict").value("TIGHT"));
        jdbc.sql("UPDATE plans SET sessions_per_week = NULL, start_date = ?, end_date = ? WHERE id = ?").params(day.toLocalDate(), day.toLocalDate().plusDays(27), asked).update();

        // The lesson itself is not in the way of its own new time; the one after it is.
        call(get("/api/v1/bookings/sessions/" + first + "/travel").param("startAt", day.plusHours(1).toString()), tutor, "TUTOR", null).andExpect(jsonPath("$.length()").value(0));
        call(get("/api/v1/bookings/sessions/" + first + "/travel").param("startAt", day.plusHours(3).toString()), tutor, "TUTOR", null)
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].sessionId").value(first.toString()));
        check(here, "{\"change\":{\"fromDay\":%d,\"fromTime\":\"08:00\",\"toDay\":%d,\"toTime\":\"11:00\",\"effectiveFrom\":\"%s\"}}".formatted(weekday, weekday, day.toLocalDate()))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].verdict").value("TIGHT"));

        // A new place is measured before the tutor agrees to it.
        jdbc.sql("UPDATE sessions SET start_at = start_at + interval '3 hours', end_at = end_at + interval '3 hours', block_until = block_until + interval '3 hours' WHERE id = ?").param(first).update();
        jdbc.sql("INSERT INTO place_changes (id, plan_id, requested_by, to_place_id, effective_from, status, expires_at) VALUES (gen_random_uuid(), ?, ?, ?, ?, 'PENDING', app_now() + interval '1 day')")
                .params(here, learner, place(here, FAR), day.toLocalDate()).update();
        check(here, "{}").andExpect(jsonPath("$.length()").value(0)); // it goes next to the far lesson
    }

    @Test
    void onlyTheTutorOfItIsTold() throws Exception {
        UUID here = plan(learner, "OFFLINE", "CONFIRMED", CENTRE);
        UUID s = lesson(here, learner, 0);
        call(post("/api/v1/bookings/plans/" + here + "/travel"), UUID.randomUUID(), "TUTOR", "{}").andExpect(code(403, "NOT_PLAN_TUTOR"));
        call(post("/api/v1/bookings/plans/" + here + "/travel"), learner, "LEARNER", "{}").andExpect(status().isForbidden());
        call(get("/api/v1/bookings/sessions/" + s + "/travel").param("startAt", day.toString()), UUID.randomUUID(), "TUTOR", null).andExpect(code(403, "NOT_SESSION_TUTOR"));
        call(get("/api/v1/bookings/travel/me?from=2026-01-01&to=2026-12-31"), tutor, "TUTOR", null).andExpect(code(400, "INVALID_DATE_RANGE"));
    }
}
