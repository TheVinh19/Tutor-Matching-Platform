package vn.giasu.booking;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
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
import vn.giasu.booking.plans.PlanPayments;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;

/** TASK 6.6.1 on the demo clock: cancellations, penalties, makeups, cases, and what payment-service is told about the money. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@ActiveProfiles("demo")
@DirtiesContext
class MakeupPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired DemoJob jobs;
    @Autowired PlanPayments payments;
    @Autowired ProcessedEvents processed;
    @Autowired NoticeResults notices;
    @MockitoBean TutorClient tutors;
    @MockitoBean Notifier notifier;
    @MockitoBean IdentityClient identity;
    @MockitoBean PaymentClient prices;
    MockMvc mvc;

    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();
    final LocalDate monday = LocalDate.now(Schedule.ZONE).with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(1);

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

    @AfterEach
    void realTime() throws Exception { clock(0); }

    // ---- helpers

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    ResultActions learner(String path, UUID session, String json) throws Exception {
        return call(post("/api/v1/bookings/sessions/" + session + path), learner, "LEARNER", json);
    }

    ResultActions tutor(String path, UUID session, String json) throws Exception {
        return call(post("/api/v1/bookings/sessions/" + session + path), tutor, "TUTOR", json);
    }

    void clock(long shiftMillis) throws Exception {
        call(put("/api/v1/bookings/internal/demo/clock"), admin, "SERVICE", "{\"shiftMillis\":" + shiftMillis + "}").andExpect(status().isOk());
    }

    void jumpStraightTo(Instant t) throws Exception {
        clock(Duration.between(Instant.now(), t).toMillis() + 500);
        jobs.runDue();
    }

    /** Like identity's demo clock: stops at every deadline on the way. */
    void advanceTo(Instant t) throws Exception {
        for (Optional<Instant> next = jobs.nextDue(); next.isPresent() && next.get().isBefore(t); next = jobs.nextDue()) jumpStraightTo(next.get());
        jumpStraightTo(t);
    }

    Instant in(int days, int hours) { return AppTime.instant().plus(Duration.ofDays(days).plusHours(hours)); }

    /** Four Monday 08:00 sessions at 200,000 each, paid; the tutor also has Tuesday 14-18 free. */
    List<UUID> period() throws Exception { return period(monday, null); }

    List<UUID> period(LocalDate start, UUID renewedFrom) throws Exception {
        if (renewedFrom == null) {
            for (String w : List.of("\"dayOfWeek\":1,\"startTime\":\"08:00\",\"endTime\":\"12:00\"", "\"dayOfWeek\":2,\"startTime\":\"14:00\",\"endTime\":\"18:00\"")) {
                call(post("/api/v1/bookings/availability"), tutor, "TUTOR", "{" + w + ",\"mode\":\"FLEX\",\"effectiveFrom\":\"" + Schedule.today() + "\"}")
                        .andExpect(status().isCreated());
            }
        }
        MockHttpServletRequestBuilder request = renewedFrom == null ? post("/api/v1/bookings/plans") : post("/api/v1/bookings/plans/" + renewedFrom + "/renew");
        String body = renewedFrom == null ? """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor) : """
                {"sessionsPerWeek":1,"startDate":"%s","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(start);
        UUID plan = UUID.fromString(JsonPath.read(call(request, learner, "LEARNER", body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.plan.id"));
        call(post("/api/v1/bookings/plans/" + plan + "/propose"), tutor, "TUTOR", """
                {"startDate":"%s","slots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(start)).andExpect(status().isOk());
        String version = jdbc.sql("SELECT proposed_at FROM plans WHERE id = ?").param(plan).query(OffsetDateTime.class).single().toInstant().toString();
        List<UUID> ids = jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? ORDER BY start_at").param(plan).query(UUID.class).list();
        event("PaymentSucceeded", """
                {"chargeId":"%s","planId":"%s","planVersion":"%s","kind":"PLAN","amount":%d,"sessionIds":[%s]}""".formatted(UUID.randomUUID(), plan,
                version, 200_000L * ids.size(), ids.stream().map(i -> "\"" + i + "\"").collect(Collectors.joining(","))));
        return ids;
    }

    void event(String type, String payload) {
        payments.handle(processed.parse("{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"" + type + "\",\"payload\":" + payload + "}"));
    }

    void penaltyPaid(UUID session, Instant at) {
        event("PenaltyPaid", "{\"penaltyId\":\"" + incident(session) + "\",\"sessionId\":\"" + session + "\",\"paidAt\":\"" + at + "\",\"chargeId\":\""
                + UUID.randomUUID() + "\"}");
    }

    void startsIn(UUID session, String offset) {
        jdbc.sql("""
                UPDATE sessions SET start_at = app_now() + cast(:o AS interval), end_at = app_now() + cast(:o AS interval) + interval '2 hours',
                    block_until = app_now() + cast(:o AS interval) + interval '3 hours' WHERE id = :id""").param("o", offset).param("id", session).update();
    }

    void teach(UUID session, boolean confirm) throws Exception {
        jdbc.sql("""
                UPDATE sessions SET report_required = false, status = 'IN_PROGRESS', start_at = app_now() - interval '3 hours', started_at = app_now() - interval '3 hours',
                    end_at = app_now() - interval '1 hour', block_until = app_now() WHERE id = ?""").param(session).update();
        tutor("/complete", session, null).andExpect(status().isOk());
        NoticeEvents.delivered(jdbc, notices, session, AppTime.instant());
        if (confirm) learner("/confirm", session, null).andExpect(jsonPath("$.status").value("CONFIRMED"));
        // Out of the way of the next one taught in the same test.
        jdbc.sql("""
                UPDATE sessions SET start_at = start_at - n * interval '1 day', end_at = end_at - n * interval '1 day', started_at = started_at - n * interval '1 day',
                    block_until = block_until - n * interval '1 day' FROM (SELECT count(*) + 1 AS n FROM sessions WHERE tutor_id = ? AND start_at < app_now()) x
                WHERE id = ?""").params(tutor, session).update();
    }

    /** The tutor waited for the learner, and says so. */
    void absent(UUID session) throws Exception {
        startsIn(session, "-20 minutes");
        tutor("/start", session, null).andExpect(status().isOk());
        jdbc.sql("UPDATE sessions SET started_at = start_at WHERE id = ?").param(session).update();
        tutor("/learner-absent", session, "{\"reason\":\"Gọi 2 lần không nghe\",\"contactChannel\":\"PHONE\",\"contactedAt\":\"" + AppTime.instant() + "\"}")
                .andExpect(jsonPath("$.status").value("LEARNER_ABSENT_PENDING"));
        NoticeEvents.delivered(jdbc, notices, session, AppTime.instant());
    }

    void cancelLate(UUID session) throws Exception {
        startsIn(session, "5 hours");
        learner("/cancel", session, "{\"reason\":\"Bận đột xuất\",\"expectedKind\":\"LEARNER_LATE\"}").andExpect(jsonPath("$.status").value("LOCKED"));
    }

    void offer(UUID session, LocalDate from, LocalDate to) throws Exception {
        learner("/reschedule/offer", session, """
                {"fromDate":"%s","toDate":"%s","windows":[{"dayOfWeek":3,"startTime":"18:00","endTime":"22:00"}]}""".formatted(from, to))
                .andExpect(status().isOk());
    }

    /** The tutor knows of the case before it is decided. */
    ResultActions decide(UUID caseId, String outcome) throws Exception {
        NoticeEvents.delivered(jdbc, notices, caseId, AppTime.instant());
        return call(post("/api/v1/bookings/admin/cases/" + caseId + "/decide"), admin, "ADMIN", "{\"outcome\":\"" + outcome + "\",\"reason\":\"Đã đối chiếu\"}")
                .andExpect(status().isOk());
    }

    UUID caseOf(UUID session) {
        return jdbc.sql("SELECT id FROM cases WHERE session_id = ? ORDER BY created_at DESC LIMIT 1").param(session).query(UUID.class).single();
    }

    UUID incident(UUID session) {
        return jdbc.sql("SELECT id FROM session_incidents WHERE session_id = ? ORDER BY created_at DESC LIMIT 1").param(session).query(UUID.class).single();
    }

    Instant deadline(UUID session, String column) {
        return jdbc.sql("SELECT " + column + " FROM session_incidents WHERE id = ?").param(incident(session)).query(OffsetDateTime.class).single().toInstant();
    }

    String state(UUID session) { return jdbc.sql("SELECT status FROM sessions WHERE id = ?").param(session).query(String.class).single(); }

    String planState(UUID session) {
        return jdbc.sql("SELECT p.status FROM plans p JOIN sessions s ON s.plan_id = p.id WHERE s.id = ?").param(session).query(String.class).single();
    }

    UUID planOf(UUID session) { return jdbc.sql("SELECT plan_id FROM sessions WHERE id = ?").param(session).query(UUID.class).single(); }

    /** The history payment gets for a session or a penalty; every version has its event. */
    List<String> money(UUID subject) {
        List<String> outcomes = jdbc.sql("SELECT outcome FROM money_outcomes WHERE subject_id = ? ORDER BY version").param(subject).query(String.class).list();
        assertEquals((long) outcomes.size(), jdbc.sql("SELECT count(*) FROM outbox WHERE body::jsonb -> 'payload' ->> 'subjectId' = ?")
                .param(subject.toString()).query(Long.class).single());
        return outcomes;
    }

    /** With or without a retry callback. */
    void told(UUID who, String type, UUID session, int times) {
        assertEquals(times, mockingDetails(notifier).getInvocations().stream().filter(i -> i.getMethod().getName().equals("send"))
                .map(i -> i.getArguments()).map(a -> a.length == 7 ? java.util.Arrays.copyOfRange(a, 1, 7) : a).filter(a -> who.equals(a[0]) && type.equals(a[1]) && "SESSION".equals(a[4]) && session.equals(a[5])).count());
    }

    /** A waiting request has no deadline of its own; the 12 hours before the first lesson end both the tutor's answer and the hold. */
    @Test
    void theTwelveHoursBeforeTheFirstLessonEndTheAnswerAndTheHold() throws Exception {
        call(post("/api/v1/bookings/availability"), tutor, "TUTOR", "{\"dayOfWeek\":1,\"startTime\":\"08:00\",\"endTime\":\"12:00\",\"mode\":\"FLEX\",\"effectiveFrom\":\""
                + Schedule.today() + "\"}").andExpect(status().isCreated());
        UUID plan = UUID.fromString(JsonPath.read(call(post("/api/v1/bookings/plans"), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.plan.id"));
        String url = "/api/v1/bookings/plans/" + plan;
        String slots = "{\"startDate\":\"" + monday + "\",\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}";
        Instant cutoff = monday.atTime(8, 0).atZone(Schedule.ZONE).toInstant().minus(Duration.ofHours(12));
        advanceTo(cutoff.plusSeconds(1));
        call(post(url + "/propose"), tutor, "TUTOR", slots).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FIRST_SESSION_TOO_SOON"));
        call(get(url), learner, "LEARNER", null).andExpect(jsonPath("$.plan.status").value("REQUESTED"));

        clock(Duration.between(Instant.now(), cutoff.minus(Duration.ofHours(2))).toMillis());
        call(post(url + "/propose"), tutor, "TUTOR", slots).andExpect(status().isOk());
        assertEquals(cutoff, jdbc.sql("SELECT hold_expires_at FROM plans WHERE id = ?").param(plan).query(OffsetDateTime.class).single().toInstant()); // not 24 hours
        advanceTo(cutoff.plus(Duration.ofMinutes(3)));
        call(get(url), learner, "LEARNER", null).andExpect(jsonPath("$.plan.status").value("EXPIRED"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM sessions WHERE plan_id = ? AND status = 'HELD'").param(plan).query(Long.class).single());
    }

    // ---- times in notifications

    @Test
    void proposalNoticeShowsTheDeadlineOnTheDemoClock() throws Exception {
        clock(Duration.ofDays(3).toMillis());
        UUID plan = planOf(period().get(0));
        OffsetDateTime deadline = jdbc.sql("SELECT hold_expires_at FROM plans WHERE id = ?").param(plan).query(OffsetDateTime.class).single();
        assertTrue(Duration.between(AppTime.now().plus(Schedule.HOLD), deadline).abs().toMinutes() < 5); // still 24 hours of business time
        verify(notifier).send(learner, "PLAN_PROPOSED", "Gia sư đã gửi kế hoạch học", "4 buổi, cần xác nhận trước " + shown(deadline) + ".", "PLAN", plan);
    }

    /** The clock stands on Wednesday 17/01/2035; the new time of that week's Thursday lesson would have been on Tuesday. */
    @Test
    void slotChangeIntoThePastNamesTheDay() throws Exception {
        UUID s = period().get(0);
        jdbc.sql("UPDATE sessions SET start_at = '2035-01-18T08:00+07:00', end_at = '2035-01-18T10:00+07:00', block_until = '2035-01-18T11:00+07:00' WHERE id = ?")
                .param(s).update();
        clock(Duration.between(Instant.now(), Instant.parse("2035-01-17T05:00:00Z")).toMillis());
        call(post("/api/v1/bookings/plans/" + planOf(s) + "/slot-changes"), learner, "LEARNER", """
                {"fromDay":4,"fromTime":"08:00","toDay":2,"toTime":"14:00","effectiveFrom":"2035-01-18"}""")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"))
                .andExpect(jsonPath("$.message").value("Giờ mới của buổi 16/01/2035 đã qua, hãy chọn ngày áp dụng muộn hơn"));
    }

    // ---- cancelling

    @Test
    void earlyCancelIsMadeUpWithinThePeriodAndTheThirdOneLocks() throws Exception {
        UUID s = period().get(0);
        String reason = "{\"reason\":\"Con ốm\",\"expectedKind\":\"LEARNER_EARLY\"}";
        call(get("/api/v1/bookings/sessions/" + s + "/obligation"), learner, "LEARNER", null)
                .andExpect(jsonPath("$.cancel.kind").value("LEARNER_EARLY")).andExpect(jsonPath("$.cancel.freeCancelsLeft").value(2))
                .andExpect(jsonPath("$.penaltyAmount").value(100_000)).andExpect(jsonPath("$.incident").value(nullValue()));
        learner("/cancel", s, reason).andExpect(jsonPath("$.status").value("MAKEUP_PENDING"));
        told(learner, "MAKEUP_NEEDED", s, 1);
        verify(notifier).send(learner, "MAKEUP_NEEDED", "Chọn lịch học bù", "Buổi 08:00 " + shown(monday) + " sẽ được xếp bù, không hoàn tiền. Hãy chọn lịch trước "
                + shown(deadline(s, "pick_deadline").atOffset(ZoneOffset.UTC)) + ".", "SESSION", s);
        // The old slot stays taken; nothing happens after 24 hours any more.
        advanceTo(in(2, 0));
        assertEquals("MAKEUP_PENDING", state(s));
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(29) + "T15:00:00+07:00\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AFTER_MAKEUP_LIMIT"));
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(1) + "T15:00:00+07:00\"}").andExpect(jsonPath("$.status").value("SCHEDULED"));
        assertEquals(List.of(), money(s)); // held all along
        learner("/cancel", s, reason).andExpect(jsonPath("$.status").value("MAKEUP_PENDING"));
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(8) + "T15:00:00+07:00\"}").andExpect(jsonPath("$.status").value("SCHEDULED"));
        // Third time, days ahead: the page still says it is free, so the learner is asked again.
        learner("/cancel", s, reason).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANCEL_KIND_CHANGED"));
        assertEquals("SCHEDULED", state(s));
        learner("/cancel", s, "{\"reason\":\"Lại bận\",\"expectedKind\":\"LEARNER_REPEAT\"}").andExpect(jsonPath("$.status").value("LOCKED"));
        assertEquals(List.of("LOCKED"), money(s));
        assertEquals(3L, jdbc.sql("SELECT count(*) FROM session_incidents WHERE learner_id = ? AND kind IN ('LEARNER_EARLY', 'LEARNER_LATE', 'LEARNER_REPEAT')")
                .param(learner).query(Long.class).single());
    }

    @Test
    void lateCancelNeedsThePenaltyBeforeAMakeup() throws Exception {
        List<UUID> ids = period();
        UUID s = ids.get(0);
        UUID other = ids.get(1);
        cancelLate(s);
        startsIn(other, "9 hours");
        learner("/cancel", other, "{\"reason\":\"Bận\"}").andExpect(jsonPath("$.status").value("LOCKED")); // two at once do not mix
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(1) + "T15:00:00+07:00\"}").andExpect(status().isConflict());
        call(get("/api/v1/bookings/sessions/" + s + "/obligation"), learner, "LEARNER", null)
                .andExpect(jsonPath("$.incident.penalty").value("DUE")).andExpect(jsonPath("$.incident.kind").value("LEARNER_LATE"));
        assertEquals(List.of("DUE"), money(incident(s)));

        penaltyPaid(s, AppTime.instant());
        penaltyPaid(s, AppTime.instant()); // a second event about the same penalty changes nothing
        assertEquals("MAKEUP_PENDING", state(s));
        assertEquals("LOCKED", state(other));
        assertEquals(List.of("LOCKED", "REOPENED"), money(s));
        assertEquals(List.of("DUE", "KEEP"), money(incident(s)));
        told(learner, "PENALTY_PAID", s, 1);
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(1) + "T15:00:00+07:00\"}").andExpect(jsonPath("$.status").value("SCHEDULED"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM incident_reminders WHERE incident_id = ? AND sent_at IS NULL").param(incident(s))
                .query(Long.class).single());
    }

    @Test
    void unpaidPenaltyLosesTheSessionAtTheDeadlineButMoneyPaidInTimeBringsItBack() throws Exception {
        UUID s = period().get(0);
        cancelLate(s);
        Instant deadline = deadline(s, "penalty_deadline");
        assertEquals(7, Duration.between(AppTime.instant(), deadline).plusMinutes(1).toDays());
        advanceTo(deadline.plus(Duration.ofHours(30)));
        assertEquals("FORFEITED", state(s));
        told(learner, "PENALTY_REMINDER", s, 3); // three days, one day, three hours before
        told(learner, "SESSION_FORFEITED", s, 1);
        assertEquals(List.of("LOCKED", "FORFEITED"), money(s));
        assertEquals(List.of("DUE", "CLOSED"), money(incident(s)));
        assertEquals(deadline, jdbc.sql("SELECT at FROM money_outcomes WHERE subject_id = ? AND outcome = 'FORFEITED'").param(s)
                .query(OffsetDateTime.class).single().toInstant()); // when it was due, not when the job ran

        penaltyPaid(s, deadline.minus(Duration.ofMinutes(5))); // the bank's message came late
        assertEquals("MAKEUP_PENDING", state(s));
        assertEquals(List.of("LOCKED", "FORFEITED", "REOPENED"), money(s));
        assertEquals(List.of("DUE", "CLOSED", "KEEP"), money(incident(s)));
        assertFalse(deadline(s, "pick_deadline").isBefore(in(1, 0).minusSeconds(60)));
    }

    @Test
    void learnerMayGiveTheSessionUp() throws Exception {
        UUID s = period().get(0);
        cancelLate(s);
        tutor("/forfeit", s, null).andExpect(status().isForbidden());
        learner("/forfeit", s, null).andExpect(jsonPath("$.status").value("FORFEITED"));
        learner("/forfeit", s, null).andExpect(status().isConflict());
        assertEquals(List.of("LOCKED", "FORFEITED"), money(s));
        verify(notifier).send(eq(learner), eq("SESSION_FORFEITED"), any(), org.mockito.ArgumentMatchers.contains("200.000đ"), any(), eq(s));
    }

    @Test
    void lastDaysOfThePeriodStillGiveSevenDaysToPickAndSevenToStudy() throws Exception {
        List<UUID> ids = period();
        UUID last = ids.get(3);
        LocalDate end = monday.plusWeeks(4).minusDays(1);
        jumpStraightTo(monday.plusWeeks(3).atTime(4, 0).atZone(Schedule.ZONE).toInstant()); // four hours before the last session
        learner("/cancel", last, "{\"reason\":\"Ốm\"}").andExpect(jsonPath("$.status").value("LOCKED"));
        // Locked on Monday, the period ends on Sunday: the choice runs to next Monday, the makeup a week longer.
        assertEquals(deadline(last, "penalty_deadline"), deadline(last, "pick_deadline"));
        assertEquals(end.plusDays(8), jdbc.sql("SELECT makeup_until FROM session_incidents WHERE id = ?").param(incident(last)).query(LocalDate.class).single());
        penaltyPaid(last, AppTime.instant());
        offer(last, end.plusDays(1), end.plusDays(8));
        tutor("/reschedule", last, "{\"startAt\":\"" + end.plusDays(3) + "T18:00:00+07:00\"}").andExpect(jsonPath("$.status").value("SCHEDULED"));
    }

    // ---- no makeup by the deadline

    @Test
    void pickDeadlineIsSettledByWhoseFaultItWas() throws Exception {
        List<UUID> ids = period();
        LocalDate end = monday.plusWeeks(4).minusDays(1);
        UUID neverOffered = ids.get(0);
        UUID unanswered = ids.get(1);
        UUID declined = ids.get(2);
        learner("/cancel", neverOffered, "{\"reason\":\"Ốm\"}").andExpect(jsonPath("$.status").value("MAKEUP_PENDING"));
        cancelLate(unanswered);
        penaltyPaid(unanswered, AppTime.instant());
        offer(unanswered, end.minusDays(6), end);
        learner("/cancel", declined, "{\"reason\":\"Thi\"}").andExpect(jsonPath("$.status").value("MAKEUP_PENDING"));
        offer(declined, end.minusDays(6), end);
        tutor("/reschedule/decline", declined, "{\"reason\":\"Kín\"}").andExpect(status().isOk());

        advanceTo(end.plusDays(1).atStartOfDay(Schedule.ZONE).toInstant());
        assertEquals("FORFEITED", state(neverOffered));
        assertEquals("CANCELLED", state(unanswered));
        assertEquals("DISPUTED", state(declined));
        assertEquals(List.of("FORFEITED"), money(neverOffered));
        assertEquals(List.of("LOCKED", "REOPENED", "REFUND"), money(unanswered));
        assertEquals(List.of("DUE", "KEEP", "REFUND"), money(incident(unanswered))); // the penalty too
        assertEquals(List.of("LOCKED"), money(declined));
        UUID c = caseOf(declined);
        call(get("/api/v1/bookings/cases/" + c), admin, "ADMIN", null).andExpect(jsonPath("$.caseInfo.kind").value("MAKEUP"));
        decide(c, "LEARNER_WRONG").andExpect(jsonPath("$.session.status").value("FORFEITED"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM learner_strikes WHERE learner_id = ?").param(learner).query(Long.class).single());
        assertEquals(List.of("LOCKED", "FORFEITED"), money(declined));
    }

    @Test
    void remindersGoOutOnceWhateverTheJump() throws Exception {
        List<UUID> ids = period();
        UUID s = ids.get(0);
        learner("/cancel", s, "{\"reason\":\"Ốm\"}").andExpect(status().isOk());
        Instant pick = deadline(s, "pick_deadline");
        long weeks = Duration.between(AppTime.instant(), pick).toDays() / 7;
        advanceTo(pick.minus(Duration.ofHours(1)));
        jobs.runDue(); // again at the same time
        told(learner, "MAKEUP_REMINDER", s, (int) weeks + 2); // every seven days, three days and one day before
        clearInvocations(notifier);
        learner("/forfeit", s, null).andExpect(status().isOk());
        advanceTo(pick.plus(Duration.ofDays(2)));
        told(learner, "MAKEUP_REMINDER", s, 0);

        UUID second = ids.get(1);
        clock(0);
        startsIn(second, "2 days");
        learner("/cancel", second, "{\"reason\":\"Ốm\"}").andExpect(status().isOk());
        clearInvocations(notifier);
        jumpStraightTo(deadline(second, "pick_deadline").minus(Duration.ofHours(1))); // one jump over all of them: one message
        told(learner, "MAKEUP_REMINDER", second, 1);
    }

    // ---- absence

    @Test
    void absenceLeadsToTheChoiceAndAProposedStrike() throws Exception {
        List<UUID> ids = period();
        UUID s = ids.get(0);
        absent(s);
        Instant deadline = deadline(s, "penalty_deadline"); // seven days from the delivered notice, not from the confirmation
        assertEquals(List.of("LOCKED"), money(s));
        advanceTo(in(1, 1));
        assertEquals("LOCKED", state(s));
        assertEquals(deadline, deadline(s, "penalty_deadline"));
        assertEquals("CONFIRMED", planState(s)); // nothing is settled or closed yet
        call(get("/api/v1/bookings/admin/strike-proposals"), admin, "ADMIN", null).andExpect(jsonPath("$[*].learnerId", hasItem(learner.toString())));
        OffsetDateTime missed = jdbc.sql("SELECT slot_start FROM session_incidents WHERE id = ?").param(incident(s)).query(OffsetDateTime.class).single();
        assertEquals("Vắng buổi " + shown(missed) + ", gia sư báo: Gọi 2 lần không nghe",
                jdbc.sql("SELECT reason FROM strike_proposals WHERE learner_id = ?").param(learner).query(String.class).single());
        penaltyPaid(s, AppTime.instant());
        assertEquals("MAKEUP_PENDING", state(s));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM strike_proposals WHERE learner_id = ? AND status = 'PENDING'").param(learner)
                .query(Long.class).single()); // paying does not remove it

        absent(ids.get(1));
        learner("/confirm", ids.get(1), null).andExpect(jsonPath("$.status").value("LOCKED")); // agreed at once
    }

    @Test
    void aWrongSecondAbsenceTakesBackOnlyItsOwnStrike() throws Exception {
        UUID s = period().get(0);
        absent(s);
        advanceTo(in(1, 1));
        long first = jdbc.sql("SELECT id FROM strike_proposals WHERE learner_id = ? AND status = 'PENDING'").param(learner).query(Long.class).single();
        call(post("/api/v1/bookings/admin/strike-proposals/" + first + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        penaltyPaid(s, AppTime.instant());
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(15) + "T15:00:00+07:00\"}").andExpect(status().isOk());

        // The makeup is the same session: reported absent again, and this time the case finds the learner was there.
        absent(s);
        learner("/dispute", s, "{\"reason\":\"Em có mặt\"}").andExpect(jsonPath("$.status").value("DISPUTED"));
        decide(caseOf(s), "TUTOR_FAULT");
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM learner_strikes WHERE learner_id = ? AND kind = 'NO_SHOW' AND revoked_at IS NULL")
                .param(learner).query(Long.class).single());
    }

    @Test
    void wrongObjectionGivesTheChoiceBackAndRightOneRefundsThePenalty() throws Exception {
        UUID s = period().get(0);
        absent(s);
        learner("/dispute", s, "{\"reason\":\"Em có mặt\"}").andExpect(jsonPath("$.status").value("DISPUTED"));
        advanceTo(in(9, 0)); // longer than the seven days: the clock stands still
        assertEquals("DISPUTED", state(s));
        decide(caseOf(s), "LEARNER_WRONG").andExpect(jsonPath("$.session.status").value("LOCKED"));
        assertEquals(7, Duration.between(AppTime.instant(), deadline(s, "penalty_deadline")).plusMinutes(5).toDays());
        assertEquals(List.of("LOCKED"), money(s));
        call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), admin, "SERVICE", "{\"excluded\":[],\"reviewing\":[]}")
                .andExpect(jsonPath("$.stats.taughtSessions").value(0)).andExpect(jsonPath("$.events.length()").value(0));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM learner_strikes WHERE learner_id = ? AND kind = 'FALSE_COMPLAINT'").param(learner)
                .query(Long.class).single());

        penaltyPaid(s, AppTime.instant());
        call(post("/api/v1/bookings/cases/" + caseOf(s) + "/appeal"), learner, "LEARNER", "{\"reason\":\"Có ghi hình\"}").andExpect(status().isOk());
        assertEquals(List.of("LOCKED", "REOPENED", "LOCKED"), money(s));
        assertEquals(List.of("DUE", "KEEP", "LOCKED"), money(incident(s)));
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(15) + "T15:00:00+07:00\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CASE_OPEN"));
        decide(caseOf(s), "TUTOR_FAULT").andExpect(jsonPath("$.session.status").value("FAILED_TUTOR"));
        assertEquals(List.of("LOCKED", "REOPENED", "LOCKED", "REFUND"), money(s));
        assertEquals(List.of("DUE", "KEEP", "LOCKED", "REFUND"), money(incident(s)));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM strike_proposals WHERE learner_id = ? AND status = 'PENDING'").param(learner)
                .query(Long.class).single());

        // The tutor wins after the refund: no makeup without money, the admin settles the tutor's share by hand.
        call(post("/api/v1/bookings/cases/" + caseOf(s) + "/appeal"), tutor, "TUTOR", "{\"reason\":\"Có log\"}").andExpect(status().isOk());
        decide(caseOf(s), "LEARNER_WRONG").andExpect(jsonPath("$.session.status").value("FORFEITED"));
        assertEquals(List.of("LOCKED", "REOPENED", "LOCKED", "REFUND", "LOCKED", "FORFEITED"), money(s));
    }

    // ---- cases, tickets, refunds

    @Test
    void ticketLocksTheMoneyAndLeavesADecidedCaseAlone() throws Exception {
        List<UUID> ids = period();
        UUID s = ids.get(0);
        teach(s, true);
        assertEquals(List.of("ACCEPTED"), money(s));
        String ticket = "{\"ticketId\":\"%s\",\"authorId\":\"%s\",\"sessionId\":\"" + s + "\",\"reason\":\"Dạy thiếu giờ\"}";
        String first = ticket.formatted(UUID.randomUUID(), learner);
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", ticket.formatted(UUID.randomUUID(), UUID.randomUUID()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_SESSION_PARTY"));
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", first).andExpect(status().isOk());
        assertEquals("CONFIRMED", state(s)); // the status says nothing about the lock
        assertEquals(List.of("ACCEPTED", "LOCKED"), money(s));
        decide(caseOf(s), "LEARNER_WRONG").andExpect(jsonPath("$.session.status").value("CONFIRMED"));
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", first).andExpect(status().isOk()); // the same ticket again
        assertEquals(List.of("ACCEPTED", "LOCKED", "ACCEPTED"), money(s));
        // Another ticket about the same lesson: the decision and the money stay as they are.
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", ticket.formatted(UUID.randomUUID(), learner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CASE_DECIDED")).andExpect(jsonPath("$.details.caseId").value(caseOf(s).toString()));
        assertEquals("DECIDED", jdbc.sql("SELECT status FROM cases WHERE session_id = ?").param(s).query(String.class).single());
        assertEquals(List.of("ACCEPTED", "LOCKED", "ACCEPTED"), money(s));
        call(post("/api/v1/bookings/cases/" + caseOf(s) + "/appeal"), learner, "LEARNER", "{\"reason\":\"Xem lại\"}").andExpect(status().isOk());
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", ticket.formatted(UUID.randomUUID(), learner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPEALED"));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM cases WHERE session_id = ?").param(s).query(Long.class).single());
        decide(caseOf(s), "NO_FAULT").andExpect(jsonPath("$.session.status").value("CANCELLED"));
        assertEquals("REFUND", money(s).getLast());
        assertEquals(List.of("CaseDecided", "CaseAppealed", "CaseDecided"), jdbc.sql(
                "SELECT body::jsonb ->> 'type' FROM outbox WHERE event_key = ? ORDER BY created_at, id").param(caseOf(s).toString()).query(String.class).list());
    }

    @Test
    void ticketHoldsAutoAcceptanceUntilTheDecision() throws Exception {
        UUID s = period().get(0);
        teach(s, false);
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", "{\"ticketId\":\"" + UUID.randomUUID() + "\",\"authorId\":\"" + learner
                + "\",\"sessionId\":\"" + s + "\",\"reason\":\"x\"}").andExpect(status().isOk());
        advanceTo(in(2, 0));
        assertEquals("COMPLETED_PENDING_CONFIRM", state(s));
        decide(caseOf(s), "LEARNER_WRONG").andExpect(jsonPath("$.session.status").value("CONFIRMED"));
        assertEquals(List.of("LOCKED", "ACCEPTED"), money(s));
    }

    @Test
    void tutorCancelRefundsEvenThePenaltyOfThatSession() throws Exception {
        UUID s = period().get(0);
        cancelLate(s);
        UUID penalty = incident(s);
        penaltyPaid(s, AppTime.instant());
        learner("/reschedule", s, "{\"startAt\":\"" + monday.plusDays(1) + "T15:00:00+07:00\"}").andExpect(status().isOk());
        tutor("/cancel", s, "{\"reason\":\"Ốm\"}").andExpect(jsonPath("$.status").value("CANCEL_REPORTED"));
        advanceTo(in(1, 1));
        assertEquals("CANCELLED", state(s));
        assertEquals("REFUND", money(s).getLast());
        assertEquals(List.of("DUE", "KEEP", "REFUND"), money(penalty));
    }

    @Test
    void adminCancelsAllListedSessionsOfATutorOrNone() throws Exception {
        List<UUID> ids = period();
        cancelLate(ids.get(0));
        teach(ids.get(1), true);
        String url = "/api/v1/bookings/admin/tutors/" + tutor + "/cancel-sessions";
        String body = "{\"sessionIds\":[\"%s\",\"%s\",\"%s\"],\"reason\":\"Hồ sơ gia sư có rủi ro\"}";
        call(post(url), tutor, "TUTOR", body.formatted(ids.get(0), ids.get(2), ids.get(3))).andExpect(status().isForbidden());
        call(post(url), admin, "ADMIN", body.formatted(ids.get(0), ids.get(1), ids.get(2))).andExpect(status().isConflict());
        assertEquals("LOCKED", state(ids.get(0))); // none of them
        call(get("/api/v1/bookings/admin/tutors/" + tutor + "/sessions"), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(3));
        call(post(url), admin, "ADMIN", body.formatted(ids.get(0), ids.get(2), ids.get(3))).andExpect(status().isOk());
        for (int i : List.of(0, 2, 3)) assertEquals("REFUND", money(ids.get(i)).getLast());
        assertEquals(List.of("DUE", "REFUND"), money(incident(ids.get(0)))); // never paid, no longer due
        assertEquals("KET_THUC_CO_HOAN_MOT_PHAN", planState(ids.get(0)));
    }

    /** K17: a paid renewal is cancelled by its listed sessions too; what is not listed goes on, with its money. */
    @Test
    void cancellingListedSessionsReachesAPaidRenewalAndNothingElse() throws Exception {
        List<UUID> ids = period();
        for (int i = 0; i < 3; i++) teach(ids.get(i), true);
        List<UUID> renewal = period(monday.plusWeeks(5), planOf(ids.get(0)));
        call(post("/api/v1/bookings/admin/tutors/" + tutor + "/cancel-sessions"), admin, "ADMIN", "{\"sessionIds\":[\"" + ids.get(3) + "\",\"" + renewal.get(0) + "\",\"" + renewal.get(1)
                + "\"],\"reason\":\"Gia sư mất liên lạc\"}").andExpect(status().isOk());
        for (UUID s : List.of(ids.get(3), renewal.get(0), renewal.get(1))) assertEquals("REFUND", money(s).getLast());
        assertEquals("KET_THUC_CO_HOAN_MOT_PHAN", planState(ids.get(0)));
        assertEquals("CONFIRMED", planState(renewal.get(0)));
        for (UUID s : List.of(renewal.get(2), renewal.get(3))) {
            assertEquals("SCHEDULED", state(s));
            assertEquals(List.of(), money(s));
        }
        assertEquals("ACCEPTED", money(ids.get(0)).getLast());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM plans WHERE renewed_from = ? AND renewal_qualified_at IS NOT NULL").param(planOf(ids.get(0))).query(Long.class).single());
    }

    // ---- periods

    @Test
    void periodWaitsForTheMakeupAndCanBeRenewed() throws Exception {
        List<UUID> ids = period();
        for (int i = 0; i < 3; i++) teach(ids.get(i), true);
        jumpStraightTo(monday.plusWeeks(3).atTime(4, 0).atZone(Schedule.ZONE).toInstant());
        learner("/cancel", ids.get(3), "{\"reason\":\"Ốm\"}").andExpect(jsonPath("$.status").value("LOCKED"));
        assertEquals("CONFIRMED", planState(ids.get(0)));
        advanceTo(monday.plusWeeks(4).atTime(0, 1).atZone(Schedule.ZONE).toInstant()); // the day after the last one
        assertEquals("HET_KY_CON_NGHIA_VU", planState(ids.get(0)));
        period(monday.plusWeeks(5), planOf(ids.get(0)));
        advanceTo(in(1, 0)); // the penalty runs out
        assertEquals("FORFEITED", state(ids.get(3)));
        assertEquals("HOAN_TAT_NGHIA_VU", planState(ids.get(0)));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM plans WHERE renewed_from = ? AND renewal_qualified_at IS NOT NULL").param(planOf(ids.get(0)))
                .query(Long.class).single());
    }

    @Test
    void reversedDecisionReopensTheResultOfAClosedPeriod() throws Exception {
        List<UUID> ids = period();
        for (UUID s : ids) teach(s, true);
        UUID plan = planOf(ids.get(0));
        assertEquals("HOAN_TAT_NGHIA_VU", planState(ids.get(0)));
        period(monday.plusWeeks(5), plan);
        String qualified = "SELECT count(*) FROM plans WHERE renewed_from = ? AND renewal_qualified_at IS NOT NULL";
        assertEquals(1L, jdbc.sql(qualified).param(plan).query(Long.class).single());
        clearInvocations(notifier);
        call(post("/api/v1/bookings/internal/cases/from-ticket"), admin, "SERVICE", "{\"ticketId\":\"" + UUID.randomUUID() + "\",\"authorId\":\"" + learner
                + "\",\"sessionId\":\"" + ids.get(0) + "\",\"reason\":\"x\"}").andExpect(status().isOk());
        assertEquals("HOAN_TAT_NGHIA_VU", planState(ids.get(0))); // until it is decided
        reviewsOpen(plan, true);
        decide(caseOf(ids.get(0)), "NO_FAULT");
        reviewsOpen(plan, false); // C3: a whole lesson was given back
        assertEquals("KET_THUC_CO_HOAN_MOT_PHAN", planState(ids.get(0)));
        assertEquals(0L, jdbc.sql(qualified).param(plan).query(Long.class).single());
        verify(notifier, never()).send(any(), eq("PLAN_COMPLETED"), any(), any(), any(), any());
        call(post("/api/v1/bookings/cases/" + caseOf(ids.get(0)) + "/appeal"), tutor, "TUTOR", "{\"reason\":\"Có log\"}").andExpect(status().isOk());
        decide(caseOf(ids.get(0)), "LEARNER_WRONG");
        reviewsOpen(plan, true);
        assertEquals("HOAN_TAT_NGHIA_VU", planState(ids.get(0)));
        assertEquals(1L, jdbc.sql(qualified).param(plan).query(Long.class).single());
    }

    /** K27: the +50 goes once the whole renewal was given back, not for a part of it, and comes back with the decision that brings a lesson back. */
    @Test
    void aRenewalGivenBackInFullNoLongerCounts() throws Exception {
        List<UUID> ids = period();
        for (UUID s : ids) teach(s, true);
        List<UUID> renewal = period(monday.plusWeeks(5), planOf(ids.get(0)));
        String cancel = "/api/v1/bookings/admin/tutors/" + tutor + "/cancel-sessions";
        call(post(cancel), admin, "ADMIN", "{\"sessionIds\":[\"" + renewal.get(0) + "\"],\"reason\":\"x\"}").andExpect(status().isOk());
        expSources(List.of(), List.of()).andExpect(jsonPath("$.stats.renewals").value(1)).andExpect(jsonPath("$.events[?(@.type == 'RENEWAL')].points").value(50));
        call(post(cancel), admin, "ADMIN", "{\"sessionIds\":[" + renewal.stream().skip(1).map(s -> "\"" + s + "\"").collect(Collectors.joining(",")) + "],\"reason\":\"x\"}")
                .andExpect(status().isOk());
        assertEquals("KET_THUC_CO_HOAN_MOT_PHAN", planState(renewal.get(0)));
        for (int i = 0; i < 2; i++) {
            expSources(List.of(), List.of()).andExpect(jsonPath("$.stats.renewals").value(0)).andExpect(jsonPath("$.events[?(@.type == 'RENEWAL')]").isEmpty())
                    .andExpect(jsonPath("$.events[?(@.type == 'PERIOD_COMPLETED')].points").value(30));
        }
    }

    ResultActions expSources(List<UUID> excluded, List<UUID> reviewing) throws Exception {
        return call(post("/api/v1/bookings/internal/tutors/" + tutor + "/exp-sources"), admin, "SERVICE",
                "{\"excluded\":" + json(excluded) + ",\"reviewing\":" + json(reviewing) + "}").andExpect(status().isOk());
    }

    void reviewsOpen(UUID plan, boolean open) throws Exception {
        call(get("/api/v1/bookings/internal/plans/" + plan + "/review-eligibility"), admin, "SERVICE", null).andExpect(jsonPath("$.reviewsOpen").value(open));
    }

    static String json(List<UUID> ids) { return ids.stream().map(i -> "\"" + i + "\"").collect(Collectors.joining(",", "[", "]")); }

    /** P13: a test period counts nowhere and takes its renewal with it; one under review is only named. */
    /** K01: the tutor earns for the lessons taught and the period, and a lesson the learner missed costs neither EXP nor the completion rate. */
    @Test
    void aLessonTheLearnerMissedDoesNotCountAgainstTheTutor() throws Exception {
        List<UUID> ids = period();
        for (UUID s : ids.subList(0, 3)) teach(s, true);
        absent(ids.get(3));
        jdbc.sql("UPDATE sessions SET absent_deadline = app_now() - interval '1 minute' WHERE id = ?").param(ids.get(3)).update();
        jobs.runDue();
        learner("/forfeit", ids.get(3), null).andExpect(jsonPath("$.status").value("FORFEITED"));
        assertEquals("HOAN_TAT_NGHIA_VU", planState(ids.get(0)));
        expSources(List.of(), List.of()).andExpect(jsonPath("$.events[?(@.type == 'SESSION_ON_TIME')]", org.hamcrest.Matchers.hasSize(3)))
                .andExpect(jsonPath("$.events[?(@.type == 'PERIOD_COMPLETED')]", org.hamcrest.Matchers.hasSize(1)))
                .andExpect(jsonPath("$.stats.taughtSessions").value(3)).andExpect(jsonPath("$.stats.tutorFaultFailed").value(0));
        assertEquals("FORFEITED", money(ids.get(3)).getLast());
    }

    @Test
    void testAndCheatingPeriodsCountNowhere() throws Exception {
        List<UUID> ids = period();
        for (UUID s : ids) teach(s, true);
        UUID old = planOf(ids.get(0));
        UUID next = planOf(period(monday.plusWeeks(5), old).get(0));
        String[] zero = {"taughtSessions", "distinctLearners", "renewals", "recentLearners", "openIssues", "tutorFaultFailed"};
        expSources(List.of(), List.of()).andExpect(jsonPath("$.stats.taughtSessions").value(4)).andExpect(jsonPath("$.stats.renewals").value(1))
                .andExpect(jsonPath("$.plans.length()").value(2)).andExpect(jsonPath("$.plans[?(@.renewal == true)].id").value(next.toString())).andExpect(jsonPath("$.frozen").isEmpty());
        expSources(List.of(), List.of(old)).andExpect(jsonPath("$.stats.taughtSessions").value(4)).andExpect(jsonPath("$.frozen.length()").value(6)); // 4 lessons, the period, the renewal of it
        expSources(List.of(next), List.of()).andExpect(jsonPath("$.stats.renewals").value(0)).andExpect(jsonPath("$.stats.taughtSessions").value(4));
        ResultActions excluded = expSources(List.of(old), List.of()).andExpect(jsonPath("$.events").isEmpty());
        for (String s : zero) excluded.andExpect(jsonPath("$.stats." + s).value(0));

        String mark = "/api/v1/bookings/admin/plans/" + old + "/test";
        call(post(mark), tutor, "TUTOR", "{\"test\":true,\"reason\":\"x\"}").andExpect(status().isForbidden());
        call(post(mark), admin, "ADMIN", "{\"test\":true,\"reason\":\"Đơn chạy thử\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + old + "')].test").value(true)).andExpect(jsonPath("$[?(@.id == '" + old + "')].marks[0].reason").value("Đơn chạy thử"));
        call(post(mark), admin, "ADMIN", "{\"test\":true,\"reason\":\"x\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SAME_MARK"));
        ResultActions test = expSources(List.of(), List.of()).andExpect(jsonPath("$.events").isEmpty()).andExpect(jsonPath("$.testPlans[0]").value(old.toString()))
                .andExpect(jsonPath("$.plans.length()").value(1));
        for (String s : zero) test.andExpect(jsonPath("$.stats." + s).value(0));
        test.andExpect(jsonPath("$.plans[0].renewal").value(false)); // nothing real was renewed
        expSources(List.of(), List.of(old, next)).andExpect(jsonPath("$.frozen.length()").value(5)) // the lessons of the next one and that period
                .andExpect(jsonPath("$.frozen[?(@ == 'period:" + old + "')]").isEmpty()); // a test is no longer held back
        call(get("/api/v1/bookings/internal/plans/" + old + "/review-eligibility"), admin, "SERVICE", null).andExpect(jsonPath("$.reviewsOpen").value(false));
        assertEquals("ACCEPTED", money(ids.get(0)).getLast()); // its money goes on

        call(post(mark), admin, "ADMIN", "{\"test\":false,\"reason\":\"Đánh dấu nhầm\"}").andExpect(status().isOk());
        expSources(List.of(), List.of()).andExpect(jsonPath("$.stats.taughtSessions").value(4)).andExpect(jsonPath("$.stats.renewals").value(1));
        assertEquals(2L, jdbc.sql("SELECT count(*) FROM plan_test_marks WHERE plan_id = ?").param(old).query(Long.class).single());
    }

    // ---- what payment reads before it pays

    @Test
    void paymentReadsTheOutcomesItMissed() throws Exception {
        List<UUID> ids = period();
        teach(ids.get(0), true);
        cancelLate(ids.get(1));
        String url = "/api/v1/bookings/internal/money-outcomes";
        String body = "{\"subjects\":[{\"id\":\"" + ids.get(0) + "\",\"version\":0},{\"id\":\"" + ids.get(1) + "\",\"version\":1},{\"id\":\"" + ids.get(2)
                + "\",\"version\":0}]}";
        call(post(url), learner, "LEARNER", body).andExpect(status().isForbidden());
        call(post(url), admin, "SERVICE", body).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].outcome").value("ACCEPTED"))
                .andExpect(jsonPath("$[0].sessionId").value(ids.get(0).toString())).andExpect(jsonPath("$[0].serviceDate").isNotEmpty());
        // A session settled before outcomes were kept is published by the same call.
        jdbc.sql("DELETE FROM outbox WHERE body LIKE ?").param("%" + ids.get(0) + "%").update();
        jdbc.sql("DELETE FROM money_outcomes WHERE subject_id = ?").param(ids.get(0)).update();
        call(post(url), admin, "SERVICE", body).andExpect(jsonPath("$[0].outcome").value("ACCEPTED"));
        assertEquals(jdbc.sql("SELECT confirmed_at FROM sessions WHERE id = ?").param(ids.get(0)).query(OffsetDateTime.class).single().toInstant(),
                jdbc.sql("SELECT at FROM money_outcomes WHERE subject_id = ?").param(ids.get(0)).query(OffsetDateTime.class).single().toInstant());
        assertTrue(money(ids.get(0)).contains("ACCEPTED"));
    }

    // ---- slot change to another mode (TASK 6.5)

    String changeTo(String toMode, int fromDay, String fromTime, int toDay, String toTime, Long expected) {
        return """
                {"fromDay":%d,"fromTime":"%s","toDay":%d,"toTime":"%s","effectiveFrom":"%s","toMode":%s,"expectedAmount":%s}""".formatted(fromDay, fromTime,
                toDay, toTime, monday.plusWeeks(1), toMode == null ? "null" : "\"" + toMode + "\"", expected);
    }

    /** The same change with a place to study. */
    static String at(String change) {
        return change.strip().replaceFirst("}$", ",\"place\":{\"line\":\"12 ngõ 5\",\"ward\":\"Phường Láng\",\"province\":\"Hà Nội\",\"lat\":21.01,\"lng\":105.81}}");
    }

    long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }

    void pricedAt(UUID plan, String mode, long paid, long price, List<UUID> sessions) {
        when(prices.modePrices(plan, mode)).thenReturn(sessions.stream().map(s -> new PaymentClient.ModePrice(s, paid, price)).toList());
    }

    /** The money for the change, the end of its deadline and the learner's change of mind arrive together. */
    @RepeatedTest(15)
    void topUpDeadlineAndCancellationAtOnce() throws Exception {
        List<UUID> ids = period();
        UUID plan = planOf(ids.get(0));
        pricedAt(plan, "OFFLINE", 200_000, 250_000, ids);
        when(tutors.travel(any(), any())).thenReturn(new TutorClient.Travel(true, false, 12));
        String change = JsonPath.read(call(post("/api/v1/bookings/plans/" + plan + "/slot-changes"), learner, "LEARNER",
                at(changeTo("OFFLINE", 1, "08:00", 2, "14:00", 150_000L))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/slot-changes/" + change + "/accept"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        jdbc.sql("UPDATE slot_changes SET expires_at = app_now() + interval '12 milliseconds' WHERE id = ?::uuid").param(change).update();
        UUID charge = UUID.randomUUID();
        BookingApiPostgresTest.together(List.of(() -> {
            event("TopUpPaid", """
                    {"chargeId":"%s","changeId":"%s","planId":"%s","kind":"TOP_UP","amount":150000}""".formatted(charge, change, plan));
            return 0;
        }, () -> { jobs.runDue(); return 0; }, () -> call(post("/api/v1/bookings/slot-changes/" + change + "/cancel"), learner, "LEARNER", null)
                .andReturn().getResponse().getStatus()));
        boolean moved = jdbc.sql("SELECT status FROM slot_changes WHERE id = ?::uuid").param(change).query(String.class).single().equals("ACCEPTED");
        assertEquals(moved ? 1 : 0, count("SELECT count(*) FROM outbox WHERE body LIKE '%\"PlanConfirmed\"%' AND body LIKE ?", "%" + charge + "%"));
        assertEquals(moved ? 0 : 1, count("SELECT count(*) FROM outbox WHERE body LIKE '%PlanConfirmFailed%' AND body LIKE ?", "%" + charge + "%"));
        assertEquals(moved ? 3 : 0, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND extract(isodow FROM start_at AT TIME ZONE 'Asia/Ho_Chi_Minh') = 2", plan));
        assertEquals(4, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND status = 'SCHEDULED'", plan));
        assertEquals(0, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND status = 'CHANGE_HELD'", plan));
        if (moved) verify(notifier, never()).send(eq(learner), eq("SLOT_CHANGE_EXPIRED"), any(), any(), any(), any());
    }

    @RepeatedTest(8)
    void acceptDeclineAndTakingBackASlotChangeAtOnce() throws Exception {
        List<UUID> ids = period();
        UUID plan = planOf(ids.get(0));
        String change = JsonPath.read(call(post("/api/v1/bookings/plans/" + plan + "/slot-changes"), tutor, "TUTOR", changeTo(null, 1, "08:00", 2, "14:00", null))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String url = "/api/v1/bookings/slot-changes/" + change;
        List<Integer> r = BookingApiPostgresTest.together(List.of(
                () -> call(post(url + "/accept"), learner, "LEARNER", null).andReturn().getResponse().getStatus(),
                () -> call(post(url + "/decline"), learner, "LEARNER", "{\"reason\":\"Bận\"}").andReturn().getResponse().getStatus(),
                () -> call(post(url + "/cancel"), tutor, "TUTOR", null).andReturn().getResponse().getStatus()));
        assertEquals(List.of(200, 409, 409), r.stream().sorted().toList());
        assertEquals(r.get(0) == 200 ? 3 : 0, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND extract(isodow FROM start_at AT TIME ZONE 'Asia/Ho_Chi_Minh') = 2", plan));
    }

    @Test
    void anEndedPeriodWithAnOpenDisputeCannotBeRenewed() throws Exception {
        List<UUID> ids = period();
        for (int i = 0; i < 3; i++) teach(ids.get(i), true);
        jumpStraightTo(monday.plusWeeks(3).atTime(12, 0).atZone(Schedule.ZONE).toInstant());
        teach(ids.get(3), false);
        learner("/dispute", ids.get(3), "{\"reason\":\"Gia sư dạy thiếu nội dung\"}").andExpect(status().isOk());
        advanceTo(monday.plusWeeks(4).atTime(0, 1).atZone(Schedule.ZONE).toInstant());
        UUID plan = planOf(ids.get(0));
        String renew = """
                {"sessionsPerWeek":1,"startDate":"%s","weeks":4,"preferredSlots":[{"dayOfWeek":1,"startTime":"08:00"}]}""".formatted(monday.plusWeeks(5));
        call(post("/api/v1/bookings/plans/" + plan + "/renew"), learner, "LEARNER", renew).andExpect(status().isConflict());
        assertEquals(0L, count("SELECT count(*) FROM plans WHERE renewed_from = ?", plan));
        decide(caseOf(ids.get(3)), "LEARNER_WRONG").andExpect(status().isOk());
        call(post("/api/v1/bookings/plans/" + plan + "/renew"), learner, "LEARNER", renew).andExpect(status().isCreated());
    }

    @Test
    void dearerModeIsPaidBeforeTheSessionsMoveAndCheaperOneIsRefunded() throws Exception {
        List<UUID> ids = period();
        UUID plan = jdbc.sql("SELECT plan_id FROM sessions WHERE id = ?").param(ids.get(0)).query(UUID.class).single();
        pricedAt(plan, "OFFLINE", 200_000, 250_000, ids);
        String url = "/api/v1/bookings/plans/" + plan + "/slot-changes";
        // To study in person the learner says where; the tutor cannot do that for them.
        when(tutors.travel(any(), any())).thenReturn(new TutorClient.Travel(true, false, 12));
        call(post(url), learner, "LEARNER", changeTo("OFFLINE", 1, "08:00", 2, "14:00", 150_000L))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PLACE_REQUIRED"));
        call(post(url), tutor, "TUTOR", at(changeTo("OFFLINE", 1, "08:00", 2, "14:00", 150_000L)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLACE_REQUIRED"));
        // The page has to show the difference before anyone agrees to it.
        call(post(url), learner, "LEARNER", at(changeTo("OFFLINE", 1, "08:00", 2, "14:00", null)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_CHANGED")).andExpect(jsonPath("$.details.amount").value(150_000));
        String change = JsonPath.read(call(post(url), learner, "LEARNER", at(changeTo("OFFLINE", 1, "08:00", 2, "14:00", 150_000L)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.toMode").value("OFFLINE")).andExpect(jsonPath("$.amount").value(150_000))
                .andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/slot-changes/" + change + "/accept"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        OffsetDateTime payBy = jdbc.sql("SELECT expires_at FROM slot_changes WHERE id = ?").param(UUID.fromString(change)).query(OffsetDateTime.class).single();
        verify(notifier).send(learner, "SLOT_CHANGE_PAYMENT", "Cần đóng thêm để đổi lịch học",
                "Hai bên đã đồng ý. Đóng phần chênh trước " + shown(payBy) + ", quá hạn thì giữ lịch cũ.", "PLAN", plan);
        // Old sessions stay, the three new times are held and nobody sees them as sessions.
        assertEquals(3, count("SELECT count(*) FROM sessions WHERE status = 'CHANGE_HELD' AND plan_id = ?", plan));
        assertEquals(4, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND extract(isodow FROM start_at AT TIME ZONE 'Asia/Ho_Chi_Minh') = 1 AND status = 'SCHEDULED'", plan));
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null).andExpect(jsonPath("$.sessions.length()").value(4))
                .andExpect(jsonPath("$.pendingSlotChange.status").value("AWAITING_PAYMENT"));
        call(get("/api/v1/bookings/internal/slot-changes/" + change + "/payment-quote"), admin, "SERVICE", null)
                .andExpect(jsonPath("$.amount").value(150_000)).andExpect(jsonPath("$.sessions.length()").value(3));

        // Somebody else cannot take a time that waits for the difference to be paid.
        OffsetDateTime taken = jdbc.sql("SELECT min(start_at) FROM sessions WHERE status = 'CHANGE_HELD' AND plan_id = ?").param(plan).query(OffsetDateTime.class).single();
        UUID other = UUID.randomUUID();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status) SELECT ?, ?, tutor_id, 'TOAN', 'THPT', 'ONLINE', 'PROPOSED' FROM plans WHERE id = ?")
                .params(other, UUID.randomUUID(), plan).update();
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status)
                SELECT ?, id, tutor_id, learner_id, ?, ?, ?, 'HELD' FROM plans WHERE id = ?""")
                .params(UUID.randomUUID(), taken.plusHours(1), taken.plusHours(3), taken.plusHours(4), other).update());

        UUID charge = UUID.randomUUID();
        String paid = """
                {"chargeId":"%s","changeId":"%s","planId":"%s","kind":"TOP_UP","amount":150000}""".formatted(charge, change, plan);
        event("TopUpPaid", paid);
        assertEquals(0, count("SELECT count(*) FROM sessions WHERE status = 'CHANGE_HELD'"));
        assertEquals(3, count("""
                SELECT count(*) FROM sessions WHERE plan_id = ? AND mode = 'OFFLINE' AND price = 250000 AND meet_link IS NULL
                  AND place_id = (SELECT place_id FROM plans WHERE id = plan_id)
                  AND extract(isodow FROM start_at AT TIME ZONE 'Asia/Ho_Chi_Minh') = 2""", plan));
        event("TopUpPaid", paid); // reported again: answered again, nothing moves twice
        assertEquals(2, count("SELECT count(*) FROM outbox WHERE body LIKE '%\"PlanConfirmed\"%' AND body LIKE ?", "%" + charge + "%"));
        call(get("/api/v1/bookings/plans/" + plan), learner, "LEARNER", null).andExpect(jsonPath("$.pendingSlotChange").value(nullValue()));

        // Back online at the same time: cheaper, so it happens at once and payment refunds the difference.
        List<UUID> moved = ids.subList(1, 4);
        pricedAt(plan, "ONLINE", 250_000, 200_000, moved);
        String back = JsonPath.read(call(post(url), tutor, "TUTOR", changeTo("ONLINE", 2, "14:00", 2, "14:00", -150_000L))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/slot-changes/" + back + "/accept"), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals(3, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND mode = 'ONLINE' AND price = 200000 AND place_id IS NULL", plan));
        assertEquals(1, count("SELECT count(*) FROM outbox WHERE body LIKE '%\"PriceDropped\"%' AND body LIKE ?", "%" + back + "%"));

        // Agreed but never paid: the old schedule stays, money that comes late goes back. Payment has not refunded the drop yet and still
        // holds 250.000đ per session: what was paid is booking's own price, or the second change would cost nothing.
        pricedAt(plan, "OFFLINE", 250_000, 250_000, moved);
        call(post(url), learner, "LEARNER", at(changeTo("OFFLINE", 2, "14:00", 1, "08:00", 150_000L)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLACE_ALREADY_SET"));
        String unpaid = JsonPath.read(call(post(url), learner, "LEARNER", changeTo("OFFLINE", 2, "14:00", 1, "08:00", 150_000L))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        call(post("/api/v1/bookings/slot-changes/" + unpaid + "/accept"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
        assertEquals(3, count("SELECT count(*) FROM sessions WHERE status = 'CHANGE_HELD'"));
        jumpStraightTo(in(1, 1));
        assertEquals("EXPIRED", jdbc.sql("SELECT status FROM slot_changes WHERE id = ?").param(UUID.fromString(unpaid)).query(String.class).single());
        assertEquals(0, count("SELECT count(*) FROM sessions WHERE status = 'CHANGE_HELD'"));
        UUID late = UUID.randomUUID();
        event("TopUpPaid", """
                {"chargeId":"%s","changeId":"%s","planId":"%s","kind":"TOP_UP","amount":150000}""".formatted(late, unpaid, plan));
        assertEquals(1, count("SELECT count(*) FROM outbox WHERE body LIKE '%PlanConfirmFailed%' AND body LIKE '%HOLD_EXPIRED%' AND body LIKE ?", "%" + late + "%"));
        assertEquals(3, count("SELECT count(*) FROM sessions WHERE plan_id = ? AND mode = 'ONLINE' AND extract(isodow FROM start_at AT TIME ZONE 'Asia/Ho_Chi_Minh') = 2", plan));
    }
}
