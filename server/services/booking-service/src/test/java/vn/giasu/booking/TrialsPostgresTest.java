package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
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

/** Phase 3: a free hour with a tutor before a paid period. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class TrialsPostgresTest {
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
    /** 10:00 in three days. */
    OffsetDateTime at;

    @BeforeEach
    void openTutor() throws Exception {
        jdbc.sql("TRUNCATE plans, sessions, trials, trial_settings, availability_slots, money_outcomes CASCADE").update();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(identity.learnerSnapshot(any())).thenReturn(new IdentityClient.LearnerSnapshot("Chị Lan", "CHILD", "Bé An", 9, "Thi vào 10", "Hà Nội", null));
        when(identity.phone(learner)).thenReturn("0900000001");
        when(tutors.cards(any())).thenReturn(Map.of());
        when(tutors.travel(any(), any())).thenReturn(new TutorClient.Travel(true, true, 4));
        approve(tutor);
        at = LocalDate.now(Schedule.ZONE).plusDays(3).atTime(10, 0).atZone(Schedule.ZONE).toOffsetDateTime();
    }

    void approve(UUID id) throws Exception {
        when(tutors.requireApproved(id)).thenReturn(new TutorClient.TutorProfile(id, "Gia sư", "APPROVED", "FLEX", 1, List.of(new TutorClient.SubjectLevel("TOAN", "THCS")), false));
        jdbc.sql("""
                INSERT INTO availability_slots (id, tutor_id, day_of_week, start_time, end_time, mode, effective_from)
                SELECT gen_random_uuid(), ?, d, '08:00', '12:00', 'FLEX', app_now()::date FROM generate_series(1, 7) d""").param(id).update();
        call(put("/api/v1/bookings/trials/settings"), id, "TUTOR", "{\"open\":true}").andExpect(status().isOk());
    }

    ResultActions ask(UUID who, UUID of, OffsetDateTime start, String more) throws Exception {
        return call(post("/api/v1/bookings/trials"), who, "LEARNER", "{\"tutorId\":\"" + of + "\",\"subjectCode\":\"TOAN\",\"levelCode\":\"THCS\",\"mode\":\"" + (more.isEmpty() ? "ONLINE" : "OFFLINE")
                + "\",\"startAt\":\"" + start + "\"" + more + "}");
    }

    UUID asked(UUID who, UUID of, OffsetDateTime start) throws Exception {
        return UUID.fromString(JsonPath.read(ask(who, of, start, "").andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id"));
    }

    ResultActions trial(UUID id, String path, UUID who, String role, String json) throws Exception { return call(post("/api/v1/bookings/trials/" + id + path), who, role, json); }

    ResultActions accept(UUID id, UUID who) throws Exception { return trial(id, "/accept", who, "TUTOR", "{\"meetLink\":\"https://meet.google.com/abc\"}"); }

    ResultActions cancel(UUID id, UUID who, String role, String seen) throws Exception { return trial(id, "/cancel", who, role, "{\"reason\":\"Đổi ý\",\"expectedStatus\":\"" + seen + "\"}"); }

    ResultActions read(UUID id, UUID who, String role) throws Exception { return call(get("/api/v1/bookings/trials/" + id), who, role, null); }

    long rows(String where) { return jdbc.sql("SELECT count(*) FROM " + where).query(Long.class).single(); }

    @AfterEach
    void noticesReadWell() { NoticeTextTest.check(notifier); }

    @AfterEach
    void realTime() throws Exception { clock(0); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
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

    long sent(String type) {
        return mockingDetails(notifier).getInvocations().stream().filter(i -> i.getMethod().getName().equals("send") && List.of(i.getArguments()).contains(type)).count();
    }

    static ResultMatcher code(int status, String code) {
        return r -> { status().is(status).match(r); jsonPath("$.code").value(code).match(r); };
    }

    static final String PLACE = ",\"place\":{\"line\":\"12 Láng Hạ\",\"detail\":\"cổng xanh\",\"ward\":\"Láng Hạ\",\"province\":\"Hà Nội\",\"lat\":21.01,\"lng\":105.81}";

    @Test
    void anAcceptedTrialHoldsItsHourAndTouchesNothingElse() throws Exception {
        call(get("/api/v1/bookings/trials/tutors/" + tutor), learner, "LEARNER", null).andExpect(jsonPath("$.open").value(true)).andExpect(jsonPath("$.barredBy").doesNotExist());
        UUID id = asked(learner, tutor, at);
        assertEquals(0, rows("sessions")); // a request holds nothing
        read(id, tutor, "TUTOR").andExpect(jsonPath("$.partnerName").value("Chị Lan")).andExpect(jsonPath("$.student.studentName").value("Bé An")).andExpect(jsonPath("$.meetLink").doesNotExist());
        call(get("/api/v1/bookings/trials/" + id + "/contact"), tutor, "TUTOR", null).andExpect(code(409, "INVALID_STATUS"));
        accept(id, UUID.randomUUID()).andExpect(code(403, "NOT_TRIAL_PARTY"));
        accept(id, tutor).andExpect(jsonPath("$.status").value("ACCEPTED")).andExpect(jsonPath("$.meetLink").value("https://meet.google.com/abc"));
        accept(id, tutor).andExpect(code(409, "INVALID_STATUS"));
        call(get("/api/v1/bookings/trials/" + id + "/contact"), tutor, "TUTOR", null).andExpect(jsonPath("$.learnerPhone").value("0900000001"));
        read(id, UUID.randomUUID(), "LEARNER").andExpect(code(403, "NOT_TRIAL_PARTY"));
        read(id, admin, "ADMIN").andExpect(code(403, "NOT_TRIAL_PARTY"));

        // The calendar knows it, with the tutor's gap; nothing that is about periods does.
        UUID session = jdbc.sql("SELECT session_id FROM trials WHERE id = ?").param(id).query(UUID.class).single();
        String free = call(get("/api/v1/bookings/trials/tutors/" + tutor + "/free?mode=ONLINE&fromDate=" + at.toLocalDate()), UUID.randomUUID(), "LEARNER", null).andReturn().getResponse().getContentAsString();
        assertFalse(JsonPath.<List<String>>read(free, "$").stream().anyMatch(t -> OffsetDateTime.parse(t).toLocalDate().equals(at.toLocalDate()) && !OffsetDateTime.parse(t).toInstant().equals(at.minusHours(2).toInstant())), free);
        call(get("/api/v1/bookings/sessions/me"), learner, "LEARNER", null).andExpect(jsonPath("$.length()").value(0));
        call(get("/api/v1/bookings/sessions/" + session), learner, "LEARNER", null).andExpect(code(404, "SESSION_NOT_FOUND"));
        call(post("/api/v1/bookings/internal/support/links/check"), admin, "SERVICE", "{\"accountId\":\"" + learner + "\",\"sessionId\":\"" + session + "\"}").andExpect(status().isNotFound());

        advance(Duration.between(AppTime.instant(), at.plusMinutes(61).toInstant()));
        read(id, learner, "LEARNER").andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.meetLink").doesNotExist());
        assertEquals(2, sent("TRIAL_DONE"));
        assertEquals(4, sent("TRIAL_REMINDER")); // one jump of the demo clock over both of them: two for each side
        assertEquals(0, rows("money_outcomes") + rows("session_checks") + rows("cases"));
        call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), admin, "SERVICE", "{\"excluded\":[],\"reviewing\":[]}").andExpect(jsonPath("$.events").isEmpty()).andExpect(jsonPath("$.stats.taughtSessions").value(0));

        trial(id, "/feedback", tutor, "TUTOR", "{\"text\":\"Nắm chắc đại số\"}").andExpect(status().isOk());
        trial(id, "/choice", tutor, "TUTOR", "{\"choice\":\"CONTINUE\"}").andExpect(status().isForbidden());
        trial(id, "/choice", learner, "LEARNER", "{\"choice\":\"CONTINUE\"}").andExpect(jsonPath("$.choice").value("CONTINUE")).andExpect(jsonPath("$.tutorFeedback").value("Nắm chắc đại số"));
        assertEquals(0, rows("plans")); // it only opens the ordinary form
        ask(learner, tutor, at.plusDays(7), "").andExpect(code(409, "TRIAL_USED"));
    }

    @Test
    void theDoorIsShownOnlyWhileTheTwoHaveToMeet() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(ask(learner, tutor, at, PLACE).andExpect(jsonPath("$.address.line").value("12 Láng Hạ")).andReturn().getResponse().getContentAsString(), "$.id"));
        read(id, tutor, "TUTOR").andExpect(jsonPath("$.address").doesNotExist()).andExpect(jsonPath("$.ward").value("Láng Hạ")).andExpect(jsonPath("$.km").value(4));
        accept(id, tutor).andExpect(jsonPath("$.address.line").value("12 Láng Hạ")).andExpect(jsonPath("$.meetLink").doesNotExist());
        cancel(id, tutor, "TUTOR", "ACCEPTED").andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.address").doesNotExist());
        assertEquals(0, rows("sessions"));
        ask(learner, tutor, at, "").andExpect(status().isCreated()); // the tutor's own cancellation costs the learner nothing
    }

    @Test
    void requestsThatCameToNothingDoNotCountButALearnerWhoLetsGoDoes() throws Exception {
        UUID declined = asked(learner, tutor, at);
        ask(learner, tutor, at.plusDays(1), "").andExpect(code(409, "TRIAL_USED")); // one is waiting
        trial(declined, "/decline", tutor, "TUTOR", "{\"reason\":\"Bận\"}").andExpect(status().isOk());
        UUID withdrawn = asked(learner, tutor, at);
        cancel(withdrawn, learner, "LEARNER", "REQUESTED").andExpect(status().isOk());
        UUID late = asked(learner, tutor, at);
        advance(Duration.ofHours(25));
        read(late, learner, "LEARNER").andExpect(jsonPath("$.status").value("EXPIRED"));
        accept(late, tutor).andExpect(code(409, "INVALID_STATUS"));
        UUID kept = asked(learner, tutor, at);
        accept(kept, tutor).andExpect(status().isOk());
        cancel(kept, learner, "LEARNER", "REQUESTED").andExpect(code(409, "TRIAL_CHANGED")); // the page still said "withdraw"
        read(kept, learner, "LEARNER").andExpect(jsonPath("$.status").value("ACCEPTED"));
        cancel(kept, learner, "LEARNER", "ACCEPTED").andExpect(status().isOk());
        assertEquals(0, rows("sessions"));
        ask(learner, tutor, at, "").andExpect(code(409, "TRIAL_USED"));
    }

    @Test
    void whatTheTutorOffersIsLookedAtAgainWhenTheyAccept() throws Exception {
        UUID id = UUID.fromString(JsonPath.read(ask(learner, tutor, at, PLACE).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id"));
        TutorClient.TutorProfile now = tutors.requireApproved(tutor);
        when(tutors.requireApproved(tutor)).thenReturn(new TutorClient.TutorProfile(tutor, "Gia sư", "APPROVED", "FLEX", 1, List.of(), false));
        accept(id, tutor).andExpect(code(400, "SUBJECT_NOT_OFFERED"));
        when(tutors.requireApproved(tutor)).thenReturn(new TutorClient.TutorProfile(tutor, "Gia sư", "APPROVED", "ONLINE", 1, now.subjects(), false));
        accept(id, tutor).andExpect(code(400, "MODE_NOT_OFFERED"));
        when(tutors.requireApproved(tutor)).thenReturn(now);
        when(tutors.travel(any(), any())).thenReturn(new TutorClient.Travel(true, false, 30));
        accept(id, tutor).andExpect(code(409, "OUT_OF_TRAVEL_RANGE"));
        when(tutors.travel(any(), any())).thenReturn(new TutorClient.Travel(true, true, 4));
        jdbc.sql("UPDATE availability_slots SET start_time = '10:30', end_time = '12:30' WHERE tutor_id = ?").param(tutor).update();
        accept(id, tutor).andExpect(code(409, "OUTSIDE_AVAILABILITY"));
        assertEquals(0, rows("sessions"));
        jdbc.sql("UPDATE availability_slots SET start_time = '08:00', end_time = '12:00' WHERE tutor_id = ?").param(tutor).update();
        call(put("/api/v1/bookings/trials/settings"), tutor, "TUTOR", "{\"open\":false}").andExpect(status().isOk());
        accept(id, tutor).andExpect(jsonPath("$.status").value("ACCEPTED")); // the switch is only about new requests
    }

    @Test
    void threeInThirtyDaysAndNoneWithATutorTheyAlreadyPaid() throws Exception {
        for (int i = 0; i < 3; i++) {
            UUID other = UUID.randomUUID();
            approve(other);
            asked(learner, other, at.plusDays(i));
        }
        ask(learner, tutor, at, "").andExpect(code(409, "TRIAL_LIMIT"));
        call(get("/api/v1/bookings/trials/tutors/" + tutor), learner, "LEARNER", null).andExpect(jsonPath("$.barredBy").value("TRIAL_LIMIT"));
        jdbc.sql("UPDATE trials SET created_at = created_at - interval '31 days'").update();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, confirmed_at) VALUES (gen_random_uuid(), ?, ?, 'TOAN', 'THCS', 'ONLINE', 'HOAN_TAT_NGHIA_VU', app_now())").params(learner, tutor).update();
        ask(learner, tutor, at, "").andExpect(code(409, "ALREADY_LEARNING"));
    }

    @Test
    void onlyAFreeHourOfATutorWhoTakesTrials() throws Exception {
        ask(learner, tutor, at.withHour(11).plusMinutes(30), "").andExpect(code(409, "SLOT_NOT_AVAILABLE")); // 60 minutes do not fit before 12:00
        ask(learner, tutor, at.withHour(11), "").andExpect(status().isCreated());
        ask(UUID.randomUUID(), tutor, LocalDate.now(Schedule.ZONE).atTime(10, 0).atZone(Schedule.ZONE).toOffsetDateTime(), "").andExpect(code(409, "SLOT_NOT_AVAILABLE"));
        jdbc.sql("INSERT INTO tutor_blocks (id, tutor_id, reason, blocked_by) VALUES (gen_random_uuid(), ?, 'x', ?)").params(tutor, admin).update();
        ask(UUID.randomUUID(), tutor, at, "").andExpect(code(409, "TUTOR_BLOCKED"));
        jdbc.sql("DELETE FROM tutor_blocks").update();
        call(put("/api/v1/bookings/trials/settings"), tutor, "TUTOR", "{\"open\":false}").andExpect(status().isOk());
        ask(UUID.randomUUID(), tutor, at, "").andExpect(code(409, "TRIAL_CLOSED"));
        mvc.perform(get("/api/v1/bookings/trials/tutors/" + tutor)).andExpect(jsonPath("$.open").value(false)); // public
        mvc.perform(get("/api/v1/bookings/trials/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void aTrialAndALessonOrTwoAnswersAtOnceNeverShareTheTime() throws Exception {
        UUID mine = asked(learner, tutor, at);
        UUID theirs = asked(UUID.randomUUID(), tutor, at);
        assertEquals(List.of(200, 409), both(() -> accept(mine, tutor), () -> accept(theirs, tutor)));
        assertEquals(1, rows("sessions WHERE status = 'TRIAL'"));
        jdbc.sql("DELETE FROM trials").update();
        jdbc.sql("DELETE FROM sessions").update();
        UUID again = asked(learner, tutor, at);
        both(() -> accept(again, tutor), () -> cancel(again, learner, "LEARNER", "REQUESTED"));
        assertEquals(0, rows("trials WHERE status = 'CANCELLED' AND counts")); // withdrawing never uses the trial up, even a moment too late
        assertEquals(rows("trials WHERE status = 'ACCEPTED'"), rows("sessions")); // whoever was first, the hour is held only for an accepted one
        UUID plan = jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status) VALUES (gen_random_uuid(), ?, ?, 'TOAN', 'THCS', 'ONLINE', 'PROPOSED') RETURNING id")
                .params(UUID.randomUUID(), tutor).query(UUID.class).single();
        jdbc.sql("DELETE FROM trials").update();
        jdbc.sql("DELETE FROM sessions").update();
        UUID third = asked(learner, tutor, at);
        jdbc.sql("INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status) VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, 'HELD')")
                .params(plan, tutor, UUID.randomUUID(), at.minusHours(2).minusMinutes(30), at.minusMinutes(30), at.plusMinutes(30)).update();
        accept(third, tutor).andExpect(code(409, "SCHEDULE_CONFLICT")); // the gap counts too
        read(third, tutor, "TUTOR").andExpect(jsonPath("$.status").value("REQUESTED"));
    }

    /** The statuses of two calls made together, in order of size. */
    List<Integer> both(Callable<ResultActions> a, Callable<ResultActions> b) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Integer> result = new ArrayList<>();
            for (Future<ResultActions> f : pool.invokeAll(List.of(a, b))) result.add(f.get().andReturn().getResponse().getStatus());
            return result.stream().sorted().toList();
        }
    }
}
