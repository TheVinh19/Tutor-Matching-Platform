package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.payment.charges.Receipts;
import vn.giasu.payment.fees.Fees;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.refunds.Refunds;
import vn.giasu.payment.settlement.Settlement;

/** Money per session after booking's outcomes, penalty invoices and the platform fee. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "payment.partner.webhook-secret=hook-secret", "events.relay.enabled=false",
        "spring.kafka.listener.auto-startup=false"})
class SettlementPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired Receipts receipts;
    @Autowired Refunds refunds;
    @Autowired Settlement settlement;
    @Autowired ProcessedEvents processed;
    @MockitoBean BookingClient booking;
    @MockitoBean Notifier notifier;
    @MockitoSpyBean PartnerClient partner;
    MockMvc mvc;

    final UUID learner = UUID.randomUUID();
    final UUID tutor = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();
    final UUID session = UUID.randomUUID();
    final UUID other = UUID.randomUUID();
    final UUID penalty = UUID.randomUUID();
    final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        // Rank 1, online: 200.000đ per session.
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, tutor, "PROPOSED", "v1", now.plusHours(20), "ONLINE", 1, null,
                List.of(new BookingClient.QuoteSession(session, now.plusDays(3)), new BookingClient.QuoteSession(other, now.plusDays(10)))));
        doReturn("http://partner/pay/x").when(partner).createCharge(any(), anyLong(), any(), any(), any());
        doNothing().when(partner).refund(any(), any(), any(), anyLong());
    }

    @AfterEach
    void everyDongIsAccountedFor() { Books.check(jdbc); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    UUID start(String path) throws Exception {
        return UUID.fromString(JsonPath.read(call(post(path), learner, "LEARNER").andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id"));
    }

    String paid(UUID charge, long amount, OffsetDateTime at) {
        String txn = "PAY" + UUID.randomUUID();
        receipts.onPartnerReport(new PartnerClient.PaymentReport(charge, txn, "PAID", amount, at), "{}");
        return txn;
    }

    /** Both sessions paid and held; the id of the invoice. */
    UUID paidPlan() throws Exception {
        UUID charge = start("/api/v1/payments/plans/" + plan + "/charges");
        paid(charge, 400000, OffsetDateTime.now(ZoneOffset.UTC));
        return charge;
    }

    BookingClient.Outcome outcome(UUID subject, int version, String outcome, OffsetDateTime at, OffsetDateTime deadline) {
        boolean own = subject.equals(penalty);
        return new BookingClient.Outcome(subject, version, own ? "PENALTY" : "SESSION", own ? session : subject, plan, learner, tutor, outcome, at,
                LocalDate.of(2026, 11, 20), deadline, null, null, null);
    }

    boolean says(UUID subject, int version, String outcome, OffsetDateTime at) { return settlement.apply(outcome(subject, version, outcome, at, null)); }

    String fund(UUID subject, String column) {
        return jdbc.sql("SELECT " + column + "::text FROM session_funds WHERE subject_id = ?").param(subject).query(String.class).single();
    }

    java.time.Instant eligibleAt(UUID subject) {
        return jdbc.sql("SELECT eligible_at FROM session_funds WHERE subject_id = ?").param(subject).query(OffsetDateTime.class).single().toInstant();
    }

    UUID refundOf(UUID subject) {
        return jdbc.sql("""
                SELECT r.id FROM refunds r JOIN session_funds f ON f.receipt_id = r.receipt_id AND f.session_id = r.session_id
                WHERE f.subject_id = ? ORDER BY r.created_at DESC, r.id LIMIT 1""").param(subject).query(UUID.class).single();
    }

    String refundReason(String txn) {
        return jdbc.sql("SELECT f.reason FROM refunds f JOIN receipts r ON r.id = f.receipt_id WHERE r.provider_txn = ?").param(txn)
                .query(String.class).single();
    }

    long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }

    long penaltyPaidEvents() { return count("SELECT count(*) FROM outbox WHERE body LIKE '%PenaltyPaid%' AND body LIKE ?", "%" + penalty + "%"); }

    @Test
    void acceptedSessionIsEarnedAndAnOldOutcomeChangesNothing() throws Exception {
        paidPlan();
        assertTrue(says(session, 1, "ACCEPTED", now.minusDays(2)));
        assertEquals("ELIGIBLE", fund(session, "status"));
        assertEquals("2026-11-20", fund(session, "service_date"));
        assertEquals(now.minusDays(2).toInstant(), eligibleAt(session));
        assertEquals("HELD", fund(other, "status"));

        assertTrue(says(session, 3, "LOCKED", now.minusDays(1)));
        assertFalse(says(session, 2, "REOPENED", now.minusDays(1))); // late event, older version
        assertFalse(says(session, 3, "LOCKED", now.minusDays(1)));
        assertEquals("LOCKED", fund(session, "status"));
        // The case ends for the tutor: the 72 hours start again at the decision.
        assertTrue(says(session, 4, "ACCEPTED", now));
        assertEquals(now.toInstant(), eligibleAt(session));

        call(get("/api/v1/payments/plans/" + plan + "/funds"), learner, "LEARNER").andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.sessionId == '" + session + "')].status").value("ELIGIBLE"));
        call(get("/api/v1/payments/plans/" + plan + "/funds"), UUID.randomUUID(), "LEARNER").andExpect(status().isForbidden());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.heldAmount").value(400000));
    }

    /** The event itself, as booking writes it; the same event twice is applied once. */
    @Test
    void readsTheEventFromBooking() throws Exception {
        paidPlan();
        String event = """
                {"eventId":"%s","type":"SessionOutcome","payload":{"subjectId":"%s","version":1,"subject":"SESSION","sessionId":"%s","planId":"%s",
                 "learnerId":"%s","tutorId":"%s","outcome":"LOCKED","at":"%s","serviceDate":"2026-11-20","deadline":null,"caseId":"%s"}}"""
                .formatted(UUID.randomUUID(), session, session, plan, learner, tutor, now.toInstant(), UUID.randomUUID());
        receipts.onBookingEvent(processed.parse(event));
        receipts.onBookingEvent(processed.parse(event));
        assertEquals("LOCKED", fund(session, "status"));
        assertEquals(1, count("SELECT count(*) FROM ledger_entries WHERE to_state = 'LOCKED' AND session_id = ?", session));
    }

    @Test
    void oneSessionGoesBackAndTheOtherStays() throws Exception {
        UUID charge = paidPlan();
        says(session, 1, "REFUND", now);
        assertEquals("REFUNDING", fund(session, "status"));
        assertEquals("ALLOCATED", jdbc.sql("SELECT status FROM receipts WHERE charge_id = ?").param(charge).query(String.class).single());
        refunds.answered(refundOf(session), "OK");
        assertEquals("REFUNDED", fund(session, "status"));
        assertEquals("HELD", fund(other, "status"));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.heldAmount").value(200000)).andExpect(jsonPath("$.refunds.length()").value(1))
                .andExpect(jsonPath("$.refunds[0].amount").value(200000)).andExpect(jsonPath("$.refunds[0].status").value("REFUNDED"))
                .andExpect(jsonPath("$.refunds[0].sessionId").value(session.toString()));

        // The tutor wins an appeal afterwards: nothing is taken back, an admin has to settle the tutor's 170.000đ.
        says(session, 2, "LOCKED", now);
        says(session, 3, "ACCEPTED", now);
        assertEquals("REFUNDED", fund(session, "status"));
        assertEquals(170000, count("SELECT amount FROM recoveries WHERE session_id = ? AND direction = 'TO_TUTOR'", session));
    }

    @Test
    void refusedSessionRefundWaitsForAnAdmin() throws Exception {
        UUID charge = paidPlan();
        UUID receipt = jdbc.sql("SELECT id FROM receipts WHERE charge_id = ?").param(charge).query(UUID.class).single();
        says(session, 1, "REFUND", now);
        refunds.answered(refundOf(session), "REJECTED");
        assertEquals("REVIEW", fund(session, "status"));
        UUID admin = UUID.randomUUID();
        call(get("/api/v1/payments/admin/receipts/waiting"), admin, "ADMIN")
                .andExpect(jsonPath("$[?(@.sessionId == '" + session + "')].amount").value(200000))
                .andExpect(jsonPath("$[?(@.sessionId == '" + session + "')].refundReason").value("SESSION"));
        String body = "{\"sessionId\":\"" + session + "\",\"note\":\"Gọi lại ngân hàng\"}";
        String url = "/api/v1/payments/admin/receipts/" + receipt + "/refund";
        // The rest of the transaction is not up for a refund.
        call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isConflict());
        call(post(url).contentType(MediaType.APPLICATION_JSON).content(body), admin, "ADMIN").andExpect(status().isOk());
        call(post(url).contentType(MediaType.APPLICATION_JSON).content(body), admin, "ADMIN").andExpect(status().isConflict());
        refunds.answered(refundOf(session), "OK");
        assertEquals("REFUNDED", fund(session, "status"));
        assertEquals("HELD", fund(other, "status"));
    }

    // ---- penalties

    void due(OffsetDateTime deadline) {
        when(booking.outcomes(any())).thenReturn(List.of());
        settlement.apply(outcome(session, 1, "LOCKED", now, null));
        settlement.apply(outcome(penalty, 1, "DUE", now, deadline));
    }

    @Test
    void penaltyIsHalfThePriceAndPaidOnItsOwnInvoice() throws Exception {
        UUID planCharge = paidPlan();
        due(now.plusDays(7));
        String page = "/api/v1/payments/penalties/" + penalty;
        call(get(page), UUID.randomUUID(), "LEARNER").andExpect(status().isForbidden());
        call(get("/api/v1/payments/penalties/" + UUID.randomUUID()), learner, "LEARNER").andExpect(status().isNotFound());
        call(get(page), learner, "LEARNER").andExpect(jsonPath("$.penalty.amount").value(100000))
                .andExpect(jsonPath("$.penalty.payable").value(true)).andExpect(jsonPath("$.charge").isEmpty());
        UUID charge = start(page + "/charges");
        assertEquals(charge, start(page + "/charges"));
        assertEquals(0, count("SELECT fee_percent FROM charges WHERE id = ?", charge));
        OffsetDateTime paidAt = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        paid(charge, 100000, paidAt);

        assertEquals("ELIGIBLE", fund(penalty, "status")); // all of it for the tutor, in the month it was paid
        assertEquals(paidAt.atZoneSameInstant(AppTime.VN).toLocalDate().toString(), fund(penalty, "service_date"));
        assertEquals("LOCKED", fund(session, "status")); // booking decides about the session
        assertEquals(1, penaltyPaidEvents());
        assertEquals(1, count("SELECT count(*) FROM outbox WHERE event_key = ? AND body LIKE '%PaymentSucceeded%'", plan.toString())); // the plan's own
        call(post(page + "/charges"), learner, "LEARNER").andExpect(status().isConflict());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.id").value(planCharge.toString()));

        // Booking keeps it: the 72 hours still count from the payment.
        says(penalty, 2, "KEEP", now.plusMinutes(5));
        assertEquals(paidAt.toInstant(), eligibleAt(penalty));
        // The absence turns out to be wrong: the penalty goes back too.
        says(penalty, 3, "LOCKED", now.plusMinutes(6));
        says(penalty, 4, "REFUND", now.plusMinutes(7));
        refunds.answered(refundOf(penalty), "OK");
        assertEquals("REFUNDED", fund(penalty, "status"));
        call(get(page), learner, "LEARNER").andExpect(jsonPath("$.penalty.payable").value(false))
                .andExpect(jsonPath("$.charge.refunds.length()").value(1)).andExpect(jsonPath("$.charge.refunds[0].reason").value("PENALTY"));
    }

    @Test
    void penaltyPaidInTimeButReportedAfterTheDeadlineStillCounts() throws Exception {
        paidPlan();
        due(now.plusDays(7));
        UUID charge = start("/api/v1/payments/penalties/" + penalty + "/charges");
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);
        says(penalty, 2, "CLOSED", before.plusSeconds(60)); // the learner gave the session up, or the seven days ran out
        says(session, 2, "FORFEITED", before.plusSeconds(60));
        assertEquals("LATE", refundReason(paid(charge, 100000, before.plusSeconds(61))));
        assertEquals(0, penaltyPaidEvents());
        paid(charge, 100000, before.plusSeconds(30));
        assertEquals("ELIGIBLE", fund(penalty, "status"));
        assertEquals(1, penaltyPaidEvents());
        call(post("/api/v1/payments/penalties/" + penalty + "/charges"), learner, "LEARNER").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PENALTY_NOT_DUE"));
        says(session, 3, "REOPENED", before.plusSeconds(120)); // booking gives the session back, its money is held again
        assertEquals("HELD", fund(session, "status"));
    }

    @Test
    void noSecondInvoiceOfAPenaltyWhileVnpayLooksIntoTheFirst() throws Exception {
        paidPlan(); // the period's own invoice is paid, which says nothing about the penalty
        due(now.plusDays(7));
        String charges = "/api/v1/payments/penalties/" + penalty + "/charges";
        UUID first = start(charges);
        jdbc.sql("UPDATE charges SET status = 'FAILED', fail_reason = '07' WHERE id = ?").param(first).update();
        call(post(charges), learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_UNVERIFIED"));
        jdbc.sql("UPDATE charges SET fail_reason = 'CANCELLED' WHERE id = ?").param(first).update();
        start(charges);
    }

    /** Both invoices of one penalty paid in time, the older one reported last: only one counts. */
    @Test
    void secondInvoiceOfTheSamePenaltyIsRefunded() throws Exception {
        paidPlan();
        due(now.plusDays(7));
        UUID first = start("/api/v1/payments/penalties/" + penalty + "/charges");
        OffsetDateTime inTime = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.sql("UPDATE charges SET expires_at = app_now() WHERE id = ?").param(first).update();
        UUID second = start("/api/v1/payments/penalties/" + penalty + "/charges");
        paid(second, 100000, OffsetDateTime.now(ZoneOffset.UTC));
        assertEquals("DUPLICATE", refundReason(paid(first, 100000, inTime.minusSeconds(1))));
        assertEquals(1, penaltyPaidEvents());
    }

    /** Paid just before the learner disputed the absence: locked with the case, and booking hears again once the penalty stands. */
    @Test
    void penaltyPaidBeforeACaseIsLockedAndReportedAgain() throws Exception {
        paidPlan();
        due(now.plusDays(7));
        UUID charge = start("/api/v1/payments/penalties/" + penalty + "/charges");
        OffsetDateTime paidAt = OffsetDateTime.now(ZoneOffset.UTC);
        says(penalty, 2, "LOCKED", paidAt.plusSeconds(5));
        paid(charge, 100000, paidAt);
        assertEquals("LOCKED", fund(penalty, "status"));
        settlement.apply(outcome(penalty, 3, "DUE", paidAt.plusDays(1), paidAt.plusDays(8)));
        assertEquals("ELIGIBLE", fund(penalty, "status"));
        assertEquals(2, penaltyPaidEvents());
    }

    @Test
    void twoPenaltiesOfOnePlanDoNotBlockEachOther() throws Exception {
        paidPlan();
        due(now.plusDays(7));
        UUID second = UUID.randomUUID();
        settlement.apply(new BookingClient.Outcome(second, 1, "PENALTY", other, plan, learner, tutor, "DUE", now, LocalDate.of(2026, 11, 20), now.plusDays(7), null, null, null));
        UUID a = start("/api/v1/payments/penalties/" + penalty + "/charges");
        UUID b = start("/api/v1/payments/penalties/" + second + "/charges");
        paid(a, 100000, OffsetDateTime.now(ZoneOffset.UTC));
        paid(b, 100000, OffsetDateTime.now(ZoneOffset.UTC));
        assertEquals("ELIGIBLE", fund(penalty, "status"));
        assertEquals("ELIGIBLE", fund(second, "status"));
    }

    // ---- fee

    @Test
    void feeChangesApplyToNewInvoicesOnly() throws Exception {
        UUID admin = UUID.randomUUID();
        UUID before = start("/api/v1/payments/plans/" + plan + "/charges");
        String url = "/api/v1/payments/admin/fee";
        for (String role : List.of("LEARNER", "TUTOR", "SUPPORT")) {
            call(get(url), learner, role).andExpect(status().isForbidden());
            call(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}"), learner, role).andExpect(status().isForbidden());
        }
        for (String bad : List.of("12.5", "-1", "101", "null")) {
            call(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"percent\":" + bad + "}"), admin, "ADMIN").andExpect(status().isBadRequest());
        }
        call(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}"), admin, "ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$.percent").value(10)).andExpect(jsonPath("$.history[0].oldPercent").value(15))
                .andExpect(jsonPath("$.history[0].changedBy").value(admin.toString()));
        paid(before, 400000, OffsetDateTime.now(ZoneOffset.UTC));
        assertEquals("15", fund(session, "fee_percent"));

        UUID next = UUID.randomUUID();
        when(booking.quote(next)).thenReturn(new BookingClient.Quote(next, learner, tutor, "PROPOSED", "v1", now.plusHours(20), "ONLINE", 1, null,
                List.of(new BookingClient.QuoteSession(UUID.randomUUID(), now.plusDays(3)))));
        assertEquals(10, count("SELECT fee_percent FROM charges WHERE id = ?", start("/api/v1/payments/plans/" + next + "/charges")));
        call(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"percent\":15}"), admin, "ADMIN").andExpect(status().isOk());
        assertEquals(170000, Fees.tutorShare(200000, 15));
        assertEquals(180000, Fees.tutorShare(200000, 10));
        assertEquals(0, Fees.tutorShare(200000, 100));
        assertEquals(200000, Fees.tutorShare(200000, 0));
    }

    void bookingSays(String type, String payload) {
        receipts.onBookingEvent(processed.parse("{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"" + type + "\",\"payload\":" + payload + "}"));
    }

    boolean shortBy(UUID subject, int version, int minutes, OffsetDateTime at) { return shortBy(subject, version, minutes, at, null); }

    boolean shortBy(UUID subject, int version, int minutes, OffsetDateTime at, Long price) {
        return settlement.apply(new BookingClient.Outcome(subject, version, "SESSION", subject, plan, learner, tutor, "PARTIAL", at, LocalDate.of(2026, 11, 20),
                null, null, minutes, price));
    }

    long back(UUID s) { return count("SELECT coalesce(sum(amount), 0) FROM refunds WHERE session_id = ? AND status <> 'FAILED'", s); }

    long owed(String direction) { return count("SELECT coalesce(sum(amount - recovered), 0) FROM recoveries WHERE direction = ? AND session_id = ?", direction, session); }

    void paidOut(UUID s) {
        jdbc.sql("""
                INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, reason)
                SELECT 'ELIGIBLE', 'PAID_OUT', (amount * (100 - fee_percent) + 50) / 100, receipt_id, session_id, 'TEST' FROM session_funds WHERE session_id = :s
                UNION ALL SELECT 'ELIGIBLE', 'FEE', amount - (amount * (100 - fee_percent) + 50) / 100, receipt_id, session_id, 'TEST' FROM session_funds WHERE session_id = :s""")
                .param("s", s).update();
        UUID batch = jdbc.sql("INSERT INTO payout_batches (month, cutoff, pay_at) SELECT date_trunc('month', app_now())::date + count(*) * interval '1 month', app_now(), app_now() FROM payout_batches RETURNING id")
                .query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO payouts (id, batch_id, tutor_id, amount, status, bank_code, account_no, holder)
                SELECT gen_random_uuid(), ?, ?, sum((amount * (100 - fee_percent) + 50) / 100), 'DONE', 'VCB', '1', 'A' FROM session_funds WHERE session_id = ?""")
                .params(batch, tutor, s).update();
        jdbc.sql("UPDATE session_funds SET status = 'PAID_OUT' WHERE session_id = ?").param(s).update();
    }

    /** P08: 30 of 120 minutes of 200.000đ go back, the tutor keeps the rest; the same decision twice moves nothing. */
    @Test
    void missingMinutesGiveBackOnlyTheirPart() throws Exception {
        paidPlan();
        says(session, 1, "LOCKED", now.minusDays(1));
        assertTrue(shortBy(session, 2, 30, now));
        assertEquals(50000, back(session));
        assertEquals("ELIGIBLE", fund(session, "status"));
        assertEquals("150000", fund(session, "amount"));
        assertEquals(now.toInstant(), eligibleAt(session));
        assertFalse(shortBy(session, 2, 30, now));
        jdbc.sql("SELECT receipt_id FROM session_funds WHERE session_id = ?").param(session).query(UUID.class).list()
                .forEach(r -> new org.springframework.transaction.support.TransactionTemplate(context.getBean(org.springframework.transaction.PlatformTransactionManager.class))
                        .executeWithoutResult(t -> settlement.reapply(r, session)));
        assertEquals(50000, back(session));

        // Appeal: 60 minutes after all, so only the other 50.000đ; then the tutor wins, and an admin owes them their 85% of all of it.
        says(session, 3, "LOCKED", now.plusSeconds(1));
        shortBy(session, 4, 60, now.plusSeconds(2));
        assertEquals(100000, back(session));
        says(session, 5, "LOCKED", now.plusSeconds(3));
        says(session, 6, "ACCEPTED", now.plusSeconds(4));
        assertEquals(100000, back(session)); // never taken from the learner
        assertEquals(85000, owed("TO_TUTOR"));
        refunds.answered(refundOf(session), "REJECTED"); // that part waits for an admin, the rest is still the tutor's
        assertEquals("ELIGIBLE", fund(session, "status"));
    }

    /** Appeals back and forth: every time the tutor is owed what the last decision leaves them, less what they got, and nothing adds up. */
    @Test
    void everyDecisionCountsWhatTheTutorIsOwedAnew() throws Exception {
        paidPlan();
        shortBy(session, 1, 30, now);
        says(session, 2, "LOCKED", now.plusSeconds(1));
        says(session, 3, "REFUND", now.plusSeconds(2));
        assertEquals(200000, back(session));
        assertEquals(0, owed("TO_TUTOR"));
        says(session, 4, "LOCKED", now.plusSeconds(3));
        says(session, 5, "ACCEPTED", now.plusSeconds(4));
        assertEquals(170000, owed("TO_TUTOR")); // 85% of all of it, the 30 minutes too
        says(session, 6, "LOCKED", now.plusSeconds(5));
        shortBy(session, 7, 60, now.plusSeconds(6));
        assertEquals(85000, owed("TO_TUTOR"));
        says(session, 8, "LOCKED", now.plusSeconds(7));
        says(session, 9, "REFUND", now.plusSeconds(8));
        assertEquals(0, owed("TO_TUTOR"));
        says(session, 10, "LOCKED", now.plusSeconds(9));
        shortBy(session, 11, 60, now.plusSeconds(10));
        String url = "/api/v1/payments/admin/recoveries/" + jdbc.sql("SELECT id FROM recoveries WHERE session_id = ?").param(session).query(UUID.class).single() + "/entries";
        call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"SETTLED\",\"note\":\"Đã chuyển\"}"), UUID.randomUUID(), "ADMIN").andExpect(status().isOk());
        assertEquals(0, owed("TO_TUTOR"));
        // Paid 85.000đ by hand; the tutor wins after all, so the other half is due.
        says(session, 12, "LOCKED", now.plusSeconds(11));
        says(session, 13, "ACCEPTED", now.plusSeconds(12));
        assertEquals(85000, owed("TO_TUTOR"));
        assertEquals(200000, back(session));
        Books.check(jdbc);
    }

    /** After the payout: winning stops what is asked from the tutor, losing again asks for it again. */
    @Test
    void losingAgainAfterAWonAppealAsksTheTutorAgain() throws Exception {
        paidPlan();
        says(session, 1, "ACCEPTED", now.minusDays(5));
        paidOut(session);
        says(session, 2, "LOCKED", now.minusDays(1));
        shortBy(session, 3, 30, now);
        says(session, 4, "LOCKED", now.plusSeconds(1));
        says(session, 5, "ACCEPTED", now.plusSeconds(2));
        assertEquals(1, count("SELECT count(*) FROM recoveries WHERE appeal_won AND session_id = ?", session));
        assertEquals(0, owed("TO_TUTOR"));
        says(session, 6, "LOCKED", now.plusSeconds(3));
        shortBy(session, 7, 30, now.plusSeconds(4));
        assertEquals(0, count("SELECT count(*) FROM recoveries WHERE appeal_won AND session_id = ?", session));
        assertEquals(42500, owed("FROM_TUTOR"));
        assertEquals(0, owed("TO_TUTOR"));
        assertEquals(50000, back(session));
        Books.check(jdbc);
    }

    /** Two parts of one session: the refused one waits for an admin although the later one went through. */
    @Test
    void aRefusedPartIsNotHiddenByALaterOne() throws Exception {
        paidPlan();
        shortBy(session, 1, 30, now);
        UUID first = refundOf(session);
        says(session, 2, "LOCKED", now.plusSeconds(1));
        shortBy(session, 3, 60, now.plusSeconds(2));
        UUID second = jdbc.sql("SELECT id FROM refunds WHERE session_id = ? AND id <> ?").params(session, first).query(UUID.class).single();
        refunds.answered(first, "REJECTED");
        refunds.answered(second, "OK");
        Books.check(jdbc);
        UUID admin = UUID.randomUUID();
        String waiting = "$[?(@.sessionId == '" + session + "')].amount";
        call(get("/api/v1/payments/admin/receipts/waiting"), admin, "ADMIN").andExpect(jsonPath(waiting).value(50000));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.refunds.length()").value(2));
        UUID receipt = jdbc.sql("SELECT receipt_id FROM session_funds WHERE session_id = ?").param(session).query(UUID.class).single();
        call(post("/api/v1/payments/admin/receipts/" + receipt + "/refund").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sessionId\":\"" + session + "\",\"note\":\"Gọi lại ngân hàng\"}"), admin, "ADMIN").andExpect(status().isOk());
        call(get("/api/v1/payments/admin/receipts/waiting"), admin, "ADMIN").andExpect(jsonPath(waiting).isEmpty());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.refunds.length()").value(2));
        assertEquals(100000, back(session));
        Books.check(jdbc);
    }

    /** The decision arrives before the event that made the session cheaper: 40.000đ less, and 30 minutes of 160.000đ. */
    @Test
    void missingMinutesCountFromThePriceOfTheDecision() throws Exception {
        paidPlan();
        shortBy(session, 1, 30, now, 160000L);
        assertEquals(40000, back(session));
        bookingSays("PriceDropped", "{\"planId\":\"" + plan + "\",\"changeId\":\"" + UUID.randomUUID() + "\",\"items\":[{\"sessionId\":\"" + session + "\",\"amount\":40000}]}");
        assertEquals(80000, back(session));
        assertEquals("120000", fund(session, "amount"));
    }

    /** The minutes are decided before the top-up is confirmed: 50.000đ of 200.000đ goes back, then only what 250.000đ adds to it. */
    @Test
    void aTopUpConfirmedAfterMissingMinutesAddsOnlyItsPart() throws Exception {
        UUID charge = paidPlan();
        shortBy(session, 1, 30, now);
        assertEquals(50000, back(session));
        UUID topUp = jdbc.sql("""
                INSERT INTO charges (id, code, plan_id, plan_version, learner_id, tutor_id, kind, provider, amount, fee_percent, status, expires_at, plan_confirmed_at)
                SELECT gen_random_uuid(), 'TU' || left(id::text, 8), plan_id, 'change', learner_id, tutor_id, 'TOP_UP', provider, 50000, fee_percent, 'PAID', expires_at, app_now()
                FROM charges WHERE id = ? RETURNING id""").param(charge).query(UUID.class).single();
        UUID receipt = jdbc.sql("""
                INSERT INTO receipts (id, charge_id, provider, provider_txn, amount, paid_at, status)
                SELECT gen_random_uuid(), ?, provider, 'T' || left(id::text, 20), 50000, paid_at + interval '1 minute', status FROM receipts WHERE charge_id = ? RETURNING id""")
                .params(topUp, charge).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO session_funds (receipt_id, session_id, charge_id, amount, status, kind, subject_id, tutor_id, fee_percent)
                VALUES (?, ?, ?, 50000, 'HELD', 'TOP_UP', ?, ?, 15)""").params(receipt, session, topUp, session, tutor).update();
        jdbc.sql("INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, reason) VALUES ('EXTERNAL', 'HELD', 50000, ?, ?, 'TEST')")
                .params(receipt, session).update();
        new org.springframework.transaction.support.TransactionTemplate(context.getBean(org.springframework.transaction.PlatformTransactionManager.class))
                .executeWithoutResult(t -> settlement.topUpConfirmed(topUp));
        assertEquals(62500, back(session)); // 250.000 * 30 / 120
        assertEquals(187500, count("SELECT sum(amount) FROM session_funds WHERE session_id = ? AND status = 'ELIGIBLE'", session));
        assertEquals(0, owed("TO_TUTOR"));
    }

    /** Lumi paid the tutor by hand after one appeal and the next one goes against them: they give it back, in parts or not at all. */
    @Test
    void moneyPaidByHandIsAskedBackWhenTheNextAppealIsLost() throws Exception {
        paidPlan();
        says(session, 1, "REFUND", now);
        says(session, 2, "LOCKED", now.plusSeconds(1));
        shortBy(session, 3, 60, now.plusSeconds(2));
        UUID admin = UUID.randomUUID();
        String url = "/api/v1/payments/admin/recoveries/" + jdbc.sql("SELECT id FROM recoveries WHERE session_id = ?").param(session).query(UUID.class).single() + "/entries";
        String entry = "{\"kind\":\"%s\",\"note\":\"x\"}";
        call(post(url).contentType(MediaType.APPLICATION_JSON).content(entry.formatted("SETTLED")), admin, "ADMIN").andExpect(status().isOk());
        says(session, 4, "LOCKED", now.plusSeconds(3));
        says(session, 5, "REFUND", now.plusSeconds(4));
        call(get("/api/v1/payments/tutor/income"), tutor, "TUTOR").andExpect(jsonPath("$.totals.owed").value(85000));
        verify(notifier).send(org.mockito.ArgumentMatchers.eq(tutor), org.mockito.ArgumentMatchers.eq("PAYOUT_RECOVERY"), any(), any(), any(), any());
        call(post(url).contentType(MediaType.APPLICATION_JSON).content(entry.formatted("SETTLED")), admin, "ADMIN").andExpect(status().isBadRequest());
        call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"RECOVERED\",\"amount\":35000,\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isOk());
        call(get("/api/v1/payments/tutor/income"), tutor, "TUTOR").andExpect(jsonPath("$.totals.owed").value(50000));
        Books.check(jdbc);
        call(post(url).contentType(MediaType.APPLICATION_JSON).content(entry.formatted("HARD_TO_RECOVER")), admin, "ADMIN").andExpect(status().isOk());
        says(session, 6, "LOCKED", now.plusSeconds(5));
        says(session, 7, "REFUND", now.plusSeconds(6)); // the same again: given up stays given up
        assertEquals(1, count("SELECT count(*) FROM recoveries WHERE session_id = ? AND status = 'HARD_TO_RECOVER'", session));
        Books.check(jdbc);
        // The tutor wins in the end: 170.000đ less the 50.000đ they still have.
        says(session, 8, "LOCKED", now.plusSeconds(7));
        says(session, 9, "ACCEPTED", now.plusSeconds(8));
        assertEquals(120000, count("SELECT amount - recovered FROM recoveries WHERE session_id = ? AND status = 'DUE'", session));
        assertEquals(200000, back(session));
    }

    /** One part is refused while an admin orders the other one again: the webhook's part still waits afterwards. */
    @Test
    void aPartRefusedDuringTheNewOrderStillWaits() throws Exception {
        paidPlan();
        shortBy(session, 1, 30, now);
        UUID first = refundOf(session);
        says(session, 2, "LOCKED", now.plusSeconds(1));
        shortBy(session, 3, 60, now.plusSeconds(2));
        UUID second = jdbc.sql("SELECT id FROM refunds WHERE session_id = ? AND id <> ?").params(session, first).query(UUID.class).single();
        refunds.answered(first, "REJECTED");
        UUID receipt = jdbc.sql("SELECT receipt_id FROM session_funds WHERE session_id = ?").param(session).query(UUID.class).single();
        // The notice is sent between adding up and marking: the webhook commits exactly there.
        doAnswer(i -> { Thread t = new Thread(() -> refunds.answered(second, "REJECTED")); t.start(); t.join(); return null; })
                .when(notifier).send(any(), org.mockito.ArgumentMatchers.eq("PAYMENT_REFUNDING"), any(), any(), any());
        refunds.byHand(receipt, session, UUID.randomUUID(), "x");
        assertEquals(1, count("SELECT count(*) FROM refunds WHERE id = ? AND status = 'FAILED' AND retried_by IS NULL", second));
        assertEquals(1, count("SELECT count(*) FROM refunds WHERE id = ? AND retried_by IS NOT NULL", first));
        Books.check(jdbc);
    }

    /** Data from before V16: two refused parts of the same amount and one new order. One of them still has to go back. */
    @Test
    void upgradeKeepsARefusedPartNobodyOrderedAgain() {
        var settings = org.flywaydb.core.Flyway.configure().dataSource(context.getBean(javax.sql.DataSource.class)).schemas("upgrade").defaultSchema("upgrade")
                .locations("classpath:db/migration");
        settings.target("15").load().migrate();
        UUID receipt = UUID.randomUUID();
        jdbc.sql("INSERT INTO upgrade.receipts (id, provider, provider_txn, amount, paid_at, status) VALUES (?, 'PARTNER_MOCK', 'old', 200000, now(), 'REFUNDED')").param(receipt).update();
        String refund = "INSERT INTO upgrade.refunds (id, receipt_id, session_id, amount, reason, status, note, partial, created_at) VALUES (?, ?, ?, 50000, ?, ?, '', true, now() + ? * interval '1 minute')";
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), again = UUID.randomUUID();
        jdbc.sql(refund).params(a, receipt, session, "SHORT", "FAILED", 1).update();
        jdbc.sql(refund).params(b, receipt, session, "SHORT", "FAILED", 2).update();
        jdbc.sql(refund).params(again, receipt, session, "MANUAL", "DONE", 3).update();
        // And a pair where both were ordered again, the first order refused as well.
        UUID c = UUID.randomUUID(), c1 = UUID.randomUUID(), c2 = UUID.randomUUID();
        jdbc.sql(refund).params(c, receipt, other, "SHORT", "FAILED", 1).update();
        jdbc.sql(refund).params(c1, receipt, other, "MANUAL", "FAILED", 2).update();
        jdbc.sql(refund).params(c2, receipt, other, "MANUAL", "DONE", 3).update();
        settings.target("latest").load().migrate();
        assertEquals(List.of(b), jdbc.sql("SELECT id FROM upgrade.refunds WHERE partial AND status = 'FAILED' AND retried_by IS NULL").query(UUID.class).list());
        assertEquals(1, count("SELECT count(*) FROM upgrade.refunds WHERE id = ? AND retried_by = ?", a, again));
        assertEquals(1, count("SELECT count(*) FROM upgrade.refunds WHERE id = ? AND retried_by = ?", c1, c2));
    }

    /** Two payments for one session: rounded once over both, the newest gives first and is used up. */
    @Test
    void missingMinutesOfASessionPaidTwiceTakeTheNewestPaymentFirst() throws Exception {
        UUID charge = paidPlan();
        UUID topUp = jdbc.sql("""
                INSERT INTO charges (id, code, plan_id, plan_version, learner_id, tutor_id, kind, provider, amount, fee_percent, status, expires_at, plan_confirmed_at)
                SELECT gen_random_uuid(), 'TU' || left(id::text, 8), plan_id, 'change', learner_id, tutor_id, 'TOP_UP', provider, 33333, fee_percent, 'PAID', expires_at, app_now()
                FROM charges WHERE id = ? RETURNING id""").param(charge).query(UUID.class).single();
        UUID receipt = jdbc.sql("""
                INSERT INTO receipts (id, charge_id, provider, provider_txn, amount, paid_at, status)
                SELECT gen_random_uuid(), ?, provider, 'T' || left(id::text, 20), 33333, paid_at + interval '1 minute', status FROM receipts WHERE charge_id = ? RETURNING id""")
                .params(topUp, charge).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO session_funds (receipt_id, session_id, charge_id, amount, status, kind, subject_id, tutor_id, fee_percent)
                VALUES (?, ?, ?, 33333, 'HELD', 'TOP_UP', ?, ?, 15)""").params(receipt, session, topUp, session, tutor).update();
        jdbc.sql("INSERT INTO ledger_entries (from_state, to_state, amount, receipt_id, session_id, reason) VALUES ('EXTERNAL', 'HELD', 33333, ?, ?, 'TEST')")
                .params(receipt, session).update();
        shortBy(session, 1, 31, now); // 233.333 * 31 / 120 = 60.277,69
        assertEquals(60278, back(session));
        assertEquals("REFUNDING", jdbc.sql("SELECT status FROM session_funds WHERE receipt_id = ?").param(receipt).query(String.class).single());
        assertEquals(200000 - (60278 - 33333), count("SELECT amount FROM session_funds WHERE session_id = ? AND status = 'ELIGIBLE'", session));
    }

    /** Paid to the tutor already: the learner gets the part, Lumi its fee of it, the tutor owes theirs; the full refund after an appeal adds only the rest. */
    @Test
    void missingMinutesOfAPaidSessionAreOwedByTheTutor() throws Exception {
        paidPlan();
        says(session, 1, "ACCEPTED", now.minusDays(5));
        paidOut(session);
        says(session, 2, "LOCKED", now.minusDays(1));
        shortBy(session, 3, 30, now);
        assertEquals(50000, back(session));
        assertEquals(42500, owed("FROM_TUTOR"));
        assertEquals("PAID_OUT", fund(session, "status"));
        refunds.answered(refundOf(session), "OK");
        Books.check(jdbc);
        says(session, 4, "LOCKED", now.plusSeconds(1));
        says(session, 5, "REFUND", now.plusSeconds(2));
        assertEquals(200000, back(session));
        assertEquals(170000, owed("FROM_TUTOR"));
        // Decided for a part once more: the learner keeps the money, the tutor is owed what this decision leaves them.
        says(session, 6, "LOCKED", now.plusSeconds(3));
        shortBy(session, 7, 30, now.plusSeconds(4));
        assertEquals(200000, back(session));
        assertEquals(127500, owed("TO_TUTOR"));
    }

    long fundOf(UUID s, String kind) {
        return count("SELECT coalesce(sum(amount), 0) FROM session_funds WHERE session_id = ? AND kind = ? AND status = 'HELD'", s, kind);
    }

    @Test
    void topUpIsPaidAtTheFeeOfThePeriodAndAPriceDropSendsBackOnlyTheDifference() throws Exception {
        paidPlan();
        call(get("/api/v1/payments/internal/plans/" + plan + "/mode-prices?mode=OFFLINE"), UUID.randomUUID(), "SERVICE")
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].paid").value(200000)).andExpect(jsonPath("$[0].price").value(250000));
        call(put("/api/v1/payments/admin/fee").contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}"), UUID.randomUUID(), "ADMIN")
                .andExpect(status().isOk());
        UUID change = UUID.randomUUID();
        when(booking.topUp(change)).thenReturn(new BookingClient.TopUp(change, plan, learner, tutor, "AWAITING_PAYMENT", now.plusHours(5), "OFFLINE", 100000,
                List.of(new BookingClient.TopUpSession(session, now.plusDays(3), 50000), new BookingClient.TopUpSession(other, now.plusDays(10), 50000))));
        call(get("/api/v1/payments/slot-changes/" + change), learner, "LEARNER").andExpect(jsonPath("$.change.payable").value(true));
        call(post("/api/v1/payments/slot-changes/" + change + "/charges"), UUID.randomUUID(), "LEARNER").andExpect(status().isForbidden());
        UUID charge = start("/api/v1/payments/slot-changes/" + change + "/charges");
        assertEquals(15, count("SELECT fee_percent FROM charges WHERE id = ?", charge)); // that of the period, not today's 10%
        jdbc.sql("DELETE FROM fee_settings WHERE percent = 10").update(); // the fee is shared by every test of this class
        paid(charge, 100000, OffsetDateTime.now(ZoneOffset.UTC));
        assertEquals(1, count("SELECT count(*) FROM outbox WHERE body LIKE '%TopUpPaid%' AND body LIKE ?", "%" + change + "%"));
        call(get("/api/v1/payments/slot-changes/" + change), learner, "LEARNER").andExpect(jsonPath("$.change.payable").value(false));

        // Until booking has moved the sessions, the top-up does not follow them.
        says(session, 1, "ACCEPTED", now.minusDays(1));
        assertEquals(50000, fundOf(session, "TOP_UP"));
        bookingSays("PlanConfirmed", "{\"planId\":\"" + plan + "\",\"chargeId\":\"" + charge + "\"}");
        assertEquals(250000, count("SELECT sum(amount) FROM session_funds WHERE session_id = ? AND status = 'ELIGIBLE'", session));
        assertEquals(212500, count("SELECT sum((amount * (100 - fee_percent) + 50) / 100) FROM session_funds WHERE session_id = ?", session));

        // Online again: the whole top-up goes back; 30.000đ less again takes a part of the tuition, the rest stays held.
        bookingSays("PriceDropped", "{\"planId\":\"" + plan + "\",\"changeId\":\"" + UUID.randomUUID() + "\",\"items\":[{\"sessionId\":\"" + other
                + "\",\"amount\":80000}]}");
        assertEquals(0, fundOf(other, "TOP_UP"));
        assertEquals(170000, fundOf(other, "SESSION"));
        List<UUID> orders = jdbc.sql("SELECT id FROM refunds WHERE session_id = ? AND reason = 'PRICE_DROP' ORDER BY partial").param(other).query(UUID.class).list();
        assertEquals(2, orders.size());
        orders.forEach(o -> refunds.answered(o, "OK"));
        assertEquals("HELD", fund(other, "status"));
        says(other, 1, "ACCEPTED", now); // the refunded top-up is no longer the session's: nothing owed to the tutor for it
        assertEquals(0, count("SELECT count(*) FROM recoveries WHERE tutor_id = ?", tutor));
        assertEquals(170000, count("SELECT sum(amount) FROM session_funds WHERE session_id = ? AND status = 'ELIGIBLE'", other));
    }
}
