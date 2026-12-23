package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import javax.sql.DataSource;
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
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoClock;
import vn.giasu.common.time.DemoReset;
import vn.giasu.payment.charges.Receipts;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.reconciliation.Reconciliation;
import vn.giasu.payment.refunds.Refunds;

/** The daily comparison against a partner statement and a SePay list served over HTTP, on the demo clock. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("demo")
@DirtiesContext
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false",
        "payment.sepay.webhook-secret=sepay-secret", "payment.sepay.bank=ACB", "payment.sepay.account-number=0000000001",
        "payment.sepay.account-name=LUMI", "payment.sepay.api-token=token"})
class ReconciliationPostgresTest {
    /** One transfer as SePay lists it; time is Vietnamese. */
    record Transfer(String id, String time, long amount, String content, String reference) {}

    private static final List<PartnerClient.Line> STATEMENT = new CopyOnWriteArrayList<>();
    private static final List<Transfer> TRANSFERS = new CopyOnWriteArrayList<>();
    private static volatile boolean partnerDown;
    private static final HttpServer SERVER = server();

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void api(DynamicPropertyRegistry r) {
        String url = "http://localhost:" + SERVER.getAddress().getPort();
        r.add("payment.sepay.api-url", () -> url + "/v2");
        r.add("payment.partner.url", () -> url);
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;
    @Autowired DemoClock clock;
    @Autowired Receipts receipts;
    @Autowired Refunds refunds;
    @Autowired Reconciliation reconciliation;
    @MockitoBean BookingClient booking;
    @MockitoBean Notifier notifier;
    @MockitoSpyBean PartnerClient partner;
    MockMvc mvc;

    final UUID learner = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    /** Both sides answer only what was asked for: the range, and for SePay the page. */
    private static HttpServer server() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            s.createContext("/api/statement", e -> {
                Map<String, String> q = query(e);
                Instant from = Instant.parse(q.get("from")), to = Instant.parse(q.get("to"));
                answer(e, partnerDown ? 500 : 200, "text/csv", "type,id,order,amount,status,at\n" + STATEMENT.stream()
                        .filter(l -> !l.at().toInstant().isBefore(from) && l.at().toInstant().isBefore(to))
                        .map(l -> String.join(",", l.type(), l.id(), l.order(), "" + l.amount(), l.status(), l.at().toInstant().toString()) + "\n")
                        .collect(Collectors.joining()));
            });
            s.createContext("/v2/transactions", e -> {
                Map<String, String> q = query(e);
                int page = Integer.parseInt(q.get("page")), size = Integer.parseInt(q.get("per_page"));
                answer(e, 200, "application/json", "{\"status\":\"success\",\"data\":[" + TRANSFERS.stream()
                        .filter(t -> t.time().compareTo(q.get("transaction_date_from")) >= 0 && t.time().compareTo(q.get("transaction_date_to")) <= 0)
                        .skip((page - 1L) * size).limit(size).map(t -> """
                                {"id":"%s","transaction_date":"%s","account_number":"0000000001","transfer_type":"in","amount_in":%d,
                                 "transaction_content":"%s","reference_number":"%s"}""".formatted(t.id(), t.time(), t.amount(), t.content(), t.reference())).collect(Collectors.joining(",")) + "]}");
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> query(HttpExchange e) {
        return UriComponentsBuilder.fromUriString("http://x?" + e.getRequestURI().getQuery()).build().getQueryParams().toSingleValueMap();
    }

    private static void answer(HttpExchange e, int status, String type, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().add("Content-Type", type);
        e.sendResponseHeaders(status, body.length);
        e.getResponseBody().write(body);
        e.close();
    }

    @BeforeEach
    void setUp() {
        DemoReset.run(dataSource);
        reconciliation.reset();
        STATEMENT.clear();
        TRANSFERS.clear();
        partnerDown = false;
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        doReturn("http://partner/pay/x").when(partner).createCharge(any(), anyLong(), any(), any(), any());
        doNothing().when(partner).refund(any(), any(), any(), anyLong());
        doReturn("NOT_FOUND").when(partner).lookup(any());
        when(booking.outcomes(any())).thenReturn(List.of());
    }

    static OffsetDateTime vn(String text) { return LocalDateTime.parse(text).atZone(AppTime.VN).toOffsetDateTime(); }

    void at(String text) { clock.set(Duration.between(Instant.now(), vn(text).toInstant())); }

    void compareAt(String text) {
        at(text);
        reconciliation.catchUp();
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    /** One plan of two sessions, 400.000đ. */
    UUID invoice() throws Exception {
        UUID plan = UUID.randomUUID();
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, UUID.randomUUID(), "PROPOSED", "v1", AppTime.now().plusHours(20), "ONLINE", 1, null,
                List.of(new BookingClient.QuoteSession(UUID.randomUUID(), AppTime.now().plusDays(2)),
                        new BookingClient.QuoteSession(UUID.randomUUID(), AppTime.now().plusDays(9)))));
        return UUID.fromString(JsonPath.read(call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id"));
    }

    void paid(UUID charge, String txn, long amount, String time) {
        receipts.onPartnerReport(new PartnerClient.PaymentReport(charge, txn, "PAID", amount, vn(time)), "{}");
    }

    static void listed(String type, String id, String order, long amount, String result, String time) {
        STATEMENT.add(new PartnerClient.Line(type, id, order, amount, result, vn(time)));
    }

    List<String> days() { return jdbc.sql("SELECT day || ' ' || source || ' ' || status || ' ' || checked FROM reconciliations ORDER BY day, source").query(String.class).list(); }

    List<String> issues() {
        return jdbc.sql("SELECT day || ' ' || source || ' ' || kind || ' ' || ref || ' ' || coalesce(ours::text, '-') || ' ' || coalesce(theirs::text, '-') "
                + "FROM reconciliation_issues WHERE resolved_at IS NULL ORDER BY 1").query(String.class).list();
    }

    long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }

    @Test
    void comparesEachFinishedDayOnceAfterOneOClock() throws Exception {
        compareAt("2030-02-20T08:00:00");
        assertEquals(List.of(), days()); // no money yet
        UUID charge = invoice();
        paid(charge, "PAY1", 400000, "2030-02-20T08:05:00");
        listed("PAYMENT", "PAY1", charge.toString(), 400000, "PAID", "2030-02-20T08:05:00");
        compareAt("2030-02-21T00:59:00");
        assertEquals(List.of(), days());
        compareAt("2030-02-21T01:00:00");
        assertEquals(List.of("2030-02-20 LEDGER OK 12", "2030-02-20 PARTNER OK 1", "2030-02-20 SEPAY OK 0", "2030-02-20 VNPAY SKIPPED 0"), days());
        // Three days passed over at once: each gets its row, nothing is compared twice.
        compareAt("2030-02-24T09:00:00");
        assertEquals(3, count("SELECT count(*) FROM reconciliations WHERE source = 'PARTNER' AND day > '2030-02-20' AND status = 'OK'"));
        assertEquals(List.of(), issues());
        Books.check(jdbc);
    }

    /** The very first payment is the one that never reached Lumi: its day is still compared. */
    @Test
    void theFirstDayIsComparedEvenWithoutAnyReceipt() throws Exception {
        at("2030-02-20T08:00:00");
        UUID held = invoice();
        listed("PAYMENT", "PAY1", held.toString(), 400000, "PAID", "2030-02-20T08:05:00");
        doReturn(new PartnerClient.PaymentReport(held, null, "PENDING", null, null)).when(partner).query(held);
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of("2030-02-20 PARTNER MISSING_HERE PAY1 - 400000"), issues());
    }

    /** The partner has a payment whose webhook and lookup never came through: taken in, not reported. */
    @Test
    void lostReportsAreTakenIn() throws Exception {
        at("2030-02-20T08:00:00");
        UUID charge = invoice();
        paid(charge, "PAY1", 399000, "2030-02-20T08:05:00"); // wrong amount: refunded
        UUID refund = jdbc.sql("SELECT id FROM refunds").query(UUID.class).single();
        refunds.sent(refund);
        UUID second = invoice();
        listed("PAYMENT", "PAY1", charge.toString(), 399000, "PAID", "2030-02-20T08:05:00");
        listed("PAYMENT", "PAY2", second.toString(), 400000, "PAID", "2030-02-20T08:09:00");
        listed("REFUND", refund.toString(), "PAY1", 399000, "OK", "2030-02-20T08:05:01");
        doReturn(new PartnerClient.PaymentReport(second, "PAY2", "PAID", 400000L, vn("2030-02-20T08:09:00"))).when(partner).query(second);
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of(), issues());
        assertEquals("DONE", jdbc.sql("SELECT status FROM refunds").query(String.class).single());
        assertEquals(400000, Books.balance(jdbc, "HELD"));
        assertEquals(399000, Books.balance(jdbc, "REFUNDED"));
        Books.check(jdbc);
    }

    @Test
    void differencesStayOpenUntilTheyAreGoneOrAnAdminClosesThem() throws Exception {
        at("2030-02-20T08:00:00");
        UUID held = invoice(), wrong = invoice(), only = invoice();
        // Held back by the partner: in its statement, but its lookup still says PENDING.
        listed("PAYMENT", "PAY1", held.toString(), 400000, "PAID", "2030-02-20T08:05:00");
        doReturn(new PartnerClient.PaymentReport(held, null, "PENDING", null, null)).when(partner).query(held);
        paid(wrong, "PAY2", 400000, "2030-02-20T08:06:00");
        listed("PAYMENT", "PAY2", wrong.toString(), 390000, "PAID", "2030-02-20T08:06:00");
        paid(only, "PAY3", 400000, "2030-02-20T08:07:00");
        doReturn(new PartnerClient.PaymentReport(only, null, "PENDING", null, null)).when(partner).query(only);
        UUID unknown = UUID.randomUUID();
        listed("REFUND", unknown.toString(), "PAY9", 50000, "OK", "2030-02-20T09:00:00");
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of("2030-02-20 PARTNER AMOUNT PAY2 400000 390000", "2030-02-20 PARTNER MISSING_HERE " + unknown + " - 50000",
                "2030-02-20 PARTNER MISSING_HERE PAY1 - 400000", "2030-02-20 PARTNER MISSING_THERE PAY3 400000 -").stream().sorted().toList(), issues());

        String url = "/api/v1/payments/admin/reconciliation";
        for (String role : List.of("LEARNER", "TUTOR", "SUPPORT")) {
            call(get(url), learner, role).andExpect(status().isForbidden());
            call(post(url + "/run").content("{\"day\":\"2030-02-20\"}"), learner, role).andExpect(status().isForbidden());
        }
        call(get(url), admin, "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.issues.length()").value(4))
                .andExpect(jsonPath("$.days[?(@.source == 'PARTNER')].status").value("MISMATCH"))
                .andExpect(jsonPath("$.days[?(@.source == 'LEDGER')].status").value("OK"));
        call(get("/api/v1/payments/admin/summary"), admin, "ADMIN").andExpect(jsonPath("$.now.openIssues").value(4));

        // The held-back webhook arrives: the next comparison of that day closes its issue by itself.
        paid(held, "PAY1", 400000, "2030-02-20T08:05:00");
        call(post(url + "/run").content("{\"day\":\"2030-02-21\"}"), admin, "ADMIN").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DAY_NOT_OVER"));
        call(post(url + "/run").content("{\"day\":\"2030-02-20\"}"), admin, "ADMIN").andExpect(status().isOk());
        assertEquals(3, issues().size());

        long id = count("SELECT id FROM reconciliation_issues WHERE ref = 'PAY2' AND resolved_at IS NULL");
        call(post(url + "/issues/" + id + "/resolve").content("{\"note\":\" \"}"), admin, "ADMIN").andExpect(status().isBadRequest());
        call(post(url + "/issues/" + id + "/resolve").content("{\"note\":\"Đã hỏi đối tác\"}"), learner, "SUPPORT").andExpect(status().isForbidden());
        call(post(url + "/issues/" + id + "/resolve").content("{\"note\":\"Đã hỏi đối tác\"}"), admin, "ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[?(@.id == " + id + ")].note").value("Đã hỏi đối tác"))
                .andExpect(jsonPath("$.issues[?(@.id == " + id + ")].resolvedBy").value(admin.toString()));
        call(post(url + "/issues/" + id + "/resolve").content("{\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ISSUE_CLOSED"));
        assertEquals(2, issues().size());
    }

    /** A refused refund here that went through there, and the other way round. */
    @Test
    void anOrderWithAnotherResultIsReported() throws Exception {
        at("2030-02-20T08:00:00");
        UUID charge = invoice();
        paid(charge, "PAY1", 399000, "2030-02-20T08:05:00");
        listed("PAYMENT", "PAY1", charge.toString(), 399000, "PAID", "2030-02-20T08:05:00");
        UUID refund = jdbc.sql("SELECT id FROM refunds").query(UUID.class).single();
        refunds.sent(refund);
        refunds.answered(refund, "REJECTED");
        listed("REFUND", refund.toString(), "PAY1", 399000, "OK", "2030-02-20T08:05:01");
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of("2030-02-20 PARTNER STATUS " + refund + " 399000 399000"), issues());
    }

    /** The partner never hears of a refund sent through PayPal, so it is not missing there. */
    @Test
    void paypalRefundIsNotComparedWithThePartner() throws Exception {
        at("2030-02-20T08:00:00");
        UUID charge = invoice();
        paid(charge, "PAY1", 399000, "2030-02-20T08:05:00");
        listed("PAYMENT", "PAY1", charge.toString(), 399000, "PAID", "2030-02-20T08:05:00");
        UUID refund = jdbc.sql("UPDATE refunds SET bank_code = 'PAYPAL', account_no = 'binh@example.com', holder = 'BINH' RETURNING id").query(UUID.class).single();
        refunds.sent(refund);
        refunds.answered(refund, "OK");
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of(), issues());
    }

    /** No answer: every day of the gap stays FAILED and is compared with the next run, also when an admin repeats a single day in between. */
    @Test
    void partnerThatDoesNotAnswerIsAskedAgain() throws Exception {
        at("2030-02-20T08:00:00");
        UUID charge = invoice();
        paid(charge, "PAY1", 400000, "2030-02-20T08:05:00");
        listed("PAYMENT", "PAY1", charge.toString(), 400000, "PAID", "2030-02-20T08:05:00");
        partnerDown = true;
        compareAt("2030-02-23T02:00:00");
        assertEquals(3, count("SELECT count(*) FROM reconciliations WHERE source = 'PARTNER' AND status = 'FAILED'"));
        assertEquals(3, count("SELECT count(*) FROM reconciliations WHERE source = 'SEPAY' AND status = 'OK'"));
        partnerDown = false;
        call(post("/api/v1/payments/admin/reconciliation/run").content("{\"day\":\"2030-02-22\"}"), admin, "ADMIN").andExpect(status().isOk());
        assertEquals(2, count("SELECT count(*) FROM reconciliations WHERE source = 'PARTNER' AND status = 'FAILED'"));
        reconciliation.catchUp();
        assertEquals(0, count("SELECT count(*) FROM reconciliations WHERE status = 'FAILED'"));
        assertEquals(List.of(), issues());
    }

    /** 101 transfers are two pages; the lost one is taken in, one seen by webhook under another id is recognised. */
    @Test
    void sepayTransfersAreComparedPageByPage() throws Exception {
        at("2030-02-20T08:00:00");
        UUID charge = invoice();
        // SePay runs on the real clock, so no such invoice can be made while the demo clock is ahead.
        jdbc.sql("UPDATE charges SET provider = 'SEPAY_SANDBOX' WHERE id = ?").param(charge).update();
        String code = jdbc.sql("SELECT code FROM charges WHERE id = ?").param(charge).query(String.class).single();
        for (int i = 0; i < 100; i++) TRANSFERS.add(new Transfer("T" + i, "2030-02-20 08:01:00", 1000 + i, "chuyen tien", "REF" + i));
        TRANSFERS.add(new Transfer("T100", "2030-02-20 08:04:00", 400000, code, "REF100"));
        TRANSFERS.add(new Transfer("T103", "2030-02-20 23:59:59", 6000, "cuoi ngay", "REF103"));
        TRANSFERS.add(new Transfer("T101", "2030-02-21 00:00:00", 5000, "ngay sau", "REF101"));
        receipts.record(new Receipts.Incoming("SEPAY_SANDBOX", "92704", null, 1000, vn("2030-02-20T08:01:00"), "chuyen tien", "REF0", "{}")); // webhook of T0
        receipts.record(new Receipts.Incoming("SEPAY_SANDBOX", "92705", null, 7000, vn("2030-02-20T10:00:00"), "khong co", "REF-X", "{}"));
        TRANSFERS.add(new Transfer("T102", "2030-02-20 12:00:00", 9000, "khong ma", "")); // without the bank's reference nothing is booked
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of("2030-02-20 SEPAY MISSING_HERE T102 - 9000", "2030-02-20 SEPAY MISSING_THERE 92705 7000 -"), issues());
        assertEquals(103, count("SELECT count(*) FROM receipts"));
        assertEquals("PAID", jdbc.sql("SELECT status FROM charges WHERE id = ?").param(charge).query(String.class).single());
        assertEquals(103, count("SELECT checked FROM reconciliations WHERE source = 'SEPAY'"));
        Books.check(jdbc);
    }

    /** A record changed behind the ledger's back is named by its state, until it is put right. */
    @Test
    void recordsThatDisagreeWithTheLedgerAreReported() throws Exception {
        at("2030-02-20T08:00:00");
        UUID charge = invoice();
        paid(charge, "PAY1", 400000, "2030-02-20T08:05:00");
        listed("PAYMENT", "PAY1", charge.toString(), 400000, "PAID", "2030-02-20T08:05:00");
        jdbc.sql("UPDATE session_funds SET status = 'LOCKED' WHERE session_id = (SELECT min(session_id::text)::uuid FROM session_funds)").update();
        compareAt("2030-02-21T02:00:00");
        assertEquals(List.of("2030-02-20 LEDGER BALANCE HELD 400000 200000", "2030-02-20 LEDGER BALANCE LOCKED 0 200000"), issues());
        jdbc.sql("UPDATE session_funds SET status = 'HELD'").update();
        compareAt("2030-02-22T02:00:00");
        assertEquals(List.of(), issues());
        assertEquals(2, count("SELECT count(*) FROM reconciliation_issues WHERE resolved_at IS NOT NULL AND resolved_by IS NULL"));
    }
}
