package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
import vn.giasu.payment.charges.PaymentJobs;
import vn.giasu.payment.charges.Receipts;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.PaypalClient;
import vn.giasu.payment.refunds.Refunds;

/** Invoice per session, each transaction decided once, money held per session, refunds, admin list and booking's answer. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "payment.partner.webhook-secret=hook-secret", "events.relay.enabled=false",
        "spring.kafka.listener.auto-startup=false"})
class PaymentPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired Receipts receipts;
    @Autowired Refunds refunds;
    @Autowired PaymentJobs jobs;
    @Autowired ProcessedEvents processed;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @MockitoBean BookingClient booking;
    @MockitoBean Notifier notifier;
    @MockitoSpyBean PartnerClient partner;
    @MockitoBean PaypalClient paypal;
    MockMvc mvc;

    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();
    final List<UUID> sessions = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        OffsetDateTime first = OffsetDateTime.now(ZoneOffset.UTC).plusDays(3);
        // Rank 2, online: 300.000đ per 120-minute session (P15).
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, UUID.randomUUID(), "PROPOSED", "v1",
                OffsetDateTime.now(ZoneOffset.UTC).plusHours(20), "ONLINE", 2, null,
                sessions.stream().map(s -> new BookingClient.QuoteSession(s, first.plusDays(sessions.indexOf(s) * 7L))).toList()));
        doReturn("http://partner/pay/x").when(partner).createCharge(any(), anyLong(), any(), any(), any());
        doNothing().when(partner).refund(any(), any(), any(), anyLong());
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    UUID start() throws Exception {
        String body = call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    String state(UUID charge) { return jdbc.sql("SELECT status FROM charges WHERE id = ?").param(charge).query(String.class).single(); }

    void paid(UUID charge, String txn, long amount, OffsetDateTime paidAt) {
        receipts.onPartnerReport(new PartnerClient.PaymentReport(charge, txn, "PAID", amount, paidAt), "{}");
    }

    /** Pays now; returns the transaction code. */
    String paid(UUID charge, long amount) {
        String txn = "PAY" + UUID.randomUUID();
        paid(charge, txn, amount, OffsetDateTime.now(ZoneOffset.UTC));
        return txn;
    }

    String receipt(String txn) { return jdbc.sql("SELECT status FROM receipts WHERE provider_txn = ?").param(txn).query(String.class).single(); }

    UUID refundOf(String txn) {
        return jdbc.sql("SELECT f.id FROM refunds f JOIN receipts r ON r.id = f.receipt_id WHERE r.provider_txn = ? ORDER BY f.created_at DESC, f.id LIMIT 1")
                .param(txn).query(UUID.class).single();
    }

    String refund(String txn, String column) {
        return jdbc.sql("SELECT " + column + " FROM refunds WHERE id = ?").param(refundOf(txn)).query(String.class).single();
    }

    long held(UUID charge) {
        return jdbc.sql("SELECT coalesce(sum(amount), 0) FROM session_funds WHERE charge_id = ? AND status = 'HELD'").param(charge).query(Long.class).single();
    }

    void booking(UUID charge, String type, String reason) {
        receipts.onBookingEvent(processed.parse("""
                {"eventId":"%s","type":"%s","payload":{"planId":"%s","chargeId":"%s","reason":"%s"}}""".formatted(UUID.randomUUID(), type, plan, charge, reason)));
    }

    @AfterEach
    void everyDongIsAccountedFor() { Books.check(jdbc); }

    long outbox(String type, UUID charge) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE body LIKE ? AND body LIKE ?")
                .params("%\"type\":\"" + type + "\"%", "%" + charge + "%").query(Long.class).single();
    }

    @Test
    void perSessionAmountAndOneOpenRequest() throws Exception {
        call(get("/api/v1/payments/plans/" + plan + "/quote"), learner, "LEARNER")
                .andExpect(jsonPath("$.unitPrice").value(300000)).andExpect(jsonPath("$.amount").value(1200000));
        UUID charge = start();
        assertEquals(charge, start()); // double click / reload: same request
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM charges WHERE plan_id = ?").param(plan).query(Long.class).single());
        assertEquals(1200000L, jdbc.sql("SELECT sum(amount) FROM charge_items WHERE charge_id = ?").param(charge).query(Long.class).single());
        verify(partner, times(1)).createCharge(eq(charge), eq(1200000L), any(), eq("http://localhost:3000/learner/plans/" + plan + "/payment"), any());
        call(post("/api/v1/payments/plans/" + plan + "/charges"), UUID.randomUUID(), "LEARNER").andExpect(status().isForbidden());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.payUrl").value("http://partner/pay/x"))
                .andExpect(jsonPath("$.items.length()").value(4));

        // Expired unpaid request: the next click opens a new one, the old page is not reused.
        jdbc.sql("UPDATE charges SET expires_at = app_now() - interval '1 second' WHERE id = ?").param(charge).update();
        UUID next = start();
        assertEquals("EXPIRED", state(charge));
        assertEquals("PENDING", state(next));
    }

    /** K32: a plan without lessons has no price and no payment page. */
    @Test
    void aPlanWithoutLessonsCannotBePaid() throws Exception {
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, UUID.randomUUID(), "PROPOSED", "v1",
                OffsetDateTime.now(ZoneOffset.UTC).plusHours(20), "ONLINE", 1, null, List.of()));
        call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_PAY"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM charges WHERE plan_id = ?").param(plan).query(Long.class).single());
    }

    /** NT16, NT23: a longer period is paid in full at the start, and each lesson keeps its own amount. */
    @Test
    void aLongPeriodIsPaidInFullAndKeptPerLesson() throws Exception {
        OffsetDateTime first = OffsetDateTime.now(ZoneOffset.UTC).plusDays(3);
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, UUID.randomUUID(), "PROPOSED", "v1",
                OffsetDateTime.now(ZoneOffset.UTC).plusHours(20), "ONLINE", 1, null, java.util.stream.IntStream.range(0, 23)
                .mapToObj(i -> new BookingClient.QuoteSession(UUID.randomUUID(), first.plusDays(i * 3L))).toList()));
        call(get("/api/v1/payments/plans/" + plan + "/quote"), learner, "LEARNER")
                .andExpect(jsonPath("$.unitPrice").value(200000)).andExpect(jsonPath("$.amount").value(4600000));
        UUID charge = start();
        paid(charge, 4600000);
        assertEquals(4600000L, held(charge));
        assertEquals(23L, jdbc.sql("SELECT count(*) FROM session_funds WHERE charge_id = ? AND amount = 200000 AND status = 'HELD'").param(charge).query(Long.class).single());
    }

    @Test
    void paidInTimeIsHeldPerSessionAndReportedToBooking() throws Exception {
        UUID charge = start();
        OffsetDateTime expires = jdbc.sql("SELECT expires_at FROM charges WHERE id = ?").param(charge).query(OffsetDateTime.class).single();
        // Paid one minute before the deadline, report arrives after it (and after the request expired): still in time.
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE id = ?").param(charge).update();
        String txn = "PAY" + charge;
        paid(charge, txn, 1200000, expires.minusMinutes(1));
        paid(charge, txn, 1200000, expires.minusMinutes(1)); // same transaction again: ignored
        assertEquals("PAID", state(charge));
        assertEquals("ALLOCATED", receipt(txn));
        assertEquals(1200000L, held(charge));
        assertEquals(4L, jdbc.sql("SELECT count(*) FROM session_funds WHERE charge_id = ? AND amount = 300000").param(charge).query(Long.class).single());
        assertEquals(1L, outbox("PaymentSucceeded", charge));
        verify(notifier, times(1)).send(eq(learner), eq("PAYMENT_RECEIVED"), eq("Đã nhận 1.200.000đ"), contains("LUMI"), eq(plan));
        call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_PAID"));

        booking(charge, "PlanConfirmed", "");
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.payUrl").doesNotExist())
                .andExpect(jsonPath("$.heldAmount").value(1200000)).andExpect(jsonPath("$.providerTxn").value(txn))
                .andExpect(jsonPath("$.refunds.length()").value(0)).andExpect(jsonPath("$.planConfirmedAt").exists());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), UUID.randomUUID(), "LEARNER").andExpect(status().isForbidden());
    }

    /** Booking never answered (event lost or skipped): the same event goes out again, until the answer arrives. */
    @Test
    void unansweredPaymentIsReportedToBookingAgain() throws Exception {
        UUID charge = start();
        paid(charge, 1200000);
        String unsent = "SELECT count(*) FROM outbox WHERE sent_at IS NULL AND event_key = ? AND body LIKE '%PaymentSucceeded%'";
        jdbc.sql("UPDATE outbox SET sent_at = now() - interval '9 minutes' WHERE event_key = ?").param(plan.toString()).update();
        jobs.runDue();
        assertEquals(0L, jdbc.sql(unsent).param(plan.toString()).query(Long.class).single()); // still time to answer
        jdbc.sql("UPDATE outbox SET sent_at = now() - interval '11 minutes' WHERE event_key = ?").param(plan.toString()).update();
        jobs.runDue();
        assertEquals(1L, jdbc.sql(unsent).param(plan.toString()).query(Long.class).single());
        assertEquals(1L, outbox("PaymentSucceeded", charge)); // the same event, not a second one

        booking(charge, "PlanConfirmed", "");
        jdbc.sql("UPDATE outbox SET sent_at = now() - interval '11 minutes' WHERE event_key = ?").param(plan.toString()).update();
        jobs.runDue();
        assertEquals(0L, jdbc.sql(unsent).param(plan.toString()).query(Long.class).single());
    }

    @Test
    void latePaymentIsRefundedOnce() throws Exception {
        UUID charge = start();
        OffsetDateTime expires = jdbc.sql("SELECT expires_at FROM charges WHERE id = ?").param(charge).query(OffsetDateTime.class).single();
        String txn = "PAY" + charge;
        paid(charge, txn, 1200000, expires.plusSeconds(30));
        assertEquals("REFUNDING", receipt(txn));
        assertEquals("LATE", refund(txn, "reason"));
        assertEquals(0L, held(charge));
        assertEquals(0L, outbox("PaymentSucceeded", charge));
        jobs.runDue();
        UUID order = refundOf(txn);
        verify(partner).refund(order, "PARTNER_MOCK", txn, 1200000L);
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.refunds[0].status").value("REFUNDING")).andExpect(jsonPath("$.refunds[0].reason").value("LATE"));
        verify(notifier, times(0)).send(any(), eq("PAYMENT_REFUNDED"), any(), any(), any());
        refunds.answered(order, "OK");
        refunds.answered(order, "OK");
        refunds.answered(order, "REJECTED"); // the first final answer stands
        assertEquals("REFUNDED", receipt(txn));
        assertEquals(1L, outbox("PaymentRefunded", charge));
        verify(notifier, times(1)).send(eq(learner), eq("PAYMENT_REFUNDED"), eq("Đã hoàn 1.200.000đ"), any(), eq(plan));
    }

    @Test
    void wrongAmountIsRefundedAndNeverAddedUp() throws Exception {
        UUID charge = start();
        String under = paid(charge, 1150000);
        assertEquals("MISMATCH", refund(under, "reason"));
        assertEquals("1150000", refund(under, "amount::text")); // what was received
        assertEquals("FAILED", state(charge)); // the partner's page takes one payment
        UUID next = start();
        paid(next, 50000);
        assertEquals(0L, held(next));
        String exact = paid(start(), 1200000);
        assertEquals("ALLOCATED", receipt(exact));
    }

    @Test
    void secondTransactionIsRefundedEvenAfterTheScheduleIsConfirmed() throws Exception {
        UUID charge = start();
        paid(charge, 1200000);
        booking(charge, "PlanConfirmed", "");
        String again = paid(charge, 1200000);
        assertEquals("DUPLICATE", refund(again, "reason"));
        assertEquals("PAID", state(charge));
        assertEquals(1200000L, held(charge));
        assertEquals(1L, outbox("PaymentSucceeded", charge));
    }

    @Test
    void twoTransactionsAtTheSameMomentPayOnce() throws Exception {
        UUID charge = start();
        CompletableFuture<String> a = CompletableFuture.supplyAsync(() -> paid(charge, 1200000));
        CompletableFuture<String> b = CompletableFuture.supplyAsync(() -> paid(charge, 1200000));
        assertEquals(List.of("ALLOCATED", "REFUNDING"), List.of(receipt(a.get()), receipt(b.get())).stream().sorted().toList());
        assertEquals(1200000L, held(charge));
        assertEquals(1L, outbox("PaymentSucceeded", charge));
    }

    @Test
    void refusedScheduleSendsEveryHeldSessionBack() throws Exception {
        UUID charge = start();
        String txn = paid(charge, 1200000);
        String failed = """
                {"eventId":"%s","type":"PlanConfirmFailed","payload":{"planId":"%s","chargeId":"%s","reason":"HOLD_EXPIRED"}}"""
                .formatted(UUID.randomUUID(), plan, charge);
        receipts.onBookingEvent(processed.parse(failed));
        receipts.onBookingEvent(processed.parse(failed));
        assertEquals("VOID", state(charge));
        assertEquals("PLAN_EXPIRED", refund(txn, "reason"));
        assertEquals(0L, held(charge));
        refunds.answered(refundOf(txn), "OK");
        assertEquals(4L, jdbc.sql("SELECT count(*) FROM session_funds WHERE charge_id = ? AND status = 'REFUNDED'").param(charge).query(Long.class).single());
        // The ledger of each session adds up to where its money is, not only the total.
        assertEquals(List.of(), jdbc.sql("""
                SELECT f.session_id::text FROM session_funds f WHERE f.charge_id = ? AND f.amount <> (SELECT coalesce(sum(CASE WHEN e.to_state = 'REFUNDED'
                    THEN e.amount ELSE -e.amount END), 0) FROM ledger_entries e WHERE e.session_id = f.session_id AND 'REFUNDED' IN (e.from_state, e.to_state))""")
                .param(charge).query(String.class).list());
        start(); // the proposal can be paid again if booking still holds it
    }

    /** Booking confirmed with this very payment; a later refusal must not send the money of a running schedule back. */
    @Test
    void confirmedScheduleKeepsItsMoney() throws Exception {
        UUID charge = start();
        paid(charge, 1200000);
        booking(charge, "PlanConfirmed", "");
        booking(charge, "PlanConfirmFailed", "ALREADY_CONFIRMED");
        assertEquals("PAID", state(charge));
        assertEquals(1200000L, held(charge));
    }

    @Test
    void renewalPeriodIsPaidAndHeldTheSameWay() throws Exception {
        BookingClient.Quote q = booking.quote(plan);
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, q.tutorId(), q.status(), q.version(), q.holdExpiresAt(), q.mode(),
                q.rank(), UUID.randomUUID(), q.sessions()));
        UUID charge = start();
        paid(charge, 1200000);
        assertEquals(1200000L, held(charge));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM outbox WHERE event_key = ? AND body LIKE '%\"kind\":\"RENEWAL\"%'").param(plan.toString())
                .query(Long.class).single());
    }

    @Test
    void unansweredRefundIsLookedUpAndLostOrderSentAgain() throws Exception {
        UUID charge = start();
        String txn = paid(charge, 1150000);
        UUID order = refundOf(txn);
        jobs.runDue();
        assertEquals("SENT", refund(txn, "status"));
        doReturn("NOT_FOUND").when(partner).lookup(order);
        jdbc.sql("UPDATE refunds SET updated_at = app_now() - interval '2 minutes' WHERE id = ?").param(order).update();
        jobs.runDue();
        assertEquals("PENDING", refund(txn, "status"));
        jobs.runDue();
        verify(partner, times(2)).refund(order, "PARTNER_MOCK", txn, 1150000L); // same id: the partner refunds once
        doReturn("OK").when(partner).lookup(order);
        jdbc.sql("UPDATE refunds SET updated_at = app_now() - interval '2 minutes' WHERE id = ?").param(order).update();
        jobs.runDue();
        assertEquals("REFUNDED", receipt(txn));
    }

    @Test
    void adminSendsUnmatchedAndRefusedMoneyBackByHand() throws Exception {
        UUID admin = UUID.randomUUID();
        String stray = "PAY" + UUID.randomUUID();
        receipts.record(new Receipts.Incoming("PARTNER_MOCK", stray, null, 70000, OffsetDateTime.now(ZoneOffset.UTC), "chuyen tien", "", "{}"));
        receipts.record(new Receipts.Incoming("PARTNER_MOCK", stray, null, 70000, OffsetDateTime.now(ZoneOffset.UTC), "chuyen tien", "", "{}"));
        String refused = paid(start(), 1150000);
        UUID first = refundOf(refused);
        refunds.answered(first, "REJECTED");
        assertEquals("REVIEW", receipt(refused));

        String waiting = "/api/v1/payments/admin/receipts/waiting";
        call(get(waiting), learner, "LEARNER").andExpect(status().isForbidden());
        call(get(waiting), UUID.randomUUID(), "SUPPORT").andExpect(status().isForbidden());
        call(get(waiting), admin, "ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.providerTxn == '" + stray + "')].reviewReason").value("NO_INVOICE"))
                .andExpect(jsonPath("$[?(@.providerTxn == '" + refused + "')].reviewReason").value("REFUND_FAILED"))
                .andExpect(jsonPath("$[?(@.providerTxn == '" + refused + "')].refundReason").value("MISMATCH"));

        for (String txn : List.of(stray, refused)) {
            UUID id = jdbc.sql("SELECT id FROM receipts WHERE provider_txn = ?").param(txn).query(UUID.class).single();
            String url = "/api/v1/payments/admin/receipts/" + id + "/refund";
            call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\" \"}"), admin, "ADMIN").andExpect(status().isBadRequest());
            call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Đã gọi ngân hàng\"}"), learner, "LEARNER").andExpect(status().isForbidden());
            call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Đã gọi ngân hàng\"}"), admin, "ADMIN").andExpect(status().isOk());
            call(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Đã gọi ngân hàng\"}"), admin, "ADMIN")
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECEIPT_NOT_WAITING"));
            assertEquals(admin.toString(), refund(txn, "requested_by::text"));
            assertEquals("Đã gọi ngân hàng", refund(txn, "note"));
            refunds.answered(refundOf(txn), "OK");
            assertEquals("REFUNDED", receipt(txn));
        }
        assertEquals(2L, jdbc.sql("SELECT count(*) FROM refunds f JOIN receipts r ON r.id = f.receipt_id WHERE r.provider_txn = ?").param(refused)
                .query(Long.class).single()); // a refused order is followed by a new one, with a new id
    }

    ResultActions refundAccount(String email, UUID id, String role) throws Exception { return refundAccount("PAYPAL", email, id, role); }

    ResultActions refundAccount(String bank, String accountNo, UUID id, String role) throws Exception {
        return call(put("/api/v1/payments/learner/refund-account").contentType(MediaType.APPLICATION_JSON)
                .content("{\"bankCode\":\"" + bank + "\",\"accountNo\":\"" + accountNo + "\",\"holder\":\"BINH\"}"), id, role);
    }

    @Test
    void refundAccountIsTheLearnersOwnAndMasked() throws Exception {
        String url = "/api/v1/payments/learner/refund-account";
        refundAccount("binh@example.com", learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYPAL_UNAVAILABLE"));
        when(paypal.configured()).thenReturn(true);
        for (String bad : List.of("", "123456789", "binh@x", "a b@example.com")) refundAccount(bad, learner, "LEARNER").andExpect(status().isBadRequest());
        for (String role : List.of("TUTOR", "ADMIN", "SUPPORT")) {
            refundAccount("binh@example.com", learner, role).andExpect(status().isForbidden());
            call(get(url), learner, role).andExpect(status().isForbidden());
        }
        refundAccount("binh@example.com", learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.account.accountNo").value("bi•••@example.com"));
        verify(notifier).send(eq(learner), eq("REFUND_ACCOUNT_CHANGED"), any(), contains("bi•••@example.com"), eq("PROFILE"), any());
        call(get(url), learner, "LEARNER").andExpect(jsonPath("$.account.accountNo").value("bi•••@example.com")).andExpect(jsonPath("$.paypal").value(true));
        call(get(url), UUID.randomUUID(), "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.account").isEmpty());
        call(delete(url), learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.account").isEmpty());
        verify(notifier, times(2)).send(eq(learner), eq("REFUND_ACCOUNT_CHANGED"), any(), any(), eq("PROFILE"), any());
    }

    /** Whoever paid, the money goes to the learner's PayPal account of when the order was written; a refused one waits for the admin. */
    @Test
    void refundGoesToTheLearnersPaypalAccount() throws Exception {
        when(paypal.configured()).thenReturn(true);
        refundAccount("wrong@example.com", learner, "LEARNER").andExpect(status().isOk());
        String txn = paid(start(), 1150000);
        UUID refused = refundOf(txn);
        refundAccount("binh@example.com", learner, "LEARNER").andExpect(status().isOk()); // only for new orders
        when(paypal.pay(any(), any(), anyLong(), any())).thenReturn(Optional.empty(), Optional.of(new PaypalClient.Order("B1", new BigDecimal("46.00"))));
        jobs.runDue();
        verify(paypal).pay(refused, "wrong@example.com", 1150000, "Lumi hoàn tiền học");
        assertEquals("REVIEW", receipt(txn));
        verify(notifier).send(eq(learner), eq("REFUND_FAILED"), any(), any(), eq("PROFILE"), any());

        UUID id = jdbc.sql("SELECT id FROM receipts WHERE provider_txn = ?").param(txn).query(UUID.class).single();
        call(post("/api/v1/payments/admin/receipts/" + id + "/refund").contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Đã sửa email\"}"), UUID.randomUUID(), "ADMIN")
                .andExpect(status().isOk());
        UUID order = refundOf(txn);
        jobs.runDue();
        verify(paypal).pay(order, "binh@example.com", 1150000, "Lumi hoàn tiền học");
        assertEquals("SENT", refund(txn, "status"));
        assertEquals("46.00", refund(txn, "usd"));
        when(paypal.answer(order, "B1")).thenReturn(new PartnerClient.CommandResult(order, "PENDING", null), new PartnerClient.CommandResult(order, "OK", "5UW6"));
        for (String expected : List.of("SENT", "DONE")) {
            jdbc.sql("UPDATE refunds SET updated_at = app_now() - interval '2 minutes' WHERE id = ?").param(order).update();
            jobs.runDue();
            assertEquals(expected, refund(txn, "status"));
        }
        assertEquals("REFUNDED", receipt(txn));
        for (UUID o : List.of(refused, order)) {
            verify(partner, times(0)).refund(eq(o), any(), any(), anyLong());
            verify(partner, times(0)).lookup(o);
        }
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.refunds[0].account").value("PayPal bi•••@example.com"));

        call(delete("/api/v1/payments/learner/refund-account"), learner, "LEARNER").andExpect(status().isOk());
        String next = paid(start(), 1150000);
        jobs.runDue();
        verify(partner).refund(refundOf(next), "PARTNER_MOCK", next, 1150000L);
    }

    /** A bank account needs no PayPal: the partner checks it, carries the order out and answers like for any refund. */
    @Test
    void refundGoesToTheLearnersBankAccount() throws Exception {
        doReturn(false).when(partner).verifyAccount(any());
        refundAccount("VCB", "123456000", learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_REJECTED"));
        refundAccount("VCB", "binh@example.com", learner, "LEARNER").andExpect(status().isBadRequest());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM learner_refund_accounts WHERE learner_id = ?").param(learner).query(Long.class).single());
        doReturn(true).when(partner).verifyAccount(any());
        doNothing().when(partner).refundTo(any(), any(), any(), any(), anyLong());
        refundAccount("VCB", "123456789", learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.account.bankCode").value("VCB"))
                .andExpect(jsonPath("$.account.accountNo").value("•••• 6789"));
        verify(notifier).send(eq(learner), eq("REFUND_ACCOUNT_CHANGED"), any(), contains("VCB •••• 6789"), eq("PROFILE"), any());

        String txn = paid(start(), 1150000);
        UUID order = refundOf(txn);
        jobs.runDue();
        verify(partner).refundTo(new PartnerClient.Account("VCB", "123456789", "BINH"), order, "PARTNER_MOCK", txn, 1150000L);
        verify(partner, times(0)).refund(eq(order), any(), any(), anyLong());
        verify(paypal, times(0)).pay(eq(order), any(), anyLong(), any());
        assertEquals("SENT", refund(txn, "status"));
        refunds.answered(order, "OK");
        assertEquals("REFUNDED", receipt(txn));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.refunds[0].account").value("VCB •••• 6789"));
    }

    @Test
    void demoAccountsStartWithPaypal() {
        String ours = "SELECT string_agg(bank_code || ' ' || account_no || ' ' || holder, ',' ORDER BY learner_id) FROM learner_refund_accounts WHERE learner_id::text LIKE '00000000-0000-0000-0000-%'";
        DemoPaypalAccounts demo = new DemoPaypalAccounts(jdbc, paypal, "demo@example.com");
        demo.reset(); // no PayPal keys
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM tutor_payout_accounts").query(Long.class).single());
        when(paypal.configured()).thenReturn(true);
        jdbc.sql("INSERT INTO learner_refund_accounts VALUES ('00000000-0000-0000-0000-000000000004', '123456789', app_now(), 'VCB', 'BINH')").update();
        demo.reset();
        demo.reset();
        assertEquals("VCB 123456789 BINH,PAYPAL demo@example.com Hoc sinh Demo 2", jdbc.sql(ours).query(String.class).single());
        assertEquals(57L, jdbc.sql("SELECT count(*) FROM tutor_payout_accounts WHERE account_no = 'demo@example.com'").query(Long.class).single());
        assertEquals("Gia su Demo 57", jdbc.sql("SELECT holder FROM tutor_payout_accounts WHERE tutor_id = '00000000-0000-0000-0000-000000000157'").query(String.class).single());
    }

    @Test
    void ledgerCannotBeRewritten() throws Exception {
        paid(start(), 1200000);
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.sql("UPDATE ledger_entries SET amount = 1").update());
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.sql("DELETE FROM ledger_entries").update());
    }

    /** A payment report committing while the learner clicks again must not leave that request looking unpaid (no second QR). */
    @Test
    void clickDuringAPaymentReportWaitsForIt() throws Exception {
        UUID charge = start();
        java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
        Thread report = new Thread(() -> tx.executeWithoutResult(s -> {
            paid(charge, 1200000);
            locked.countDown();
            try { Thread.sleep(700); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }));
        report.start();
        locked.await();
        call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_PAID"));
        report.join();
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM charges WHERE plan_id = ?").param(plan).query(Long.class).single());
    }

    @Test
    void refusedRefundIsNotLookedUpForever() throws Exception {
        String txn = paid(start(), 1150000);
        jobs.runDue();
        UUID order = refundOf(txn);
        refunds.answered(order, "REJECTED");
        jdbc.sql("UPDATE refunds SET updated_at = app_now() - interval '2 minutes' WHERE id = ?").param(order).update();
        jobs.runDue();
        verify(partner, times(0)).lookup(order); // no endless lookups of a settled answer
    }

    /** The demo clock stops at the one-minute lookup instead of jumping past it. */
    @Test
    void lookupMinuteIsADemoClockStop() throws Exception {
        // Other tests' open requests and orders must not be due first.
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE status = 'PENDING'").update();
        jdbc.sql("SELECT id FROM refunds WHERE status IN ('PENDING', 'SENT')").query(UUID.class).list().forEach(id -> refunds.answered(id, "OK"));
        UUID charge = start();
        String txn = paid(charge, 1150000);
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE id = ?").param(charge).update();
        jobs.runDue();
        OffsetDateTime lookup = jdbc.sql("SELECT updated_at + interval '1 minute' FROM refunds WHERE id = ?").param(refundOf(txn))
                .query(OffsetDateTime.class).single();
        assertEquals(lookup.toInstant(), jobs.nextDue().orElseThrow());
    }

    @Test
    void webhookNeedsTheSignature() throws Exception {
        UUID charge = start();
        String body = """
                {"type":"PAYMENT","chargeId":"%s","providerRef":"PAY12345678","status":"PAID","paidAmount":1200000,"paidAt":"%s"}"""
                .formatted(charge, OffsetDateTime.now(ZoneOffset.UTC).toInstant());
        mvc.perform(post("/api/v1/payments/webhooks/partner").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Partner-Signature", "00")).andExpect(status().isUnauthorized());
        assertEquals("PENDING", state(charge));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("hook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        mvc.perform(post("/api/v1/payments/webhooks/partner").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Partner-Signature", signature)).andExpect(status().isOk());
        assertEquals("PAID", state(charge));
    }

    /** A declined card on the checkout page (TASK 7): signed failure with its reason, nothing credited, and "Thử lại" opens a new invoice. */
    @Test
    void declinedCardFailsWithItsReasonAndCreditsNothing() throws Exception {
        UUID charge = start();
        String body = """
                {"type":"PAYMENT","chargeId":"%s","providerRef":"FAIL12345678","status":"FAILED","paidAmount":null,"paidAt":null,"reason":"CARD_LOCKED"}"""
                .formatted(charge);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("hook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mvc.perform(post("/api/v1/payments/webhooks/partner").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Partner-Signature", HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8))))).andExpect(status().isOk());
        assertEquals("FAILED", state(charge));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM receipts WHERE charge_id = ?").param(charge).query(Long.class).single());
        assertEquals(0L, held(charge));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.failReason").value("CARD_LOCKED"));
        UUID next = start();
        org.junit.jupiter.api.Assertions.assertNotEquals(charge, next);
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.failReason").doesNotExist());
        verify(partner).createCharge(eq(next), eq(1200000L), any(), any(), eq(jdbc.sql("SELECT code FROM charges WHERE id = ?").param(next).query(String.class).single()));
    }

    /** Without its settings SePay cannot be chosen, and nothing is accepted in its name. */
    @Test
    void sepayIsOffWithoutSettings() throws Exception {
        call(get("/api/v1/payments/plans/" + plan + "/quote"), learner, "LEARNER").andExpect(jsonPath("$.sepay").value("OFF"));
        call(post("/api/v1/payments/plans/" + plan + "/charges").contentType(MediaType.APPLICATION_JSON).content("{\"provider\":\"SEPAY_SANDBOX\"}"), learner, "LEARNER")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEPAY_UNAVAILABLE"));
        mvc.perform(post("/api/v1/payments/webhooks/sepay").contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("X-SePay-Signature", "sha256=00").header("X-SePay-Timestamp", String.valueOf(System.currentTimeMillis() / 1000))).andExpect(status().isUnauthorized());
    }

    @Test
    void rankPricesAreForServicesOnly() throws Exception {
        String path = "/api/v1/payments/internal/rank-prices";
        call(get(path), learner, "LEARNER").andExpect(status().isForbidden());
        call(get(path), UUID.randomUUID(), "SERVICE").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[?(@.rank == 2 && @.mode == 'ONLINE')].perSession").value(300000));
    }
}
