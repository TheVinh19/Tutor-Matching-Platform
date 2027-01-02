package vn.giasu.booking;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.giasu.booking.NoticeTextTest.shown;

import com.jayway.jsonpath.JsonPath;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.booking.deadlines.NoticeResults;
import vn.giasu.booking.holds.HoldJobs;
import vn.giasu.booking.plans.PlanPayments;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.DemoJob;

/** Availability, plan/session lifecycle and double-booking protection on real PostgreSQL. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
class BookingApiPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired HoldJobs jobs;
    @Autowired DemoJob schedule;
    @Autowired PlanPayments payments;
    @Autowired ProcessedEvents processed;
    @Autowired NoticeResults notices;
    @MockitoBean TutorClient tutors;
    @MockitoBean Notifier notifier;
    @MockitoBean IdentityClient identity;
    MockMvc mvc;

    /** Monday at least a week away, so the first session is always > 12h ahead. */
    final LocalDate monday = Schedule.today().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(1);

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(identity.learnerSnapshot(any())).thenReturn(new IdentityClient.LearnerSnapshot(null, null, null, null, null, null, null));
        when(tutors.requireApproved(any())).thenAnswer(inv -> new TutorClient.TutorProfile(inv.getArgument(0), "GS", "APPROVED", "FLEX", 1,
                List.of(new TutorClient.SubjectLevel("TOAN", "THPT")), false));
    }

    @AfterEach
    void noticesReadWell() { NoticeTextTest.check(notifier); }

    String token(UUID id, String role) { return "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue(); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        if (id != null) req.header("Authorization", token(id, role));
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    void openMondayMorning(UUID tutor) throws Exception {
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", """
                {"dayOfWeek":1,"startTime":"08:00","endTime":"12:00","mode":"FLEX","effectiveFrom":"%s"}""".formatted(Schedule.today()))
                .andExpect(status().isCreated());
    }

    UUID requestPlan(UUID learner, UUID tutor) throws Exception {
        String body = call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","note":"Ôn thi"}""".formatted(tutor))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.plan.status").value("REQUESTED"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.plan.id"));
    }

    /** payment-service's PaymentSucceeded for the plan's current proposal and held sessions; returns the event as delivered. */
    String pay(UUID plan) { return pay(plan, null); }

    /** paidAt: when the learner paid, as payment reports it; null leaves it out, like an event from before it was sent. */
    String pay(UUID plan, java.time.Instant paidAt) {
        String version = jdbc.sql("SELECT proposed_at FROM plans WHERE id = ?").param(plan).query(java.time.OffsetDateTime.class).single()
                .toInstant().toString();
        List<String> held = jdbc.sql("SELECT id::text FROM sessions WHERE plan_id = ? AND status = 'HELD'").param(plan).query(String.class).list();
        String event = """
                {"eventId":"%s","type":"PaymentSucceeded","payload":{"chargeId":"%s","planId":"%s","planVersion":"%s","kind":"PLAN",
                "amount":800000,%s"sessionIds":[%s]}}""".formatted(UUID.randomUUID(), UUID.randomUUID(), plan, version,
                paidAt == null ? "" : "\"paidAt\":\"" + paidAt + "\",", held.stream().map(id -> "\"" + id + "\"").collect(java.util.stream.Collectors.joining(",")));
        return pay(event);
    }

    String pay(String event) {
        payments.handle(processed.parse(event));
        return event;
    }

    long outboxCount(UUID plan, String type) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE event_key = ? AND body LIKE ?").params(plan.toString(), "%\"type\":\"" + type + "\"%")
                .query(Long.class).single();
    }

    ResultActions propose(UUID tutor, UUID plan, String startTime) throws Exception {
        return call(post("/api/v1/bookings/plans/" + plan + "/propose"), tutor, "TUTOR", """
                {"startDate":"%s","slots":[{"dayOfWeek":1,"startTime":"%s"}],"meetLink":"https://meet.google.com/abc"}""".formatted(monday, startTime));
    }

    @Test
    void availabilityRules() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        String today = Schedule.today().toString();
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", """
                {"dayOfWeek":1,"startTime":"10:00","endTime":"14:00","mode":"ONLINE","effectiveFrom":"%s"}""".formatted(today))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AVAILABILITY_OVERLAP"));
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", """
                {"dayOfWeek":2,"startTime":"07:00","endTime":"10:00","mode":"ONLINE","effectiveFrom":"%s"}""".formatted(today))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TIME_RANGE"));
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", """
                {"dayOfWeek":2,"startTime":"18:00","endTime":"19:30","mode":"ONLINE","effectiveFrom":"%s"}""".formatted(today))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TIME_RANGE"));
        call(post("/api/v1/bookings/availability"), UUID.randomUUID(), "LEARNER", """
                {"dayOfWeek":2,"startTime":"18:00","endTime":"22:00","mode":"ONLINE","effectiveFrom":"%s"}""".formatted(today))
                .andExpect(status().isForbidden());

        call(get("/api/v1/bookings/availability/tutors/" + tutor), null, null, null).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        String internal = "/api/v1/bookings/internal/availability/tutors?day=1&from=09:00&to=11:00&fromDate=" + monday + "&toDate=" + monday.plusWeeks(3);
        call(get(internal), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
        call(get(internal), UUID.randomUUID(), "SERVICE", null).andExpect(status().isOk()).andExpect(jsonPath("$", hasItem(tutor.toString())));
        // Windows for the other study mode only do not count.
        jdbc.sql("UPDATE availability_slots SET mode = 'ONLINE' WHERE tutor_id = ?").param(tutor).update();
        call(get(internal + "&mode=ONLINE"), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$", hasItem(tutor.toString())));
        call(get(internal + "&mode=OFFLINE"), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$", org.hamcrest.Matchers.not(hasItem(tutor.toString()))));
        call(get(internal + "&mode=FLEX"), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$", hasItem(tutor.toString())));

        String slotId = JsonPath.read(call(get("/api/v1/bookings/availability/me"), tutor, "TUTOR", null).andReturn().getResponse().getContentAsString(), "$[0].id");
        call(delete("/api/v1/bookings/availability/" + slotId), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
        call(delete("/api/v1/bookings/availability/" + slotId), tutor, "TUTOR", null).andExpect(status().isNoContent());
    }

    @Test
    void calendarFlowTutorPicksFromLearnerSlots() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        String saveUrl = "/api/v1/bookings/availability/me";
        call(put(saveUrl), tutor, "TUTOR", """
                {"windows":[{"dayOfWeek":1,"startTime":"08:00","endTime":"09:30"}]}""")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TIME_RANGE"));
        call(put(saveUrl), tutor, "TUTOR", """
                {"windows":[{"dayOfWeek":1,"startTime":"08:00","endTime":"12:00"},{"dayOfWeek":1,"startTime":"11:00","endTime":"14:00"}]}""")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AVAILABILITY_OVERLAP"));
        // Monday 08-12 and Wednesday 08-13: the two examples from the spec.
        call(put(saveUrl), tutor, "TUTOR", """
                {"windows":[{"dayOfWeek":1,"startTime":"08:00","endTime":"12:00"},{"dayOfWeek":3,"startTime":"08:00","endTime":"13:00"}]}""")
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));

        String request = """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","sessionsPerWeek":2,"startDate":"%s","weeks":4,"preferredSlots":%s}""";
        String two = "[{\"dayOfWeek\":1,\"startTime\":\"09:00\"},{\"dayOfWeek\":3,\"startTime\":\"08:00\"}]";
        String three = "[{\"dayOfWeek\":1,\"startTime\":\"09:00\"},{\"dayOfWeek\":3,\"startTime\":\"08:00\"},{\"dayOfWeek\":3,\"startTime\":\"11:00\"}]";
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", request.formatted(tutor, monday, "[{\"dayOfWeek\":1,\"startTime\":\"09:00\"}]"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WRONG_SLOT_COUNT"));
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", request.formatted(tutor, monday, three))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WRONG_SLOT_COUNT")); // exactly 2, not more
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", request.formatted(tutor, monday,
                "[{\"dayOfWeek\":3,\"startTime\":\"08:00\"},{\"dayOfWeek\":3,\"startTime\":\"11:00\"}]"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ONE_SLOT_PER_DAY"));
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", request.formatted(tutor, monday,
                "[{\"dayOfWeek\":1,\"startTime\":\"10:30\"},{\"dayOfWeek\":3,\"startTime\":\"08:00\"}]"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTSIDE_AVAILABILITY")); // 10:30-12:30 > 12:00
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","preferredSlots":%s}""".formatted(tutor, two))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INCOMPLETE_PREFERENCES"));
        String body = call(post("/api/v1/bookings/plans"), learner, "LEARNER", request.formatted(tutor, monday, two))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.plan.sessionsPerWeek").value(2))
                .andExpect(jsonPath("$.preferredSlots", hasSize(2))).andReturn().getResponse().getContentAsString();
        UUID plan = UUID.fromString(JsonPath.read(body, "$.plan.id"));
        // A period has at least 28 days, whoever writes the dates.
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", request.replace("\"weeks\":4", "\"weeks\":3").formatted(tutor, monday, two))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        String proposeUrl = "/api/v1/bookings/plans/" + plan + "/propose";
        call(post(proposeUrl), tutor, "TUTOR", """
                {"startDate":"%s","endDate":"%s","slots":[{"dayOfWeek":1,"startTime":"09:00"},{"dayOfWeek":3,"startTime":"08:00"}]}"""
                .formatted(monday, monday.plusDays(26))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        call(post(proposeUrl), tutor, "TUTOR", """
                {"slots":[{"dayOfWeek":1,"startTime":"09:00"}]}""").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WRONG_SLOT_COUNT"));
        call(post(proposeUrl), tutor, "TUTOR", """
                {"slots":[{"dayOfWeek":1,"startTime":"09:00"},{"dayOfWeek":3,"startTime":"10:00"}]}""")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_PREFERRED_SLOT"));
        call(post(proposeUrl), tutor, "TUTOR", """
                {"slots":[{"dayOfWeek":1,"startTime":"09:00"},{"dayOfWeek":3,"startTime":"08:00"}]}""")
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessions", hasSize(8)))
                .andExpect(jsonPath("$.plan.endDate").value(monday.plusWeeks(4).minusDays(1).toString()));

        // Mon 08-12 minus 09-11 (+60 min each side) leaves nothing >= 2h; Wed 08-13 minus 08-10 (+60) leaves 11-13.
        call(get("/api/v1/bookings/availability/tutors/" + tutor + "/free?weeks=2&fromDate=" + monday), null, null, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].dayOfWeek").value(3))
                .andExpect(jsonPath("$[0].startTime").value(org.hamcrest.Matchers.startsWith("11:00")))
                .andExpect(jsonPath("$[0].endTime").value(org.hamcrest.Matchers.startsWith("13:00")));
    }

    /** The learner asked for four weeks and the tutor answers days after the first of them: still 28 days, from today. */
    @Test
    void aLateAnswerStillMakesAPeriodOfFourWeeks() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        LocalDate today = Schedule.today();
        for (int day = 1; day <= 7; day++) window(tutor, day, "08:00", "22:00", "FLEX", Schedule.today(), null);
        String body = call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","startDate":"%s","weeks":4,"sessionsPerWeek":1,
                 "preferredSlots":[{"dayOfWeek":3,"startTime":"08:00"}]}""".formatted(tutor, today.plusDays(2)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID plan = UUID.fromString(JsonPath.read(body, "$.plan.id"));
        jdbc.sql("UPDATE plans SET start_date = ?, end_date = ? WHERE id = ?").params(today.minusDays(4), today.plusDays(23), plan).update();
        call(post("/api/v1/bookings/plans/" + plan + "/propose"), tutor, "TUTOR", """
                {"slots":[{"dayOfWeek":3,"startTime":"08:00"}]}""").andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.startDate").value(today.toString())).andExpect(jsonPath("$.plan.endDate").value(today.plusDays(27).toString()));
    }

    @Test
    void requestProposeConfirmCompleteAndPlanCloses() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID plan = requestPlan(learner, tutor);
        verify(notifier).send(eq(tutor), eq("PLAN_REQUESTED"), anyString(), anyString(), eq("PLAN"), eq(plan));

        call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"VAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SUBJECT_NOT_OFFERED"));
        propose(tutor, plan, "11:00").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTSIDE_AVAILABILITY"));
        propose(tutor, plan, "07:00").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SLOT"));
        propose(UUID.randomUUID(), plan, "08:00").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_PLAN_TUTOR"));

        propose(tutor, plan, "08:00").andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.status").value("PROPOSED"))
                .andExpect(jsonPath("$.plan.endDate").value(monday.plusWeeks(4).minusDays(1).toString()))
                .andExpect(jsonPath("$.sessions", hasSize(4)))
                .andExpect(jsonPath("$.sessions[*].status", everyItem(is("HELD"))));

        // KN01: phones stay hidden until the plan is confirmed.
        String contactUrl = "/api/v1/bookings/plans/" + plan + "/contact";
        call(get(contactUrl), learner, "LEARNER", null).andExpect(status().isConflict());
        // Confirmed by the payment, not a button: the old endpoint is gone.
        call(post("/api/v1/bookings/plans/" + plan + "/confirm"), learner, "LEARNER", null).andExpect(status().isNotFound());
        call(get("/api/v1/bookings/internal/plans/" + plan + "/payment-quote"), UUID.randomUUID(), "SERVICE", null)
                .andExpect(jsonPath("$.rank").value(1)).andExpect(jsonPath("$.sessions", hasSize(4)));
        // Given to one session while the time is held: the payment fills in the link of the plan everywhere else.
        UUID second = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at OFFSET 1 LIMIT 1").param(plan).query(UUID.class).single();
        call(put("/api/v1/bookings/sessions/" + second + "/meet-link"), tutor, "TUTOR", "{\"meetLink\":\"https://meet.google.com/own\"}").andExpect(status().isOk());
        String paid = pay(plan);
        pay(paid); // redelivered event: applied once
        assertEquals(1L, outboxCount(plan, "PlanConfirmed"));
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null)
                .andExpect(jsonPath("$.plan.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.plan.paymentStatus").value("PAID_HELD"))
                .andExpect(jsonPath("$.sessions[*].status", everyItem(is("SCHEDULED"))))
                .andExpect(jsonPath("$.sessions[0].meetLink").value("https://meet.google.com/abc"))
                .andExpect(jsonPath("$.sessions[1].meetLink").value("https://meet.google.com/own"));
        when(identity.phone(learner)).thenReturn("0901000004");
        when(identity.phone(tutor)).thenReturn("0901000002");
        call(get(contactUrl), tutor, "TUTOR", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.learnerPhone").value("0901000004")).andExpect(jsonPath("$.tutorPhone").value("0901000002"));
        call(get(contactUrl), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());

        List<UUID> sessions = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at").param(plan).query(UUID.class).list();
        UUID first = sessions.get(0);
        call(post("/api/v1/bookings/sessions/" + first + "/start"), tutor, "TUTOR", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_NOT_STARTED"));
        call(post("/api/v1/bookings/sessions/" + first + "/complete"), tutor, "TUTOR", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));
        call(get("/api/v1/bookings/sessions/" + first), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
        call(get("/api/v1/bookings/sessions/" + first), UUID.randomUUID(), "ADMIN", null).andExpect(status().isOk());

        // Move every session into the past, already started on time, so the tutor can mark them taught.
        jdbc.sql("""
                UPDATE sessions SET status = 'IN_PROGRESS', report_required = false,
                                    start_at = now() - (interval '1 day' * (5 - n.rn)) - interval '3 hours',
                                    started_at = now() - (interval '1 day' * (5 - n.rn)) - interval '3 hours',
                                    end_at = now() - (interval '1 day' * (5 - n.rn)) - interval '1 hour',
                                    block_until = now() - (interval '1 day' * (5 - n.rn))
                FROM (SELECT id, row_number() OVER (ORDER BY start_at) AS rn FROM sessions WHERE plan_id = ?) n WHERE sessions.id = n.id""")
                .param(plan).update();
        for (UUID s : sessions) {
            call(post("/api/v1/bookings/sessions/" + s + "/complete"), tutor, "TUTOR", null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED_PENDING_CONFIRM"));
        }
        call(post("/api/v1/bookings/sessions/" + first + "/confirm"), UUID.randomUUID(), "ADMIN", null).andExpect(status().isForbidden());
        call(post("/api/v1/bookings/sessions/" + first + "/dispute"), learner, "LEARNER", "{\"reason\":\"\"}").andExpect(status().isBadRequest());
        for (UUID s : sessions.subList(0, 3)) {
            call(post("/api/v1/bookings/sessions/" + s + "/confirm"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
        }
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null).andExpect(jsonPath("$.plan.status").value("CONFIRMED"));

        // Last one is accepted by the 24h auto-confirm job, stamped with its deadline (not the run time) so late runs keep the times.
        jdbc.sql("UPDATE sessions SET confirm_deadline = now() + interval '3 hours' WHERE id = ?").param(sessions.get(3)).update();
        assertTrue(!schedule.nextDue().orElseThrow().isAfter(Instant.now().plus(Duration.ofHours(3))), "demo clock stops at the deadline");
        jdbc.sql("UPDATE sessions SET confirm_deadline = now() - interval '1 minute' WHERE id = ?").param(sessions.get(3)).update();
        assertEquals(1, jobs.autoConfirm());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM sessions WHERE id = ? AND confirmed_at = confirm_deadline")
                .param(sessions.get(3)).query(Long.class).single());
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null)
                .andExpect(jsonPath("$.plan.status").value("HOAN_TAT_NGHIA_VU"))
                .andExpect(jsonPath("$.sessions[3].autoConfirmed").value(true));
        call(get("/api/v1/bookings/internal/plans/" + plan + "/review-eligibility"), UUID.randomUUID(), "SERVICE", null)
                .andExpect(jsonPath("$.status").value("HOAN_TAT_NGHIA_VU")).andExpect(jsonPath("$.learnerId").value(learner.toString()));
        verify(notifier, atLeastOnce()).send(eq(learner), eq("PLAN_COMPLETED"), anyString(), anyString(), eq("PLAN"), eq(plan));
    }

    @Test
    void overlappingOrTooCloseSessionsAreRejected() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID first = requestPlan(UUID.randomUUID(), tutor);
        propose(tutor, first, "08:00").andExpect(status().isOk());

        UUID second = requestPlan(UUID.randomUUID(), tutor);
        propose(tutor, second, "08:00").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"))
                .andExpect(jsonPath("$.details[0].side").value("TUTOR"));
        propose(tutor, second, "10:30").andExpect(status().isBadRequest()); // 10:30-12:30 is outside 08-12
        jdbc.sql("UPDATE availability_slots SET end_time = '14:00' WHERE tutor_id = ?").param(tutor).update();
        propose(tutor, second, "10:30").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT")); // gap 30 min
        propose(tutor, second, "11:00").andExpect(status().isOk()); // gap exactly 60 min

        // Two slots of one plan on the same day must also keep 60 minutes apart.
        UUID third = requestPlan(UUID.randomUUID(), tutor);
        call(post("/api/v1/bookings/plans/" + third + "/propose"), tutor, "TUTOR", """
                {"startDate":"%s","slots":[{"dayOfWeek":3,"startTime":"08:00"},{"dayOfWeek":3,"startTime":"10:30"}]}""".formatted(monday))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SLOTS_TOO_CLOSE"));
    }

    @Test
    void concurrentProposalsForTheSameSlotOnlyOneWins() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        List<UUID> planIds = new ArrayList<>();
        for (int i = 0; i < 4; i++) planIds.add(requestPlan(UUID.randomUUID(), tutor));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(planIds.size());
        List<Future<Integer>> results = new ArrayList<>();
        for (UUID plan : planIds) {
            Callable<Integer> task = () -> {
                start.await();
                return propose(tutor, plan, "08:00").andReturn().getResponse().getStatus();
            };
            results.add(pool.submit(task));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) statuses.add(f.get());
        pool.shutdown();
        assertEquals(1, statuses.stream().filter(s -> s == 200).count(), statuses.toString());
        assertEquals(planIds.size() - 1, statuses.stream().filter(s -> s == 409).count(), statuses.toString());
        assertEquals(4L, jdbc.sql("SELECT count(*) FROM sessions WHERE tutor_id = ? AND status = 'HELD'").param(tutor).query(Long.class).single());
    }

    /** All at once; each result is the HTTP status, or 0 for what is not a request. */
    static List<Integer> together(List<Callable<Integer>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        List<Future<Integer>> results = tasks.stream().map(t -> pool.submit(() -> {
            start.await();
            Thread.sleep(java.util.concurrent.ThreadLocalRandom.current().nextInt(15)); // another order every time
            return t.call();
        })).toList();
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) statuses.add(f.get());
        pool.shutdown();
        return statuses;
    }

    @RepeatedTest(8)
    void oneLearnerAndTwoTutorsAtTheSameTimeOnlyOneWins() throws Exception {
        UUID learner = UUID.randomUUID();
        List<UUID> tutors = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (UUID tutor : tutors) {
            openMondayMorning(tutor);
            UUID plan = requestPlan(learner, tutor); // asking several tutors for the same time is allowed
            tasks.add(() -> propose(tutor, plan, "08:00").andReturn().getResponse().getStatus());
        }
        assertEquals(List.of(200, 409, 409), together(tasks).stream().sorted().toList());
        assertEquals(4L, jdbc.sql("SELECT count(*) FROM sessions WHERE learner_id = ? AND status = 'HELD'").param(learner).query(Long.class).single());
    }

    @Test
    void theGapIsSixtyMinutesAndALateEndMovesNothing() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        window(tutor, 1, "08:00", "22:00", "FLEX", Schedule.today(), null);
        session(tutor, learner, monday, "14:00", "SCHEDULED"); // ends 16:00
        refused(requestMondays(UUID.randomUUID(), tutor, "16:59"), monday + "T16:59 TUTOR");
        refused(requestMondays(UUID.randomUUID(), tutor, "11:01"), monday + "T11:01 TUTOR");
        UUID after = created(requestMondays(UUID.randomUUID(), tutor, "17:00"));
        propose(tutor, after, "17:00").andExpect(status().isOk());

        // The lesson before really ends 50 minutes late: the one after it keeps its time, and so does the gap that was agreed.
        UUID late = jdbc.sql("SELECT id FROM sessions WHERE learner_id = ?").param(learner).query(UUID.class).single();
        jdbc.sql("""
                UPDATE sessions SET status = 'IN_PROGRESS', start_at = now() - interval '170 minutes', started_at = now() - interval '170 minutes',
                    end_at = now() - interval '50 minutes', block_until = now() + interval '10 minutes' WHERE id = ?""").param(late).update();
        jdbc.sql("UPDATE sessions SET start_at = now() + interval '10 minutes', end_at = now() + interval '130 minutes', block_until = now() + interval '190 minutes'"
                + " WHERE id = (SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at LIMIT 1)").param(after).update();
        List<String> before = jdbc.sql("SELECT id || ' ' || start_at || ' ' || block_until || ' ' || status FROM sessions WHERE plan_id = ? ORDER BY id")
                .param(after).query(String.class).list();
        call(post("/api/v1/bookings/sessions/" + late + "/complete"), tutor, "TUTOR", null).andExpect(status().isOk());
        assertEquals(before, jdbc.sql("SELECT id || ' ' || start_at || ' ' || block_until || ' ' || status FROM sessions WHERE plan_id = ? ORDER BY id")
                .param(after).query(String.class).list());
        assertTrue(jdbc.sql("SELECT completed_at > end_at + interval '49 minutes' AND block_until = end_at + interval '1 hour' FROM sessions WHERE id = ?")
                .param(late).query(Boolean.class).single());
    }

    /** The money arrives as the hold ends while somebody else wants the time: schedule and money must tell the same story. */
    @RepeatedTest(12)
    void paymentHoldEndAndAnotherProposalAtOnce() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID plan = requestPlan(UUID.randomUUID(), tutor);
        UUID other = requestPlan(UUID.randomUUID(), tutor);
        propose(tutor, plan, "08:00").andExpect(status().isOk());
        java.time.Instant hold = java.time.Instant.now().minusSeconds(120).plusMillis(10); // the jobs may end it in 10 ms
        jdbc.sql("UPDATE plans SET hold_expires_at = ? WHERE id = ?").params(java.sql.Timestamp.from(hold), plan).update();
        List<Integer> r = together(List.of(() -> { pay(plan, hold.minusSeconds(1)); return 0; }, () -> { jobs.releaseExpired(); return 0; },
                () -> propose(tutor, other, "08:00").andReturn().getResponse().getStatus()));
        boolean confirmed = planStatus(plan).equals("CONFIRMED");
        assertEquals(confirmed ? "CONFIRMED" : "EXPIRED", planStatus(plan));
        assertEquals(confirmed ? 1L : 0L, outboxCount(plan, "PlanConfirmed"));
        assertEquals(confirmed ? 0L : 1L, outboxCount(plan, "PlanConfirmFailed"));
        assertEquals(List.of(confirmed ? "SCHEDULED" : "RELEASED"),
                jdbc.sql("SELECT DISTINCT status FROM sessions WHERE plan_id = ?").param(plan).query(String.class).list());
        assertTrue(!confirmed || r.get(2) == 409, "both have the time");
    }

    @Test
    void availabilityEditKeepsBookedSessions() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        propose(tutor, requestPlan(UUID.randomUUID(), tutor), "08:00").andExpect(status().isOk()); // held Mondays 08:00-10:00
        call(put("/api/v1/bookings/availability/me"), tutor, "TUTOR", "{\"windows\":[]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        assertEquals(4L, jdbc.sql("SELECT count(*) FROM sessions WHERE tutor_id = ? AND status = 'HELD'").param(tutor).query(Long.class).single());
    }

    @Test
    void cancelReportedSessionIsRescheduled() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", """
                {"dayOfWeek":2,"startTime":"14:00","endTime":"18:00","mode":"FLEX","effectiveFrom":"%s"}""".formatted(Schedule.today()))
                .andExpect(status().isCreated());
        UUID plan = requestPlan(learner, tutor);
        propose(tutor, plan, "08:00").andExpect(status().isOk());
        pay(plan);
        List<UUID> sessions = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at").param(plan).query(UUID.class).list();
        UUID first = sessions.get(0);
        UUID second = sessions.get(1);
        String week1 = monday.toString();
        String week2 = monday.plusWeeks(1).toString();

        call(post("/api/v1/bookings/sessions/" + first + "/reschedule"), learner, "LEARNER", "{\"startAt\":\"" + monday.plusDays(1) + "T14:00:00+07:00\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS")); // not reported yet
        call(post("/api/v1/bookings/sessions/" + first + "/cancel"), tutor, "TUTOR", "{\"reason\":\"Bận họp\"}").andExpect(status().isOk());

        // Learner picks from the tutor's free time: Monday is blocked (own plan sessions + gap), Tuesday 14-18 is open.
        call(get("/api/v1/bookings/sessions/" + first + "/reschedule/free?fromDate=" + week1), learner, "LEARNER", null)
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].dayOfWeek").value(2)).andExpect(jsonPath("$[0].startTime").value("14:00:00"));
        call(post("/api/v1/bookings/sessions/" + first + "/reschedule"), learner, "LEARNER", "{\"startAt\":\"" + monday.plusDays(1) + "T09:00:00+07:00\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_NOT_AVAILABLE"));
        call(post("/api/v1/bookings/sessions/" + first + "/reschedule"), learner, "LEARNER", "{\"startAt\":\"" + monday.plusDays(1) + "T15:00:00+07:00\"}")
                .andExpect(jsonPath("$.status").value("SCHEDULED")).andExpect(jsonPath("$.cancelReason").value(org.hamcrest.Matchers.nullValue()));
        verify(notifier).send(tutor, "SESSION_RESCHEDULED", "Buổi học đã dời lịch",
                "Buổi 08:00 " + shown(monday) + " đã dời sang 15:00 " + shown(monday.plusDays(1)) + ".", "SESSION", first);
        String moved = call(get("/api/v1/bookings/plans/" + planOf(first)), learner, "LEARNER", null)
                .andExpect(jsonPath("$.moves", hasSize(1))).andExpect(jsonPath("$.moves[0].sessionId").value(first.toString()))
                .andReturn().getResponse().getContentAsString();
        assertEquals(monday.atTime(8, 0).atZone(Schedule.ZONE).toInstant(), java.time.OffsetDateTime.parse(JsonPath.read(moved, "$.moves[0].fromStart")).toInstant());
        // The calendar of either side gets the same move without asking plan by plan; nobody else does.
        String fromStart = JsonPath.read(moved, "$.moves[0].fromStart");
        for (var side : java.util.Map.of(learner, "LEARNER", tutor, "TUTOR").entrySet()) {
            call(get("/api/v1/bookings/sessions/me/moves"), side.getKey(), side.getValue(), null).andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].sessionId").value(first.toString())).andExpect(jsonPath("$[0].fromStart").value(fromStart));
        }
        call(get("/api/v1/bookings/sessions/me/moves"), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/bookings/sessions/me/moves"), UUID.randomUUID(), "ADMIN", null).andExpect(status().isForbidden());

        // Learner sends Wednesday evening of week 2; tutor picks inside it, outside their public availability.
        call(post("/api/v1/bookings/sessions/" + second + "/cancel"), learner, "LEARNER", "{\"reason\":\"Ốm\"}").andExpect(status().isOk());
        call(get("/api/v1/bookings/sessions/" + second + "/reschedule/free?fromDate=" + week2), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
        String offer = """
                {"fromDate":"%s","toDate":"%s","windows":[{"dayOfWeek":3,"startTime":"18:00","endTime":"22:00"}]}""";
        call(post("/api/v1/bookings/sessions/" + second + "/reschedule/offer"), tutor, "TUTOR", offer.formatted(week2, monday.plusDays(13)))
                .andExpect(status().isForbidden());
        call(post("/api/v1/bookings/sessions/" + second + "/reschedule/offer"), learner, "LEARNER", offer.formatted(week2, monday.plusDays(100)))
                .andExpect(status().isBadRequest());
        call(post("/api/v1/bookings/sessions/" + second + "/reschedule/offer"), learner, "LEARNER", offer.formatted(week2, monday.plusDays(28)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AFTER_MAKEUP_LIMIT")); // the period ends on day 27
        call(post("/api/v1/bookings/sessions/" + second + "/reschedule/offer"), learner, "LEARNER", offer.formatted(week2, monday.plusDays(13)))
                .andExpect(jsonPath("$.offerFrom").value(week2));
        verify(notifier).send(tutor, "SESSION_RESCHEDULE_OFFER", "Học viên gửi lịch có thể học", "Chọn 1 ca để dời buổi 08:00 " + shown(monday.plusWeeks(1)) + ".", "SESSION", second);
        call(get("/api/v1/bookings/sessions/" + second + "/reschedule/free?fromDate=" + week1), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/bookings/sessions/" + second + "/reschedule/free?fromDate=" + week2), tutor, "TUTOR", null)
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].dayOfWeek").value(3));
        call(post("/api/v1/bookings/sessions/" + second + "/reschedule"), tutor, "TUTOR", "{\"startAt\":\"" + monday.plusDays(9) + "T19:00:00+07:00\"}")
                .andExpect(jsonPath("$.status").value("SCHEDULED")).andExpect(jsonPath("$.offerFrom").value(org.hamcrest.Matchers.nullValue()));
        assertEquals(monday.plusDays(9).atTime(19, 0).atZone(Schedule.ZONE).toInstant(),
                jdbc.sql("SELECT start_at FROM sessions WHERE id = ?").param(second).query(java.time.OffsetDateTime.class).single().toInstant());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM session_offer_windows").query(Long.class).single());

        // Decline clears the offer and tells the learner.
        UUID third = sessions.get(2);
        call(post("/api/v1/bookings/sessions/" + third + "/cancel"), learner, "LEARNER", "{\"reason\":\"Thi\"}").andExpect(status().isOk());
        call(post("/api/v1/bookings/sessions/" + third + "/reschedule/decline"), tutor, "TUTOR", "{\"reason\":\"Kín\"}").andExpect(status().isConflict());
        call(post("/api/v1/bookings/sessions/" + third + "/reschedule/offer"), learner, "LEARNER", offer.formatted(week2, monday.plusDays(13)))
                .andExpect(status().isOk());
        call(post("/api/v1/bookings/sessions/" + third + "/reschedule/decline"), tutor, "TUTOR", "{\"reason\":\"Kín\"}")
                .andExpect(jsonPath("$.offerFrom").value(org.hamcrest.Matchers.nullValue()));
        verify(notifier).send(eq(learner), eq("SESSION_RESCHEDULE_DECLINED"), anyString(), eq("Kín"), eq("SESSION"), eq(third));
    }

    @Test
    void expiredHoldIsReleasedAndSlotReusable() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID plan = requestPlan(learner, tutor);
        propose(tutor, plan, "08:00").andExpect(status().isOk());
        jdbc.sql("UPDATE plans SET hold_expires_at = now() - interval '3 minutes' WHERE id = ?").param(plan).update();

        // Paid, but the hold ran out while the partner was confirming: booking refuses, payment refunds.
        pay(plan);
        assertEquals(1L, outboxCount(plan, "PlanConfirmFailed"));
        assertEquals(0L, outboxCount(plan, "PlanConfirmed"));
        UUID other = requestPlan(UUID.randomUUID(), tutor);
        propose(tutor, other, "08:00").andExpect(status().isOk()); // propose frees expired holds first
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null)
                .andExpect(jsonPath("$.plan.status").value("EXPIRED")).andExpect(jsonPath("$.sessions", hasSize(0)));
    }

    /** Paid ten seconds before the hold ran out, reported a minute after: the plan is still confirmed. */
    @Test
    void paidInTimeButReportedLateStillConfirms() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID plan = requestPlan(learner, tutor);
        propose(tutor, plan, "08:00").andExpect(status().isOk());
        java.time.Instant hold = java.time.Instant.now().minusSeconds(60);
        jdbc.sql("UPDATE plans SET hold_expires_at = ? WHERE id = ?").params(java.sql.Timestamp.from(hold), plan).update();
        jobs.releaseExpired(); // the hold job ran meanwhile
        pay(plan, hold.minusSeconds(10));
        assertEquals(1L, outboxCount(plan, "PlanConfirmed"));
        assertEquals(0L, outboxCount(plan, "PlanConfirmFailed"));
    }

    @Test
    void cancelReportRejectAndMeetLink() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID plan = requestPlan(learner, tutor);
        propose(tutor, plan, "08:00").andExpect(status().isOk());
        pay(plan);
        UUID session = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at LIMIT 1").param(plan).query(UUID.class).single();

        call(put("/api/v1/bookings/sessions/" + session + "/meet-link"), tutor, "TUTOR", "{\"meetLink\":\"http://insecure\"}").andExpect(status().isBadRequest());
        call(put("/api/v1/bookings/sessions/" + session + "/meet-link"), tutor, "TUTOR", "{\"meetLink\":\"https://meet.google.com/new\"}")
                .andExpect(jsonPath("$.meetLink").value("https://meet.google.com/new"));
        call(post("/api/v1/bookings/sessions/" + session + "/cancel"), UUID.randomUUID(), "LEARNER", "{\"reason\":\"Bận\"}").andExpect(status().isForbidden());
        call(post("/api/v1/bookings/sessions/" + session + "/cancel"), learner, "LEARNER", "{\"reason\":\"Con bị ốm\"}")
                .andExpect(jsonPath("$.status").value("MAKEUP_PENDING")).andExpect(jsonPath("$.cancelledBy").value(learner.toString()));
        verify(notifier).send(eq(tutor), eq("SESSION_CANCEL_REPORTED"), anyString(), anyString(), eq("SESSION"), eq(session));

        call(get("/api/v1/bookings/sessions/me"), learner, "LEARNER", null).andExpect(status().isOk());
        call(get("/api/v1/bookings/plans/me"), tutor, "TUTOR", null).andExpect(jsonPath("$[*].id", hasItem(plan.toString())));

        UUID declined = requestPlan(UUID.randomUUID(), tutor);
        call(post("/api/v1/bookings/plans/" + declined + "/reject"), tutor, "TUTOR", "{\"reason\":\"Kín lịch\"}")
                .andExpect(jsonPath("$.plan.status").value("REJECTED"));
        call(post("/api/v1/bookings/plans/" + declined + "/reject"), tutor, "TUTOR", "{\"reason\":\"Kín lịch\"}").andExpect(status().isConflict());
        call(get("/api/v1/bookings/admin/plans?status=REJECTED"), UUID.randomUUID(), "ADMIN", null)
                .andExpect(jsonPath("$[*].id", hasItem(declined.toString())));
    }

    /** Only booking's own times are written for people; a date somebody types is theirs. */
    @Test
    void typedDatesStayAsTyped() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID session = confirmedSessions(learner, tutor).get(0);
        String typed = "Tôi có lịch thi ngày 2027-01-18, phòng mở lúc 2027-01-18T07:30:15";
        String reason = "{\"reason\":\"" + typed + "\"}";
        call(post("/api/v1/bookings/sessions/" + session + "/cancel"), learner, "LEARNER", reason).andExpect(jsonPath("$.cancelReason").value(typed));
        verify(notifier).send(tutor, "SESSION_CANCEL_REPORTED", "Học viên báo hủy buổi học", "Buổi 08:00 " + shown(monday) + " cần xếp bù: " + typed, "SESSION", session);
        UUID plan = requestPlan(learner, tutor);
        call(post("/api/v1/bookings/plans/" + plan + "/reject"), tutor, "TUTOR", reason).andExpect(status().isOk());
        verify(notifier).send(learner, "PLAN_REJECTED", "Gia sư từ chối yêu cầu", typed, "PLAN", plan);
    }

    @Test
    void errorsShowDatesThePeopleWay() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));
        jdbc.sql("UPDATE plans SET end_date = '2035-01-18' WHERE id = ?").param(plan).update();
        call(post("/api/v1/bookings/plans/" + plan + "/renew"), learner, "LEARNER", """
                {"sessionsPerWeek":1,"startDate":"2035-01-18","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"))
                .andExpect(jsonPath("$.message").value("Kỳ gia hạn phải bắt đầu sau ngày kết thúc kỳ cũ 18/01/2035"));

        call(post("/api/v1/bookings/sessions/" + s.get(0) + "/cancel"), learner, "LEARNER", "{\"reason\":\"Ốm\"}").andExpect(status().isOk());
        jdbc.sql("UPDATE session_incidents SET makeup_until = '2035-01-18' WHERE session_id = ?").param(s.get(0)).update();
        call(post("/api/v1/bookings/sessions/" + s.get(0) + "/reschedule/offer"), learner, "LEARNER", """
                {"fromDate":"2035-01-10","toDate":"2035-01-19","windows":[{"dayOfWeek":3,"startTime":"18:00","endTime":"22:00"}]}""")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AFTER_MAKEUP_LIMIT"))
                .andExpect(jsonPath("$.message").value("Buổi học bù chậm nhất là ngày 18/01/2035"));
    }

    // ---- session lifecycle, period closing, slot changes, renewals ----

    /** Confirmed plan with 4 Monday 08:00 sessions; returns the session ids in start order (plan id via planOf). */
    List<UUID> confirmedSessions(UUID learner, UUID tutor) throws Exception {
        openMondayMorning(tutor);
        UUID plan = requestPlan(learner, tutor);
        propose(tutor, plan, "08:00").andExpect(status().isOk());
        pay(plan);
        return jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at").param(plan).query(UUID.class).list();
    }

    UUID planOf(UUID session) { return jdbc.sql("SELECT plan_id FROM sessions WHERE id = ?").param(session).query(UUID.class).single(); }

    /** Moves a session so it starts at now + offset (a PostgreSQL interval such as '-20 minutes'). */
    void startsIn(UUID session, String offset) {
        jdbc.sql("""
                UPDATE sessions SET start_at = now() + cast(:o AS interval), end_at = now() + cast(:o AS interval) + interval '2 hours',
                    block_until = now() + cast(:o AS interval) + interval '3 hours' WHERE id = :id""")
                .param("o", offset).param("id", session).update();
    }

    /** Puts a session `daysAgo` days in the past, started on time, then the tutor ends it and the learner accepts. */
    void teachAndConfirm(UUID session, int daysAgo, UUID tutor, UUID learner) throws Exception {
        jdbc.sql("""
                UPDATE sessions SET status = 'IN_PROGRESS', start_at = now() - make_interval(days => :d) - interval '3 hours',
                    started_at = now() - make_interval(days => :d) - interval '3 hours', end_at = now() - make_interval(days => :d) - interval '1 hour',
                    block_until = now() - make_interval(days => :d) WHERE id = :id""")
                .param("d", daysAgo).param("id", session).update();
        call(post("/api/v1/bookings/sessions/" + session + "/complete"), tutor, "TUTOR", null).andExpect(status().isOk());
        call(post("/api/v1/bookings/sessions/" + session + "/confirm"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    String planStatus(UUID plan) { return jdbc.sql("SELECT status FROM plans WHERE id = ?").param(plan).query(String.class).single(); }

    @Test
    void startLateEarlyEndAndAutoConfirmNeedsStart() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        String url = "/api/v1/bookings/sessions/" + s.get(0);

        startsIn(s.get(0), "30 minutes");
        call(post(url + "/start"), tutor, "TUTOR", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_NOT_STARTED"));
        startsIn(s.get(0), "-20 minutes");
        call(post(url + "/start"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());
        call(post(url + "/start"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.startedAt").isNotEmpty()).andExpect(jsonPath("$.lateMinutes", org.hamcrest.Matchers.greaterThan(10)));
        call(post(url + "/start"), tutor, "TUTOR", null).andExpect(status().isConflict()); // once only
        // Only within the session's own time.
        startsIn(s.get(2), "-6 hours");
        call(post("/api/v1/bookings/sessions/" + s.get(2) + "/start"), tutor, "TUTOR", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_OVER"));
        startsIn(s.get(2), "5 days");

        call(post(url + "/complete"), tutor, "TUTOR", null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EARLY_END_NOTE_REQUIRED"));
        call(post(url + "/complete"), tutor, "TUTOR", "{\"earlyEndBy\":\"LEARNER\",\"earlyEndNote\":\"  \"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EARLY_END_NOTE_REQUIRED"));
        call(post(url + "/complete"), tutor, "TUTOR", "{\"earlyEndBy\":\"LEARNER\",\"earlyEndNote\":\"Con mệt, xin nghỉ sớm\"}")
                .andExpect(jsonPath("$.status").value("COMPLETED_PENDING_CONFIRM"))
                .andExpect(jsonPath("$.earlyEndBy").value("LEARNER")).andExpect(jsonPath("$.earlyEndNote").value("Con mệt, xin nghỉ sớm"));

        // A session never started (old data) is not auto-accepted; a started and reported one is.
        call(put(url + "/report"), tutor, "TUTOR", "{\"content\":\"Ôn tập\",\"actualStart\":\"" + Instant.now().minusSeconds(120)
                + "\",\"actualEnd\":\"" + Instant.now().minusSeconds(1) + "\"}").andExpect(status().isOk());
        jdbc.sql("UPDATE sessions SET confirm_deadline = now() - interval '1 minute' WHERE id = ?").param(s.get(0)).update();
        jdbc.sql("""
                UPDATE sessions SET status = 'COMPLETED_PENDING_CONFIRM', completed_at = now(), confirm_deadline = now() - interval '1 minute'
                WHERE id = ?""").param(s.get(1)).update();
        jobs.autoConfirm();
        call(get(url), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED")).andExpect(jsonPath("$.autoConfirmed").value(true));
        call(get("/api/v1/bookings/sessions/" + s.get(1)), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("COMPLETED_PENDING_CONFIRM"));
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/confirm"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CONFIRMED"));

        // Late start and no start: both taught, neither earns the +10.
        call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), UUID.randomUUID(), "SERVICE", "{\"excluded\":[],\"reviewing\":[]}")
                .andExpect(jsonPath("$.events", hasSize(0))).andExpect(jsonPath("$.stats.taughtSessions").value(2));
    }

    @Test
    void absencesLeavePeriodWithOpenObligation() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));
        String first = "/api/v1/bookings/sessions/" + s.get(0);

        startsIn(s.get(0), "-5 minutes");
        call(post(first + "/start"), tutor, "TUTOR", null).andExpect(jsonPath("$.lateMinutes").value(org.hamcrest.Matchers.nullValue()));
        call(post(first + "/learner-absent"), tutor, "TUTOR", "{\"reason\":\"Gọi 2 lần\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_EARLY_TO_REPORT_ABSENT"));
        startsIn(s.get(0), "-20 minutes");
        call(post(first + "/learner-absent"), tutor, "TUTOR", "{\"reason\":\"Gọi 2 lần\"}")
                .andExpect(status().isConflict()); // the tutor only just pressed start
        jdbc.sql("UPDATE sessions SET started_at = now() - interval '16 minutes' WHERE id = ?").param(s.get(0)).update();
        call(post(first + "/learner-absent"), tutor, "TUTOR", "{\"reason\":\"Gọi 2 lần không nghe\",\"contactChannel\":\"PHONE\",\"contactedAt\":\"" + Instant.now() + "\"}")
                .andExpect(jsonPath("$.status").value("LEARNER_ABSENT_PENDING")).andExpect(jsonPath("$.absentDeadline").value(org.hamcrest.Matchers.nullValue()));
        verify(notifier).send(any(), eq(learner), eq("SESSION_LEARNER_ABSENT"), anyString(), anyString(), eq("SESSION"), eq(s.get(0)));
        jdbc.sql("UPDATE sessions SET absent_deadline = now() - interval '1 minute' WHERE id = ?").param(s.get(0)).update();
        jobs.confirmAbsences();
        call(get(first), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("LOCKED"));
        call(post(first + "/forfeit"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("FORFEITED"));

        // Tutor never pressed start: the learner reports it after 15 minutes.
        String second = "/api/v1/bookings/sessions/" + s.get(1);
        startsIn(s.get(1), "-1 day -20 minutes");
        call(post(second + "/tutor-absent"), UUID.randomUUID(), "LEARNER", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        call(post(second + "/tutor-absent"), learner, "LEARNER", "{\"reason\":\"Gia sư không vào lớp\"}")
                .andExpect(jsonPath("$.status").value("TUTOR_ABSENT_REPORTED"));

        teachAndConfirm(s.get(2), 3, tutor, learner);
        assertEquals("CONFIRMED", planStatus(plan));
        call(post("/api/v1/bookings/sessions/" + s.get(3) + "/cancel"), learner, "LEARNER", "{\"reason\":\"Đi du lịch\"}")
                .andExpect(jsonPath("$.status").value("MAKEUP_PENDING"));
        call(post("/api/v1/bookings/sessions/" + s.get(3) + "/forfeit"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("FORFEITED"));
        assertEquals("HET_KY_CON_NGHIA_VU", planStatus(plan));
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null).andExpect(jsonPath("$.plan.closedAt").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void tutorCancellationEndsPeriodWithPartialRefund() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));
        call(post("/api/v1/bookings/sessions/" + s.get(0) + "/cancel"), tutor, "TUTOR", "{\"reason\":\"Ốm\"}").andExpect(status().isOk());
        jdbc.sql("UPDATE sessions SET cancel_deadline = now() - interval '1 minute' WHERE id = ?").param(s.get(0)).update();
        jobs.cancelExpiredReports();
        call(get("/api/v1/bookings/sessions/" + s.get(0)), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(notifier).send(eq(learner), eq("SESSION_CANCELLED"), anyString(), anyString(), eq("SESSION"), eq(s.get(0)));

        for (int i = 1; i < 4; i++) teachAndConfirm(s.get(i), 5 - i, tutor, learner);
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null)
                .andExpect(jsonPath("$.plan.status").value("KET_THUC_CO_HOAN_MOT_PHAN")).andExpect(jsonPath("$.plan.closedAt").isNotEmpty());
    }

    @Test
    void remindersAreSentOnce() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        startsIn(s.get(0), "61 minutes");
        jobs.remindSessions();
        verify(notifier, org.mockito.Mockito.never()).send(any(), eq("SESSION_REMINDER"), anyString(), anyString(), any(), any());
        startsIn(s.get(0), "60 minutes");
        jobs.remindSessions();
        startsIn(s.get(0), "31 minutes");
        jobs.remindSessions();
        verify(notifier, org.mockito.Mockito.times(1)).send(eq(learner), eq("SESSION_REMINDER"), anyString(), anyString(), eq("SESSION"), eq(s.get(0)));
        startsIn(s.get(0), "30 minutes");
        jobs.remindSessions();
        verify(notifier, org.mockito.Mockito.times(2)).send(eq(tutor), eq("SESSION_REMINDER"), anyString(), anyString(), eq("SESSION"), eq(s.get(0)));
    }

    @Test
    void aMovedLessonIsRemindedAgainAtItsNewTime() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID s = confirmedSessions(learner, tutor).get(0);
        jdbc.sql("UPDATE sessions SET reminded_60_at = now(), reminded_30_at = now() WHERE id = ?").param(s).update();
        openTuesdayAfternoon(tutor);
        call(post("/api/v1/bookings/sessions/" + s + "/cancel"), tutor, "TUTOR", "{\"reason\":\"Bận họp\"}").andExpect(status().isOk());
        call(post("/api/v1/bookings/sessions/" + s + "/reschedule"), learner, "LEARNER", "{\"startAt\":\"" + monday.plusDays(1) + "T15:00:00+07:00\"}").andExpect(status().isOk());
        for (String left : List.of("45 minutes", "20 minutes")) {
            startsIn(s, left);
            jobs.remindSessions();
        }
        for (UUID party : List.of(learner, tutor)) {
            verify(notifier).send(eq(party), eq("SESSION_REMINDER"), eq("Còn 60 phút tới buổi học"), org.mockito.ArgumentMatchers.endsWith(", học trực tuyến. Mở buổi học để vào lớp."), eq("SESSION"), eq(s));
            verify(notifier).send(eq(party), eq("SESSION_REMINDER"), eq("Còn 30 phút tới buổi học"), anyString(), eq("SESSION"), eq(s));
        }
    }

    void openTuesdayAfternoon(UUID tutor) throws Exception {
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", """
                {"dayOfWeek":2,"startTime":"14:00","endTime":"18:00","mode":"FLEX","effectiveFrom":"%s"}""".formatted(Schedule.today()))
                .andExpect(status().isCreated());
    }

    String moveMondayToTuesday(LocalDate from) {
        return """
                {"fromDay":1,"fromTime":"08:00","toDay":2,"toTime":"15:00","effectiveFrom":"%s"}""".formatted(from);
    }

    @Test
    void slotChangeMovesRemainingSessions() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));
        openTuesdayAfternoon(tutor);
        String url = "/api/v1/bookings/plans/" + plan + "/slot-changes";

        call(post(url), learner, "LEARNER", """
                {"fromDay":1,"fromTime":"08:00","toDay":3,"toTime":"15:00","effectiveFrom":"%s"}""".formatted(monday))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OUTSIDE_AVAILABILITY"));
        call(post(url), UUID.randomUUID(), "LEARNER", moveMondayToTuesday(monday)).andExpect(status().isForbidden());
        String body = call(post(url), learner, "LEARNER", moveMondayToTuesday(monday.plusWeeks(1)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String change = JsonPath.read(body, "$.id");
        verify(notifier).send(tutor, "SLOT_CHANGE_REQUESTED", "Đề nghị đổi giờ học", "3 buổi từ " + shown(monday.plusWeeks(1)) + " chuyển sang thứ 3 15:00.", "PLAN", plan);
        call(post(url), tutor, "TUTOR", moveMondayToTuesday(monday.plusWeeks(1)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_CHANGE_PENDING"));
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null).andExpect(jsonPath("$.pendingSlotChange.id").value(change))
                .andExpect(jsonPath("$.slotChanges", hasSize(0)));
        for (UUID party : List.of(learner, tutor)) {
            call(get("/api/v1/bookings/slot-changes/me"), party, party.equals(tutor) ? "TUTOR" : "LEARNER", null)
                    .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value(change));
        }
        call(get("/api/v1/bookings/slot-changes/me"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        call(post("/api/v1/bookings/slot-changes/" + change + "/accept"), learner, "LEARNER", null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_OTHER_PARTY"));
        call(post("/api/v1/bookings/slot-changes/" + change + "/accept"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("ACCEPTED"));
        List<java.time.OffsetDateTime> starts = jdbc.sql("SELECT start_at FROM sessions WHERE plan_id = ? ORDER BY start_at")
                .param(plan).query(java.time.OffsetDateTime.class).list();
        assertEquals(monday.atTime(8, 0).atZone(Schedule.ZONE).toInstant(), starts.get(0).toInstant()); // before effectiveFrom: unchanged
        for (int week = 1; week < 4; week++) {
            assertEquals(monday.plusWeeks(week).plusDays(1).atTime(15, 0).atZone(Schedule.ZONE).toInstant(), starts.get(week).toInstant());
        }
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null)
                .andExpect(jsonPath("$.pendingSlotChange").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.slotChanges", hasSize(1))).andExpect(jsonPath("$.slotChanges[0].id").value(change)).andExpect(jsonPath("$.moves", hasSize(0)))
                .andExpect(jsonPath("$.plan.endDate").value(monday.plusWeeks(4).minusDays(1).toString())); // moved dates stay inside the period
    }

    @Test
    void slotChangeConflictChangesNothingAndRequestsExpire() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));
        openTuesdayAfternoon(tutor);
        // Another learner already has the tutor on Tuesday of week 3 at 15:00.
        UUID otherPlan = UUID.randomUUID();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status) VALUES (?, ?, ?, 'TOAN', 'THPT', 'ONLINE', 'CONFIRMED')")
                .params(otherPlan, UUID.randomUUID(), tutor).update();
        java.time.OffsetDateTime busy = monday.plusWeeks(2).plusDays(1).atTime(15, 0).atZone(Schedule.ZONE).toOffsetDateTime();
        jdbc.sql("INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status) VALUES (?, ?, ?, ?, ?, ?, ?, 'SCHEDULED')")
                .params(UUID.randomUUID(), otherPlan, tutor, UUID.randomUUID(), busy, busy.plusHours(2), busy.plusHours(3)).update();

        String url = "/api/v1/bookings/plans/" + plan + "/slot-changes";
        String change = JsonPath.read(call(post(url), tutor, "TUTOR", moveMondayToTuesday(monday.plusWeeks(1)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/slot-changes/" + change + "/accept"), learner, "LEARNER", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));
        assertEquals(4L, jdbc.sql("SELECT count(*) FROM sessions WHERE plan_id = ? AND extract(isodow FROM start_at AT TIME ZONE 'Asia/Ho_Chi_Minh') = 1")
                .param(plan).query(Long.class).single());
        call(post("/api/v1/bookings/slot-changes/" + change + "/decline"), learner, "LEARNER", "{\"reason\":\"Trùng lịch\"}")
                .andExpect(jsonPath("$.status").value("DECLINED"));

        String expiring = JsonPath.read(call(post(url), tutor, "TUTOR", moveMondayToTuesday(monday.plusWeeks(1)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        jdbc.sql("UPDATE slot_changes SET expires_at = now() - interval '1 minute' WHERE id = ?").param(UUID.fromString(expiring)).update();
        jobs.expireSlotChanges();
        call(post("/api/v1/bookings/slot-changes/" + expiring + "/accept"), learner, "LEARNER", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));
        assertEquals("EXPIRED", jdbc.sql("SELECT status FROM slot_changes WHERE id = ?").param(UUID.fromString(expiring)).query(String.class).single());
    }

    // ---- studying in person: where, who may read it, and changing it ----

    static final String HOME = """
            {"line":"12 ngõ 5 Láng Hạ","detail":"cổng xanh","ward":"Phường Láng","province":"Hà Nội","lat":21.0145,"lng":105.8133}""";
    static final String LIBRARY = """
            {"line":"31 Tràng Thi","ward":"Phường Cửa Nam","province":"Hà Nội","lat":21.0265,"lng":105.8461}""";

    void travels(UUID tutor, boolean within, int km) {
        when(tutors.travel(eq(tutor), any())).thenReturn(new TutorClient.Travel(true, within, km));
        when(tutors.travelNow(eq(tutor), any())).thenReturn(new TutorClient.Travel(true, within, km));
    }

    String offline(UUID tutor, String place) {
        return """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"OFFLINE"%s}""".formatted(tutor, place == null ? "" : ",\"place\":" + place);
    }

    /** Like confirmedSessions, in person at HOME. */
    List<UUID> confirmedAtHome(UUID learner, UUID tutor) throws Exception {
        openMondayMorning(tutor);
        travels(tutor, true, 4);
        UUID plan = created(call(post("/api/v1/bookings/plans"), learner, "LEARNER", offline(tutor, HOME)));
        call(post("/api/v1/bookings/plans/" + plan + "/propose"), tutor, "TUTOR", """
                {"startDate":"%s","slots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(monday)).andExpect(status().isOk());
        pay(plan);
        return jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at").param(plan).query(UUID.class).list();
    }

    String moveTo(String place, LocalDate from) { return "{\"place\":" + place + ",\"effectiveFrom\":\"" + from + "\"}"; }

    long at(UUID plan, String line) {
        return jdbc.sql("SELECT count(*) FROM sessions s JOIN study_places p ON p.id = s.place_id WHERE s.plan_id = ? AND p.line = ?").params(plan, line)
                .query(Long.class).single();
    }

    @Test
    void inPersonNeedsAPlaceTheTutorTravelsTo() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        String url = "/api/v1/bookings/plans";
        call(post(url), learner, "LEARNER", offline(tutor, null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PLACE_REQUIRED"));
        call(post(url), learner, "LEARNER", offline(tutor, "{\"line\":\"x\",\"ward\":\"y\",\"province\":\"z\",\"lat\":48.8,\"lng\":2.3}"))
                .andExpect(status().isBadRequest()); // not in Vietnam
        when(tutors.travel(eq(tutor), any())).thenReturn(new TutorClient.Travel(false, null, null));
        call(post(url), learner, "LEARNER", offline(tutor, HOME)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRAVEL_RANGE_NOT_SET"));
        travels(tutor, false, 23);
        call(post(url), learner, "LEARNER", offline(tutor, HOME)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OUT_OF_TRAVEL_RANGE"))
                .andExpect(jsonPath("$.details.km").value(23));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM plans WHERE learner_id = ?").param(learner).query(Long.class).single());

        // Online there is no place, whatever was sent.
        UUID online = created(call(post(url), learner, "LEARNER", offline(tutor, HOME).replace("OFFLINE", "ONLINE")));
        call(get(url + "/" + online), learner, "LEARNER", null).andExpect(jsonPath("$.plan.placeId").value(org.hamcrest.Matchers.nullValue())).andExpect(jsonPath("$.places", hasSize(0)));

        // A request from before places were kept cannot be accepted any more.
        travels(tutor, true, 4);
        UUID old = created(call(post(url), learner, "LEARNER", offline(tutor, HOME)));
        jdbc.sql("UPDATE plans SET place_id = NULL WHERE id = ?").param(old).update();
        call(post(url + "/" + old + "/propose"), tutor, "TUTOR", """
                {"startDate":"%s","slots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(monday))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLACE_REQUIRED"));
    }

    @Test
    void addressIsForTheTutorOnlyOncePaid() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        openMondayMorning(tutor);
        travels(tutor, true, 4);
        UUID plan = created(call(post("/api/v1/bookings/plans"), learner, "LEARNER", offline(tutor, HOME)));
        String url = "/api/v1/bookings/plans/" + plan;
        call(get(url), learner, "LEARNER", null).andExpect(jsonPath("$.places[0].address.line").value("12 ngõ 5 Láng Hạ")).andExpect(jsonPath("$.places[0].km").value(4));

        // The tutor changed their range since: the request says so now, still without the address.
        travels(tutor, false, 9);
        String seen = call(get(url), tutor, "TUTOR", null).andExpect(jsonPath("$.places[0].ward").value("Phường Láng")).andExpect(jsonPath("$.places[0].km").value(9))
                .andExpect(jsonPath("$.places[0].within").value(false)).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(seen.contains("Láng Hạ") || seen.contains("cổng xanh") || seen.contains("\":21.01"), seen);
        // tutor-service not answering: what was true when it was sent.
        when(tutors.travelNow(eq(tutor), any())).thenReturn(null);
        call(get(url), tutor, "TUTOR", null).andExpect(jsonPath("$.places[0].km").value(4));
        String cards = call(get("/api/v1/bookings/plans/me"), tutor, "TUTOR", null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(cards.contains("Phường Láng"), cards);
        assertFalse(cards.contains("Láng Hạ"), cards);

        call(post(url + "/propose"), tutor, "TUTOR", """
                {"startDate":"%s","slots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(monday)).andExpect(status().isOk())
                .andExpect(jsonPath("$.places[0].address").value(org.hamcrest.Matchers.nullValue())).andExpect(jsonPath("$.sessions[0].placeId").isNotEmpty());
        pay(plan);
        call(get(url), tutor, "TUTOR", null).andExpect(jsonPath("$.places[0].address.detail").value("cổng xanh"));
        call(get(url), admin, "ADMIN", null).andExpect(status().isOk()).andExpect(jsonPath("$.places[0].address").value(org.hamcrest.Matchers.nullValue()));
        assertFalse(jdbc.sql("SELECT coalesce(string_agg(cast(body AS text), ' '), '') FROM outbox WHERE event_key = ?").param(plan.toString()).query(String.class).single().contains("Láng"));
        UUID first = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at LIMIT 1").param(plan).query(UUID.class).single();
        startsIn(first, "45 minutes");
        jobs.remindSessions();
        verify(notifier).send(eq(tutor), eq("SESSION_REMINDER"), anyString(), org.mockito.ArgumentMatchers.endsWith(", học trực tiếp tại Phường Láng. Mở buổi học để xem địa chỉ."), eq("SESSION"), eq(first));

        jdbc.sql("UPDATE plans SET status = 'HOAN_TAT_NGHIA_VU' WHERE id = ?").param(plan).update();
        call(get(url), tutor, "TUTOR", null).andExpect(jsonPath("$.places[0].address").value(org.hamcrest.Matchers.nullValue()));
        call(get(url), learner, "LEARNER", null).andExpect(jsonPath("$.places[0].address.line").isNotEmpty());
    }

    @Test
    void placeChangeMovesOnlyWhatIsStillToBeTaught() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedAtHome(learner, tutor);
        UUID plan = planOf(s.get(0));
        openTuesdayAfternoon(tutor);
        teachAndConfirm(s.get(0), 3, tutor, learner);
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/cancel"), learner, "LEARNER", "{\"reason\":\"Ốm\"}").andExpect(jsonPath("$.status").value("MAKEUP_PENDING"));
        String url = "/api/v1/bookings/plans/" + plan + "/place-changes";
        travels(tutor, false, 30); // paid already: any distance may be asked, the tutor decides

        call(post(url), tutor, "TUTOR", moveTo(LIBRARY, monday)).andExpect(status().isForbidden());
        call(post(url), UUID.randomUUID(), "LEARNER", moveTo(LIBRARY, monday)).andExpect(status().isForbidden());
        call(post(url), learner, "LEARNER", moveTo(LIBRARY, Schedule.today().minusDays(1))).andExpect(status().isBadRequest());
        String change = JsonPath.read(call(post(url), learner, "LEARNER", moveTo(LIBRARY, monday.plusWeeks(3))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        call(post(url), learner, "LEARNER", moveTo(LIBRARY, monday)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHANGE_PENDING"));
        call(post("/api/v1/bookings/plans/" + plan + "/slot-changes"), tutor, "TUTOR", moveMondayToTuesday(monday.plusWeeks(2)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHANGE_PENDING"));
        call(get("/api/v1/bookings/plans/" + plan), tutor, "TUTOR", null).andExpect(jsonPath("$.pendingPlaceChange.id").value(change))
                .andExpect(jsonPath("$.places[1].within").value(false)).andExpect(jsonPath("$.places[1].address.line").value("31 Tràng Thi"));
        call(get("/api/v1/bookings/place-changes/me"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(1)));
        call(get("/api/v1/bookings/place-changes/me"), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));

        String answer = "/api/v1/bookings/place-changes/" + change;
        call(post(answer + "/accept"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());
        call(post(answer + "/accept"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("ACCEPTED"));
        // Taught one and the one before the date stay; the makeup and the last lesson move.
        assertEquals(2L, at(plan, "12 ngõ 5 Láng Hạ"));
        assertEquals(2L, at(plan, "31 Tràng Thi"));
        assertEquals("31 Tràng Thi", jdbc.sql("SELECT line FROM study_places WHERE id = (SELECT place_id FROM sessions WHERE id = ?)").param(s.get(1)).query(String.class).single());
        assertEquals(2L, jdbc.sql("SELECT count(*) FROM place_change_items i JOIN study_places p ON p.id = i.old_place_id WHERE change_id = ? AND p.line LIKE '12%'")
                .param(UUID.fromString(change)).query(Long.class).single());
        call(post(answer + "/decline"), tutor, "TUTOR", "{\"reason\":\"x\"}").andExpect(status().isConflict());

        // Declined, cancelled and left unanswered: nothing moves.
        String declined = JsonPath.read(call(post(url), learner, "LEARNER", moveTo(HOME, monday)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/place-changes/" + declined + "/decline"), tutor, "TUTOR", "{\"reason\":\"Xa quá\"}").andExpect(jsonPath("$.status").value("DECLINED"));
        String cancelled = JsonPath.read(call(post(url), learner, "LEARNER", moveTo(HOME, monday)).andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/place-changes/" + cancelled + "/cancel"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("CANCELLED"));
        String expiring = JsonPath.read(call(post(url), learner, "LEARNER", moveTo(HOME, monday)).andReturn().getResponse().getContentAsString(), "$.id");
        jdbc.sql("UPDATE place_changes SET expires_at = now() + interval '1 hour' WHERE id = ?").param(UUID.fromString(expiring)).update();
        assertTrue(!schedule.nextDue().orElseThrow().isAfter(Instant.now().plus(Duration.ofHours(1))), "demo clock stops when a request runs out");
        jdbc.sql("UPDATE place_changes SET expires_at = now() - interval '1 minute' WHERE id = ?").param(UUID.fromString(expiring)).update();
        call(post("/api/v1/bookings/place-changes/" + expiring + "/accept"), tutor, "TUTOR", null).andExpect(status().isConflict());
        jobs.expirePlaceChanges();
        verify(notifier).send(eq(learner), eq("PLACE_CHANGE_EXPIRED"), anyString(), anyString(), eq("PLAN"), eq(plan));
        assertEquals(2L, at(plan, "31 Tràng Thi"));
        // Online lessons have no place to change.
        jdbc.sql("UPDATE sessions SET mode = 'ONLINE' WHERE plan_id = ?").param(plan).update();
        call(post(url), learner, "LEARNER", moveTo(HOME, monday)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NO_SESSIONS"));
    }

    @Test
    void placeProblemWaitsForTheAdminAndBlamesNobody() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        List<UUID> s = confirmedAtHome(learner, tutor);
        String first = "/api/v1/bookings/sessions/" + s.get(0) + "/place-problem";
        String notFound = "{\"problem\":\"NOT_FOUND\",\"note\":\"Ngõ 5 không có số 12\"}";
        startsIn(s.get(0), "-20 minutes");
        call(post(first), tutor, "TUTOR", notFound).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS")); // not started
        call(post("/api/v1/bookings/sessions/" + s.get(0) + "/start"), tutor, "TUTOR", null).andExpect(status().isOk());
        call(post(first), tutor, "TUTOR", notFound).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_EARLY_TO_REPORT_ABSENT"));
        jdbc.sql("UPDATE sessions SET started_at = now() - interval '16 minutes' WHERE id = ?").param(s.get(0)).update();
        call(post(first), UUID.randomUUID(), "TUTOR", notFound).andExpect(status().isForbidden());
        call(post(first), tutor, "TUTOR", notFound).andExpect(jsonPath("$.status").value("DISPUTED"));
        UUID c1 = UUID.fromString(caseIdOf(s.get(0)));
        verify(notifier).send(eq(learner), eq("CASE_OPENED"), anyString(), anyString(), eq("CASE"), eq(c1));
        assertEquals("LOCKED", jdbc.sql("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version DESC LIMIT 1").param(s.get(0)).query(String.class).single());

        // No tutor evidence after 72 hours says nothing here; the admin reads the address, staff do not.
        jdbc.sql("UPDATE cases SET evidence_deadline = now() - interval '1 minute' WHERE id = ?").param(c1).update();
        call(get("/api/v1/bookings/cases/" + c1), admin, "ADMIN", null).andExpect(jsonPath("$.suggestedOutcome").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.places[0].address.line").value("12 ngõ 5 Láng Hạ"));
        call(get("/api/v1/bookings/cases/" + c1), UUID.randomUUID(), "SUPPORT", null).andExpect(jsonPath("$.places[0].ward").value("Phường Láng"))
                .andExpect(jsonPath("$.places[0].address").value(org.hamcrest.Matchers.nullValue()));
        call(post("/api/v1/bookings/admin/cases/" + c1 + "/decide"), admin, "ADMIN", "{\"outcome\":\"LEARNER_WRONG\",\"reason\":\"Địa chỉ ghi sai\"}")
                .andExpect(jsonPath("$.session.status").value("FORFEITED"));
        call(get("/api/v1/bookings/admin/learners/" + learner + "/strikes"), admin, "ADMIN", null).andExpect(jsonPath("$.activeStrikes").value(0));

        // Not safe: at once, before the lesson too. Nobody's fault: the money goes back.
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/place-problem"), tutor, "TUTOR", "{\"problem\":\"UNSAFE\",\"note\":\"Chó dữ thả rông\"}")
                .andExpect(jsonPath("$.status").value("DISPUTED"));
        String c2 = caseIdOf(s.get(1));
        call(post("/api/v1/bookings/admin/cases/" + c2 + "/decide"), admin, "ADMIN", "{\"outcome\":\"NO_FAULT\",\"reason\":\"Hai bên không cố ý\"}")
                .andExpect(jsonPath("$.session.status").value("CANCELLED"));
        assertEquals("REFUND", jdbc.sql("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version DESC LIMIT 1").param(s.get(1)).query(String.class).single());

        // Online there is no address to look for.
        jdbc.sql("UPDATE sessions SET mode = 'ONLINE' WHERE id = ?").param(s.get(2)).update();
        call(post("/api/v1/bookings/sessions/" + s.get(2) + "/place-problem"), tutor, "TUTOR", "{\"problem\":\"UNSAFE\",\"note\":\"x\"}").andExpect(status().isConflict());
    }

    @Test
    void renewalInPersonNeedsItsOwnPlace() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID old = planOf(confirmedAtHome(learner, tutor).get(0));
        String url = "/api/v1/bookings/plans/" + old + "/renew";
        String renew = """
                {"sessionsPerWeek":1,"startDate":"%s","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]%s}""";
        call(post(url), learner, "LEARNER", renew.formatted(monday.plusWeeks(4), "")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PLACE_REQUIRED"));
        call(post(url), learner, "LEARNER", renew.formatted(monday.plusWeeks(4), ",\"place\":" + LIBRARY)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.places", hasSize(1))).andExpect(jsonPath("$.places[0].address.line").value("31 Tràng Thi"));
        assertEquals(4L, at(old, "12 ngõ 5 Láng Hạ"));
    }

    @Test
    void renewalIsLinkedOnceAndQualifiesAfterFullCompletion() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID old = planOf(s.get(0));
        String url = "/api/v1/bookings/plans/" + old + "/renew";
        String renew = """
                {"sessionsPerWeek":1,"startDate":"%s","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""";

        call(post(url), learner, "LEARNER", renew.formatted(monday.plusWeeks(4).minusDays(1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        call(post(url), UUID.randomUUID(), "LEARNER", renew.formatted(monday.plusWeeks(4))).andExpect(status().isForbidden());
        String body = call(post(url), learner, "LEARNER", renew.formatted(monday.plusWeeks(4)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.plan.status").value("REQUESTED"))
                .andExpect(jsonPath("$.plan.renewedFrom").value(old.toString())).andExpect(jsonPath("$.plan.subjectCode").value("TOAN"))
                .andReturn().getResponse().getContentAsString();
        UUID next = UUID.fromString(JsonPath.read(body, "$.plan.id"));
        call(post(url), learner, "LEARNER", renew.formatted(monday.plusWeeks(5)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RENEWAL_EXISTS"));

        call(post("/api/v1/bookings/plans/" + next + "/propose"), tutor, "TUTOR", "{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}")
                .andExpect(jsonPath("$.sessions", hasSize(4)));
        pay(next);
        call(get("/api/v1/bookings/plans/" + next), learner, "LEARNER", null)
                .andExpect(jsonPath("$.plan.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.plan.renewalQualifiedAt").value(org.hamcrest.Matchers.nullValue())); // old period still running

        for (int i = 0; i < 4; i++) teachAndConfirm(s.get(i), 5 - i, tutor, learner);
        assertEquals("HOAN_TAT_NGHIA_VU", planStatus(old));
        call(get("/api/v1/bookings/plans/" + next), learner, "LEARNER", null).andExpect(jsonPath("$.plan.renewalQualifiedAt").isNotEmpty());

        // EXP sources for tutor-service: 4 on-time sessions, the completed period, the qualified renewal.
        final String NOTHING_HELD = "{\"excluded\":[],\"reviewing\":[]}";
        String sources = "/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources";
        call(post(sources), tutor, "TUTOR", NOTHING_HELD).andExpect(status().isForbidden());
        call(post(sources), UUID.randomUUID(), "SERVICE", NOTHING_HELD)
                .andExpect(jsonPath("$.events", hasSize(6)))
                .andExpect(jsonPath("$.events[?(@.type == 'SESSION_ON_TIME')]", hasSize(4)))
                .andExpect(jsonPath("$.events[?(@.type == 'PERIOD_COMPLETED')].key", hasItem("period:" + old)))
                .andExpect(jsonPath("$.events[?(@.type == 'RENEWAL')].key", hasItem("renewal:" + next)))
                .andExpect(jsonPath("$.stats.taughtSessions").value(4)).andExpect(jsonPath("$.stats.distinctLearners").value(1))
                .andExpect(jsonPath("$.stats.renewals").value(1)).andExpect(jsonPath("$.stats.openIssues").value(0))
                .andExpect(jsonPath("$.stats.recentLearners").value(1)); // one learner, four sessions

        // What the next sync has to look at.
        call(get("/api/v1/bookings/internal/tutors/changed?since=" + java.time.Instant.now().minusSeconds(3600)), UUID.randomUUID(), "SERVICE", null)
                .andExpect(jsonPath("$", hasItem(tutor.toString())));
        call(get("/api/v1/bookings/internal/tutors/changed?since=" + java.time.Instant.now().plusSeconds(86400L * 30)), UUID.randomUUID(), "SERVICE", null)
                .andExpect(jsonPath("$", hasSize(0)));
        call(get("/api/v1/bookings/internal/tutors/changed?since=2027-01-01T00:00:00Z"), tutor, "TUTOR", null).andExpect(status().isForbidden());

        // K23: the same learner goes on once more. A second reward, still one learner.
        List<UUID> nextSessions = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at").param(next).query(UUID.class).list();
        UUID third = created(call(post("/api/v1/bookings/plans/" + next + "/renew"), learner, "LEARNER", renew.formatted(monday.plusWeeks(8))));
        call(post("/api/v1/bookings/plans/" + third + "/propose"), tutor, "TUTOR", "{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}").andExpect(status().isOk());
        pay(third);
        for (int i = 0; i < 4; i++) teachAndConfirm(nextSessions.get(i), 12 - i, tutor, learner);
        call(post(sources), UUID.randomUUID(), "SERVICE", NOTHING_HELD)
                .andExpect(jsonPath("$.events[?(@.type == 'RENEWAL')]", hasSize(2)))
                .andExpect(jsonPath("$.stats.renewals").value(2)).andExpect(jsonPath("$.stats.distinctLearners").value(1));

        // Over 90 days ago: still taught, no longer recent.
        jdbc.sql("UPDATE sessions SET start_at = start_at - interval '98 days', end_at = end_at - interval '98 days', block_until = block_until - interval '98 days' WHERE plan_id IN (?, ?)")
                .params(old, next).update();
        call(post(sources), UUID.randomUUID(), "SERVICE", NOTHING_HELD)
                .andExpect(jsonPath("$.stats.taughtSessions").value(8)).andExpect(jsonPath("$.stats.recentLearners").value(0));
    }

    @Test
    void renewalReminderBeforePeriodEnds() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID plan = planOf(confirmedSessions(learner, tutor).get(0));
        jobs.remindRenewals();
        verify(notifier, org.mockito.Mockito.never()).send(eq(learner), eq("PLAN_RENEWAL_REMINDER"), anyString(), anyString(), eq("PLAN"), eq(plan));
        jdbc.sql("UPDATE plans SET start_date = ?, end_date = ? WHERE id = ?").params(Schedule.today(), Schedule.today().plusDays(10), plan).update();
        jobs.remindRenewals();
        jobs.remindRenewals();
        verify(notifier, org.mockito.Mockito.times(1)).send(eq(learner), eq("PLAN_RENEWAL_REMINDER"), anyString(), anyString(), eq("PLAN"), eq(plan));
    }

    // ---- cases, learner strikes, rank review block ----

    String caseIdOf(UUID session) {
        return jdbc.sql("SELECT id FROM cases WHERE session_id = ?").param(session).query(UUID.class).single().toString();
    }

    @Test
    void casesDecideAppealAndClosePeriod() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));

        // Dispute a taught session: a case opens, the tutor is told and has 72h.
        jdbc.sql("""
                UPDATE sessions SET status = 'COMPLETED_PENDING_CONFIRM', start_at = now() - interval '2 days 3 hours',
                    started_at = now() - interval '2 days 3 hours', end_at = now() - interval '2 days 1 hour', block_until = now() - interval '2 days',
                    completed_at = now() - interval '2 days', confirm_deadline = now() + interval '1 hour' WHERE id = ?""").param(s.get(0)).update();
        call(post("/api/v1/bookings/sessions/" + s.get(0) + "/dispute"), learner, "LEARNER", "{\"reason\":\"Gia sư dạy 30 phút\"}").andExpect(status().isOk());
        String c1 = caseIdOf(s.get(0));
        verify(notifier).send(any(), eq(tutor), eq("CASE_OPENED"), anyString(), anyString(), eq("CASE"), eq(UUID.fromString(c1)));
        call(get("/api/v1/bookings/sessions/" + s.get(0) + "/case"), learner, "LEARNER", null)
                .andExpect(jsonPath("$.caseInfo.status").value("OPEN")).andExpect(jsonPath("$.caseInfo.kind").value("DISPUTE"));
        call(get("/api/v1/bookings/cases/" + c1), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());

        String evidence = "/api/v1/bookings/cases/" + c1 + "/evidence";
        call(post(evidence), tutor, "TUTOR", "{\"urls\":[\"http://x\"]}").andExpect(status().isBadRequest());
        call(post(evidence), UUID.randomUUID(), "TUTOR", "{\"urls\":[\"https://drive.google.com/a\"]}").andExpect(status().isForbidden());
        call(post(evidence), tutor, "TUTOR", "{\"urls\":[\"https://drive.google.com/a\",\"https://drive.google.com/b\"],\"note\":\"Log Meet\"}")
                .andExpect(jsonPath("$.evidence", hasSize(2))).andExpect(jsonPath("$.evidence[0].party").value("TUTOR"));

        String decide = "/api/v1/bookings/admin/cases/" + c1 + "/decide";
        call(post(decide), tutor, "TUTOR", "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"x\"}").andExpect(status().isForbidden());
        call(post(decide), admin, "ADMIN", "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"Log Meet chỉ 30 phút\"}")
                .andExpect(jsonPath("$.caseInfo.status").value("DECIDED")).andExpect(jsonPath("$.session.status").value("FAILED_TUTOR"));
        call(post(decide), admin, "ADMIN", "{\"outcome\":\"NO_FAULT\",\"reason\":\"x\"}").andExpect(status().isConflict());
        call(post(evidence), tutor, "TUTOR", "{\"urls\":[\"https://drive.google.com/c\"]}").andExpect(status().isConflict());

        // Tutor appeals with new evidence (no 72h limit on appeal); the admin reverses: learner was wrong, a strike is recorded.
        call(post("/api/v1/bookings/cases/" + c1 + "/appeal"), tutor, "TUTOR", "{\"reason\":\"Có bản ghi đủ 2 giờ\"}")
                .andExpect(jsonPath("$.caseInfo.status").value("APPEALED"));
        jdbc.sql("UPDATE cases SET evidence_deadline = now() - interval '1 hour' WHERE id = ?").param(UUID.fromString(c1)).update();
        call(post(evidence), tutor, "TUTOR", "{\"urls\":[\"https://drive.google.com/record\"]}").andExpect(status().isOk());
        call(post(decide), admin, "ADMIN", "{\"outcome\":\"LEARNER_WRONG\",\"reason\":\"Bản ghi đủ 2 giờ\"}")
                .andExpect(jsonPath("$.session.status").value("CONFIRMED")).andExpect(jsonPath("$.events", hasSize(4)));
        call(get("/api/v1/bookings/admin/learners/" + learner + "/strikes"), admin, "ADMIN", null)
                .andExpect(jsonPath("$.activeStrikes").value(1)).andExpect(jsonPath("$.strikes[0].kind").value("FALSE_COMPLAINT"));

        // Tutor absent with no evidence after 72h: the suggested outcome follows the learner; the admin decides.
        startsIn(s.get(1), "-1 day -20 minutes");
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/tutor-absent"), learner, "LEARNER", "{\"reason\":\"Không vào lớp\"}").andExpect(status().isOk());
        String c2 = caseIdOf(s.get(1));
        NoticeEvents.delivered(jdbc, notices, UUID.fromString(c2), Instant.now().minus(Duration.ofHours(73)));
        call(post("/api/v1/bookings/cases/" + c2 + "/evidence"), tutor, "TUTOR", "{\"urls\":[\"https://drive.google.com/late\"]}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVIDENCE_WINDOW_CLOSED"));
        String reviewOn = jdbc.sql("SELECT (end_date + 14)::text FROM plans WHERE id = ?").param(plan).query(String.class).single();
        call(get("/api/v1/bookings/admin/cases?status=OPEN"), admin, "ADMIN", null).andExpect(jsonPath("$[?(@.id == '" + c2 + "')].reviewOn", hasItem(reviewOn)));
        call(get("/api/v1/bookings/cases/" + c1), admin, "ADMIN", null).andExpect(jsonPath("$.caseInfo.reviewOn").value(org.hamcrest.Matchers.nullValue()));
        call(get("/api/v1/bookings/cases/" + c2), admin, "ADMIN", null).andExpect(jsonPath("$.suggestedOutcome").value("TUTOR_FAULT"));
        call(post("/api/v1/bookings/admin/cases/" + c2 + "/decide"), admin, "ADMIN", "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"Không có giải trình\"}")
                .andExpect(jsonPath("$.session.status").value("FAILED_TUTOR"));

        teachAndConfirm(s.get(2), 4, tutor, learner);
        teachAndConfirm(s.get(3), 3, tutor, learner);
        assertEquals("KET_THUC_CO_HOAN_MOT_PHAN", planStatus(plan));
        call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), UUID.randomUUID(), "SERVICE", "{\"excluded\":[],\"reviewing\":[]}")
                .andExpect(jsonPath("$.stats.tutorFaultFailed").value(1)).andExpect(jsonPath("$.stats.openIssues").value(0));
    }

    @Test
    void thirdStrikeIn90DaysBlocksNewPlans() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        openMondayMorning(tutor);
        String strikes = "/api/v1/bookings/admin/learners/" + learner + "/strikes";
        call(post(strikes), admin, "ADMIN", "{\"kind\":\"SELF_CANCEL\",\"reason\":\"Tự hủy\"}").andExpect(jsonPath("$.restrictedUntil").value(org.hamcrest.Matchers.nullValue()));
        call(post(strikes), admin, "ADMIN", "{\"kind\":\"NO_SHOW\",\"reason\":\"Vắng không báo\"}").andExpect(jsonPath("$.activeStrikes").value(2));
        requestPlan(learner, tutor); // two warnings do not block
        call(post(strikes), learner, "LEARNER", "{\"kind\":\"NO_SHOW\",\"reason\":\"x\"}").andExpect(status().isForbidden());
        call(post(strikes), admin, "ADMIN", "{\"kind\":\"NO_SHOW\",\"reason\":\"Vắng lần 2\"}").andExpect(jsonPath("$.restrictedUntil").isNotEmpty());
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LEARNER_RESTRICTED"));
        // The block ends at an exact moment: the message has the time, and the day it is in Vietnam then.
        for (String[] end : new String[][] {{"2035-01-18T08:30:45.123456Z", "15:30 18/01/2035"}, {"2035-01-18T18:05:00Z", "01:05 19/01/2035"}}) {
            jdbc.sql("UPDATE learner_strikes SET restricted_until = cast(? AS timestamptz) WHERE learner_id = ? AND restricted_until IS NOT NULL").params(end[0], learner).update();
            call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                    {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LEARNER_RESTRICTED"))
                    .andExpect(jsonPath("$.message").value("Tài khoản bị tạm khóa đặt đơn mới đến " + end[1] + " (3 vi phạm trong 90 ngày)"));
        }
        call(get("/api/v1/bookings/me/restriction"), learner, "LEARNER", null).andExpect(jsonPath("$.activeStrikes").value(3));
    }

    @Test
    void tutorUnderRankReviewTakesNoNewPlans() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID pending = requestPlan(learner, tutor);
        when(tutors.requireApproved(eq(tutor))).thenReturn(new TutorClient.TutorProfile(tutor, "GS", "APPROVED", "FLEX", 2,
                List.of(new TutorClient.SubjectLevel("TOAN", "THPT")), true));
        call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RANK_UNDER_REVIEW"));
        propose(tutor, pending, "08:00").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RANK_UNDER_REVIEW"));
    }

    // ---- P18 customer care staff (SUPPORT) and internal facts for the new services ----

    @Test
    void supportTakesInCasesAndProposesButOnlyAdminDecides() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID support = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        startsIn(s.get(1), "-1 day -20 minutes");
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/tutor-absent"), learner, "LEARNER", "{\"reason\":\"Không vào lớp\"}").andExpect(status().isOk());
        String c = caseIdOf(s.get(1));

        call(get("/api/v1/bookings/admin/cases?status=OPEN"), support, "SUPPORT", null).andExpect(jsonPath("$[*].id", hasItem(c)));
        call(get("/api/v1/bookings/cases/" + c), support, "SUPPORT", null).andExpect(jsonPath("$.caseInfo.kind").value("TUTOR_ABSENT"));
        String contacts = "/api/v1/bookings/support/cases/" + c + "/contacts";
        String call1 = "{\"party\":\"TUTOR\",\"channel\":\"PHONE\",\"reached\":false,\"note\":\"Gọi lần 1 không nghe\"}";
        call(post(contacts), learner, "LEARNER", call1).andExpect(status().isForbidden());
        call(post(contacts), support, "SUPPORT", call1).andExpect(status().isOk());
        call(post(contacts), support, "SUPPORT", "{\"party\":\"TUTOR\",\"channel\":\"MESSAGE\",\"reached\":true,\"note\":\"Gia sư báo ốm\"}")
                .andExpect(jsonPath("$.contacts", hasSize(2))).andExpect(jsonPath("$.contacts[1].reached").value(true));

        when(identity.phone(tutor)).thenReturn("0901000002");
        call(get("/api/v1/bookings/support/cases/" + c + "/phone?party=TUTOR"), support, "SUPPORT", null).andExpect(jsonPath("$.phone").value("0901000002"));
        call(get("/api/v1/bookings/support/cases/" + c + "/phone?party=TUTOR"), learner, "LEARNER", null).andExpect(status().isForbidden());
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM contact_views WHERE case_id = ?").param(UUID.fromString(c)).query(Long.class).single());

        String proposal = "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"Gia sư thừa nhận nghỉ không báo\"}";
        call(post("/api/v1/bookings/support/cases/" + c + "/proposal"), support, "SUPPORT", proposal)
                .andExpect(jsonPath("$.caseInfo.status").value("OPEN")).andExpect(jsonPath("$.caseInfo.proposedOutcome").value("TUTOR_FAULT"))
                .andExpect(jsonPath("$.events[*].action", hasItem("PROPOSED")));
        call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), support, "SUPPORT", proposal).andExpect(status().isForbidden());
        call(get("/api/v1/bookings/sessions/" + s.get(1)), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("TUTOR_ABSENT_REPORTED"));
        // The tutor has not been told yet: their silence says nothing, unless the admin has looked into it.
        call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", proposal)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTICE_NOT_DELIVERED"));
        call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", proposal.replace("}", ",\"noticeReviewed\":true}"))
                .andExpect(jsonPath("$.session.status").value("FAILED_TUTOR")).andExpect(jsonPath("$.events[*].action", hasItem("NOTICE_REVIEWED")));
        call(get("/api/v1/bookings/support/cases/" + c + "/phone?party=TUTOR"), support, "SUPPORT", null).andExpect(status().isConflict());
        call(post("/api/v1/bookings/support/cases/" + c + "/proposal"), support, "SUPPORT", proposal).andExpect(status().isConflict());
    }

    /** What CSKH writes for the admin must not reach either side, through any of the five case endpoints they can call. */
    @Test
    void partiesNeverReadStaffNotesOfACase() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID support = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        startsIn(s.get(1), "-1 day -20 minutes");
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/tutor-absent"), learner, "LEARNER", "{\"reason\":\"Không vào lớp\"}").andExpect(status().isOk());
        String c = caseIdOf(s.get(1));
        String proposal = "{\"outcome\":\"TUTOR_FAULT\",\"reason\":\"GHI-CHU-NOI-BO\"}";
        String contact = "{\"party\":\"TUTOR\",\"channel\":\"PHONE\",\"reached\":true,\"note\":\"GHI-CHU-NOI-BO\"}";
        call(post("/api/v1/bookings/support/cases/" + c + "/contacts"), support, "SUPPORT", contact).andExpect(status().isOk());
        call(post("/api/v1/bookings/support/cases/" + c + "/proposal"), support, "SUPPORT", proposal).andExpect(status().isOk());
        String one = "/api/v1/bookings/cases/" + c;
        List<String> seen = new java.util.ArrayList<>();
        for (var party : java.util.Map.of("LEARNER", learner, "TUTOR", tutor).entrySet()) {
            for (var req : List.of(get("/api/v1/bookings/cases/me"), get(one), get("/api/v1/bookings/sessions/" + s.get(1) + "/case"))) {
                seen.add(call(req, party.getValue(), party.getKey(), null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            }
            seen.add(call(post(one + "/evidence"), party.getValue(), party.getKey(), "{\"urls\":[\"https://a.vn/1\"]}").andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
        }
        for (var party : java.util.Map.of("LEARNER", learner, "TUTOR", tutor).entrySet()) {
            call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), admin, "ADMIN", "{\"outcome\":\"NO_FAULT\",\"reason\":\"Đã xem\"}").andExpect(status().isOk());
            seen.add(call(post(one + "/appeal"), party.getValue(), party.getKey(), "{\"reason\":\"Xem lại\"}").andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
        }
        assertEquals(10, seen.size());
        for (String json : seen) {
            for (String hidden : List.of("GHI-CHU-NOI-BO", "contacts", "PROPOSED", "proposedOutcome", "proposalReason", "proposedBy")) {
                assertFalse(json.contains(hidden), hidden + " in " + json);
            }
        }
        for (String role : List.of("SUPPORT", "ADMIN")) {
            call(get(one), support, role, null).andExpect(jsonPath("$.contacts", hasSize(1)))
                    .andExpect(jsonPath("$.caseInfo.proposalReason").value("GHI-CHU-NOI-BO")).andExpect(jsonPath("$.events[*].action", hasItem("PROPOSED")));
        }
    }

    @Test
    void supportProposesStrikesThatCountOnlyAfterAdminApproval() throws Exception {
        UUID learner = UUID.randomUUID();
        UUID support = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        String body = "{\"learnerId\":\"" + learner + "\",\"kind\":\"NO_SHOW\",\"reason\":\"Vắng không báo, đã gọi 2 lần không nghe\"}";
        call(post("/api/v1/bookings/support/strike-proposals"), admin, "ADMIN", body).andExpect(status().isForbidden());
        long id = ((Number) JsonPath.read(call(post("/api/v1/bookings/support/strike-proposals"), support, "SUPPORT", body)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();
        String strikes = "/api/v1/bookings/admin/learners/" + learner + "/strikes";
        call(get(strikes), admin, "ADMIN", null).andExpect(jsonPath("$.activeStrikes").value(0));
        call(get("/api/v1/bookings/admin/strike-proposals"), support, "SUPPORT", null).andExpect(jsonPath("$[*].id", hasItem((int) id)));
        call(post("/api/v1/bookings/admin/strike-proposals/" + id + "/approve"), support, "SUPPORT", null).andExpect(status().isForbidden());
        call(post("/api/v1/bookings/admin/strike-proposals/" + id + "/approve"), admin, "ADMIN", null).andExpect(jsonPath("$.status").value("APPROVED"));
        call(get(strikes), admin, "ADMIN", null).andExpect(jsonPath("$.activeStrikes").value(1));
        call(post("/api/v1/bookings/admin/strike-proposals/" + id + "/approve"), admin, "ADMIN", null).andExpect(status().isConflict());

        long second = ((Number) JsonPath.read(call(post("/api/v1/bookings/support/strike-proposals"), support, "SUPPORT", body)
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();
        call(post("/api/v1/bookings/admin/strike-proposals/" + second + "/reject"), admin, "ADMIN", "{\"note\":\"\"}").andExpect(status().isBadRequest());
        call(post("/api/v1/bookings/admin/strike-proposals/" + second + "/reject"), admin, "ADMIN", "{\"note\":\"Người thuê đã báo trước qua điện thoại\"}")
                .andExpect(jsonPath("$.status").value("REJECTED"));
        call(get(strikes), admin, "ADMIN", null).andExpect(jsonPath("$.activeStrikes").value(1));
    }

    @Test
    void internalFactsForAssessmentAndCare() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        List<UUID> s = confirmedSessions(learner, tutor);
        UUID plan = planOf(s.get(0));
        call(get("/api/v1/bookings/internal/plans/" + plan + "/summary"), learner, "LEARNER", null).andExpect(status().isForbidden());
        call(get("/api/v1/bookings/internal/plans/" + plan + "/summary"), service, "SERVICE", null)
                .andExpect(jsonPath("$.learnerId").value(learner.toString())).andExpect(jsonPath("$.tutorId").value(tutor.toString()))
                .andExpect(jsonPath("$.subjectCode").value("TOAN")).andExpect(jsonPath("$.status").value("CONFIRMED"));

        String ticket = "{\"ticketId\":\"" + UUID.randomUUID() + "\",\"authorId\":\"" + learner + "\",\"sessionId\":\"" + s.get(2) + "\",\"reason\":\"Phiếu hỗ trợ: gia sư dạy thiếu giờ\"}";
        String caseId = JsonPath.read(call(post("/api/v1/bookings/internal/cases/from-ticket"), service, "SERVICE", ticket)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.caseId");
        call(post("/api/v1/bookings/internal/cases/from-ticket"), service, "SERVICE", ticket).andExpect(jsonPath("$.caseId").value(caseId));
        assertEquals(caseId, caseIdOf(s.get(2)));

        // The author of a support request sees only what is theirs, and the lesson must be in the period.
        String check = "/api/v1/bookings/internal/support/links/check";
        String link = "{\"accountId\":\"%s\",\"planId\":%s,\"sessionId\":%s}";
        call(post(check), learner, "LEARNER", link.formatted(learner, "\"" + plan + "\"", "null")).andExpect(status().isForbidden());
        call(post(check), service, "SERVICE", link.formatted(learner, "null", "\"" + s.get(1) + "\"")).andExpect(jsonPath("$.planId").value(plan.toString()));
        call(post(check), service, "SERVICE", link.formatted(tutor, "\"" + plan + "\"", "null")).andExpect(jsonPath("$.planId").value(plan.toString()));
        call(post(check), service, "SERVICE", link.formatted(UUID.randomUUID(), "\"" + plan + "\"", "null")).andExpect(status().isNotFound());
        call(post(check), service, "SERVICE", link.formatted(learner, "\"" + UUID.randomUUID() + "\"", "\"" + s.get(1) + "\"")).andExpect(status().isNotFound());
        String plans = "/api/v1/bookings/internal/support/plans?accountId=";
        call(get(plans + learner), service, "SERVICE", null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].sessions", hasSize(0)));
        call(get(plans + learner + "&planId=" + plan), service, "SERVICE", null).andExpect(jsonPath("$[0].sessions[2].caseId").value(caseId))
                .andExpect(jsonPath("$[0].sessions[2].caseStatus").value("OPEN"));
        call(get(plans + UUID.randomUUID() + "&planId=" + plan), service, "SERVICE", null).andExpect(jsonPath("$", hasSize(0)));
        call(post("/api/v1/bookings/internal/cases/statuses"), service, "SERVICE", "{\"caseIds\":[\"" + caseId + "\",\"" + UUID.randomUUID() + "\"]}")
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].status").value("OPEN"));

        // CS-16: files wait for the end of the period and for every decision about it, the last one counting.
        String settled = "/api/v1/bookings/internal/support/plans/settled";
        String ask = "{\"planIds\":[\"" + plan + "\",\"" + UUID.randomUUID() + "\"]}";
        call(post(settled), learner, "LEARNER", ask).andExpect(status().isForbidden());
        jdbc.sql("UPDATE cases SET status = 'DECIDED', decided_at = '2026-03-05T00:00Z' WHERE plan_id = ?").param(plan).update();
        call(post(settled), service, "SERVICE", ask).andExpect(jsonPath("$", hasSize(0))); // the period runs
        jdbc.sql("UPDATE plans SET status = 'HOAN_TAT_NGHIA_VU', closed_at = '2026-03-01T00:00Z' WHERE id = ?").param(plan).update();
        call(post(settled), service, "SERVICE", ask).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].planId").value(plan.toString()))
                .andExpect(jsonPath("$[0].settledAt").value("2026-03-05T00:00:00Z"));
        jdbc.sql("UPDATE cases SET status = 'APPEALED' WHERE plan_id = ?").param(plan).update();
        call(post(settled), service, "SERVICE", ask).andExpect(jsonPath("$", hasSize(0)));
    }

    /** TH-26: a case the learner opened on the lesson card tells nobody in customer care, so the menu counts it until staff act on it. */
    @Test
    void casesWaitForSupportUntilStaffAct() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID support = UUID.randomUUID();
        String count = "/api/v1/bookings/support/cases/count";
        call(get(count), learner, "LEARNER", null).andExpect(status().isForbidden());
        call(get(count), tutor, "TUTOR", null).andExpect(status().isForbidden());
        List<UUID> s = confirmedSessions(learner, tutor);
        int before = waiting(support);
        startsIn(s.get(1), "-1 day -20 minutes");
        call(post("/api/v1/bookings/sessions/" + s.get(1) + "/tutor-absent"), learner, "LEARNER", "{\"reason\":\"Không vào lớp\"}").andExpect(status().isOk());
        assertEquals(before + 1, waiting(support));
        String c = caseIdOf(s.get(1));
        call(post("/api/v1/bookings/support/cases/" + c + "/contacts"), support, "SUPPORT",
                "{\"party\":\"TUTOR\",\"channel\":\"PHONE\",\"reached\":true,\"note\":\"Đã gọi\"}").andExpect(status().isOk());
        assertEquals(before, waiting(support));
        call(post("/api/v1/bookings/admin/cases/" + c + "/decide"), support, "ADMIN", "{\"outcome\":\"NO_FAULT\",\"reason\":\"Đã xem\"}").andExpect(status().isOk());
        assertEquals(before, waiting(support));
        call(post("/api/v1/bookings/cases/" + c + "/appeal"), tutor, "TUTOR", "{\"reason\":\"Xem lại\"}").andExpect(status().isOk());
        assertEquals(before + 1, waiting(support));
    }

    int waiting(UUID support) throws Exception {
        return JsonPath.read(call(get("/api/v1/bookings/support/cases/count"), support, "SUPPORT", null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.waiting");
    }

    void window(UUID tutor, int day, String from, String to, String mode, LocalDate start, LocalDate end) {
        jdbc.sql("INSERT INTO availability_slots (id, tutor_id, day_of_week, start_time, end_time, mode, effective_from, effective_to) VALUES (?, ?, ?, ?::time, ?::time, ?, ?, ?)")
                .params(UUID.randomUUID(), tutor, day, from, to, mode, start, end).update();
    }

    UUID renewal(UUID tutor, UUID learner, String status, UUID renewedFrom) {
        UUID plan = UUID.randomUUID();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, renewed_from) VALUES (?, ?, ?, 'TOAN', 'THPT', 'ONLINE', ?, ?)")
                .params(plan, learner, tutor, status, renewedFrom).update();
        return plan;
    }

    /** Exams of a chain share their results, so the chain must be the same list whichever period one starts from. */
    @Test
    void internalChainListsEveryPeriodOldestFirst() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID first = renewal(tutor, learner, "HOAN_TAT_NGHIA_VU", null);
        UUID second = renewal(tutor, learner, "CONFIRMED", first);
        UUID third = renewal(tutor, learner, "REQUESTED", second);
        renewal(tutor, learner, "CONFIRMED", null); // another chain of the same two people
        jdbc.sql("UPDATE plans SET created_at = created_at + interval '1 day' WHERE id = ?").param(first).update(); // the demo clock can go back
        String url = "/api/v1/bookings/internal/plans/%s/chain";
        call(get(url.formatted(second)), tutor, "TUTOR", null).andExpect(status().isForbidden());
        for (UUID from : List.of(first, second, third)) {
            call(get(url.formatted(from)), service, "SERVICE", null).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(3)))
                    .andExpect(jsonPath("$[0].id").value(first.toString())).andExpect(jsonPath("$[1].id").value(second.toString()))
                    .andExpect(jsonPath("$[2].id").value(third.toString())).andExpect(jsonPath("$[2].status").value("REQUESTED"))
                    .andExpect(jsonPath("$[1].renewedFrom").value(first.toString()));
        }
        call(get(url.formatted(UUID.randomUUID())), service, "SERVICE", null).andExpect(status().isNotFound());
    }

    void session(UUID tutor, LocalDate date, String from, String status) { session(tutor, UUID.randomUUID(), date, from, status); }

    void session(UUID tutor, UUID learner, LocalDate date, String from, String status) {
        UUID plan = UUID.randomUUID();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status) VALUES (?, ?, ?, 'TOAN', 'THPT', 'ONLINE', 'REQUESTED')")
                .params(plan, learner, tutor).update();
        java.time.OffsetDateTime start = date.atTime(java.time.LocalTime.parse(from)).atZone(Schedule.ZONE).toOffsetDateTime();
        jdbc.sql("INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status) SELECT ?, id, tutor_id, learner_id, ?, ?, ?, ? FROM plans WHERE id = ?")
                .params(UUID.randomUUID(), start, start.plusHours(2), start.plusHours(3), status, plan).update();
    }

    /** Asks for Mondays at that time, for four weeks from `monday`. */
    ResultActions requestMondays(UUID learner, UUID tutor, String from) throws Exception {
        return call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","sessionsPerWeek":1,"startDate":"%s","weeks":4,
                 "preferredSlots":[{"dayOfWeek":1,"startTime":"%s"}]}""".formatted(tutor, monday, from));
    }

    UUID created(ResultActions request) throws Exception {
        return UUID.fromString(JsonPath.read(request.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.plan.id"));
    }

    /** Refused with exactly these sessions, "yyyy-MM-ddTHH:mm SIDE" in Vietnam time. */
    void refused(ResultActions request, String... sessions) throws Exception {
        String body = request.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT")).andReturn().getResponse().getContentAsString();
        List<java.util.Map<String, Object>> details = JsonPath.read(body, "$.details");
        assertEquals(List.of(sessions), details.stream().map(d -> java.time.OffsetDateTime.parse((String) d.get("startAt"))
                .atZoneSameInstant(Schedule.ZONE).toLocalDateTime() + " " + d.get("side")).toList());
        assertTrue(details.stream().allMatch(d -> d.keySet().equals(java.util.Set.of("startAt", "endAt", "side"))), body);
    }

    @Test
    void requestIsRefusedWhenAnySessionOfThePeriodClashes() throws Exception {
        for (int week : List.of(0, 1, 3)) {
            UUID tutor = UUID.randomUUID();
            UUID learner = UUID.randomUUID();
            window(tutor, 1, "08:00", "22:00", "FLEX", Schedule.today(), null);
            session(tutor, monday.plusWeeks(week), "14:00", "SCHEDULED");
            refused(requestMondays(learner, tutor, "14:00"), monday.plusWeeks(week) + "T14:00 TUTOR");
            refused(requestMondays(learner, tutor, "11:30"), monday.plusWeeks(week) + "T11:30 TUTOR"); // ends 30 minutes before
            refused(requestMondays(learner, tutor, "16:30"), monday.plusWeeks(week) + "T16:30 TUTOR"); // starts 30 minutes after

            // Refused: no plan, no wanted sessions, no message to the tutor.
            assertEquals(0L, jdbc.sql("SELECT count(*) FROM plans WHERE learner_id = ?").param(learner).query(Long.class).single());
            verify(notifier, org.mockito.Mockito.never()).send(eq(tutor), eq("PLAN_REQUESTED"), anyString(), anyString(), anyString(), any());

            created(requestMondays(learner, tutor, "11:00")); // exactly 60 minutes before
            created(requestMondays(learner, tutor, "17:00")); // exactly 60 minutes after
        }
    }

    @Test
    void learnerOnlyNeedsNoOverlap() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        window(tutor, 1, "08:00", "22:00", "FLEX", Schedule.today(), null);
        session(UUID.randomUUID(), learner, monday.plusWeeks(2), "14:00", "SCHEDULED"); // with another tutor
        refused(requestMondays(learner, tutor, "15:30"), monday.plusWeeks(2) + "T15:30 LEARNER");
        created(requestMondays(learner, tutor, "16:00")); // back to back: the 60 minutes are for tutors
        created(requestMondays(UUID.randomUUID(), tutor, "15:30")); // somebody else's own schedule does not matter

        // The learner's own session with the same tutor: it is the learner who is busy.
        session(tutor, learner, monday, "08:00", "SCHEDULED");
        refused(requestMondays(learner, tutor, "08:00"), monday + "T08:00 LEARNER");
    }

    @Test
    void requestLooksAtEverythingThatTakesTheTime() throws Exception {
        for (String status : List.of("HELD", "SCHEDULED", "CANCEL_REPORTED", "DISPUTED")) {
            UUID tutor = UUID.randomUUID();
            window(tutor, 1, "08:00", "22:00", "FLEX", Schedule.today(), null);
            session(tutor, monday, "14:00", status);
            refused(requestMondays(UUID.randomUUID(), tutor, "14:00"), monday + "T14:00 TUTOR");
        }
        UUID tutor = UUID.randomUUID();
        window(tutor, 1, "08:00", "22:00", "FLEX", Schedule.today(), null);
        session(tutor, monday, "14:00", "CANCELLED");
        session(tutor, monday, "14:00", "RELEASED");
        created(requestMondays(UUID.randomUUID(), tutor, "14:00"));
    }

    @Test
    void requestAfterAHoldRanOutIsAllowed() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID held = requestPlan(UUID.randomUUID(), tutor);
        propose(tutor, held, "08:00").andExpect(status().isOk());
        refused(requestMondays(UUID.randomUUID(), tutor, "08:00"), monday + "T08:00 TUTOR", monday.plusWeeks(1) + "T08:00 TUTOR",
                monday.plusWeeks(2) + "T08:00 TUTOR", monday.plusWeeks(3) + "T08:00 TUTOR");
        // Over, but a payment made in time may still be on its way (2 minutes): the time stays taken.
        jdbc.sql("UPDATE plans SET hold_expires_at = now() - interval '1 minute' WHERE id = ?").param(held).update();
        requestMondays(UUID.randomUUID(), tutor, "08:00").andExpect(status().isConflict());
        jdbc.sql("UPDATE plans SET hold_expires_at = now() - interval '3 minutes' WHERE id = ?").param(held).update();
        created(requestMondays(UUID.randomUUID(), tutor, "08:00"));
        assertEquals("EXPIRED", planStatus(held));
    }

    /** A request holds nothing: the first proposal takes the time, also against another request for it. */
    @Test
    void requestsForTheSameFreeTimeAreAllAcceptedButOnlyOneProposal() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID one = created(requestMondays(UUID.randomUUID(), tutor, "08:00"));
        UUID two = created(requestMondays(UUID.randomUUID(), tutor, "08:00"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM sessions WHERE tutor_id = ?").param(tutor).query(Long.class).single());
        String slots = "{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}";
        call(post("/api/v1/bookings/plans/" + one + "/propose"), tutor, "TUTOR", slots).andExpect(status().isOk());
        call(post("/api/v1/bookings/plans/" + two + "/propose"), tutor, "TUTOR", slots)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));
        assertEquals("REQUESTED", planStatus(two)); // not rejected on its own
    }

    /** P15: the price that counts uses the rank tutor-service gives when the tutor accepts, whatever the request says or happens later. */
    @Test
    void officialRankIsTheTutorsWhenAccepting() throws Exception {
        UUID tutor = UUID.randomUUID();
        openMondayMorning(tutor);
        UUID plan = created(call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","sessionsPerWeek":1,"startDate":"%s","weeks":4,
                 "preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}],"rank":1,"tutorRank":1,"perSession":1}""".formatted(tutor, monday)));
        String quote = "/api/v1/bookings/internal/plans/" + plan + "/payment-quote";
        for (int rank : List.of(3, 2)) { // rank 3 on accepting, then the rank drops
            when(tutors.requireApproved(any())).thenReturn(new TutorClient.TutorProfile(tutor, "GS", "APPROVED", "FLEX", rank,
                    List.of(new TutorClient.SubjectLevel("TOAN", "THPT")), false));
            if (rank == 3) {
                call(post("/api/v1/bookings/plans/" + plan + "/propose"), tutor, "TUTOR", "{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}").andExpect(status().isOk());
            }
            call(get(quote), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$.rank").value(3)).andExpect(jsonPath("$.sessions", hasSize(4)));
        }
    }

    @Test
    void requestOutsideTheTeachingDayIsRefused() throws Exception {
        UUID tutor = UUID.randomUUID();
        window(tutor, 1, "08:00", "22:00", "FLEX", Schedule.today(), null);
        requestMondays(UUID.randomUUID(), tutor, "22:30").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SLOT")); // ends after midnight
    }

    @Test
    void renewalIsRefusedWhenItsPeriodClashes() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID old = planOf(confirmedSessions(learner, tutor).get(0));
        LocalDate next = monday.plusWeeks(4);
        session(tutor, next.plusWeeks(1), "08:00", "HELD");
        String renew = """
                {"sessionsPerWeek":1,"startDate":"%s","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""";
        refused(call(post("/api/v1/bookings/plans/" + old + "/renew"), learner, "LEARNER", renew.formatted(next)), next.plusWeeks(1) + "T08:00 TUTOR");
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM plans WHERE renewed_from = ?").param(old).query(Long.class).single());
        // The old period is untouched and can still be renewed.
        assertEquals("CONFIRMED", planStatus(old));
        created(call(post("/api/v1/bookings/plans/" + old + "/renew"), learner, "LEARNER", renew.formatted(next.plusWeeks(2))));
    }

    /** NT01: only the exact days and hours of the other learner are taken; the same evening on another day stays free. */
    @Test
    void anotherLearnersEveningsLeaveTheRestOfTheWindow() throws Exception {
        UUID tutor = UUID.randomUUID();
        for (int day : List.of(2, 3, 4)) window(tutor, day, "15:00", "20:00", "FLEX", Schedule.today(), null);
        String twoDays = """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","sessionsPerWeek":2,"startDate":"%s","weeks":%d,
                 "preferredSlots":[{"dayOfWeek":%d,"startTime":"%s"},{"dayOfWeek":%d,"startTime":"%s"}]}""";
        UUID b = created(call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", twoDays.formatted(tutor, monday, 4, 2, "18:00", 3, "18:00")));
        call(post("/api/v1/bookings/plans/" + b + "/propose"), tutor, "TUTOR",
                "{\"slots\":[{\"dayOfWeek\":2,\"startTime\":\"18:00\"},{\"dayOfWeek\":3,\"startTime\":\"18:00\"}]}").andExpect(status().isOk());
        pay(b);
        call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", twoDays.formatted(tutor, monday, 4, 2, "15:01", 3, "15:00"))
                .andExpect(status().isConflict());
        created(call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", twoDays.formatted(tutor, monday, 4, 2, "15:00", 3, "15:00")));
        created(call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", twoDays.formatted(tutor, monday, 4, 2, "15:00", 4, "18:00")));
    }

    /** NT03, NT16, NT19: any first day, Saturday and Sunday evenings up to 22:00, and every lesson of a longer period. */
    @Test
    void aPeriodStartsOnAnyDayAndHasEveryWeekendLesson() throws Exception {
        for (int weeks : List.of(4, 12)) {
            UUID tutor = UUID.randomUUID();
            for (int day : List.of(6, 7)) window(tutor, day, "08:00", "22:00", "FLEX", Schedule.today(), null);
            LocalDate thursday = monday.plusDays(3);
            UUID plan = created(call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", """
                    {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","sessionsPerWeek":2,"startDate":"%s","weeks":%d,
                     "preferredSlots":[{"dayOfWeek":6,"startTime":"20:00"},{"dayOfWeek":7,"startTime":"20:00"}]}""".formatted(tutor, thursday, weeks)));
            call(post("/api/v1/bookings/plans/" + plan + "/propose"), tutor, "TUTOR",
                    "{\"slots\":[{\"dayOfWeek\":6,\"startTime\":\"20:00\"},{\"dayOfWeek\":7,\"startTime\":\"20:00\"}]}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.sessions", hasSize(2 * weeks)))
                    .andExpect(jsonPath("$.plan.startDate").value(thursday.toString())).andExpect(jsonPath("$.plan.endDate").value(thursday.plusDays(7L * weeks - 1).toString()));
        }
    }

    /** NT05 to NT07: wanting to go on holds nothing, paying does, and neither side's lessons move for the other. */
    @Test
    void whoeverPaysFirstHasTheNextPeriod() throws Exception {
        for (boolean renewalFirst : List.of(true, false)) {
            UUID tutor = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            UUID old = planOf(confirmedSessions(b, tutor).get(0));
            String times = "SELECT string_agg(id || ' ' || start_at || ' ' || status, ',' ORDER BY start_at) FROM sessions WHERE plan_id = ?";
            String before = jdbc.sql(times).param(old).query(String.class).single();
            LocalDate next = monday.plusWeeks(4);
            UUID renewed = created(call(post("/api/v1/bookings/plans/" + old + "/renew"), b, "LEARNER", """
                    {"sessionsPerWeek":1,"startDate":"%s","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(next)));
            UUID c = created(call(post("/api/v1/bookings/plans"), UUID.randomUUID(), "LEARNER", """
                    {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE","sessionsPerWeek":1,"startDate":"%s","weeks":4,
                     "preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(tutor, next)));
            UUID first = renewalFirst ? renewed : c;
            UUID second = renewalFirst ? c : renewed;
            String slots = "{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}";
            call(post("/api/v1/bookings/plans/" + first + "/propose"), tutor, "TUTOR", slots).andExpect(status().isOk());
            pay(first);
            assertEquals("CONFIRMED", planStatus(first));
            call(post("/api/v1/bookings/plans/" + second + "/propose"), tutor, "TUTOR", slots)
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));
            assertEquals(before, jdbc.sql(times).param(old).query(String.class).single());
        }
    }

    /** "MODE start,start" per mode in which the tutor is free on the weekday of date, over four weeks from tomorrow. */
    List<String> freeFor(UUID tutor, LocalDate date, String... starts) throws Exception {
        int day = date.getDayOfWeek().getValue();
        String slots = java.util.Arrays.stream(starts).map(s -> "{\"dayOfWeek\":" + day + ",\"startTime\":\"" + s + "\"}").collect(java.util.stream.Collectors.joining(","));
        String body = call(post("/api/v1/bookings/internal/availability/match"), UUID.randomUUID(), "SERVICE",
                "{\"tutorIds\":[\"%s\"],\"fromDate\":\"%s\",\"weeks\":4,\"slots\":[%s]}".formatted(tutor, Schedule.today().plusDays(1), slots))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<java.util.Map<String, Object>> rows = JsonPath.read(body, "$");
        return rows.stream().map(r -> r.get("mode") + " " + JsonPath.<List<String>>read(r, "$.slots[*].startTime").stream()
                .map(t -> t.substring(0, 5)).collect(java.util.stream.Collectors.joining(","))).toList();
    }

    @Test
    void matchReportsWantedSessionsFreeOnEveryWeekPerMode() throws Exception {
        LocalDate first = Schedule.today().plusDays(1);
        LocalDate last = first.plusDays(27);
        int day = first.getDayOfWeek().getValue();

        UUID online = UUID.randomUUID();
        window(online, day, "08:00", "22:00", "ONLINE", first, null);
        assertEquals(List.of("ONLINE 08:00,20:00"), freeFor(online, first, "08:00", "20:00", "21:00")); // 21:00 would end after 22:00
        session(online, first.plusWeeks(2), "13:00", "CONFIRMED"); // one week of four; ends 15:00
        assertEquals(List.of("ONLINE 10:00,16:00"), freeFor(online, first, "10:00", "10:01", "13:00", "15:59", "16:00"));

        UUID flex = UUID.randomUUID();
        window(flex, day, "08:00", "22:00", "FLEX", first, null);
        session(flex, first, "08:00", "HELD"); // first day of the period
        session(flex, first.plusWeeks(1), "18:00", "CANCELLED");
        session(flex, first.plusWeeks(1), "14:00", "RELEASED");
        session(flex, first.plusWeeks(4), "18:00", "CONFIRMED"); // the day after the last one
        assertEquals(List.of("ONLINE 14:00,18:00", "OFFLINE 14:00,18:00"), freeFor(flex, first, "08:00", "14:00", "18:00"));

        // The last day falls on the weekday of today.
        UUID edge = UUID.randomUUID();
        window(edge, last.getDayOfWeek().getValue(), "08:00", "22:00", "ONLINE", first.minusDays(1), last);
        session(edge, first.minusDays(1), "18:00", "CONFIRMED"); // today, before the period
        session(edge, last, "08:00", "CONFIRMED");
        assertEquals(List.of("ONLINE 18:00"), freeFor(edge, last, "08:00", "18:00"));

        UUID ending = UUID.randomUUID();
        window(ending, day, "08:00", "22:00", "FLEX", first, last.minusDays(1));
        UUID starting = UUID.randomUUID();
        window(starting, day, "08:00", "22:00", "FLEX", first.plusDays(1), null);
        assertEquals(List.of(), freeFor(ending, first, "18:00"));
        assertEquals(List.of(), freeFor(starting, first, "18:00"));
    }

    @Test
    void daysListsWeekdaysWithRoomOnEveryWeekPerMode() throws Exception {
        LocalDate first = Schedule.today().plusDays(1);
        UUID tutor = UUID.randomUUID();
        List<Integer> day = java.util.stream.IntStream.range(0, 5).mapToObj(i -> first.plusDays(i).getDayOfWeek().getValue()).toList();
        window(tutor, day.get(0), "18:00", "20:00", "FLEX", first, null); // exactly one session
        window(tutor, day.get(1), "18:00", "20:00", "ONLINE", first, null);
        window(tutor, day.get(2), "18:00", "22:00", "FLEX", first, null);
        session(tutor, first.plusDays(2).plusWeeks(1), "18:00", "HELD"); // one week of four leaves 21:00-22:00
        window(tutor, day.get(3), "08:00", "22:00", "FLEX", first, first.plusDays(20)); // ends before the period does
        window(tutor, day.get(4), "08:00", "13:00", "OFFLINE", first, null);
        session(tutor, first.plusDays(4), "08:00", "CONFIRMED"); // 11:00-13:00 is left after the gap

        String path = "/api/v1/bookings/internal/availability/days";
        String json = "{\"tutorIds\":[%s],\"fromDate\":\"" + first + "\",\"weeks\":4}";
        call(post(path), UUID.randomUUID(), "SERVICE", json.formatted("\"" + tutor + "\",\"" + UUID.randomUUID() + "\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].mode").value("ONLINE")).andExpect(jsonPath("$[0].days", org.hamcrest.Matchers.is(java.util.stream.Stream.of(day.get(0), day.get(1)).sorted().toList())))
                .andExpect(jsonPath("$[1].mode").value("OFFLINE")).andExpect(jsonPath("$[1].days", org.hamcrest.Matchers.is(java.util.stream.Stream.of(day.get(0), day.get(4)).sorted().toList())));

        call(post(path), UUID.randomUUID(), "LEARNER", json.formatted("\"" + tutor + "\"")).andExpect(status().isForbidden());
        call(post(path), UUID.randomUUID(), "SERVICE", json.formatted("")).andExpect(status().isBadRequest());
        call(post(path), UUID.randomUUID(), "SERVICE", json.formatted("\"" + tutor + "\"" + (",\"" + tutor + "\"").repeat(50))).andExpect(status().isBadRequest());
    }

    @Test
    void matchIsForServicesAndNeedsTutorsAndSessions() throws Exception {
        String path = "/api/v1/bookings/internal/availability/match";
        String json = "{\"tutorIds\":[%s],\"fromDate\":\"" + monday + "\",\"weeks\":4,\"slots\":[%s]}";
        String id = "\"" + UUID.randomUUID() + "\"";
        String slot = "{\"dayOfWeek\":1,\"startTime\":\"18:00\"}";
        call(post(path), UUID.randomUUID(), "LEARNER", json.formatted(id, slot)).andExpect(status().isForbidden());
        call(post(path), UUID.randomUUID(), "SERVICE", json.formatted("", slot)).andExpect(status().isBadRequest());
        call(post(path), UUID.randomUUID(), "SERVICE", json.formatted(id, "")).andExpect(status().isBadRequest());
        call(post(path), UUID.randomUUID(), "SERVICE", json.formatted(id, slot)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }
}
