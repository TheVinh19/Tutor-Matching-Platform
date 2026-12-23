package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.payment.charges.PaymentJobs;
import vn.giasu.payment.partner.PartnerClient;

/** SePay Sandbox as the second way to pay: signed webhook, invoice code in the content, lookup, and the demo clock. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("demo")
@DirtiesContext
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false",
        "payment.sepay.webhook-secret=sepay-secret", "payment.sepay.bank=ACB", "payment.sepay.account-number=0000000001",
        "payment.sepay.account-name=LUMI", "payment.sepay.api-token=token"})
class SepayPostgresTest {
    private static final DateTimeFormatter SEPAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final AtomicLong IDS = new AtomicLong(92704);
    /** What SePay's transaction API answers. */
    private static volatile String listed = "[]";
    private static final HttpServer SEPAY = sepay();

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void api(DynamicPropertyRegistry r) {
        r.add("payment.sepay.api-url", () -> "http://localhost:" + SEPAY.getAddress().getPort() + "/v2");
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired PaymentJobs jobs;
    @MockitoBean BookingClient booking;
    @MockitoBean Notifier notifier;
    @MockitoSpyBean PartnerClient partner;
    MockMvc mvc;

    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();

    private static HttpServer sepay() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            s.createContext("/v2/transactions", e -> {
                boolean ok = "Bearer token".equals(e.getRequestHeaders().getFirst("Authorization"));
                byte[] body = ("{\"status\":\"success\",\"data\":" + listed + "}").getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(ok ? 200 : 401, body.length);
                e.getResponseBody().write(body);
                e.close();
            });
            s.start();
            return s;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        OffsetDateTime first = OffsetDateTime.now(ZoneOffset.UTC).plusDays(3);
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, UUID.randomUUID(), "PROPOSED", "v1",
                OffsetDateTime.now(ZoneOffset.UTC).plusHours(20), "ONLINE", 1, null,
                List.of(new BookingClient.QuoteSession(UUID.randomUUID(), first), new BookingClient.QuoteSession(UUID.randomUUID(), first.plusDays(7)))));
        doReturn("http://partner/pay/x").when(partner).createCharge(any(), anyLong(), any(), any(), any());
        doNothing().when(partner).refund(any(), any(), any(), anyLong());
        doNothing().when(partner).reset();
        doNothing().when(partner).setShift(anyLong());
        listed = "[]";
    }

    /** Every đồng received is held, being refunded, refunded or waiting for an admin; the clock is real again for the next test. */
    @AfterEach
    void everyDongIsAccountedFor() {
        assertEquals(sum("SELECT coalesce(sum(amount), 0) FROM receipts"), sum("""
                SELECT (SELECT coalesce(sum(amount), 0) FROM session_funds WHERE status = 'HELD')
                     + (SELECT coalesce(sum(amount), 0) FROM refunds WHERE status <> 'FAILED')
                     + (SELECT coalesce(sum(amount), 0) FROM receipts WHERE status = 'REVIEW')"""));
        assertEquals(sum("SELECT coalesce(sum(amount), 0) FROM receipts"), sum("SELECT coalesce(sum(amount), 0) FROM ledger_entries WHERE from_state = 'EXTERNAL'"));
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE status = 'PENDING'").update();
        jdbc.sql("UPDATE demo_clock SET sepay_blocked_until = NULL").update();
    }

    long sum(String sql) { return jdbc.sql(sql).query(Long.class).single(); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    ResultActions choose(String provider) throws Exception {
        return call(post("/api/v1/payments/plans/" + plan + "/charges").contentType(MediaType.APPLICATION_JSON)
                .content("{\"provider\":\"" + provider + "\"}"), learner, "LEARNER");
    }

    /** New SePay invoice; returns its code, which is also the transfer content. */
    String invoice() throws Exception {
        return JsonPath.read(choose("SEPAY_SANDBOX").andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.code");
    }

    String state(String code) { return jdbc.sql("SELECT status FROM charges WHERE code = ?").param(code).query(String.class).single(); }

    static String body(long id, String content, long amount, OffsetDateTime at, String reference) {
        return """
                {"id":%d,"gateway":"ACB","transactionDate":"%s","accountNumber":"0000000001","subAccount":"","code":null,"content":"%s",
                 "transferType":"in","description":"NGUYEN VAN A chuyển tiền","transferAmount":%d,"accumulated":0,"referenceCode":"%s"}"""
                .formatted(id, SEPAY_TIME.format(at), content, amount, reference);
    }

    ResultActions webhook(String body, long timestamp, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        return mvc.perform(post("/api/v1/payments/webhooks/sepay").contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8))
                .header("X-SePay-Signature", signature).header("X-SePay-Timestamp", String.valueOf(timestamp)));
    }

    void webhook(String body) throws Exception {
        webhook(body, System.currentTimeMillis() / 1000, "sepay-secret").andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
    }

    static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }

    /** Transfers now with a new SePay id; returns the id. */
    long transfer(String content, long amount) throws Exception {
        long id = IDS.incrementAndGet();
        webhook(body(id, content, amount, now(), "FT" + id));
        return id;
    }

    String receipt(long id) {
        return jdbc.sql("SELECT status || coalesce(' ' || (SELECT max(reason) FROM refunds f WHERE f.receipt_id = r.id), '') FROM receipts r WHERE provider = 'SEPAY_SANDBOX' AND provider_txn = ?")
                .param(String.valueOf(id)).query(String.class).single();
    }

    @Test
    void transferWithTheInvoiceCodePaysOnce() throws Exception {
        call(get("/api/v1/payments/plans/" + plan + "/quote"), learner, "LEARNER").andExpect(jsonPath("$.sepay").value("READY"));
        String code = invoice();
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.provider").value("SEPAY_SANDBOX")).andExpect(jsonPath("$.payUrl").doesNotExist())
                .andExpect(jsonPath("$.transfer.bank").value("ACB")).andExpect(jsonPath("$.transfer.accountNumber").value("0000000001"))
                .andExpect(jsonPath("$.transfer.content").value(code))
                .andExpect(jsonPath("$.transfer.qrUrl").value("https://vietqr.app/img?acc=0000000001&bank=ACB&amount=400000&des=" + code + "&template=compact"));
        verify(partner, never()).createCharge(any(), anyLong(), any(), any(), any());
        assertEquals(code, invoice()); // clicking again keeps the same invoice

        long id = IDS.incrementAndGet();
        String body = body(id, "MBVCB.123 " + code.toLowerCase() + " chuyen tien", 400000, now(), ""); // the bank adds text of its own
        webhook(body);
        webhook(body); // SePay sends the same transaction again
        assertEquals("PAID", state(code));
        assertEquals("ALLOCATED", receipt(id));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM outbox WHERE event_key = ? AND body LIKE '%PaymentSucceeded%'").param(plan.toString()).query(Long.class).single());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.heldAmount").value(400000)).andExpect(jsonPath("$.transfer").doesNotExist());
    }

    @Test
    void twoTransfersAtTheSameMomentPayOnce() throws Exception {
        String code = invoice();
        List<CompletableFuture<Long>> both = List.of(code, code).stream().map(c -> CompletableFuture.supplyAsync(() -> {
            try { return transfer(c, 400000); } catch (Exception e) { throw new IllegalStateException(e); }
        })).toList();
        assertEquals(List.of("ALLOCATED", "REFUNDING DUPLICATE"), both.stream().map(f -> receipt(f.join())).sorted().toList());
        assertEquals("PAID", state(code));
    }

    @Test
    void wrongAmountGoesBackAndTheSameInvoiceCanStillBePaid() throws Exception {
        String code = invoice();
        long wrong = transfer(code, 350000);
        assertEquals("REFUNDING MISMATCH", receipt(wrong));
        assertEquals("PENDING", state(code));
        long rest = transfer(code, 50000); // not added up
        assertEquals("REFUNDING MISMATCH", receipt(rest));
        long right = transfer(code, 400000);
        assertEquals("ALLOCATED", receipt(right));
        assertEquals("PAID", state(code));
        jdbc.sql("UPDATE charges SET plan_confirmed_at = app_now() WHERE code = ?").param(code).update();
        long again = transfer(code, 400000); // scanned again after the schedule was confirmed
        assertEquals("REFUNDING DUPLICATE", receipt(again));
        jobs.runDue();
        verify(partner).refund(any(), eq("SEPAY_SANDBOX"), eq(String.valueOf(wrong)), eq(350000L));
        verify(partner).refund(any(), eq("SEPAY_SANDBOX"), eq(String.valueOf(again)), eq(400000L));
    }

    @Test
    void transferWithoutAKnownCodeWaitsForAnAdmin() throws Exception {
        String code = invoice();
        assertEquals("REVIEW", receipt(transfer("chuyen tien hoc", 400000)));
        assertEquals("REVIEW", receipt(transfer("LUMI0000000000", 400000)));
        assertEquals("REVIEW", receipt(transfer(code + " LUMI0000000000", 400000))); // two codes: nobody guesses which one is meant
        assertEquals("PENDING", state(code));
        String mock = JsonPath.read(choose("PARTNER_MOCK").andReturn().getResponse().getContentAsString(), "$.code");
        assertEquals("REVIEW", receipt(transfer(mock, 400000))); // that invoice is paid on the partner's page
        assertEquals("PENDING", state(mock));
    }

    @Test
    void moneyOutAndOtherAccountsAreAcknowledgedAndIgnored() throws Exception {
        String code = invoice();
        long before = sum("SELECT count(*) FROM receipts");
        webhook(body(IDS.incrementAndGet(), code, 400000, now(), "").replace("\"in\"", "\"out\""));
        webhook(body(IDS.incrementAndGet(), code, 400000, now(), "").replace("0000000001", "0000000002"));
        assertEquals(before, sum("SELECT count(*) FROM receipts"));
        assertEquals("PENDING", state(code));
    }

    @Test
    void deadlineIsJudgedByTheTransferTime() throws Exception {
        String code = invoice();
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', expires_at = app_now() - interval '1 minute' WHERE code = ?").param(code).update();
        long late = transfer(code, 400000);
        assertEquals("REFUNDING LATE", receipt(late));
        long inTime = IDS.incrementAndGet();
        webhook(body(inTime, code, 400000, now().minusMinutes(2), "")); // webhook arrives after the deadline, the transfer did not
        assertEquals("ALLOCATED", receipt(inTime));
    }

    @Test
    void webhookNeedsAFreshSignature() throws Exception {
        String code = invoice();
        long seconds = System.currentTimeMillis() / 1000;
        String body = body(IDS.incrementAndGet(), code, 400000, now(), "");
        webhook(body, seconds, "other-secret").andExpect(status().isUnauthorized());
        webhook(body, seconds - 301, "sepay-secret").andExpect(status().isUnauthorized());
        webhook(body, seconds + 301, "sepay-secret").andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/webhooks/sepay").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        webhook("{\"id\":1}", seconds, "sepay-secret").andExpect(status().isBadRequest());
        assertEquals("PENDING", state(code));
    }

    @Test
    void choosingTheOtherChannelClosesTheOldInvoice() throws Exception {
        String sepay = invoice();
        String mock = JsonPath.read(choose("PARTNER_MOCK").andExpect(status().isOk()).andExpect(jsonPath("$.payUrl").value("http://partner/pay/x"))
                .andReturn().getResponse().getContentAsString(), "$.code");
        assertEquals("EXPIRED", state(sepay));
        assertEquals("PENDING", state(mock));
        long after = IDS.incrementAndGet();
        webhook(body(after, sepay, 400000, now().plusSeconds(2), ""));
        assertEquals("REFUNDING LATE", receipt(after));
        choose("VNPAY").andExpect(status().isBadRequest());
    }

    /** Paid just before switching, reported just after: the learner sees the paid invoice, not the new one asking for money again. */
    @Test
    void paidInvoiceIsShownBeforeANewerOpenOne() throws Exception {
        String sepay = invoice();
        OffsetDateTime at = now();
        choose("PARTNER_MOCK").andExpect(status().isOk());
        webhook(body(IDS.incrementAndGet(), sepay, 400000, at, ""));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER")
                .andExpect(jsonPath("$.code").value(sepay)).andExpect(jsonPath("$.status").value("PAID"));
    }

    /** SePay runs on real time: no jump while an invoice is open, no new invoice from the question until real time is back. */
    @Test
    void demoClockAndSepayDoNotMix() throws Exception {
        String prepare = "/api/v1/payments/internal/demo/clock/prepare";
        UUID identity = UUID.randomUUID();
        String code = invoice();
        call(post(prepare), learner, "LEARNER").andExpect(status().isForbidden());
        call(post(prepare), identity, "SERVICE").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEPAY_PENDING"));
        jdbc.sql("UPDATE charges SET expires_at = app_now() WHERE code = ?").param(code).update();
        call(post(prepare), identity, "SERVICE").andExpect(status().isNoContent());
        choose("SEPAY_SANDBOX").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEPAY_UNAVAILABLE"));

        call(put("/api/v1/payments/internal/demo/clock").contentType(MediaType.APPLICATION_JSON).content("{\"shiftMillis\":3600000}"), identity, "SERVICE")
                .andExpect(status().isOk());
        call(get("/api/v1/payments/plans/" + plan + "/quote"), learner, "LEARNER").andExpect(jsonPath("$.sepay").value("CLOCK_AHEAD"));
        choose("SEPAY_SANDBOX").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEPAY_UNAVAILABLE"));
        choose("PARTNER_MOCK").andExpect(status().isOk());

        call(post("/api/v1/payments/internal/demo/reset"), identity, "SERVICE").andExpect(status().isOk());
        assertEquals("REVIEW", receipt(transfer(code, 400000))); // webhook of an invoice the reset deleted
        assertEquals("PENDING", state(invoice())); // real time again
    }

    @Test
    void lostWebhookIsRecoveredByAskingSepay() throws Exception {
        String code = invoice();
        UUID charge = jdbc.sql("SELECT id FROM charges WHERE code = ?").param(code).query(UUID.class).single();
        OffsetDateTime at = now();
        long id = IDS.incrementAndGet();
        // Without a bank reference the webhook of the same transfer could not be recognised later, so it is left to the webhook.
        listed = "[" + item(code, 400000, at, "") + "," + item("other", 1000, at, "FT-other") + "]";
        check(charge);
        assertEquals("PENDING", state(code));
        listed = "[" + item(code, 400000, at, "FT" + id) + "]";
        check(charge);
        assertEquals("PAID", state(code));
        check(charge);
        webhook(body(id, code, 400000, at, "FT" + id)); // the webhook after all: same transfer under SePay's other id
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM receipts WHERE charge_id = ?").param(charge).query(Long.class).single());
    }

    /** Paid, then the same QR paid again and that webhook lost: asking SePay takes it in, and it goes back as a duplicate. */
    @Test
    void secondTransferToAPaidInvoiceIsFoundByAsking() throws Exception {
        String code = invoice();
        UUID charge = jdbc.sql("SELECT id FROM charges WHERE code = ?").param(code).query(UUID.class).single();
        OffsetDateTime at = now();
        long first = IDS.incrementAndGet();
        webhook(body(first, code, 400000, at, "FT" + first));
        assertEquals("PAID", state(code));
        listed = "[" + item(code, 400000, at, "FT" + first) + "," + item(code, 400000, at.plusMinutes(1), "FT-second") + "]";
        check(charge);
        assertEquals(List.of("ALLOCATED", "REFUNDING DUPLICATE"), jdbc.sql("""
                SELECT r.status || coalesce(' ' || f.reason, '') FROM receipts r LEFT JOIN refunds f ON f.receipt_id = r.id
                WHERE r.charge_id = ? ORDER BY r.paid_at""").param(charge).query(String.class).list());
    }

    @Test
    void askingSepayAfterTheWebhookAddsNothing() throws Exception {
        String code = invoice();
        UUID charge = jdbc.sql("SELECT id FROM charges WHERE code = ?").param(code).query(UUID.class).single();
        OffsetDateTime at = now();
        long id = IDS.incrementAndGet();
        webhook(body(id, code, 350000, at, "FT" + id));
        listed = "[" + item(code, 350000, at, "FT" + id) + "]";
        check(charge);
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM receipts WHERE charge_id = ?").param(charge).query(Long.class).single());
    }

    void check(UUID charge) throws Exception {
        call(post("/api/v1/payments/charges/" + charge + "/check"), learner, "LEARNER").andExpect(status().isOk());
    }

    static String item(String content, long amount, OffsetDateTime at, String reference) {
        return """
                {"id":"%s","transaction_date":"%s","account_number":"0000000001","va":null,"transfer_type":"in","amount_in":%d,"amount_out":0,
                 "transaction_content":"%s","reference_number":"%s","code":null}""".formatted(UUID.randomUUID(), SEPAY_TIME.format(at), amount, content, reference);
    }
}
