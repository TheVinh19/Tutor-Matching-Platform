package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.booking.deadlines.NoticeResults;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;

/** P11, P14: evidence files, calls to a tutor who is missing, and stopping a tutor from taking new periods. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000", "booking.files.purge-delay=36000000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class CaseFilesPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired DemoJob jobs;
    @Autowired NoticeResults notices;
    @Autowired org.springframework.context.ApplicationContext beans;
    @MockitoBean TutorClient tutors;
    @MockitoBean Notifier notifier;
    @MockitoBean IdentityClient identity;
    @MockitoBean PaymentClient prices;
    MockMvc mvc;

    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();
    static final byte[] PDF = "%PDF-1.7 x".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    UUID plan;
    UUID s;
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

    ResultActions call(AbstractMockHttpServletRequestBuilder<?> req, UUID id, String role, String json) throws Exception {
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

    void notice(String type, UUID subject, Instant at) { NoticeEvents.send(jdbc, notices, type, subject, at); }

    List<String> strings(String sql, Object... params) { return jdbc.sql(sql).params(params).query(String.class).list(); }

    /** The learner objects to the taught lesson, or says that the tutor never came to the next one. */
    UUID disputed() throws Exception {
        call(post("/api/v1/bookings/sessions/" + s + "/complete"), tutor, "TUTOR", NoticeEvents.report(jdbc, s)).andExpect(status().isOk());
        call(post("/api/v1/bookings/sessions/" + s + "/dispute"), learner, "LEARNER", "{\"reason\":\"Dạy sai bài\"}").andExpect(status().isOk());
        return caseOf(s);
    }

    UUID missing() throws Exception {
        advance(Duration.ofMinutes(21 * 60 + 16));
        call(post("/api/v1/bookings/sessions/" + next + "/tutor-absent"), learner, "LEARNER", "{\"reason\":\"Gia sư không vào lớp\"}").andExpect(status().isOk());
        return caseOf(next);
    }

    UUID caseOf(UUID session) { return jdbc.sql("SELECT id FROM cases WHERE session_id = ?").param(session).query(UUID.class).single(); }

    ResultActions upload(UUID c, UUID who, String role, UUID batch, UUID clientId, String name, byte[] data) throws Exception {
        return call(multipart("/api/v1/bookings/cases/" + c + "/files").file(new MockMultipartFile("file", name, "text/html", data))
                .param("batchId", batch.toString()).param("clientId", clientId.toString()).param("note", "Ảnh chụp tin nhắn"), who, role, null);
    }

    ResultActions upload(UUID c, UUID who, String role) throws Exception { return upload(c, who, role, UUID.randomUUID(), UUID.randomUUID(), "tin nhan.pdf", PDF); }

    static org.springframework.test.web.servlet.ResultMatcher code(int status, String code) {
        return r -> { status().is(status).match(r); jsonPath("$.code").value(code).match(r); };
    }

    long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }

    void purge() throws Exception {
        var files = beans.getBean("caseFiles");
        var m = files.getClass().getDeclaredMethod("purge");
        m.setAccessible(true);
        m.invoke(files);
    }

    ResultActions decide(UUID c, String outcome) throws Exception {
        return call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", "{\"outcome\":\"" + outcome + "\",\"reason\":\"Đã đối chiếu\",\"noticeReviewed\":true}")
                .andExpect(status().isOk());
    }

    @Test
    void aFileIsReadOnlyByTheTwoPartiesAndStaffAndEveryReadIsRecorded() throws Exception {
        UUID c = disputed();
        upload(c, tutor, "TUTOR").andExpect(jsonPath("$.evidence[0].party").value("TUTOR")).andExpect(jsonPath("$.evidence[0].fileName").value("tin nhan.pdf"))
                .andExpect(jsonPath("$.evidence[0].mime").value("application/pdf")).andExpect(jsonPath("$.evidence[0].size").value(PDF.length))
                .andExpect(jsonPath("$.evidence[0].note").value("Ảnh chụp tin nhắn")).andExpect(jsonPath("$.evidence[0].url").isEmpty());
        UUID file = jdbc.sql("SELECT id FROM case_files WHERE case_id = ?").param(c).query(UUID.class).single();
        String url = "/api/v1/bookings/cases/files/" + file;
        for (var who : java.util.Map.of(learner, "LEARNER", tutor, "TUTOR", admin, "ADMIN", UUID.randomUUID(), "SUPPORT").entrySet()) {
            byte[] got = call(get(url), who.getKey(), who.getValue(), null).andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("attachment"))).andReturn().getResponse().getContentAsByteArray();
            assertArrayEquals(PDF, got);
        }
        for (String role : List.of("LEARNER", "TUTOR")) call(get(url), UUID.randomUUID(), role, null).andExpect(code(404, "FILE_NOT_FOUND"));
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        assertEquals(4, count("SELECT count(*) FROM case_file_reads WHERE file_id = ?", file));
        upload(c, UUID.randomUUID(), "LEARNER").andExpect(status().isForbidden());
        upload(c, admin, "ADMIN").andExpect(status().isForbidden());
    }

    @Test
    void filesAreCheckedAndCountedByTheServer() throws Exception {
        UUID c = disputed();
        UUID batch = UUID.randomUUID();
        UUID again = UUID.randomUUID();
        upload(c, learner, "LEARNER", batch, again, "a.pdf", "MZ program".getBytes()).andExpect(code(415, "FILE_TYPE"));
        upload(c, learner, "LEARNER", batch, again, "a.html", PDF).andExpect(code(415, "FILE_TYPE"));
        upload(c, learner, "LEARNER", batch, again, "a.pdf", java.util.Arrays.copyOf(PDF, 10 * 1024 * 1024 + 1)).andExpect(code(413, "FILE_TOO_LARGE"));
        for (int i = 0; i < 2; i++) upload(c, learner, "LEARNER", batch, again, "a.pdf", PDF).andExpect(jsonPath("$.evidence.length()").value(1)); // sent again after a lost answer
        for (int i = 0; i < 4; i++) upload(c, learner, "LEARNER", batch, UUID.randomUUID(), "a.pdf", PDF).andExpect(status().isOk());
        upload(c, learner, "LEARNER", batch, UUID.randomUUID(), "a.pdf", PDF).andExpect(code(409, "TOO_MANY_FILES"));
        upload(c, tutor, "TUTOR", batch, UUID.randomUUID(), "a.pdf", PDF).andExpect(status().isOk()); // the other side has its own count
        for (int i = 5; i < 30; i++) upload(c, learner, "LEARNER").andExpect(status().isOk());
        upload(c, learner, "LEARNER").andExpect(code(409, "TOO_MANY_IN_CASE"));
    }

    @Test
    void aFileOfTheTutorIsEvidenceAndHasTheSameDeadline() throws Exception {
        UUID c = disputed();
        notice("NoticeDelivered", c, AppTime.instant());
        upload(c, tutor, "TUTOR").andExpect(status().isOk());
        advance(Duration.ofHours(73));
        upload(c, tutor, "TUTOR").andExpect(code(409, "EVIDENCE_WINDOW_CLOSED"));
        call(get("/api/v1/bookings/cases/" + c), admin, "ADMIN", null).andExpect(jsonPath("$.suggestedOutcome").isEmpty());
        decide(c, "LEARNER_WRONG");
        upload(c, learner, "LEARNER").andExpect(status().isConflict());
        call(post("/api/v1/bookings/cases/" + c + "/appeal"), tutor, "TUTOR", "{\"reason\":\"x\"}").andExpect(status().isOk());
        upload(c, tutor, "TUTOR").andExpect(status().isOk());
        assertEquals(2, count("SELECT count(*) FROM case_evidence WHERE case_id = ?", c)); // nothing is ever replaced
    }

    @Test
    void filesStayNinetyDaysAfterThePeriodAndItsCasesAreOver() throws Exception {
        UUID c = disputed();
        upload(c, learner, "LEARNER").andExpect(status().isOk());
        UUID file = jdbc.sql("SELECT id FROM case_files WHERE case_id = ?").param(c).query(UUID.class).single();
        String kept = "SELECT count(*) FROM case_files WHERE case_id = ? AND data IS NOT NULL";
        decide(c, "LEARNER_WRONG");
        clock(Duration.ofDays(100).toMillis());
        purge();
        assertEquals(1, count(kept, c), "the period still runs");

        jdbc.sql("UPDATE sessions SET status = 'CONFIRMED' WHERE id = ?").param(next).update();
        jdbc.sql("UPDATE plans SET status = 'HOAN_TAT_NGHIA_VU', closed_at = app_now() - interval '100 days' WHERE id = ?").param(plan).update();
        call(post("/api/v1/bookings/cases/" + c + "/appeal"), learner, "LEARNER", "{\"reason\":\"x\"}").andExpect(status().isOk());
        purge();
        assertEquals(1, count(kept, c), "the case is open again");
        decide(c, "LEARNER_WRONG");
        purge();
        assertEquals(1, count(kept, c), "decided today");

        clock(Duration.ofDays(191).toMillis());
        purge();
        assertEquals(0, count(kept, c));
        call(get("/api/v1/bookings/cases/files/" + file), learner, "LEARNER", null).andExpect(code(410, "FILE_PURGED"));
        call(get("/api/v1/bookings/cases/" + c), learner, "LEARNER", null).andExpect(jsonPath("$.evidence[0].fileName").value("tin nhan.pdf"))
                .andExpect(jsonPath("$.evidence[0].purgedAt").isNotEmpty());
    }

    /** P11: two calls within 24 hours. It is only about reaching the tutor: neither the end of it nor too few calls decide anything. */
    @Test
    void callsToAMissingTutorAreCountedApartFromTheEvidenceDeadline() throws Exception {
        UUID c = missing();
        String url = "/api/v1/bookings/support/cases/" + c + "/contacts";
        UUID staff = UUID.randomUUID();
        call(post(url), staff, "SUPPORT", "{\"party\":\"LEARNER\",\"channel\":\"PHONE\",\"reached\":true,\"note\":\"Hỏi lại\"}")
                .andExpect(jsonPath("$.caseInfo.tutorContacts").value(0));
        call(post(url), staff, "SUPPORT", "{\"party\":\"TUTOR\",\"channel\":\"PHONE\",\"reached\":false,\"note\":\"Không nghe máy\"}")
                .andExpect(jsonPath("$.caseInfo.tutorContacts").value(1));
        advance(Duration.ofHours(25));
        call(post(url), staff, "SUPPORT", "{\"party\":\"TUTOR\",\"channel\":\"MESSAGE\",\"reached\":false,\"note\":\"Không trả lời\"}")
                .andExpect(jsonPath("$.caseInfo.tutorContacts").value(1)).andExpect(jsonPath("$.contacts.length()").value(3)); // too late to count
        call(get("/api/v1/bookings/admin/cases?status=OPEN"), admin, "ADMIN", null).andExpect(jsonPath("$[0].contactUntil").isNotEmpty()).andExpect(jsonPath("$[0].tutorContacts").value(1))
                .andExpect(jsonPath("$[0].evidenceDeadline").isEmpty()); // the notice has not even arrived
        assertEquals(List.of("OPEN"), strings("SELECT status FROM cases WHERE id = ?", c));
        assertEquals(List.of("TUTOR_ABSENT_REPORTED"), strings("SELECT status FROM sessions WHERE id = ?", next));
        for (var who : java.util.Map.of(learner, "LEARNER", tutor, "TUTOR").entrySet()) {
            call(get("/api/v1/bookings/cases/" + c), who.getKey(), who.getValue(), null).andExpect(jsonPath("$.caseInfo.tutorContacts").doesNotExist());
        }
        assertTrue(call(get("/api/v1/bookings/cases/" + disputed()), admin, "ADMIN", null).andReturn().getResponse().getContentAsString().contains("\"contactUntil\":null"));
    }

    @Test
    void aBlockedTutorTakesNoNewPeriodsButKeepsTheRunningOnes() throws Exception {
        when(tutors.requireApproved(any())).thenAnswer(inv -> new TutorClient.TutorProfile(inv.getArgument(0), "GS", "APPROVED", "FLEX", 1,
                List.of(new TutorClient.SubjectLevel("TOAN", "THPT")), false));
        UUID other = UUID.randomUUID();
        String wanted = "{\"tutorId\":\"" + tutor + "\",\"subjectCode\":\"TOAN\",\"levelCode\":\"THPT\",\"mode\":\"ONLINE\"}";
        UUID asked = UUID.fromString(com.jayway.jsonpath.JsonPath.read(call(post("/api/v1/bookings/plans"), other, "LEARNER", wanted).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.plan.id"));
        String url = "/api/v1/bookings/admin/tutors/" + tutor + "/blocks";
        call(post(url), tutor, "TUTOR", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        call(post(url), admin, "ADMIN", "{\"reason\":\"Mất liên lạc\"}").andExpect(jsonPath("$[0].reason").value("Mất liên lạc"));
        call(post(url), admin, "ADMIN", "{\"reason\":\"x\"}").andExpect(code(409, "ALREADY_BLOCKED"));

        call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", wanted).andExpect(code(409, "TUTOR_BLOCKED"));
        call(post("/api/v1/bookings/plans/" + asked + "/propose"), tutor, "TUTOR", "{\"startDate\":\"" + Schedule.today().plusDays(2) + "\",\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}")
                .andExpect(code(409, "TUTOR_BLOCKED"));
        call(post("/api/v1/bookings/sessions/" + s + "/complete"), tutor, "TUTOR", NoticeEvents.report(jdbc, s)).andExpect(status().isOk()); // lessons go on
        assertEquals(0, count("SELECT count(*) FROM money_outcomes WHERE outcome = 'LOCKED'"));

        call(post(url + "/lift"), admin, "ADMIN", "{\"reason\":\"Đã liên lạc được\"}").andExpect(jsonPath("$[0].liftReason").value("Đã liên lạc được"));
        call(post(url + "/lift"), admin, "ADMIN", "{\"reason\":\"x\"}").andExpect(code(409, "NOT_BLOCKED"));
        call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", wanted).andExpect(status().isCreated());
        call(post(url), admin, "ADMIN", "{\"reason\":\"Lần hai\"}").andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].liftedAt").isEmpty());
    }
}
