package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
import vn.giasu.booking.deadlines.NoticeResults;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;

/** P04, P11, P14: deadlines count from the delivered notice, and what the system cannot be sure of waits for an admin. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class DeadlinesPostgresTest {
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
    UUID s;

    @BeforeEach
    void taughtSession() {
        jdbc.sql("TRUNCATE plans, money_outcomes CASCADE").update(); // the clock stops at the deadlines of everything in the database
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(identity.learnerSnapshot(any())).thenReturn(new IdentityClient.LearnerSnapshot(null, null, null, null, null, null, null));
        UUID plan = jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, payment_status, start_date, end_date, confirmed_at)
                VALUES (gen_random_uuid(), ?, ?, 'TOAN', 'THPT', 'ONLINE', 'CONFIRMED', 'PAID_HELD', app_now()::date - 7, app_now()::date + 21, app_now()) RETURNING id""")
                .params(learner, tutor).query(UUID.class).single();
        s = jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, started_at, price)
                VALUES (gen_random_uuid(), ?, ?, ?, app_now() - interval '3 hours', app_now() - interval '1 hour', app_now(), 'IN_PROGRESS', app_now() - interval '3 hours', 200000)
                RETURNING id""").params(plan, tutor, learner).query(UUID.class).single();
    }

    @AfterEach
    void noticesReadWell() { NoticeTextTest.check(notifier); }

    @AfterEach
    void realTime() throws Exception { clock(0); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    ResultActions session(String path, UUID who, String role, String json) throws Exception {
        return call(post("/api/v1/bookings/sessions/" + s + path), who, role, json);
    }

    ResultActions close(String decision) throws Exception {
        return call(post("/api/v1/bookings/admin/checks/" + s + "/close"), admin, "ADMIN", "{\"decision\":\"" + decision + "\",\"note\":\"Đã gọi cho hai bên\"}");
    }

    void clock(long shiftMillis) throws Exception {
        call(put("/api/v1/bookings/internal/demo/clock"), admin, "SERVICE", "{\"shiftMillis\":" + shiftMillis + "}").andExpect(status().isOk());
    }

    /** Like identity's demo clock: stops at every deadline on the way. */
    void advance(Duration by) throws Exception {
        Instant t = AppTime.instant().plus(by);
        for (Optional<Instant> next = jobs.nextDue(); next.isPresent() && next.get().isBefore(t); next = jobs.nextDue()) stop(next.get());
        stop(t);
    }

    void stop(Instant t) throws Exception {
        clock(Duration.between(Instant.now(), t).toMillis() + 200);
        jobs.runDue();
    }

    void complete() throws Exception { session("/complete", tutor, "TUTOR", NoticeEvents.report(jdbc, s)).andExpect(jsonPath("$.status").value("COMPLETED_PENDING_CONFIRM")); }

    void reportAbsent(boolean contacted) throws Exception {
        session("/learner-absent", tutor, "TUTOR", contacted ? "{\"reason\":\"Không vào lớp\",\"contactChannel\":\"PHONE\",\"contactedAt\":\"" + AppTime.instant() + "\"}"
                : "{\"reason\":\"Không vào lớp\"}").andExpect(jsonPath("$.status").value("LEARNER_ABSENT_PENDING"));
    }

    void notice(String type, UUID subject, Instant at) { NoticeEvents.send(jdbc, notices, type, subject, at); }

    String state() { return jdbc.sql("SELECT status FROM sessions WHERE id = ?").param(s).query(String.class).single(); }

    Instant at(String sql, UUID id) {
        return jdbc.sql(sql).param(id).query((rs, n) -> Optional.ofNullable(rs.getObject(1, OffsetDateTime.class))).single().map(OffsetDateTime::toInstant).orElse(null);
    }

    Instant confirmDeadline() { return at("SELECT confirm_deadline FROM sessions WHERE id = ?", s); }

    List<String> checks() {
        return jdbc.sql("SELECT reason FROM session_checks WHERE session_id = ? AND closed_at IS NULL ORDER BY reason").param(s).query(String.class).list();
    }

    List<String> money() { return jdbc.sql("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version").param(s).query(String.class).list(); }

    UUID caseId() { return jdbc.sql("SELECT id FROM cases WHERE session_id = ?").param(s).query(UUID.class).single(); }

    static Instant now() { return AppTime.instant().truncatedTo(ChronoUnit.MILLIS); }

    @Test
    void theDayStartsWhenTheNoticeArrives() throws Exception {
        complete();
        assertNull(confirmDeadline());
        advance(Duration.ofDays(3)); // nobody was told: nothing happens
        assertEquals("COMPLETED_PENDING_CONFIRM", state());

        Instant told = now();
        String first = NoticeEvents.event(jdbc, "NoticeDelivered", s, told);
        notices.on(first);
        assertEquals(told.plus(Duration.ofHours(24)), confirmDeadline());
        notices.on(first); // the same event again
        notice("NoticeDelivered", s, told.plusSeconds(3600)); // a second delivery of the same notice
        assertEquals(told.plus(Duration.ofHours(24)), confirmDeadline());

        advance(Duration.ofHours(23));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());
        advance(Duration.ofHours(1)); // the clock stops exactly at the deadline on its way
        assertEquals("CONFIRMED", state());
        assertEquals(told.plus(Duration.ofHours(24)), at("SELECT confirmed_at FROM sessions WHERE id = ?", s));
        assertEquals(List.of("ACCEPTED"), money());
    }

    @Test
    void theLearnerMayAnswerBeforeTheNoticeArrives() throws Exception {
        complete();
        session("/confirm?reportVersion=1", learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
        notice("NoticeDelivered", s, now());
        notice("NoticeReturned", s, now()); // they knew: what the email did no longer matters
        assertNull(confirmDeadline());
        assertEquals(List.of(), checks());
        assertEquals(List.of("ACCEPTED"), money());
    }

    @Test
    void aFailedNoticeWaitsForTheAdminAndAResendStartsTheDay() throws Exception {
        complete();
        notice("NoticeFailed", s, now());
        assertEquals(List.of("NOTICE_FAILED"), checks());
        assertEquals("LOCKED", money().getLast());
        call(get("/api/v1/bookings/admin/checks"), admin, "ADMIN", null)
                .andExpect(jsonPath("$[0].sessionId").value(s.toString())).andExpect(jsonPath("$[0].reasons[0]").value("NOTICE_FAILED"));
        call(get("/api/v1/bookings/admin/checks"), learner, "LEARNER", null).andExpect(status().isForbidden());
        advance(Duration.ofDays(2));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());

        Instant told = now();
        notice("NoticeDelivered", s, told);
        assertEquals(List.of(), checks());
        assertEquals(told.plus(Duration.ofHours(24)), confirmDeadline());
        advance(Duration.ofHours(25));
        assertEquals("CONFIRMED", state());
        assertEquals("ACCEPTED", money().getLast());
    }

    @Test
    void anEmailReturnedInTimeStopsTheDay() throws Exception {
        complete();
        notice("NoticeDelivered", s, now());
        advance(Duration.ofHours(5));
        notice("NoticeReturned", s, now());
        assertNull(confirmDeadline());
        assertEquals(List.of("EMAIL_RETURNED"), checks());
        advance(Duration.ofDays(2));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());
        close("ACCEPT").andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertEquals(List.of(), checks());
        assertEquals("ACCEPTED", money().getLast());
        close("ACCEPT").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_OPEN_CHECK"));
    }

    @Test
    void anEmailReturnedAfterTheSystemAcceptedLocksTheMoney() throws Exception {
        complete();
        notice("NoticeDelivered", s, now());
        advance(Duration.ofHours(25));
        assertEquals("CONFIRMED", state());
        notice("NoticeReturned", s, now());
        assertEquals("CONFIRMED", state()); // the result stands until someone looks
        assertEquals(List.of("ACCEPTED", "LOCKED"), money());
        close("CASE").andExpect(jsonPath("$.checking").value(false));
        assertEquals("OPEN", jdbc.sql("SELECT status FROM cases WHERE id = ?").param(caseId()).query(String.class).single());
        assertEquals("CASE", jdbc.sql("SELECT result FROM session_checks WHERE session_id = ?").param(s).query(String.class).single());
        assertEquals("LOCKED", money().getLast());
    }

    @Test
    void aSessionTheTutorNeverStartedIsNotAcceptedAlone() throws Exception {
        complete();
        jdbc.sql("UPDATE sessions SET started_at = NULL WHERE id = ?").param(s).update();
        notice("NoticeDelivered", s, now());
        advance(Duration.ofHours(25));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());
        assertEquals(List.of("ODD_TIME"), checks());
        assertTrue(jobs.nextDue().isEmpty(), "a check does not stop the demo clock");
        session("/confirm?reportVersion=1", learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED")); // the learner still may
        assertEquals(List.of(), checks());
        assertEquals("ACCEPTED", money().getLast());
    }

    @Test
    void absenceNeedsTheContactLogAndTheDeliveredNotice() throws Exception {
        session("/learner-absent", tutor, "TUTOR", "{\"reason\":\"x\",\"contactChannel\":\"PHONE\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONTACT_LOG_INCOMPLETE"));
        session("/learner-absent", tutor, "TUTOR", "{\"reason\":\"x\",\"contactChannel\":\"PHONE\",\"contactedAt\":\"" + AppTime.instant().plusSeconds(600) + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONTACT_TIME_INVALID"));
        reportAbsent(false);
        advance(Duration.ofDays(2));
        Instant told = now();
        notice("NoticeDelivered", s, told);
        assertEquals(told.plus(Duration.ofDays(7)), at("SELECT penalty_deadline FROM session_incidents WHERE session_id = ?", s));
        advance(Duration.ofHours(25));
        assertEquals("LEARNER_ABSENT_PENDING", state());
        assertEquals(List.of("NO_CONTACT_LOG"), checks());
        close("ACCEPT").andExpect(jsonPath("$.status").value("LOCKED"));
    }

    /** Reported before the log was asked for (V15 marks it UNKNOWN): nobody knows whether the learner was called, so an admin looks. */
    @Test
    void anOldAbsenceWithoutALogIsNotConfirmedAlone() throws Exception {
        reportAbsent(false);
        jdbc.sql("UPDATE session_incidents SET contact_channel = 'UNKNOWN' WHERE session_id = ?").param(s).update();
        notice("NoticeDelivered", s, now());
        advance(Duration.ofHours(25));
        assertEquals("LEARNER_ABSENT_PENDING", state());
        assertEquals(List.of("NO_CONTACT_LOG"), checks());
    }

    @Test
    void anAbsenceWithEverythingIsConfirmedAtTheDeadline() throws Exception {
        reportAbsent(true);
        Instant told = now();
        notice("NoticeDelivered", s, told);
        assertEquals(told.plus(Duration.ofHours(24)), at("SELECT absent_deadline FROM sessions WHERE id = ?", s));
        advance(Duration.ofHours(25));
        assertEquals("LOCKED", state());
        // Returned now: the seven days to pay stop until an admin has looked.
        notice("NoticeReturned", s, now());
        advance(Duration.ofDays(10));
        assertEquals("LOCKED", state());
        close("ACCEPT").andExpect(jsonPath("$.status").value("LOCKED"));
        assertTrue(at("SELECT penalty_deadline FROM session_incidents WHERE session_id = ?", s).isAfter(AppTime.instant().plus(Duration.ofDays(5))));
    }

    @Test
    void theTutorHasThreeDaysFromTheDeliveryToAnswerACase() throws Exception {
        complete();
        session("/dispute", learner, "LEARNER", "{\"reason\":\"Dạy thiếu giờ\"}").andExpect(jsonPath("$.status").value("DISPUTED"));
        UUID c = caseId();
        String sql = "SELECT evidence_deadline FROM cases WHERE id = ?";
        assertNull(at(sql, c));
        call(get("/api/v1/bookings/cases/" + c), admin, "ADMIN", null).andExpect(jsonPath("$.tutorNotice").value("WAITING"));
        Instant told = now();
        notice("NoticeDelivered", c, told);
        assertEquals(told.plus(Duration.ofHours(72)), at(sql, c));
        notice("NoticeReturned", c, now());
        assertNull(at(sql, c));
        call(get("/api/v1/bookings/cases/" + c), admin, "ADMIN", null).andExpect(jsonPath("$.tutorNotice").value("RETURNED"))
                .andExpect(jsonPath("$.events[-1:].action").value("NOTICE_RETURNED"));
        for (UUID party : List.of(learner, tutor)) // what the mail server said about the tutor's address is for staff
            call(get("/api/v1/bookings/cases/" + c), party, party.equals(tutor) ? "TUTOR" : "LEARNER", null).andExpect(jsonPath("$.events[*].action").value("OPENED"));
        call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"x\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTICE_NOT_DELIVERED"));
        // Evidence from the tutor settles the question whatever the email did.
        call(post("/api/v1/bookings/cases/" + c + "/evidence"), tutor, "TUTOR", "{\"urls\":[\"https://drive.google.com/a\"]}").andExpect(status().isOk());
        call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"x\"}").andExpect(status().isOk());
    }

    @Test
    void whatWasWaitingBeforeTheUpgradeIsAskedForAgainOnce() throws Exception {
        complete();
        jdbc.sql("DELETE FROM deadline_notices").update();
        jobs.runDue();
        jobs.runDue();
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM deadline_notices WHERE subject_id = ?").param(s).query(Long.class).single());
        notice("NoticeDelivered", s, now());
        advance(Duration.ofHours(25));
        assertEquals("CONFIRMED", state());
    }
}
