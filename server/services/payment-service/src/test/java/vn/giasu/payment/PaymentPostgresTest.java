package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
import vn.giasu.payment.charges.Charges;
import vn.giasu.payment.charges.PaymentJobs;
import vn.giasu.payment.partner.PartnerClient;

/** Charge per session, idempotent request, the partner's reports, hold, refund reasons and booking's answer. Skipped without Docker. */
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
    @Autowired Charges charges;
    @Autowired PaymentJobs jobs;
    @Autowired ProcessedEvents processed;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @MockitoBean BookingClient booking;
    @MockitoSpyBean PartnerClient partner;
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
        doReturn("http://partner/pay/x").when(partner).createCharge(any(), anyLong(), any(), any());
        doNothing().when(partner).command(any(), any(), any(), anyLong());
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

    void paid(UUID charge, long amount, OffsetDateTime paidAt) {
        charges.onPayment(new PartnerClient.PaymentReport(charge, "PAY" + charge.toString().substring(0, 8), "PAID", amount, paidAt), "{}");
    }

    UUID command(UUID charge, String column) {
        return jdbc.sql("SELECT " + column + " FROM charges WHERE id = ?").param(charge).query(UUID.class).single();
    }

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
        verify(partner, times(1)).createCharge(eq(charge), eq(1200000L), any(), eq("http://localhost:3000/learner/plans/" + plan + "/payment"));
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

    @Test
    void paidInTimeIsHeldThenReportedToBooking() throws Exception {
        UUID charge = start();
        OffsetDateTime expires = jdbc.sql("SELECT expires_at FROM charges WHERE id = ?").param(charge).query(OffsetDateTime.class).single();
        // Paid one minute before the deadline, report arrives after it (and after the request expired): still in time.
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE id = ?").param(charge).update();
        paid(charge, 1200000, expires.minusMinutes(1));
        paid(charge, 1200000, expires.minusMinutes(1)); // same providerRef again: ignored
        assertEquals("PAID_AWAITING_HOLD", state(charge));
        call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_PAID"));

        jobs.runDue();
        UUID hold = command(charge, "hold_command_id");
        verify(partner).command(hold, "HOLD", charge, 1200000L);
        charges.onCommand(hold, "OK", "{}");
        charges.onCommand(hold, "OK", "{}");
        assertEquals("HELD", state(charge));
        assertEquals(1L, outbox("PaymentSucceeded", charge));

        charges.onBookingEvent(processed.parse("""
                {"eventId":"%s","type":"PlanConfirmed","payload":{"planId":"%s","chargeId":"%s"}}""".formatted(UUID.randomUUID(), plan, charge)));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.status").value("HELD")).andExpect(jsonPath("$.payUrl").doesNotExist())
                .andExpect(jsonPath("$.planConfirmedAt").exists());
    }

    /** Booking never answered (event lost or skipped): the same event goes out again, until the answer arrives. */
    @Test
    void unansweredPaymentIsReportedToBookingAgain() throws Exception {
        UUID charge = start();
        paid(charge, 1200000, OffsetDateTime.now(ZoneOffset.UTC));
        charges.onCommand(command(charge, "hold_command_id"), "OK", "{}");
        String unsent = "SELECT count(*) FROM outbox WHERE sent_at IS NULL AND event_key = ? AND body LIKE '%PaymentSucceeded%'";
        jdbc.sql("UPDATE outbox SET sent_at = now() - interval '9 minutes' WHERE event_key = ?").param(plan.toString()).update();
        jobs.runDue();
        assertEquals(0L, jdbc.sql(unsent).param(plan.toString()).query(Long.class).single()); // still time to answer
        jdbc.sql("UPDATE outbox SET sent_at = now() - interval '11 minutes' WHERE event_key = ?").param(plan.toString()).update();
        jobs.runDue();
        assertEquals(1L, jdbc.sql(unsent).param(plan.toString()).query(Long.class).single());
        assertEquals(1L, outbox("PaymentSucceeded", charge)); // the same event, not a second one

        charges.onBookingEvent(processed.parse("""
                {"eventId":"%s","type":"PlanConfirmed","payload":{"planId":"%s","chargeId":"%s"}}""".formatted(UUID.randomUUID(), plan, charge)));
        jdbc.sql("UPDATE outbox SET sent_at = now() - interval '11 minutes' WHERE event_key = ?").param(plan.toString()).update();
        jobs.runDue();
        assertEquals(0L, jdbc.sql(unsent).param(plan.toString()).query(Long.class).single());
    }

    @Test
    void lateWrongAmountAndExpiredPlanAreRefundedOnce() throws Exception {
        UUID late = start();
        OffsetDateTime expires = jdbc.sql("SELECT expires_at FROM charges WHERE id = ?").param(late).query(OffsetDateTime.class).single();
        paid(late, 1200000, expires.plusSeconds(30));
        assertEquals("REFUNDING", state(late));
        assertEquals("LATE", jdbc.sql("SELECT refund_reason FROM charges WHERE id = ?").param(late).query(String.class).single());
        jobs.runDue();
        UUID refund = command(late, "refund_command_id");
        verify(partner).command(refund, "REFUND_CHARGE", late, 1200000L);
        charges.onCommand(refund, "OK", "{}");
        assertEquals("REFUNDED", state(late));
        assertEquals(1L, outbox("PaymentRefunded", late));

        UUID under = start();
        paid(under, 1150000, OffsetDateTime.now(ZoneOffset.UTC));
        assertEquals("MISMATCH", jdbc.sql("SELECT refund_reason FROM charges WHERE id = ?").param(under).query(String.class).single());
        jobs.runDue();
        verify(partner).command(command(under, "refund_command_id"), "REFUND_CHARGE", under, 1150000L); // what was received

        UUID held = start();
        paid(held, 1200000, OffsetDateTime.now(ZoneOffset.UTC));
        charges.onCommand(command(held, "hold_command_id"), "OK", "{}");
        String failed = """
                {"eventId":"%s","type":"PlanConfirmFailed","payload":{"planId":"%s","chargeId":"%s","reason":"HOLD_EXPIRED"}}"""
                .formatted(UUID.randomUUID(), plan, held);
        charges.onBookingEvent(processed.parse(failed));
        charges.onBookingEvent(processed.parse(failed));
        assertEquals("PLAN_EXPIRED", jdbc.sql("SELECT refund_reason FROM charges WHERE id = ?").param(held).query(String.class).single());
    }

    @Test
    void unansweredHoldIsLookedUpAndRejectedHoldRefunded() throws Exception {
        UUID charge = start();
        paid(charge, 1200000, OffsetDateTime.now(ZoneOffset.UTC));
        jobs.runDue();
        jdbc.sql("UPDATE charges SET hold_sent_at = app_now() - interval '11 minutes' WHERE id = ?").param(charge).update();
        jobs.runDue();
        assertEquals("HOLD_UNKNOWN", state(charge));
        doReturn("REJECTED").when(partner).lookup(command(charge, "hold_command_id"));
        jdbc.sql("UPDATE charges SET updated_at = app_now() - interval '2 minutes' WHERE id = ?").param(charge).update();
        jobs.runDue();
        assertEquals("REFUNDING", state(charge));
        assertEquals("HOLD_FAILED", jdbc.sql("SELECT refund_reason FROM charges WHERE id = ?").param(charge).query(String.class).single());
    }

    /** A payment report committing while the learner clicks again must not leave that request looking unpaid (no second QR). */
    @Test
    void clickDuringAPaymentReportWaitsForIt() throws Exception {
        UUID charge = start();
        java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
        Thread report = new Thread(() -> tx.executeWithoutResult(s -> {
            jdbc.sql("UPDATE charges SET status = 'PAID_AWAITING_HOLD', hold_command_id = ?, paid_amount = amount, paid_at = app_now(), hold_sent_at = app_now() WHERE id = ?").params(UUID.randomUUID(), charge).update();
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
    void refusedRefundStopsForReconciliation() throws Exception {
        UUID charge = start();
        paid(charge, 1150000, OffsetDateTime.now(ZoneOffset.UTC));
        jobs.runDue();
        UUID refund = command(charge, "refund_command_id");
        charges.onCommand(refund, "REJECTED", "{}");
        assertEquals("REFUND_FAILED", state(charge));
        jdbc.sql("UPDATE charges SET updated_at = app_now() - interval '2 minutes' WHERE id = ?").param(charge).update();
        jobs.runDue();
        verify(partner, times(0)).lookup(refund); // no endless lookups of a settled answer
    }

    /** The demo clock stops at the one-minute lookup instead of jumping past it. */
    @Test
    void lookupMinuteIsADemoClockStop() throws Exception {
        UUID charge = start();
        paid(charge, 1200000, OffsetDateTime.now(ZoneOffset.UTC));
        jobs.runDue();
        // Other tests' charges must not be due first.
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE status IN ('PENDING', 'PAID_AWAITING_HOLD', 'HOLD_UNKNOWN') AND id <> ?").param(charge).update();
        jdbc.sql("UPDATE charges SET status = 'REFUNDED' WHERE status = 'REFUNDING'").update();
        jdbc.sql("UPDATE charges SET status = 'HOLD_UNKNOWN', updated_at = app_now() WHERE id = ?").param(charge).update();
        OffsetDateTime lookup = jdbc.sql("SELECT updated_at + interval '1 minute' FROM charges WHERE id = ?").param(charge)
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
        assertEquals("PAID_AWAITING_HOLD", state(charge));
        assertNotNull(command(charge, "hold_command_id"));
    }
}
