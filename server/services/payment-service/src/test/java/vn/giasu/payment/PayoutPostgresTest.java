package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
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
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.charges.Receipts;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.PaypalClient;
import vn.giasu.payment.payouts.PayoutJobs;
import vn.giasu.payment.payouts.Payouts;
import vn.giasu.payment.refunds.Refunds;
import vn.giasu.payment.settlement.Settlement;

/** Closing on the 8th, payday on the 10th, refused orders, and refunds after a payout, on the demo clock. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("demo")
@DirtiesContext
@SpringBootTest(classes = PaymentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "payment.jobs.delay=3600000", "payment.partner.webhook-secret=hook-secret", "events.relay.enabled=false",
        "spring.kafka.listener.auto-startup=false"})
class PayoutPostgresTest {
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
    @MockitoBean PaypalClient paypal;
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

    /** Moves the clock to a time in Vietnam. */
    void at(String text) { clock.set(Duration.between(Instant.now(), vn(text).toInstant())); }

    void runAt(String text) {
        at(text);
        jobs.runDue();
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role) throws Exception {
        return mvc.perform(req.contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    /** P13: only who shares an account, whatever the letter case, never which account. */
    @Test
    void sharedAccountsNameThePeopleOnly() throws Exception {
        UUID teacher = UUID.randomUUID();
        List<UUID> learners = java.util.stream.Stream.generate(UUID::randomUUID).limit(4).toList();
        jdbc.sql("INSERT INTO tutor_payout_accounts (tutor_id, bank_code, account_no, holder) VALUES (?, 'PAYPAL', 'Same@example.com', 'A')").param(teacher).update();
        String[][] accounts = {{"PAYPAL", "same@example.com"}, {"VCB", "123456789"}, {"ACB", "123456789"}, {"VCB", "987654321"}};
        for (int i = 0; i < 4; i++) {
            jdbc.sql("INSERT INTO learner_refund_accounts (learner_id, bank_code, account_no, holder) VALUES (?, ?, ?, 'B')").params(learners.get(i), accounts[i][0], accounts[i][1]).update();
        }
        String url = "/api/v1/payments/internal/shared-accounts";
        String body = "{\"ids\":[" + java.util.stream.Stream.concat(java.util.stream.Stream.of(teacher), learners.stream()).map(i -> "\"" + i + "\"").collect(java.util.stream.Collectors.joining(",")) + "]}";
        String found = call(post(url).content(body), UUID.randomUUID(), "SERVICE").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].length()").value(2)).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertTrue(found.contains(teacher.toString()) && found.contains(learners.get(0).toString()), found);
        call(post(url).content("{\"ids\":[]}"), UUID.randomUUID(), "SERVICE").andExpect(jsonPath("$.length()").value(0));
        call(post(url).content(body), UUID.randomUUID(), "ADMIN").andExpect(status().isForbidden());
    }

    /** Four online sessions of rank 1, 200.000đ each, paid on 20/02/2030 with this fee. */
    void paidPlan(int fee) throws Exception {
        at("2030-02-20T08:00:00");
        call(put("/api/v1/payments/admin/fee").content("{\"percent\":" + fee + "}"), admin, "ADMIN").andExpect(status().isOk());
        when(booking.quote(plan)).thenReturn(new BookingClient.Quote(plan, learner, tutor, "PROPOSED", "v1", AppTime.now().plusHours(20), "ONLINE", 1, null,
                sessions.stream().map(s -> new BookingClient.QuoteSession(s, AppTime.now().plusDays(1))).toList()));
        UUID charge = UUID.fromString(JsonPath.read(call(post("/api/v1/payments/plans/" + plan + "/charges"), learner, "LEARNER")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id"));
        receipts.onPartnerReport(new PartnerClient.PaymentReport(charge, "PAY" + UUID.randomUUID(), "PAID", 800000L, AppTime.now()), "{}");
    }

    void account() throws Exception {
        call(put("/api/v1/payments/tutor/payout-account").content("{\"bankCode\":\"ACB\",\"accountNo\":\"123456789\",\"holder\":\"GIA SU A\"}"), tutor, "TUTOR")
                .andExpect(status().isOk());
    }

    void says(int session, int version, String outcome, String at, String taught) {
        settlement.apply(new BookingClient.Outcome(sessions.get(session), version, "SESSION", sessions.get(session), plan, learner, tutor, outcome, vn(at),
                LocalDate.parse(taught), null, null, null, null));
    }

    void allAccepted() { IntStream.range(0, 4).forEach(i -> says(i, 1, "ACCEPTED", "2030-02-25T10:00:00", "2030-02-24")); }

    String fund(int session) { return text("SELECT status FROM session_funds WHERE session_id = ?", sessions.get(session)); }

    String text(String sql, Object... params) { return jdbc.sql(sql).params(params).query(String.class).single(); }

    long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }

    UUID payout() { return jdbc.sql("SELECT id FROM payouts ORDER BY created_at DESC, (status = 'PENDING') DESC LIMIT 1").query(UUID.class).single(); }

    List<String> closedList() {
        return jdbc.sql("SELECT b.month || ' ' || l.session_id || ' ' || l.tutor_amount || ' ' || l.result FROM payout_lines l JOIN payout_batches b ON b.id = l.batch_id ORDER BY 1")
                .query(String.class).list();
    }

    /** 4 sessions at 15%: the tutor gets 680.000đ in one order, Lumi books 120.000đ once. */
    @Test
    void closesOnThe8thAndPaysOnThe10th() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-08T23:58:00");
        assertEquals(0, count("SELECT count(*) FROM payout_batches WHERE month = '2030-03-01'"));
        assertEquals(vn("2030-03-08T23:59:00").toInstant(), jobs.nextDue().orElseThrow());
        runAt("2030-03-08T23:59:00");
        assertEquals(4, count("SELECT count(*) FROM payout_lines WHERE result IS NULL"));
        assertEquals("ELIGIBLE", fund(0));
        // Closed, not paid yet: the admin page reads the lines without a result.
        call(get("/api/v1/payments/admin/payout-batches/" + text("SELECT id::text FROM payout_batches WHERE month = '2030-03-01'")), admin, "ADMIN")
                .andExpect(status().isOk()).andExpect(jsonPath("$.batch.paidAt").isEmpty()).andExpect(jsonPath("$.batch.tutorAmount").value(680000))
                .andExpect(jsonPath("$.payouts.length()").value(0)).andExpect(jsonPath("$.lines.length()").value(4)).andExpect(jsonPath("$.lines[0].result").isEmpty());
        assertEquals(vn("2030-03-10T00:00:00").toInstant(), jobs.nextDue().orElseThrow());
        runAt("2030-03-10T00:00:00");
        jobs.runDue();
        UUID order = payout();
        verify(partner, times(1)).payout(eq(order), eq(tutor), eq(new PartnerClient.Account("ACB", "123456789", "GIA SU A")), eq(680000L), any());
        assertEquals("PAYING", fund(0));
        assertEquals(0, Books.balance(jdbc, "FEE")); // Lumi's part is booked when the partner confirms
        payouts.answered(order, "OK", "CHI1");
        payouts.answered(order, "OK", "CHI1");
        payouts.answered(order, "REJECTED", null); // the first final answer stands
        assertEquals("PAID_OUT", fund(0));
        assertEquals(680000, Books.balance(jdbc, "PAID_OUT"));
        assertEquals(120000, Books.balance(jdbc, "FEE"));
        verify(notifier, times(1)).send(eq(tutor), eq("PAYOUT_DONE"), eq("Đã chuyển 680.000đ tiền dạy"), any(), eq("INCOME"), any());

        call(get("/api/v1/payments/tutor/income"), tutor, "TUTOR").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.paid").value(680000)).andExpect(jsonPath("$.totals.held").value(0))
                .andExpect(jsonPath("$.account.accountNo").value("•••• 6789")).andExpect(jsonPath("$.funds.length()").value(4))
                .andExpect(jsonPath("$.funds[0].tutorAmount").value(170000)).andExpect(jsonPath("$.funds[0].plannedAt").isNotEmpty()).andExpect(jsonPath("$.payouts[0].reference").value("CHI1"))
                .andExpect(jsonPath("$.nextCutoff").value("2030-04-08T23:59:00+07:00"));
        call(get("/api/v1/payments/tutor/income"), UUID.randomUUID(), "TUTOR").andExpect(jsonPath("$.funds.length()").value(0));
        call(get("/api/v1/payments/admin/payout-batches"), admin, "ADMIN").andExpect(jsonPath("$[0].paid").value(680000))
                .andExpect(jsonPath("$[0].feeAmount").value(120000));
        for (String path : List.of("/admin/payout-batches", "/admin/recoveries", "/admin/at-risk", "/tutor/income")) {
            call(get("/api/v1/payments" + path), learner, "LEARNER").andExpect(status().isForbidden());
            call(get("/api/v1/payments" + path), learner, "SUPPORT").andExpect(status().isForbidden());
        }
    }

    /** What is in the closed list and what is paid, when the clock stops everywhere and when the service slept until April. */
    /** 72 hours before 23:59 on the 8th is 23:59 on the 5th; lessons of the evening of the last day of February are February's. */
    @Test
    void seventyTwoHoursAndTheLastDayOfTheMonthToTheSecond() throws Exception {
        paidPlan(15);
        account();
        says(0, 1, "ACCEPTED", "2030-03-05T23:59:00", "2030-02-28"); // exactly 72 hours
        says(1, 1, "ACCEPTED", "2030-03-05T23:59:01", "2030-02-28"); // one second too late
        says(2, 1, "ACCEPTED", "2030-03-01T10:00:00", "2030-03-01"); // old enough, but a lesson of March
        says(3, 1, "ACCEPTED", "2030-03-05T23:58:59", "2030-02-28");
        runAt("2030-03-08T23:59:00");
        assertEquals(java.util.Set.of(sessions.get(0), sessions.get(3)),
                new java.util.HashSet<>(jdbc.sql("SELECT session_id FROM payout_lines").query(UUID.class).list()));
        runAt("2030-03-10T00:00:00");
        payouts.answered(payout(), "OK", "CHI1");
        runAt("2030-04-08T23:59:00");
        assertEquals(java.util.Set.of(sessions.get(1), sessions.get(2)),
                new java.util.HashSet<>(jdbc.sql("SELECT session_id FROM payout_lines WHERE result IS NULL").query(UUID.class).list()));
    }

    @Test
    void lateRunGivesTheSameListAsTheScheduledOne() throws Exception {
        paidPlan(15);
        account();
        scenario();
        runAt("2030-03-08T23:59:00");
        dispute();
        runAt("2030-03-10T00:00:00");
        payouts.answered(payout(), "OK", "CHI1");
        settledInMarch();
        runAt("2030-04-08T23:59:00");
        runAt("2030-04-10T00:00:00");
        List<String> stepped = closedList();
        assertEquals(List.of(
                "2030-03-01 " + sessions.get(0) + " 170000 PAYOUT", // taught in February, 72 hours old on the 8th
                "2030-03-01 " + sessions.get(1) + " 170000 LOCKED", // disputed on the 9th: listed, not paid
                "2030-04-01 " + sessions.get(1) + " 170000 PAYOUT", // decided for the tutor on 11/03
                "2030-04-01 " + sessions.get(2) + " 170000 PAYOUT", // accepted on 06/03, not 72 hours old on the 8th
                "2030-04-01 " + sessions.get(3) + " 170000 PAYOUT").stream().sorted().toList(), stepped); // taught in March
        assertEquals(170000, count("SELECT amount FROM payouts WHERE status = 'DONE'"));
        payouts.answered(payout(), "OK", "CHI2");

        DemoReset.run(dataSource);
        paidPlan(15);
        account();
        scenario();
        dispute();
        settledInMarch();
        runAt("2030-04-10T00:00:00");
        // Nobody could pay on 10/03, so the disputed session was already decided by then; the April list and all amounts are the same.
        assertEquals(stepped.stream().map(l -> l.replace("LOCKED", "CHANGED")).toList(), closedList());
        assertEquals(680000, count("SELECT sum(amount) FROM payouts"));
        assertEquals(2, count("SELECT count(*) FROM payouts"));
        jdbc.sql("SELECT id FROM payouts").query(UUID.class).list().forEach(id -> payouts.answered(id, "OK", "CHI" + id));
        assertEquals(680000, Books.balance(jdbc, "PAID_OUT"));
    }

    void scenario() {
        says(0, 1, "ACCEPTED", "2030-02-25T10:00:00", "2030-02-24");
        says(1, 1, "ACCEPTED", "2030-02-27T10:00:00", "2030-02-26");
        says(2, 1, "ACCEPTED", "2030-03-06T10:00:00", "2030-02-28");
        says(3, 1, "ACCEPTED", "2030-03-03T10:00:00", "2030-03-02");
    }

    void dispute() { says(1, 2, "LOCKED", "2030-03-09T09:00:00", "2030-02-26"); }

    void settledInMarch() { says(1, 3, "ACCEPTED", "2030-03-11T09:00:00", "2030-02-26"); }

    @Test
    void nothingIsClosedOrPaidWithoutBooking() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        when(booking.outcomes(any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_SERVICE_UNAVAILABLE", "x"));
        runAt("2030-03-08T23:59:00");
        assertEquals(0, count("SELECT count(*) FROM payout_batches WHERE month = '2030-03-01'"));
        // On payday booking answers, and knows of a case whose event never arrived.
        org.mockito.Mockito.reset(booking);
        when(booking.outcomes(any())).thenReturn(List.of(), List.of(new BookingClient.Outcome(sessions.get(0), 2, "SESSION", sessions.get(0), plan, learner,
                tutor, "LOCKED", vn("2030-03-09T20:00:00"), LocalDate.parse("2030-02-24"), null, UUID.randomUUID(), null, null)), List.of());
        runAt("2030-03-10T00:00:00");
        assertEquals("LOCKED", fund(0));
        assertEquals(510000, count("SELECT amount FROM payouts"));
    }

    @Test
    void tutorWithoutAccountIsPaidNextMonth() throws Exception {
        paidPlan(15);
        allAccepted();
        runAt("2030-03-10T00:00:00");
        assertEquals(4, count("SELECT count(*) FROM payout_lines WHERE result = 'NO_ACCOUNT'"));
        assertEquals(0, count("SELECT count(*) FROM payouts"));
        verify(notifier).send(eq(tutor), eq("PAYOUT_ACCOUNT_NEEDED"), any(), any(), eq("INCOME"), any());

        doReturn(false).when(partner).verifyAccount(any());
        String url = "/api/v1/payments/tutor/payout-account";
        String body = "{\"bankCode\":\"ACB\",\"accountNo\":\"123456000\",\"holder\":\"GIA SU A\"}";
        call(put(url).content(body), tutor, "TUTOR").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_REJECTED"));
        call(put(url).content(body), learner, "LEARNER").andExpect(status().isForbidden());
        call(put(url).content("{\"bankCode\":\"ACB\",\"accountNo\":\"12\",\"holder\":\"A\"}"), tutor, "TUTOR").andExpect(status().isBadRequest());
        doReturn(true).when(partner).verifyAccount(any());
        account();
        runAt("2030-04-10T00:00:00");
        assertEquals(680000, count("SELECT amount FROM payouts"));
    }

    /** The money goes to the PayPal email, never through the mock partner; a refused one is paid again after the email is corrected. */
    @Test
    void paypalAccountIsPaidInDollars() throws Exception {
        String url = "/api/v1/payments/tutor/payout-account";
        String good = "{\"bankCode\":\"PAYPAL\",\"accountNo\":\"giasu@example.com\",\"holder\":\"GIA SU A\"}";
        call(put(url).content(good), tutor, "TUTOR").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYPAL_UNAVAILABLE"));
        when(paypal.configured()).thenReturn(true);
        for (String bad : List.of(good.replace("giasu@example.com", "123456789"), good.replace("PAYPAL", "ACB"), good.replace("giasu@example.com", "giasu@x"))) {
            call(put(url).content(bad), tutor, "TUTOR").andExpect(status().isBadRequest());
        }
        paidPlan(15);
        call(put(url).content(good), tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$.accountNo").value("gi•••@example.com"));
        verify(partner, never()).verifyAccount(any());
        allAccepted();
        when(paypal.pay(any(), any(), anyLong(), any())).thenReturn(Optional.empty(), Optional.of(new PaypalClient.Order("B1", new BigDecimal("27.20"))));
        runAt("2030-03-10T00:00:00");
        UUID refused = payout();
        assertEquals("FAILED", text("SELECT status FROM payouts WHERE id = ?", refused));
        assertEquals("ELIGIBLE", fund(0));
        call(post("/api/v1/payments/admin/payouts/" + refused + "/retry"), admin, "ADMIN").andExpect(status().isOk());
        UUID order = jdbc.sql("SELECT id FROM payouts WHERE status = 'SENT'").query(UUID.class).single();
        verify(paypal).pay(order, "giasu@example.com", 680000, "Lumi chuyển tiền dạy");
        verify(partner, never()).payout(any(), any(), any(), anyLong(), any());
        assertEquals(vn("2030-04-08T23:59:00").toInstant(), jobs.nextDue().orElseThrow()); // PayPal does not hold the demo clock

        when(paypal.answer(order, "B1")).thenReturn(new PartnerClient.CommandResult(order, "PENDING", null), new PartnerClient.CommandResult(order, "OK", "5UW6"));
        runAt("2030-03-10T00:02:00");
        assertEquals("PAYING", fund(0));
        runAt("2030-03-10T00:04:00");
        assertEquals("PAID_OUT", fund(0));
        call(get("/api/v1/payments/tutor/income"), tutor, "TUTOR").andExpect(jsonPath("$.paypal").value(true))
                .andExpect(jsonPath("$.payouts[?(@.status == 'DONE')].usd").value(27.20)).andExpect(jsonPath("$.payouts[?(@.status == 'DONE')].reference").value("5UW6"));
        call(get("/api/v1/payments/admin/payout-batches/" + text("SELECT batch_id::text FROM payouts WHERE id = ?", order)), admin, "ADMIN")
                .andExpect(jsonPath("$.payouts[?(@.status == 'DONE')].accountNo").value("gi•••@example.com"));
    }

    @Test
    void refusedOrderIsPaidAgainByAnAdminOnce() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        UUID first = payout();
        payouts.answered(first, "REJECTED", null);
        assertEquals("ELIGIBLE", fund(0));
        says(0, 2, "LOCKED", "2030-03-10T08:00:00", "2030-02-24"); // disputed meanwhile
        String retry = "/api/v1/payments/admin/payouts/" + first + "/retry";
        call(post(retry), tutor, "TUTOR").andExpect(status().isForbidden());
        at("2030-03-10T09:00:00");
        call(post(retry), admin, "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.payouts.length()").value(2));
        UUID second = payout();
        assertNotEquals(first, second);
        verify(partner).payout(eq(second), eq(tutor), any(), eq(510000L), any());
        assertEquals(admin.toString(), text("SELECT requested_by::text FROM payouts WHERE id = ?", second));
        call(post(retry), admin, "ADMIN").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_PAY"));
        call(post("/api/v1/payments/admin/payouts/" + second + "/retry"), admin, "ADMIN").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYOUT_NOT_FAILED"));
        payouts.answered(second, "OK", "CHI2");
        assertEquals("PAID_OUT", fund(1));
        // A failed order does not start the 72 hours again: session 0 is free for April once its case ends.
        says(0, 3, "ACCEPTED", "2030-03-12T08:00:00", "2030-02-24");
        runAt("2030-04-10T00:00:00");
        assertEquals(170000, count("SELECT amount FROM payouts WHERE status = 'SENT'"));
    }

    @Test
    void lostAnswerIsLookedUpAndALostOrderSentAgainWithTheSameId() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        UUID order = payout();
        says(0, 2, "LOCKED", "2030-03-10T00:00:30", "2030-02-24"); // a case opens while the order is out
        doReturn(new PartnerClient.CommandResult(order, "NOT_FOUND", null)).when(partner).answer(order);
        runAt("2030-03-10T00:01:01");
        jobs.runDue();
        // The partner never got it: sent again without the session that is now in a case.
        verify(partner).payout(eq(order), any(), any(), eq(680000L), any());
        verify(partner).payout(eq(order), any(), any(), eq(510000L), any());
        assertEquals("LOCKED", fund(0));
        assertEquals("LOCKED", text("SELECT result FROM payout_lines WHERE session_id = ?", sessions.get(0)));
        doReturn(new PartnerClient.CommandResult(order, "OK", "CHI9")).when(partner).answer(order);
        runAt("2030-03-10T00:03:00");
        assertEquals("DONE", text("SELECT status FROM payouts WHERE id = ?", order));
        assertEquals("CHI9", text("SELECT reference FROM payouts WHERE id = ?", order));
        assertEquals(510000, count("SELECT amount FROM payouts WHERE id = ?", order));
        assertEquals("LOCKED", fund(0));
    }

    /** A refund decided while the order is out: no refund until the partner answers, then a recovery, or a plain refund. */
    @Test
    void refundDecidedDuringAPayoutWaitsForItsAnswer() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        says(0, 2, "REFUND", "2030-03-10T00:00:30", "2030-02-24");
        assertEquals("PAYING", fund(0));
        assertEquals(0, count("SELECT count(*) FROM refunds"));
        payouts.answered(payout(), "OK", "CHI1");
        assertEquals("PAID_OUT", fund(0));
        assertEquals(200000, count("SELECT amount FROM refunds WHERE session_id = ?", sessions.get(0))); // all of it for the learner
        assertEquals(170000, count("SELECT amount FROM recoveries WHERE session_id = ?", sessions.get(0)));
        assertEquals(90000, Books.balance(jdbc, "FEE"));
        says(0, 3, "LOCKED", "2030-03-11T00:00:00", "2030-02-24");
        says(0, 4, "REFUND", "2030-03-12T00:00:00", "2030-02-24");
        assertEquals(1, count("SELECT count(*) FROM refunds")); // the appeal was lost: nothing is sent twice

        // The partner refuses the refund: an admin orders it again, the row stays paid out.
        refunds.answered(jdbc.sql("SELECT id FROM refunds").query(UUID.class).single(), "REJECTED");
        UUID receipt = jdbc.sql("SELECT id FROM receipts").query(UUID.class).single();
        call(get("/api/v1/payments/admin/receipts/waiting"), admin, "ADMIN").andExpect(jsonPath("$.length()").value(1));
        call(post("/api/v1/payments/admin/receipts/" + receipt + "/refund").content("{\"sessionId\":\"" + sessions.get(0) + "\",\"note\":\"x\"}"), admin, "ADMIN")
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        refunds.answered(jdbc.sql("SELECT id FROM refunds WHERE status = 'PENDING'").query(UUID.class).single(), "OK");
        assertEquals("PAID_OUT", fund(0));

        String url = "/api/v1/payments/admin/recoveries/" + text("SELECT id::text FROM recoveries") + "/entries";
        call(post(url).content("{\"kind\":\"RECOVERED\",\"amount\":170001,\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isBadRequest());
        call(post(url).content("{\"kind\":\"SETTLED\",\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isBadRequest());
        call(post(url).content("{\"kind\":\"RECOVERED\",\"amount\":100000,\"note\":\"Chuyển khoản\"}"), tutor, "TUTOR").andExpect(status().isForbidden());
        call(post(url).content("{\"kind\":\"RECOVERED\",\"amount\":100000,\"note\":\"Chuyển khoản\"}"), admin, "ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].recovery.status").value("DUE")).andExpect(jsonPath("$[0].recovery.recovered").value(100000));
        Books.check(jdbc);
        assertEquals(-70000, Books.balance(jdbc, "RECEIVABLE"));
        call(post(url).content("{\"kind\":\"HARD_TO_RECOVER\",\"note\":\"Không liên lạc được\"}"), admin, "ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].recovery.status").value("HARD_TO_RECOVER")).andExpect(jsonPath("$[0].entries.length()").value(2));
        call(post(url).content("{\"kind\":\"RECOVERED\",\"amount\":1,\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isConflict());
        assertEquals(0, Books.balance(jdbc, "RECEIVABLE"));
        assertEquals(-70000, Books.balance(jdbc, "LOSS"));
    }

    /** The email about a session came back after the tutor was paid: listed while it is looked at, and the books do not move. */
    @Test
    void paidMoneyUnderReviewAgainIsListedAndStays() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        says(0, 2, "LOCKED", "2030-03-10T00:00:30", "2030-02-24"); // the order is already out
        payouts.answered(payout(), "OK", "CHI1");
        assertEquals("PAID_OUT", fund(0));
        String url = "/api/v1/payments/admin/at-risk";
        call(get(url), admin, "ADMIN").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].amount").value(170000))
                .andExpect(jsonPath("$[0].sessionId").value(sessions.get(0).toString()));
        assertEquals(0, count("SELECT count(*) FROM refunds"));
        says(0, 3, "ACCEPTED", "2030-03-11T00:00:00", "2030-02-24");
        call(get(url), admin, "ADMIN").andExpect(jsonPath("$.length()").value(0));
        assertEquals(0, count("SELECT count(*) FROM recoveries"));
        Books.check(jdbc);
    }

    @Test
    void refundDecidedDuringAPayoutThatFailsIsAPlainRefund() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        says(0, 2, "REFUND", "2030-03-10T00:00:30", "2030-02-24");
        says(1, 2, "LOCKED", "2030-03-10T00:00:30", "2030-02-24");
        payouts.answered(payout(), "REJECTED", null);
        assertEquals("REFUNDING", fund(0));
        assertEquals("LOCKED", fund(1));
        assertEquals("ELIGIBLE", fund(2));
        assertEquals(0, count("SELECT count(*) FROM recoveries"));
    }

    /** Refunded after the payout, given back by the tutor, then the tutor wins the appeal: Lumi owes them what they gave back. */
    @Test
    void tutorWinsAfterGivingTheMoneyBack() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        payouts.answered(payout(), "OK", "CHI1");
        says(0, 2, "REFUND", "2030-03-11T00:00:00", "2030-02-24");
        call(post("/api/v1/payments/admin/recoveries/" + text("SELECT id::text FROM recoveries") + "/entries")
                .content("{\"kind\":\"RECOVERED\",\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isOk());
        says(0, 3, "ACCEPTED", "2030-03-12T00:00:00", "2030-02-24");
        String owed = text("SELECT id::text FROM recoveries WHERE direction = 'TO_TUTOR' AND amount = 170000");
        call(post("/api/v1/payments/admin/recoveries/" + owed + "/entries").content("{\"kind\":\"SETTLED\",\"note\":\"Đã chuyển\"}"), admin, "ADMIN")
                .andExpect(status().isOk());
        assertEquals(-170000, Books.balance(jdbc, "LOSS"));
        assertEquals(1, count("SELECT count(*) FROM refunds"));
    }

    /** Part given back, then the tutor wins: nothing more can be recorded as recovered, what was given back is owed to them. */
    @Test
    void nothingMoreIsRecoveredOnceTheTutorWins() throws Exception {
        paidPlan(15);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        payouts.answered(payout(), "OK", "CHI1");
        says(0, 2, "REFUND", "2030-03-11T00:00:00", "2030-02-24");
        String url = "/api/v1/payments/admin/recoveries/" + text("SELECT id::text FROM recoveries") + "/entries";
        call(post(url).content("{\"kind\":\"RECOVERED\",\"amount\":50000,\"note\":\"x\"}"), admin, "ADMIN").andExpect(status().isOk());
        says(0, 3, "ACCEPTED", "2030-03-12T00:00:00", "2030-02-24");
        assertEquals(50000, count("SELECT amount FROM recoveries WHERE direction = 'TO_TUTOR'"));
        call(post(url).content("{\"kind\":\"RECOVERED\",\"amount\":50000,\"note\":\"y\"}"), admin, "ADMIN")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("APPEAL_WON"));
        call(post(url).content("{\"kind\":\"HARD_TO_RECOVER\",\"note\":\"Không thu nữa\"}"), admin, "ADMIN").andExpect(status().isOk());
    }

    @Test
    void feeOf100PercentIsSettledWithoutAnOrder() throws Exception {
        paidPlan(100);
        allAccepted();
        runAt("2030-03-10T00:00:00");
        assertEquals("PAID_OUT", fund(0));
        assertEquals(800000, Books.balance(jdbc, "FEE"));
        verify(partner, never()).payout(any(), any(), any(), anyLong(), any());
        // A refund after that only gives Lumi's fee back: the tutor never had anything.
        says(0, 2, "REFUND", "2030-03-11T00:00:00", "2030-02-24");
        assertEquals(0, count("SELECT count(*) FROM recoveries"));
        assertEquals(600000, Books.balance(jdbc, "FEE"));
    }

    @Test
    void feeOf0PercentGivesTheTutorEverything() throws Exception {
        paidPlan(0);
        account();
        allAccepted();
        runAt("2030-03-10T00:00:00");
        payouts.answered(payout(), "OK", "CHI1");
        assertEquals(800000, Books.balance(jdbc, "PAID_OUT"));
        assertEquals(0, Books.balance(jdbc, "FEE"));
    }

    /** A penalty paid in March belongs to March, whatever month the missed session was in. */
    @Test
    void penaltyIsPaidInTheMonthAfterItWasPaid() throws Exception {
        paidPlan(15);
        account();
        UUID penalty = UUID.randomUUID();
        at("2030-03-02T08:00:00");
        says(0, 1, "LOCKED", "2030-02-28T10:00:00", "2030-02-28");
        settlement.apply(new BookingClient.Outcome(penalty, 1, "PENALTY", sessions.get(0), plan, learner, tutor, "DUE", vn("2030-02-28T10:00:00"),
                LocalDate.parse("2030-02-28"), vn("2030-03-07T10:00:00"), null, null, null));
        UUID charge = UUID.fromString(JsonPath.read(call(post("/api/v1/payments/penalties/" + penalty + "/charges"), learner, "LEARNER")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id"));
        receipts.onPartnerReport(new PartnerClient.PaymentReport(charge, "PAY" + UUID.randomUUID(), "PAID", 100000L, AppTime.now()), "{}");
        says(0, 2, "REOPENED", "2030-03-02T08:00:01", "2030-02-28");
        runAt("2030-03-10T00:00:00");
        assertEquals(0, count("SELECT count(*) FROM payout_lines"));
        runAt("2030-04-10T00:00:00");
        assertEquals(100000, count("SELECT amount FROM payouts")); // all of it, no fee; the session itself is still to be taught
        payouts.answered(payout(), "OK", "CHI1");
        assertEquals("HELD", text("SELECT status FROM session_funds WHERE session_id = ? AND kind = 'SESSION'", sessions.get(0)));
        assertEquals(0, Books.balance(jdbc, "FEE"));
    }
}
