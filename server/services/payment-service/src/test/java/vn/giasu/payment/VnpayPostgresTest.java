package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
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
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.payment.charges.Charges;
import vn.giasu.payment.charges.PaymentJobs;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.reconciliation.Reconciliation;

/** VNPAY Sandbox: the signed IPN, the lookup (querydr) served over HTTP, the demo clock and the daily comparison. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("demo")
@DirtiesContext
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false",
        "payment.vnpay.tmn-code=TESTCODE", "payment.vnpay.hash-secret=vnpay-secret"})
class VnpayPostgresTest {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final AtomicLong IDS = new AtomicLong(14226112);
    /** What the lookup answers. */
    private static volatile String found;
    private static volatile String asked;
    private static final HttpServer VNPAY = vnpay();

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void api(DynamicPropertyRegistry r) { r.add("payment.vnpay.api-url", () -> "http://localhost:" + VNPAY.getAddress().getPort() + "/api"); }

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired PaymentJobs jobs;
    @Autowired Charges charges;
    @Autowired TransactionTemplate tx;
    @Autowired Reconciliation reconciliation;
    @MockitoBean BookingClient booking;
    @MockitoBean Notifier notifier;
    @MockitoSpyBean PartnerClient partner;
    MockMvc mvc;

    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();

    private static HttpServer vnpay() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            s.createContext("/api", e -> {
                asked = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                byte[] body = found.getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(200, body.length);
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
        OffsetDateTime first = now().plusDays(3);
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, UUID.randomUUID(), "PROPOSED", "v1", now().plusHours(20), "ONLINE", 1, null,
                List.of(new BookingClient.QuoteSession(UUID.randomUUID(), first), new BookingClient.QuoteSession(UUID.randomUUID(), first.plusDays(7)))));
        doNothing().when(partner).refund(any(), any(), any(), anyLong());
        doNothing().when(partner).reset();
        doNothing().when(partner).setShift(anyLong());
        doReturn(List.of()).when(partner).statement(any(), any());
        found = "{\"vnp_ResponseCode\":\"91\",\"vnp_Message\":\"Not found\"}";
    }

    @AfterEach
    void booksBalance() {
        Books.check(jdbc);
        jdbc.sql("UPDATE charges SET status = 'EXPIRED' WHERE status = 'PENDING'").update();
        jdbc.sql("UPDATE demo_clock SET sepay_blocked_until = NULL").update();
    }

    static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }

    static String sign(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.contentType(MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    ResultActions choose() throws Exception {
        return call(post("/api/v1/payments/plans/" + plan + "/charges").content("{\"provider\":\"VNPAY_SANDBOX\"}"), learner, "LEARNER");
    }

    String invoice() throws Exception {
        return JsonPath.read(choose().andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.code");
    }

    static Map<String, String> report(String code, long amount, String result, long txn, OffsetDateTime at) {
        return new TreeMap<>(Map.of("vnp_Amount", String.valueOf(amount * 100), "vnp_BankCode", "NCB", "vnp_CardType", "ATM", "vnp_OrderInfo", "Thanh toan hoa don " + code,
                "vnp_PayDate", TIME.format(at), "vnp_ResponseCode", result, "vnp_TmnCode", "TESTCODE", "vnp_TransactionNo", String.valueOf(txn),
                "vnp_TransactionStatus", "00".equals(result) ? "00" : "02", "vnp_TxnRef", code));
    }

    /** Sends the IPN as VNPAY does, without a login; returns RspCode. */
    String ipn(Map<String, String> report, String secret) throws Exception {
        String data = report.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        MockHttpServletRequestBuilder req = get("/api/v1/payments/webhooks/vnpay").param("vnp_SecureHash", sign(data, secret));
        report.forEach(req::param);
        return JsonPath.read(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.RspCode");
    }

    String ipn(String code, long amount, String result, long txn, OffsetDateTime at) throws Exception { return ipn(report(code, amount, result, txn, at), "vnpay-secret"); }

    static String lookup(String code, long amount, String status, long txn, OffsetDateTime at, String secret) {
        List<String> values = List.of("R1", "querydr", "00", "OK", "TESTCODE", code, String.valueOf(amount * 100), "NCB", TIME.format(at), String.valueOf(txn), "01", status,
                "Thanh toan", "", "");
        List<String> names = List.of("ResponseId", "Command", "ResponseCode", "Message", "TmnCode", "TxnRef", "Amount", "BankCode", "PayDate", "TransactionNo",
                "TransactionType", "TransactionStatus", "OrderInfo");
        return Stream.iterate(0, i -> i < names.size(), i -> i + 1).map(i -> "\"vnp_" + names.get(i) + "\":\"" + values.get(i) + "\"").collect(Collectors.joining(","))
                .transform(s -> "{" + s + ",\"vnp_SecureHash\":\"" + sign(String.join("|", values), secret) + "\"}");
    }

    ResultActions check(String code) throws Exception { return call(post("/api/v1/payments/charges/" + id(code) + "/check"), learner, "LEARNER"); }

    UUID id(String code) { return jdbc.sql("SELECT id FROM charges WHERE code = ?").param(code).query(UUID.class).single(); }

    String state(String code) { return jdbc.sql("SELECT status || coalesce(' ' || fail_reason, '') FROM charges WHERE code = ?").param(code).query(String.class).single(); }

    List<String> receipts(String code) {
        return jdbc.sql("""
                SELECT r.provider_txn || ' ' || r.status || coalesce(' ' || f.reason, '') FROM receipts r LEFT JOIN refunds f ON f.receipt_id = r.id
                WHERE r.charge_id = ? ORDER BY 1""").param(id(code)).query(String.class).list();
    }

    @Test
    void ipnPaysTheInvoiceOnce() throws Exception {
        String code = invoice();
        String url = JsonPath.read(choose().andReturn().getResponse().getContentAsString(), "$.payUrl"); // clicking again: same invoice
        assertTrue(url.startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?vnp_Amount=40000000&") && url.contains("vnp_TxnRef=" + code + "&")
                && url.contains(plan + "%2Fpayment"), url);
        long txn = IDS.incrementAndGet();
        assertEquals("00", ipn(code, 400000, "00", txn, now()));
        assertEquals("02", ipn(code, 400000, "00", txn, now()));
        assertEquals("02", ipn(code, 400000, "24", 0, now())); // a failure cannot undo the payment
        assertEquals("PAID", state(code));
        assertEquals(List.of(txn + " ALLOCATED"), receipts(code));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM outbox WHERE event_key = ? AND body LIKE '%PaymentSucceeded%'").param(plan.toString()).query(Long.class).single());
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.heldAmount").value(400000))
                .andExpect(jsonPath("$.providerTxn").value(String.valueOf(txn))).andExpect(jsonPath("$.payUrl").doesNotExist());
    }

    @Test
    void wrongReportsChangeNothing() throws Exception {
        String code = invoice();
        long txn = IDS.incrementAndGet();
        assertEquals("97", ipn(report(code, 400000, "00", txn, now()), "other-secret"));
        Map<String, String> other = report(code, 400000, "00", txn, now());
        other.put("vnp_TmnCode", "OTHER123");
        assertEquals("97", ipn(other, "vnpay-secret"));
        assertEquals("01", ipn("LUMI0000000000", 400000, "00", txn, now()));
        assertEquals("04", ipn(code, 350000, "00", txn, now()));
        Map<String, String> broken = report(code, 400000, "00", txn, now());
        broken.put("vnp_PayDate", "x");
        assertEquals("99", ipn(broken, "vnpay-secret"));
        assertEquals("PENDING", state(code));
        assertEquals(List.of(), receipts(code));
        String mock = "LUMIMOCK000001"; // an invoice of another channel is not VNPAY's to pay
        jdbc.sql("UPDATE charges SET provider = 'PARTNER_MOCK', code = ? WHERE code = ?").params(mock, code).update();
        assertEquals("01", ipn(mock, 400000, "00", txn, now()));
    }

    @Test
    void failureKeepsItsReasonAndANewInvoiceCanBeMade() throws Exception {
        for (Map.Entry<String, String> e : new TreeMap<>(Map.of("24", "CANCELLED", "11", "EXPIRED", "51", "CARD_DECLINED_BALANCE", "12", "CARD_LOCKED", "13", "OTP_FAILED",
                "79", "OTP_FAILED", "75", "75")).entrySet()) {
            String code = invoice();
            assertEquals("00", ipn(code, 400000, e.getKey(), 0, now()));
            assertEquals("FAILED " + e.getValue(), state(code));
        }
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void nothingElseIsInvoicedWhileVnpayLooksIntoAPayment() throws Exception {
        String code = invoice();
        assertEquals("00", ipn(code, 400000, "07", 0, now()));
        assertEquals("FAILED 07", state(code));
        for (String provider : List.of("VNPAY_SANDBOX", "PARTNER_MOCK")) {
            call(post("/api/v1/payments/plans/" + plan + "/charges").contentType(MediaType.APPLICATION_JSON).content("{\"provider\":\"" + provider + "\"}"), learner, "LEARNER")
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_UNVERIFIED"));
        }
        assertEquals(1, jdbc.sql("SELECT count(*) FROM charges WHERE plan_id = ?").param(plan).query(Integer.class).single());
    }

    /** VNPAY's lookup does not say why, and the deadline closes an invoice by itself: what the IPN says after that still counts. */
    @Test
    void aSuspiciousPaymentIsKeptHoweverLateVnpaySaysSo() throws Exception {
        String code = invoice();
        found = lookup(code, 400000, "02", 0, now(), "vnpay-secret");
        check(code).andExpect(jsonPath("$.status").value("FAILED"));
        String newer = invoice(); // made before the IPN
        assertEquals("00", ipn(code, 400000, "07", 0, now()));
        assertEquals("02", ipn(code, 400000, "07", 0, now()));
        assertEquals("FAILED 07", state(code));
        call(get("/api/v1/payments/plans/" + plan + "/charge"), learner, "LEARNER").andExpect(jsonPath("$.code").value(code));
        refused();

        jdbc.sql("UPDATE charges SET status = 'EXPIRED', fail_reason = NULL WHERE plan_id = ?").param(plan).update();
        assertEquals("00", ipn(newer, 400000, "07", 0, now()));
        refused();

        jdbc.sql("UPDATE charges SET status = 'EXPIRED', fail_reason = NULL WHERE plan_id = ?").param(plan).update();
        String looked = invoice();
        found = lookup(looked, 400000, "07", 0, now(), "vnpay-secret"); // the lookup alone can say it too
        check(looked).andExpect(jsonPath("$.failReason").value("07"));
        refused();
        assertEquals("00", ipn(looked, 400000, "00", IDS.incrementAndGet(), now())); // VNPAY let it through
        assertEquals("PAID", state(looked).substring(0, 4));
        assertEquals("02", ipn(looked, 400000, "07", 0, now()));
        assertEquals("PAID", state(looked).substring(0, 4));
    }

    void refused() throws Exception { choose().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_UNVERIFIED")); }

    /** Two requests before the first invoice: the second one waits, so it sees what became of the first. */
    @Test
    void aRequestMadeTogetherWithTheFirstSeesItsResult() throws Exception {
        CompletableFuture<ResultActions> second = tx.execute(s -> {
            UUID first = charges.start(learner, plan, "VNPAY_SANDBOX").id();
            CompletableFuture<ResultActions> other = CompletableFuture.supplyAsync(() -> {
                try { return choose(); } catch (Exception e) { throw new IllegalStateException(e); }
            });
            for (int i = 0; i < 100 && !waiting(); i++) LockSupport.parkNanos(50_000_000);
            assertTrue(waiting());
            jdbc.sql("UPDATE charges SET status = 'FAILED', fail_reason = '07' WHERE id = ?").param(first).update();
            return other;
        });
        second.get(20, TimeUnit.SECONDS).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_UNVERIFIED"));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM charges WHERE plan_id = ?").param(plan).query(Integer.class).single());
    }

    boolean waiting() { return jdbc.sql("SELECT EXISTS (SELECT 1 FROM pg_locks WHERE locktype = 'advisory' AND NOT granted)").query(Boolean.class).single(); }

    @Test
    void moneyAfterTheDeadlineGoesBackThroughTheOriginalTransaction() throws Exception {
        String code = invoice();
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', expires_at = app_now() - interval '1 minute' WHERE code = ?").param(code).update();
        long late = IDS.incrementAndGet(), inTime = IDS.incrementAndGet();
        assertEquals("00", ipn(code, 400000, "00", late, now()));
        assertEquals("00", ipn(code, 400000, "00", inTime, now().minusMinutes(2))); // the report is late, the payment was not
        assertEquals(List.of(late + " REFUNDING LATE", inTime + " ALLOCATED"), receipts(code));
        jobs.runDue();
        verify(partner).refund(any(), eq("VNPAY_SANDBOX"), eq(String.valueOf(late)), eq(400000L));
    }

    @Test
    void askingVnpayGivesTheSameResultAsItsIpn() throws Exception {
        String code = invoice();
        check(code).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")); // not found: not paid yet
        String create = TIME.format(jdbc.sql("SELECT created_at FROM charges WHERE code = ?").param(code).query(OffsetDateTime.class).single());
        Map<String, String> sent = JsonPath.read(asked, "$");
        assertEquals(create, sent.get("vnp_TransactionDate"));
        assertEquals(sign(Stream.of("RequestId", "Version", "Command", "TmnCode", "TxnRef", "TransactionDate", "CreateDate", "IpAddr", "OrderInfo")
                .map(k -> sent.get("vnp_" + k)).collect(Collectors.joining("|")), "vnpay-secret"), sent.get("vnp_SecureHash"));

        long txn = IDS.incrementAndGet();
        found = lookup(code, 400000, "00", txn, now(), "other-secret");
        check(code).andExpect(status().isServiceUnavailable());
        found = "{\"vnp_ResponseCode\":\"99\",\"vnp_Message\":\"Unexpected error\"}"; // what the sandbox answered on 2026-12-23
        check(code).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PARTNER_UNAVAILABLE"));
        found = lookup(code, 400000, "01", txn, now(), "vnpay-secret");
        check(code).andExpect(jsonPath("$.status").value("PENDING"));
        found = lookup(code, 400000, "00", txn, now(), "vnpay-secret");
        check(code).andExpect(jsonPath("$.status").value("PAID"));
        assertEquals("02", ipn(code, 400000, "00", txn, now()));
        assertEquals(List.of(txn + " ALLOCATED"), receipts(code));
    }

    @Test
    void demoClockAndVnpayDoNotMix() throws Exception {
        String prepare = "/api/v1/payments/internal/demo/clock/prepare";
        UUID identity = UUID.randomUUID();
        String code = invoice();
        call(post(prepare), identity, "SERVICE").andExpect(status().isConflict());
        jdbc.sql("UPDATE charges SET expires_at = app_now() WHERE code = ?").param(code).update();
        call(post(prepare), identity, "SERVICE").andExpect(status().isNoContent());
        call(put("/api/v1/payments/internal/demo/clock").content("{\"shiftMillis\":3600000}"), identity, "SERVICE").andExpect(status().isOk());
        choose().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VNPAY_UNAVAILABLE"));
        call(post("/api/v1/payments/internal/demo/reset"), identity, "SERVICE").andExpect(status().isOk());
        assertEquals("PENDING", state(invoice()));
    }

    /** A lost IPN is taken in the next day; a receipt VNPAY does not know is reported. */
    @Test
    void dailyComparisonAsksAboutEveryInvoice() throws Exception {
        String code = invoice();
        OffsetDateTime day = now().minusDays(3);
        jdbc.sql("UPDATE charges SET created_at = ?, expires_at = ?, status = 'EXPIRED' WHERE code = ?").params(day, day.plusMinutes(10), code).update();
        long txn = IDS.incrementAndGet();
        found = lookup(code, 400000, "00", txn, day.plusMinutes(1), "vnpay-secret");
        reconciliation.reset();
        jdbc.sql("DELETE FROM reconciliations").update();
        reconciliation.catchUp();
        assertEquals(List.of(txn + " ALLOCATED"), receipts(code));
        String open = "SELECT kind || ' ' || ref FROM reconciliation_issues WHERE source = 'VNPAY' AND resolved_at IS NULL";
        assertEquals(List.of(), jdbc.sql(open).query(String.class).list());
        assertEquals(1, jdbc.sql("SELECT sum(checked) FROM reconciliations WHERE source = 'VNPAY'").query(Integer.class).single());

        found = "{\"vnp_ResponseCode\":\"91\"}";
        reconciliation.reset();
        jdbc.sql("DELETE FROM reconciliations").update();
        reconciliation.catchUp();
        assertEquals(List.of("MISSING_THERE " + txn), jdbc.sql(open).query(String.class).list());
    }
}
