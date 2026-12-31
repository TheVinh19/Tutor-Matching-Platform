package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.sql.DataSource;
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
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoClock;
import vn.giasu.common.time.DemoReset;
import vn.giasu.payment.charges.Receipts;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.payouts.PayoutJobs;
import vn.giasu.payment.payouts.Payouts;
import vn.giasu.payment.refunds.Refunds;
import vn.giasu.payment.settlement.Settlement;

/** The finance pages: totals from the ledger, filtered lists, one invoice with its history, and what support may see. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("demo")
@DirtiesContext
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
class FinancePostgresTest {
    private static final String API = "/api/v1/payments/";

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;
    @Autowired DemoClock clock;
    @Autowired Receipts receipts;
    @Autowired Refunds refunds;
    @Autowired Settlement settlement;
    @Autowired Payouts payouts;
    @Autowired PayoutJobs jobs;
    @MockitoBean BookingClient booking;
    @MockitoBean Notifier notifier;
    @MockitoSpyBean PartnerClient partner;
    MockMvc mvc;

    final UUID learner = UUID.randomUUID();
    final UUID tutor = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();
    final List<UUID> sessions = Stream.generate(UUID::randomUUID).limit(4).toList();

    @BeforeEach
    void setUp() {
        DemoReset.run(dataSource);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        doReturn("http://partner/pay/x").when(partner).createCharge(any(), anyLong(), any(), any(), any());
        doReturn(true).when(partner).verifyAccount(any());
        doNothing().when(partner).refund(any(), any(), any(), anyLong());
        doNothing().when(partner).payout(any(), any(), any(), anyLong(), any());
        when(booking.outcomes(any())).thenReturn(List.of());
    }

    @AfterEach
    void everyDongIsAccountedFor() { Books.check(jdbc); }

    static OffsetDateTime vn(String text) { return LocalDateTime.parse(text).atZone(AppTime.VN).toOffsetDateTime(); }

    void at(String text) { clock.set(Duration.between(Instant.now(), vn(text).toInstant())); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    static String sheet(byte[] xlsx) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.getName().equals("xl/worksheets/sheet1.xml")) return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("no sheet");
    }

    ResultActions admin(String path) throws Exception { return call(get(API + "admin/" + path), admin, "ADMIN").andExpect(status().isOk()); }

    /** An online plan at 15%, 200.000đ per session, paid now by this learner. */
    UUID paid(UUID planId, UUID payer, List<UUID> of, String txn) throws Exception {
        when(booking.quote(planId)).thenReturn(new BookingClient.Quote(planId, payer, tutor, "PROPOSED", "v1", AppTime.now().plusHours(20), "ONLINE", 1, null,
                of.stream().map(s -> new BookingClient.QuoteSession(s, AppTime.now().plusDays(1))).toList()));
        UUID charge = UUID.fromString(JsonPath.read(call(post(API + "plans/" + planId + "/charges"), payer, "LEARNER")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id"));
        receipts.onPartnerReport(new PartnerClient.PaymentReport(charge, txn, "PAID", 200000L * of.size(), AppTime.now()), "{}");
        return charge;
    }

    void says(int session, int version, String outcome, String at) {
        settlement.apply(new BookingClient.Outcome(sessions.get(session), version, "SESSION", sessions.get(session), plan, learner, tutor, outcome, vn(at),
                LocalDate.parse("2030-02-24"), null, null, null, null));
    }

    /** Paid 800.000đ in February, 680.000đ to the tutor in March, then one session refunded after all. */
    UUID story() throws Exception {
        at("2030-02-20T08:00:00");
        call(put(API + "tutor/payout-account").content("{\"bankCode\":\"ACB\",\"accountNo\":\"123456789\",\"holder\":\"GIA SU A\"}"), tutor, "TUTOR")
                .andExpect(status().isOk());
        UUID charge = paid(plan, learner, sessions, "PAY1");
        IntStream.range(0, 4).forEach(i -> says(i, 1, "ACCEPTED", "2030-02-25T10:00:00"));
        at("2030-03-10T00:00:00");
        jobs.runDue();
        payouts.answered(jdbc.sql("SELECT id FROM payouts").query(UUID.class).single(), "OK", "CHI1");
        return charge;
    }

    @Test
    void totalsFollowTheLedgerByMonth() throws Exception {
        story();
        admin("summary?from=2030-02-01&to=2030-02-28").andExpect(jsonPath("$.period.received").value(800000)).andExpect(jsonPath("$.period.paidOut").value(0))
                .andExpect(jsonPath("$.period.fee").value(0));
        // Without dates: March so far.
        admin("summary").andExpect(jsonPath("$.from").value("2030-03-01")).andExpect(jsonPath("$.to").value("2030-03-10"))
                .andExpect(jsonPath("$.period.received").value(0)).andExpect(jsonPath("$.period.paidOut").value(680000)).andExpect(jsonPath("$.period.fee").value(120000))
                .andExpect(jsonPath("$.now.held").value(0)).andExpect(jsonPath("$.now.paying").value(0)).andExpect(jsonPath("$.now.openIssues").value(0));
        says(0, 2, "REFUND", "2030-03-10T00:00:00");
        // Lumi gives up its 30.000đ and waits for 170.000đ from the tutor.
        admin("summary").andExpect(jsonPath("$.period.fee").value(90000)).andExpect(jsonPath("$.now.refunding").value(200000))
                .andExpect(jsonPath("$.now.receivable").value(170000)).andExpect(jsonPath("$.period.refunded").value(0));
        refunds.answered(jdbc.sql("SELECT id FROM refunds").query(UUID.class).single(), "REJECTED");
        admin("summary").andExpect(jsonPath("$.now.review").value(200000));
        call(get(API + "admin/summary?from=2030-03-02&to=2030-03-01"), admin, "ADMIN").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        call(get(API + "admin/summary?from=x"), admin, "ADMIN").andExpect(status().isBadRequest());
    }

    /** count and amount are those of the whole filter, whatever page is shown. */
    @Test
    void listsAreFilteredAndCountedAcrossPages() throws Exception {
        UUID charge = story();
        says(0, 2, "REFUND", "2030-03-10T00:00:00");
        UUID other = UUID.randomUUID();
        for (int i = 0; i < 4; i++) paid(UUID.randomUUID(), other, List.of(UUID.randomUUID()), "MAR" + i);
        String code = jdbc.sql("SELECT code FROM charges WHERE id = ?").param(charge).query(String.class).single();

        String march = "transactions?type=PAYMENT&from=2030-03-01&to=2030-03-31";
        admin(march + "&size=3").andExpect(jsonPath("$.items.length()").value(3)).andExpect(jsonPath("$.count").value(4)).andExpect(jsonPath("$.amount").value(800000));
        admin(march + "&size=3&page=1").andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.count").value(4)).andExpect(jsonPath("$.amount").value(800000));
        // The Excel file holds every row of the same filter, and its last row carries the totals of the page.
        String sheet = sheet(admin("transactions/export?type=PAYMENT&from=2030-03-01&to=2030-03-31")
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"giao-dich-payment-2030-03-01-2030-03-31.xlsx\""))
                .andReturn().getResponse().getContentAsByteArray());
        assertEquals(6, sheet.split("<row ").length - 1);
        assertTrue(sheet.contains(">4 giao dịch</t></is></c><c/><c/><c><v>800000</v></c></row></sheetData>"), sheet);
        for (String role : List.of("LEARNER", "TUTOR", "SUPPORT")) {
            call(get(API + "admin/transactions/export?type=PAYMENT"), learner, role).andExpect(status().isForbidden());
        }
        String all = "transactions?from=2030-02-01&to=2030-03-31&type=";
        admin(all + "PAYMENT").andExpect(jsonPath("$.count").value(5)).andExpect(jsonPath("$.amount").value(1600000));
        for (String one : List.of("&q=PAY1", "&q=" + code.toLowerCase(), "&q=" + plan, "&learner=" + learner.toString().substring(28), "&learner=" + learner)) {
            admin(all + "PAYMENT" + one).andExpect(jsonPath("$.count").value(1)).andExpect(jsonPath("$.items[0].chargeId").value(charge.toString()));
        }
        admin(all + "PAYMENT&q=%25").andExpect(jsonPath("$.count").value(0)).andExpect(jsonPath("$.amount").value(0));
        admin(all + "PAYMENT&learner=%25").andExpect(jsonPath("$.count").value(0));
        admin(all + "PAYMENT&tutor=" + tutor + "&provider=PARTNER_MOCK&status=ALLOCATED").andExpect(jsonPath("$.count").value(5));
        admin(all + "PAYMENT&provider=SEPAY_SANDBOX").andExpect(jsonPath("$.count").value(0));
        // A refund is found by the transaction it returns; a payout by the partner's code.
        admin(all + "REFUND&q=PAY1").andExpect(jsonPath("$.count").value(1)).andExpect(jsonPath("$.items[0].reason").value("SESSION"))
                .andExpect(jsonPath("$.items[0].sessionId").value(sessions.get(0).toString())).andExpect(jsonPath("$.amount").value(200000));
        admin(all + "PAYOUT&q=CHI1").andExpect(jsonPath("$.count").value(1)).andExpect(jsonPath("$.items[0].code").value("03/2030"))
                .andExpect(jsonPath("$.items[0].batchId").isNotEmpty()).andExpect(jsonPath("$.amount").value(680000));
        for (String bad : List.of("", "X", "PAYMENT&size=101", "PAYMENT&page=-1", "PAYMENT&q=" + "x".repeat(65))) {
            call(get(API + "admin/transactions?type=" + bad), admin, "ADMIN").andExpect(status().isBadRequest());
        }
    }

    @Test
    void oneInvoiceWithItsSplitAndHistory() throws Exception {
        UUID charge = story();
        says(0, 2, "REFUND", "2030-03-10T00:00:00");
        String first = "$.sessions[?(@.sessionId == '" + sessions.get(0) + "')]";
        admin("charges/" + charge).andExpect(jsonPath("$.charge.feePercent").value(15)).andExpect(jsonPath("$.receipts[0].providerTxn").value("PAY1"))
                .andExpect(jsonPath("$.sessions.length()").value(4)).andExpect(jsonPath("$.sessions[0].tutorAmount").value(170000))
                .andExpect(jsonPath("$.sessions[0].fee").value(30000)).andExpect(jsonPath("$.sessions[0].payoutReference").value("CHI1"))
                .andExpect(jsonPath(first + ".returnedAt").isNotEmpty()).andExpect(jsonPath("$.refunds[0].sessionId").value(sessions.get(0).toString()))
                .andExpect(jsonPath("$.timeline[0].fromState").value("EXTERNAL")).andExpect(jsonPath("$.timeline[0].amount").value(200000));
        call(get(API + "admin/charges/" + UUID.randomUUID()), admin, "ADMIN").andExpect(status().isNotFound());
    }

    @Test
    void supportLooksUpOneInvoiceAndNothingElse() throws Exception {
        UUID charge = story();
        String code = jdbc.sql("SELECT code FROM charges WHERE id = ?").param(charge).query(String.class).single();
        String mine = API + "internal/support/charges?accountId=" + learner;
        for (String q : List.of("", "&code=" + code, "&code=PAY1", "&planId=" + plan)) {
            String body = call(get(mine + q), admin, "SERVICE").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].sessions.length()").value(4)).andReturn().getResponse().getContentAsString();
            for (String hidden : List.of("tutor", "\"fee", "170000", "CHI1", "payout", "timeline")) assertEquals(-1, body.indexOf(hidden), hidden);
        }
        for (String q : List.of(code.substring(0, 4), learner.toString(), "CHI1", "%25")) call(get(mine + "&code=" + q), admin, "SERVICE").andExpect(status().isNotFound());
        // Somebody else's invoice does not exist for this account, by its transaction or by its id.
        String other = API + "internal/support/charges?accountId=" + UUID.randomUUID();
        call(get(other), admin, "SERVICE").andExpect(jsonPath("$.length()").value(0));
        call(get(other + "&code=PAY1"), admin, "SERVICE").andExpect(status().isNotFound());
        call(get(API + "internal/support/charges/" + charge + "?accountId=" + learner), admin, "SERVICE").andExpect(jsonPath("$.planId").value(plan.toString()));
        call(get(API + "internal/support/charges/" + charge + "?accountId=" + tutor), admin, "SERVICE").andExpect(status().isNotFound());
        String payouts = call(get(API + "internal/support/payouts?tutorId=" + tutor), admin, "SERVICE").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reference").value("CHI1")).andReturn().getResponse().getContentAsString();
        for (String hidden : List.of("account", "holder", "bank", "usd")) assertEquals(-1, payouts.indexOf(hidden), hidden);
        for (String role : List.of("LEARNER", "TUTOR", "SUPPORT", "ADMIN")) call(get(mine), learner, role).andExpect(status().isForbidden());
        for (String path : List.of("summary", "transactions?type=PAYMENT", "charges/" + charge)) {
            for (String role : List.of("LEARNER", "TUTOR", "SUPPORT")) call(get(API + "admin/" + path), learner, role).andExpect(status().isForbidden());
            mvc.perform(get(API + "admin/" + path)).andExpect(status().isUnauthorized());
        }
    }
}
