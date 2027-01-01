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

/** P04, P07, P08: the tutor's report, minutes made up in a later session, and the partial refund when they are not. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class ReportsPostgresTest {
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
    final String t0 = "Dạy chương 1";
    UUID plan;
    UUID s;
    /** The next lesson, tomorrow. */
    UUID next;

    @BeforeEach
    void taughtSession() {
        jdbc.sql("TRUNCATE plans, money_outcomes CASCADE").update(); // the clock stops at the deadlines of everything in the database
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(identity.learnerSnapshot(any())).thenReturn(new IdentityClient.LearnerSnapshot(null, null, null, null, null, null, null));
        plan = jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, payment_status, start_date, end_date, confirmed_at)
                VALUES (gen_random_uuid(), ?, ?, 'TOAN', 'THPT', 'ONLINE', 'CONFIRMED', 'PAID_HELD', app_now()::date - 7, app_now()::date + 21, app_now()) RETURNING id""")
                .params(learner, tutor).query(UUID.class).single();
        s = jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, started_at, price)
                VALUES (gen_random_uuid(), ?, ?, ?, app_now() - interval '3 hours', app_now() - interval '1 hour', app_now(), 'IN_PROGRESS', app_now() - interval '3 hours', 200000)
                RETURNING id""").params(plan, tutor, learner).query(UUID.class).single();
        next = jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, price)
                SELECT gen_random_uuid(), ?, ?, ?, m + interval '21 hours', m + interval '23 hours', m + interval '24 hours', 'SCHEDULED', 200000 FROM date_trunc('minute', app_now()) m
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

    void notice(String type, UUID subject, Instant at) { NoticeEvents.send(jdbc, notices, type, subject, at); }

    String state() { return jdbc.sql("SELECT status FROM sessions WHERE id = ?").param(s).query(String.class).single(); }

    Instant at(String sql, UUID id) {
        return jdbc.sql(sql).param(id).query((rs, n) -> Optional.ofNullable(rs.getObject(1, OffsetDateTime.class))).single().map(OffsetDateTime::toInstant).orElse(null);
    }

    Instant confirmDeadline() { return at("SELECT confirm_deadline FROM sessions WHERE id = ?", s); }

    List<String> strings(String sql, Object... params) { return jdbc.sql(sql).params(params).query(String.class).list(); }

    List<String> checks() { return strings("SELECT reason FROM session_checks WHERE session_id = ? AND closed_at IS NULL", s); }

    Instant start(UUID session) { return at("SELECT start_at FROM sessions WHERE id = ?", session); }

    String report(UUID session, int from, int to, String more) {
        return "{\"content\":\"" + t0 + "\",\"actualStart\":\"" + start(session).plus(Duration.ofMinutes(from)) + "\",\"actualEnd\":\"" + start(session).plus(Duration.ofMinutes(to))
                + "\",\"timeNote\":\"Bấm nút muộn\"" + more + "}";
    }

    ResultActions write(String json) throws Exception { return call(put("/api/v1/bookings/sessions/" + s + "/report"), tutor, "TUTOR", json); }

    static org.springframework.test.web.servlet.ResultMatcher code(int status, String code) {
        return r -> { status().is(status).match(r); jsonPath("$.code").value(code).match(r); };
    }

    void taught(int minutes) throws Exception {
        session("/complete", tutor, "TUTOR", "{\"report\":" + report(s, 0, minutes, minutes < 120 ? ",\"lengthNote\":\"Học viên tới muộn\"" : "") + "}").andExpect(status().isOk());
    }

    void teachNext(int minutes) throws Exception {
        advance(Duration.between(AppTime.instant(), start(next)).plusSeconds(1));
        call(post("/api/v1/bookings/sessions/" + next + "/start"), tutor, "TUTOR", null).andExpect(status().isOk());
        advance(Duration.ofMinutes(minutes));
        call(post("/api/v1/bookings/sessions/" + next + "/complete"), tutor, "TUTOR", "{\"report\":" + report(next, 0, minutes, "") + "}").andExpect(status().isOk());
    }

    /** 30 minutes of the first lesson promised for the next one, and agreed; the id of the promise. */
    UUID promised() throws Exception {
        session("/promises", tutor, "TUTOR", "{\"toSession\":\"" + next + "\",\"minutes\":31}").andExpect(code(409, "NOT_MISSING"));
        session("/promises", tutor, "TUTOR", "{\"toSession\":\"" + next + "\",\"minutes\":30,\"note\":\"Dạy tới 11:30\"}").andExpect(jsonPath("$.promises[0].status").value("PROPOSED"));
        UUID id = jdbc.sql("SELECT id FROM minute_promises WHERE from_session = ? AND status = 'PROPOSED'").param(s).query(UUID.class).single();
        call(post("/api/v1/bookings/promises/" + id + "/answer"), UUID.randomUUID(), "LEARNER", "{\"accept\":true}").andExpect(status().isForbidden());
        call(post("/api/v1/bookings/promises/" + id + "/answer"), learner, "LEARNER", "{\"accept\":true}").andExpect(jsonPath("$.promises[0].status").value("AGREED"));
        return id;
    }

    ResultActions done(UUID promise, int minutes) throws Exception {
        return call(post("/api/v1/bookings/promises/" + promise + "/done"), learner, "LEARNER", "{\"minutes\":" + minutes + "}");
    }

    ResultActions decide(UUID c, String outcome, String more) throws Exception {
        return call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", "{\"outcome\":\"" + outcome + "\",\"reason\":\"Đã đối chiếu\",\"noticeReviewed\":true" + more + "}");
    }

    UUID ask() throws Exception {
        session("/length-check", learner, "LEARNER", "{\"reason\":\"Chưa được bù 30 phút\"}").andExpect(status().isOk()).andExpect(jsonPath("$.mayAsk").value(false));
        return jdbc.sql("SELECT id FROM cases WHERE session_id = ? AND kind = 'SHORT'").param(s).query(UUID.class).single();
    }

    ResultActions exp() throws Exception { return call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), admin, "SERVICE", "{\"excluded\":[],\"reviewing\":[]}"); }

    String planStatus() { return strings("SELECT status FROM plans WHERE id = ?", plan).getFirst(); }

    @Test
    void withoutAReportNothingIsAcceptedAloneAndALateOneStartsTheDayAgain() throws Exception {
        session("/complete", tutor, "TUTOR", null).andExpect(jsonPath("$.reportDue").value(true));
        notice("NoticeDelivered", s, AppTime.instant());
        advance(Duration.ofHours(25));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());
        assertEquals(List.of("NO_REPORT"), checks());
        write(report(s, 0, 120, "")).andExpect(jsonPath("$.reports[0].minutes").value(120)).andExpect(jsonPath("$.missing").value(0));
        assertEquals(List.of(), checks());
        assertNull(confirmDeadline());
        notice("NoticeDelivered", s, AppTime.instant());
        advance(Duration.ofHours(25));
        assertEquals("CONFIRMED", state());
        assertEquals("ACCEPTED", strings("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version DESC", s).getFirst());
    }

    @Test
    void timesThatContradictAreExplainedOrRefusedAndEveryVersionStays() throws Exception {
        session("/complete", tutor, "TUTOR", null);
        write(report(s, 60, 60, "")).andExpect(code(400, "REPORT_TIMES_INVALID"));
        write(report(s, 90, 60, "")).andExpect(code(400, "REPORT_TIMES_INVALID"));
        write(report(s, 0, 600, "")).andExpect(code(400, "REPORT_TIMES_INVALID"));
        write(report(s, 0, 90, "")).andExpect(code(400, "LENGTH_NOTE_REQUIRED"));
        write(report(s, 0, 120, "").replace("Bấm nút muộn", " ")).andExpect(code(400, "TIME_NOTE_REQUIRED")); // "end" was pressed an hour after
        call(put("/api/v1/bookings/sessions/" + s + "/report"), UUID.randomUUID(), "TUTOR", report(s, 0, 120, "")).andExpect(status().isForbidden());
        write(report(s, 0, 120, "")).andExpect(status().isOk());
        Instant told = AppTime.instant().truncatedTo(ChronoUnit.MILLIS);
        notice("NoticeDelivered", s, told);

        write(report(s, 0, 120, "")).andExpect(code(400, "EDIT_REASON_REQUIRED"));
        write(report(s, 0, 120, ",\"editReason\":\"Ghi rõ hơn\"").replace(t0, "Dạy chương 1 và 2")).andExpect(status().isOk());
        assertEquals(told.plus(Duration.ofHours(24)), confirmDeadline()); // only the wording: the day goes on
        write(report(s, 0, 100, ",\"lengthNote\":\"Nghỉ sớm\",\"editReason\":\"Nhớ nhầm giờ\"")).andExpect(jsonPath("$.reports.length()").value(3))
                .andExpect(jsonPath("$.reports[0].minutes").value(100)).andExpect(jsonPath("$.reports[2].minutes").value(120));
        assertNull(confirmDeadline()); // C2: other times are told again
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM sessions WHERE id = ? AND started_at = start_at").param(s).query(Long.class).single(), "the server's time is not edited");

        call(get("/api/v1/bookings/sessions/" + s + "/report"), learner, "LEARNER", null).andExpect(jsonPath("$.missing").value(20)).andExpect(jsonPath("$.mayAsk").value(true));
        call(get("/api/v1/bookings/sessions/" + s + "/report"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
        session("/confirm?reportVersion=3", learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
        write(report(s, 0, 120, ",\"editReason\":\"x\"")).andExpect(status().isConflict());
    }

    /** K30: a minute late is still a lesson that is paid and counted, only without the points for being on time. */
    @Test
    void aLateStartCostsOnlyThePointsForBeingOnTime() throws Exception {
        taught(120);
        jdbc.sql("UPDATE sessions SET started_at = start_at + interval '1 minute' WHERE id = ?").param(s).update();
        session("/confirm?reportVersion=1", learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
        teachNext(120);
        call(post("/api/v1/bookings/sessions/" + next + "/confirm?reportVersion=1"), learner, "LEARNER", null).andExpect(status().isOk());
        assertEquals("HOAN_TAT_NGHIA_VU", planStatus());
        assertEquals(List.of("ACCEPTED", "ACCEPTED"), strings("SELECT outcome FROM money_outcomes WHERE session_id IN (?, ?)", s, next));
        exp().andExpect(jsonPath("$.stats.taughtSessions").value(2)).andExpect(jsonPath("$.stats.tutorFaultFailed").value(0))
                .andExpect(jsonPath("$.events[?(@.type == 'SESSION_ON_TIME')].key", org.hamcrest.Matchers.contains("session:" + next)))
                .andExpect(jsonPath("$.events[?(@.type == 'PERIOD_COMPLETED')]", org.hamcrest.Matchers.hasSize(1)));
    }

    /** K38: 90 minutes, then 150, of which the learner confirms 30 as made up. */
    @Test
    void minutesMadeUpInALaterLessonCostAndEarnNothingExtra() throws Exception {
        taught(90);
        UUID promise = promised();
        assertNull(confirmDeadline());
        done(promise, 30).andExpect(status().isConflict()); // not taught yet
        session("/confirm?reportVersion=1", learner, "LEARNER", null).andExpect(status().isOk());
        teachNext(150);
        done(promise, 31).andExpect(code(409, "NOT_TAUGHT"));
        done(promise, 30).andExpect(jsonPath("$.missing").value(0)).andExpect(jsonPath("$.mayAsk").value(false)).andExpect(jsonPath("$.promises[0].doneMinutes").value(30));
        done(promise, 30).andExpect(status().isConflict());
        session("/length-check", learner, "LEARNER", "{\"reason\":\"x\"}").andExpect(code(409, "NOTHING_TO_CHECK"));
        call(put("/api/v1/bookings/sessions/" + next + "/report"), tutor, "TUTOR", report(next, 0, 130, ",\"editReason\":\"x\"")).andExpect(code(409, "MINUTES_CONFIRMED"));
        call(post("/api/v1/bookings/sessions/" + next + "/confirm?reportVersion=1"), learner, "LEARNER", null).andExpect(status().isOk());
        assertEquals("HOAN_TAT_NGHIA_VU", planStatus());
        assertEquals(List.of("ACCEPTED", "ACCEPTED"), strings("SELECT outcome FROM money_outcomes WHERE session_id IN (?, ?)", s, next));
        exp().andExpect(jsonPath("$.stats.taughtSessions").value(2)).andExpect(jsonPath("$.events[?(@.type == 'SESSION_ON_TIME')].points", org.hamcrest.Matchers.hasSize(2)));
        assertEquals(2L, jdbc.sql("SELECT count(*) FROM sessions WHERE plan_id = ?").param(plan).query(Long.class).single());
    }

    /** K28, K29: the later lesson had only 120 minutes. Nothing happens by itself; the learner asks, and only a decision refunds. */
    @Test
    void aBrokenPromiseIsOnlyJudgedWhenTheLearnerAsks() throws Exception {
        taught(90);
        UUID promise = promised();
        notice("NoticeDelivered", s, AppTime.instant());
        teachNext(120);
        notice("NoticeDelivered", next, AppTime.instant());
        advance(Duration.ofHours(25));
        assertEquals("CONFIRMED", state());
        assertEquals("HOAN_TAT_NGHIA_VU", planStatus());
        assertEquals(List.of("AGREED"), strings("SELECT status FROM minute_promises WHERE id = ?", promise));
        done(promise, 30).andExpect(code(409, "NOT_TAUGHT"));

        UUID c = ask();
        assertEquals("CONFIRMED", state());
        assertEquals("LOCKED", strings("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version DESC", s).getFirst());
        exp().andExpect(jsonPath("$.stats.openIssues").value(1));
        decide(c, "TUTOR_SHORT", "").andExpect(code(400, "MISSING_MINUTES_REQUIRED"));
        decide(c, "TUTOR_SHORT", ",\"missingMinutes\":120").andExpect(status().isBadRequest());
        decide(c, "TUTOR_SHORT", ",\"missingMinutes\":30").andExpect(jsonPath("$.session.status").value("PARTIAL_REFUND")).andExpect(jsonPath("$.session.refundMinutes").value(30));
        assertEquals("PARTIAL 30", strings("SELECT outcome || ' ' || minutes FROM money_outcomes WHERE subject_id = ? ORDER BY version DESC", s).getFirst());
        assertTrue(strings("SELECT body::text FROM outbox WHERE body::text LIKE '%PARTIAL%' AND body::text LIKE ?", "%" + s + "%").getFirst().contains("30"));
        assertEquals("KET_THUC_CO_HOAN_MOT_PHAN", planStatus());
        exp().andExpect(jsonPath("$.stats.taughtSessions").value(1)).andExpect(jsonPath("$.stats.tutorFaultFailed").value(1)).andExpect(jsonPath("$.stats.openIssues").value(0))
                .andExpect(jsonPath("$.events[?(@.type == 'PERIOD_COMPLETED')]", org.hamcrest.Matchers.hasSize(0)))
                .andExpect(jsonPath("$.events[?(@.type == 'SESSION_ON_TIME')]", org.hamcrest.Matchers.hasSize(1)));
        call(get("/api/v1/bookings/internal/plans/" + plan + "/review-eligibility"), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$.status").value("KET_THUC_CO_HOAN_MOT_PHAN"))
                .andExpect(jsonPath("$.reviewsOpen").value(true)); // only a part was given back
        done(promise, 30).andExpect(status().isConflict()); // refunded: it cannot count as made up as well
        assertEquals(List.of("REFUNDED"), strings("SELECT status FROM minute_promises WHERE id = ?", promise));

        call(post("/api/v1/bookings/cases/" + c + "/appeal"), tutor, "TUTOR", "{\"reason\":\"Đã bù đủ\"}").andExpect(status().isOk());
        decide(c, "LEARNER_WRONG", "").andExpect(jsonPath("$.session.status").value("CONFIRMED")).andExpect(jsonPath("$.session.refundMinutes").value(org.hamcrest.Matchers.nullValue()));
        assertEquals("ACCEPTED", strings("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version DESC", s).getFirst());
        assertEquals("HOAN_TAT_NGHIA_VU", planStatus());
        assertEquals(List.of(), strings("SELECT kind FROM learner_strikes WHERE learner_id = ?", learner)); // the tutor's own report said it was short
    }

    /** The same 30 minutes at the same moment: made up, or refunded, never both. */
    @Test
    void makingUpAndRefundingExcludeEachOther() throws Exception {
        taught(90);
        UUID promise = promised();
        UUID c = ask();
        assertEquals("DISPUTED", state());
        teachNext(150);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> done(promise, 30).andReturn().getResponse().getStatus());
            var b = pool.submit(() -> decide(c, "TUTOR_SHORT", ",\"missingMinutes\":30").andReturn().getResponse().getStatus());
            assertEquals(List.of(200, 409), java.util.stream.Stream.of(a.get(), b.get()).sorted().toList());
        }
        if (state().equals("DISPUTED")) decide(c, "TUTOR_SHORT", ",\"missingMinutes\":1").andExpect(code(409, "MINUTES_MADE_UP")); // all of it was made up
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM minute_promises p JOIN sessions f ON f.id = p.from_session WHERE p.id = ? AND (p.status = 'DONE') <> (f.status = 'PARTIAL_REFUND')")
                .param(promise).query(Long.class).single());
    }
}
