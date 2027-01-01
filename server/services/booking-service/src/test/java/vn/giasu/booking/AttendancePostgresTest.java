package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.test.web.servlet.ResultMatcher;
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

/** Phase 3: who says they are ready or present, the lesson whose start was forgotten, and the breaks in a lesson. Nothing here moves money by itself. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class AttendancePostgresTest {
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
    UUID plan;
    /** A lesson that starts in two hours. */
    UUID s;

    @BeforeEach
    void lesson() {
        jdbc.sql("TRUNCATE plans, money_outcomes CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        plan = jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, payment_status, start_date, end_date, confirmed_at, learner_name, learner_kind, student_name)
                VALUES (gen_random_uuid(), ?, ?, 'TOAN', 'THPT', 'ONLINE', 'CONFIRMED', 'PAID_HELD', app_now()::date - 7, app_now()::date + 21, app_now(), 'Chị Lan', 'CHILD', 'Bé An') RETURNING id""")
                .params(learner, tutor).query(UUID.class).single();
        s = jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, price)
                SELECT gen_random_uuid(), ?, ?, ?, m + interval '2 hours', m + interval '4 hours', m + interval '5 hours', 'SCHEDULED', 200000 FROM date_trunc('minute', app_now()) m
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

    List<String> strings(String sql, Object... params) { return jdbc.sql(sql).params(params).query(String.class).list(); }

    Instant start(UUID session) { return at("SELECT start_at FROM sessions WHERE id = ?", session); }

    /** Minutes from the start of the lesson; the clock only goes ahead. */
    void at(int minutes) throws Exception { advance(Duration.between(AppTime.instant(), start(s).plus(Duration.ofMinutes(minutes))).plusSeconds(1)); }

    ResultActions mark(UUID who, String role, String kind, Instant seen) throws Exception {
        return session("/attendance", who, role, "{\"kind\":\"" + kind + "\",\"startAt\":\"" + seen + "\"}");
    }

    void bothPresent() throws Exception {
        mark(learner, "LEARNER", "PRESENT", start(s)).andExpect(status().isOk());
        mark(tutor, "TUTOR", "PRESENT", start(s)).andExpect(status().isOk());
    }

    String report(int from, int to, String more) {
        return "{\"report\":{\"content\":\"Ôn chương 1\",\"actualStart\":\"" + start(s).plus(Duration.ofMinutes(from)) + "\",\"actualEnd\":\"" + start(s).plus(Duration.ofMinutes(to)) + "\"" + more + "}}";
    }

    long sent(String type) {
        return mockingDetails(notifier).getInvocations().stream().filter(i -> i.getMethod().getName().equals("send") && List.of(i.getArguments()).contains(type)).count();
    }

    static ResultMatcher code(int status, String code) {
        return r -> { status().is(status).match(r); jsonPath("$.code").value(code).match(r); };
    }

    @Test
    void eachSideSpeaksForItselfInItsTimeAndTheFirstPressStays() throws Exception {
        mark(learner, "LEARNER", "READY", start(s)).andExpect(code(409, "TOO_EARLY"));
        at(-60);
        mark(learner, "LEARNER", "READY", start(s)).andExpect(status().isOk()).andExpect(jsonPath("$.marks[0].party").value("LEARNER"))
                .andExpect(jsonPath("$.marks[0].onBehalfOf").value("Bé An")).andExpect(jsonPath("$.session.status").value("SCHEDULED"));
        mark(learner, "LEARNER", "PRESENT", start(s)).andExpect(code(409, "TOO_EARLY"));
        mark(UUID.randomUUID(), "LEARNER", "READY", start(s)).andExpect(code(403, "NOT_SESSION_PARTY"));
        mark(UUID.randomUUID(), "TUTOR", "READY", start(s)).andExpect(code(403, "NOT_SESSION_PARTY"));
        mark(admin, "ADMIN", "READY", start(s)).andExpect(status().isForbidden());
        Instant first = at("SELECT at FROM session_attendance WHERE session_id = ?", s);
        at(-15);
        mark(learner, "LEARNER", "READY", start(s)).andExpect(jsonPath("$.marks.length()").value(1));
        assertEquals(first, at("SELECT at FROM session_attendance WHERE session_id = ?", s));
        session("/start", tutor, "TUTOR", null).andExpect(status().isOk());
        call(get("/api/v1/bookings/sessions/" + s + "/attendance"), learner, "LEARNER", null).andExpect(jsonPath("$.marks.length()").value(2))
                .andExpect(jsonPath("$.marks[1].party").value("TUTOR")).andExpect(jsonPath("$.marks[1].kind").value("PRESENT")).andExpect(jsonPath("$.marks[1].onBehalfOf").doesNotExist());
        call(get("/api/v1/bookings/sessions/" + s + "/attendance"), admin, "SUPPORT", null).andExpect(status().isOk());
        call(get("/api/v1/bookings/sessions/" + s + "/attendance"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());
        at(121);
        mark(learner, "LEARNER", "PRESENT", start(s)).andExpect(code(409, "SESSION_OVER"));
    }

    @Test
    void manyTabsAtOnceLeaveOneMark() throws Exception {
        at(-10);
        Instant seen = start(s);
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Integer>> answers = new ArrayList<>();
            for (int i = 0; i < 8; i++) answers.add(pool.submit(() -> mark(learner, "LEARNER", "PRESENT", seen).andReturn().getResponse().getStatus()));
            for (Future<Integer> f : answers) assertEquals(200, f.get());
        }
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM session_attendance WHERE session_id = ?").param(s).query(Long.class).single());
    }

    @Test
    void aMoveLeavesTheOldMarksBehindAndRefusesAPageFromBefore() throws Exception {
        at(-14);
        Instant old = start(s);
        bothPresent();
        jdbc.sql("UPDATE sessions SET start_at = start_at + interval '10 minutes', end_at = end_at + interval '10 minutes', block_until = block_until + interval '10 minutes' WHERE id = ?").param(s).update();
        mark(learner, "LEARNER", "READY", old).andExpect(code(409, "SESSION_MOVED"));
        call(get("/api/v1/bookings/sessions/" + s + "/attendance"), learner, "LEARNER", null).andExpect(jsonPath("$.marks.length()").value(0));
        at(121);
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Quên bấm\"")).andExpect(code(409, "INVALID_STATUS"));
    }

    @Test
    void aForgottenStartIsRemindedOnceThenHandedInLateAndNeverAcceptedAlone() throws Exception {
        at(0);
        mark(learner, "LEARNER", "PRESENT", start(s));
        at(11);
        assertEquals(0, sent("SESSION_NOT_STARTED")); // only one side is there: nobody is told anything
        mark(tutor, "TUTOR", "PRESENT", start(s));
        jobs.runDue();
        jobs.runDue();
        assertEquals(1, sent("SESSION_NOT_STARTED"));
        session("/complete", tutor, "TUTOR", report(0, 10, "")).andExpect(code(409, "INVALID_STATUS")); // still time to press "start"
        at(121);
        session("/start", tutor, "TUTOR", null).andExpect(code(409, "SESSION_OVER"));
        session("/complete", tutor, "TUTOR", null).andExpect(code(400, "LATE_REPORT_REQUIRED"));
        session("/complete", tutor, "TUTOR", report(0, 120, "")).andExpect(code(400, "TIME_NOTE_REQUIRED"));
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Quên bấm bắt đầu\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_PENDING_CONFIRM")).andExpect(jsonPath("$.startedAt").doesNotExist());
        notice("NoticeDelivered", s, AppTime.instant());
        advance(Duration.ofHours(25));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());
        assertEquals(List.of("ODD_TIME"), strings("SELECT reason FROM session_checks WHERE session_id = ? AND closed_at IS NULL", s));
        session("/confirm?reportVersion=1", learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
        call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), admin, "SERVICE", "{\"excluded\":[],\"reviewing\":[]}")
                .andExpect(jsonPath("$.events[?(@.type == 'SESSION_ON_TIME')]").isEmpty()).andExpect(jsonPath("$.stats.taughtSessions").value(1));
        assertEquals(1, strings("SELECT outcome FROM money_outcomes WHERE subject_id = ? AND outcome = 'ACCEPTED'", s).size());
    }

    @Test
    void withoutBothPresentNothingIsHandedInLate() throws Exception {
        at(0);
        mark(tutor, "TUTOR", "PRESENT", start(s));
        at(121);
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Quên bấm\"")).andExpect(code(409, "INVALID_STATUS"));
        assertEquals("SCHEDULED", state());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM money_outcomes").query(Long.class).single()); // and nobody is fined for not pressing
    }

    @Test
    void aStartFromBeforeTheMakeupIsForgottenWithIt() throws Exception {
        at(0);
        session("/start", tutor, "TUTOR", null);
        at(16);
        session("/learner-absent", tutor, "TUTOR", "{\"reason\":\"Không vào lớp\",\"contactChannel\":\"PHONE\",\"contactedAt\":\"" + AppTime.instant() + "\"}").andExpect(status().isOk());
        jdbc.sql("UPDATE sessions SET status = 'MAKEUP_PENDING' WHERE id = ?").param(s).update(); // the penalty was paid
        jdbc.sql("UPDATE session_incidents SET penalty = 'PAID', pick_deadline = app_now() + interval '7 days', makeup_until = app_now()::date + 14 WHERE session_id = ?").param(s).update();
        jdbc.sql("""
                INSERT INTO availability_slots (id, tutor_id, day_of_week, start_time, end_time, mode, effective_from)
                SELECT gen_random_uuid(), ?, d, '08:00', '22:00', 'FLEX', app_now()::date FROM generate_series(1, 7) d""").param(tutor).update();
        Instant moved = LocalDate.now(AppTime.clock(Schedule.ZONE)).plusDays(2).atTime(9, 0).atZone(Schedule.ZONE).toInstant();
        session("/reschedule", learner, "LEARNER", "{\"startAt\":\"" + moved + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.startedAt").doesNotExist());
        at(0);
        bothPresent();
        at(121);
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Quên bấm\"")).andExpect(status().isOk());
        notice("NoticeDelivered", s, AppTime.instant());
        advance(Duration.ofHours(25));
        assertEquals("COMPLETED_PENDING_CONFIRM", state());
    }

    @Test
    void breaksCountAgainstTheLengthAndAreToldAgain() throws Exception {
        at(0);
        session("/start", tutor, "TUTOR", null);
        at(136);
        assertEquals(1, sent("SESSION_NOT_ENDED"));
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Mất mạng\",\"breakMinutes\":30")).andExpect(code(400, "LENGTH_NOTE_REQUIRED"));
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Mất mạng\",\"breakMinutes\":120")).andExpect(code(400, "REPORT_TIMES_INVALID"));
        session("/complete", tutor, "TUTOR", report(0, 120, ",\"timeNote\":\"Mất mạng\",\"lengthNote\":\"Mất mạng\",\"breakMinutes\":30")).andExpect(jsonPath("$.reportedMinutes").value(90));
        notice("NoticeDelivered", s, AppTime.instant());
        String edit = report(0, 120, ",\"timeNote\":\"Mất mạng\",\"lengthNote\":\"Mất mạng\",\"editReason\":\"Nhớ lại\",\"breakMinutes\":20");
        call(put("/api/v1/bookings/sessions/" + s + "/report"), tutor, "TUTOR", edit.substring(10, edit.length() - 1)).andExpect(jsonPath("$.missing").value(20))
                .andExpect(jsonPath("$.reports[1].breakMinutes").value(30));
        assertNull(at("SELECT confirm_deadline FROM sessions WHERE id = ?", s)); // asked again, the day starts over
        session("/confirm?reportVersion=1", learner, "LEARNER", null).andExpect(code(409, "REPORT_CHANGED"));
        session("/confirm", learner, "LEARNER", null).andExpect(code(409, "REPORT_CHANGED")); // a page that never showed the report
        session("/confirm?reportVersion=2", learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void contactsAreWrittenDownByEitherSideUpToALimitAndTheLinkMayChangeDuringTheLesson() throws Exception {
        session("/contacts", tutor, "TUTOR", "{\"channel\":\"PHONE\"}").andExpect(code(409, "CONTACT_TIME_INVALID"));
        at(5);
        session("/contacts", learner, "LEARNER", "{\"channel\":\"MESSAGE\",\"note\":\"Em đang vào\"}").andExpect(jsonPath("$.contacts[0].note").value("Em đang vào"));
        for (int i = 0; i < 10; i++) session("/contacts", tutor, "TUTOR", "{\"channel\":\"PHONE\"}").andExpect(status().isOk());
        session("/contacts", tutor, "TUTOR", "{\"channel\":\"PHONE\"}").andExpect(code(409, "TOO_MANY_CONTACTS"));
        session("/contacts", UUID.randomUUID(), "TUTOR", "{\"channel\":\"PHONE\"}").andExpect(status().isForbidden());
        session("/start", tutor, "TUTOR", null);
        call(put("/api/v1/bookings/sessions/" + s + "/meet-link"), tutor, "TUTOR", "{\"meetLink\":\"https://meet.google.com/new\"}").andExpect(jsonPath("$.meetLink").value("https://meet.google.com/new"));
        assertEquals(1, sent("MEET_LINK_CHANGED"));
    }
}
