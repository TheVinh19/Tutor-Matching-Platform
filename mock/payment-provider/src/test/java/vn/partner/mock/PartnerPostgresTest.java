package vn.partner.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.junit.jupiter.api.BeforeEach;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** API key, idempotent refunds, refund modes and the held-back webhook. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"partner.api-key=test-key", "partner.webhook-secret=test-secret"})
class PartnerPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void setUp() { mvc = MockMvcBuilders.webAppContextSetup(context).build(); }
    @Autowired Partner partner;

    String charge(UUID id) {
        return """
                {"chargeId":"%s","amount":800000,"expiresAt":"2030-01-01T00:00:00Z","returnUrl":"http://app/back","webhookUrl":"http://127.0.0.1:1/hook"}"""
                .formatted(id);
    }

    @Test
    void apiNeedsKeyAndCommandsAreIdempotent() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/charges").contentType(MediaType.APPLICATION_JSON).content(charge(id))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/charges").header("X-Api-Key", "test-key").contentType(MediaType.APPLICATION_JSON).content(charge(id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.payUrl").value("http://localhost:9000/pay/" + id));

        partner.pay(id, 750_000, false, "REJECT");
        // Held-back webhook: the lookup does not report the payment yet.
        mvc.perform(get("/api/charges/" + id).header("X-Api-Key", "test-key")).andExpect(jsonPath("$.status").value("PENDING"));
        partner.sendPaymentWebhook(id);
        mvc.perform(get("/api/charges/" + id).header("X-Api-Key", "test-key"))
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.paidAmount").value(750000));

        String txn = partner.charge(id).orElseThrow().providerRef();
        String hook = "http://127.0.0.1:1/hook";
        UUID refused = UUID.randomUUID();
        assertEquals("REJECTED", partner.refund(refused, "PARTNER_MOCK", txn, null, 750_000, hook));
        assertEquals("REJECTED", partner.refund(refused, "PARTNER_MOCK", txn, null, 750_000, hook)); // same order, same answer
        UUID refund = UUID.randomUUID();
        assertEquals("OK", partner.refund(refund, "PARTNER_MOCK", txn, null, 750_000, hook)); // a new order goes through
        mvc.perform(get("/api/commands/" + refund).header("X-Api-Key", "test-key")).andExpect(jsonPath("$.result").value("OK"));
        mvc.perform(get("/api/commands/" + UUID.randomUUID()).header("X-Api-Key", "test-key")).andExpect(jsonPath("$.result").value("NOT_FOUND"));
    }

    /** A transaction of another provider is refunded too; holds no longer exist. */
    @Test
    void refundsByOriginalTransactionOnly() throws Exception {
        String order = """
                {"commandId":"%s","kind":"%s","provider":"SEPAY_SANDBOX","providerTxn":"92704","amount":%d,"webhookUrl":"http://127.0.0.1:1/hook"}""";
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/commands").header("X-Api-Key", "test-key").contentType(MediaType.APPLICATION_JSON).content(order.formatted(id, "REFUND", 200000)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("ACCEPTED"));
        assertEquals("OK", partner.result(id).orElseThrow());
        for (String bad : java.util.List.of(order.formatted(UUID.randomUUID(), "HOLD", 200000), order.formatted(UUID.randomUUID(), "REFUND", 0))) {
            mvc.perform(post("/api/commands").header("X-Api-Key", "test-key").contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest());
        }
    }

    /** To the learner's own account: the number picks the case, apart from what payouts did with it. */
    @Test
    void refundToAnAccount() {
        String hook = "http://127.0.0.1:1/hook";
        Partner.Account refusedOnce = new Partner.Account("VCB", "77777999", "BINH");
        UUID first = UUID.randomUUID();
        assertEquals("REJECTED", partner.refund(first, "SEPAY_SANDBOX", "92705", refusedOnce, 200000, hook));
        assertEquals("REJECTED", partner.refund(first, "SEPAY_SANDBOX", "92705", refusedOnce, 200000, hook));
        assertEquals("OK", partner.refund(UUID.randomUUID(), "SEPAY_SANDBOX", "92705", refusedOnce, 200000, hook));
        assertEquals("OK", partner.refund(UUID.randomUUID(), "SEPAY_SANDBOX", "92705", new Partner.Account("VCB", "123456789", "BINH"), 200000, hook));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> partner.refund(UUID.randomUUID(), "SEPAY_SANDBOX", "92705", new Partner.Account("VCB", "123456000", "BINH"), 200000, hook));
    }

    @Test
    void payoutsByTutorAndDemoAccountNumbers() throws Exception {
        String hook = "http://127.0.0.1:1/hook";
        String order = """
                {"commandId":"%s","kind":"PAYOUT","tutorId":"%s","account":{"bankCode":"ACB","accountNo":"%s","holder":"GIA SU"},
                 "amount":%d,"lines":[{"sessionId":"%s","amount":170000},{"sessionId":"%s","amount":100000}],"webhookUrl":"%s"}""";
        UUID id = UUID.randomUUID();
        UUID s = UUID.randomUUID();
        mvc.perform(post("/api/commands").header("X-Api-Key", "test-key").contentType(MediaType.APPLICATION_JSON)
                .content(order.formatted(id, UUID.randomUUID(), "12345678", 270000, s, s, hook))).andExpect(status().isOk());
        mvc.perform(get("/api/commands/" + id).header("X-Api-Key", "test-key")).andExpect(jsonPath("$.result").value("OK"))
                .andExpect(jsonPath("$.reference").value(org.hamcrest.Matchers.startsWith("CHI")));
        mvc.perform(post("/api/commands").header("X-Api-Key", "test-key").contentType(MediaType.APPLICATION_JSON)
                .content(order.formatted(UUID.randomUUID(), UUID.randomUUID(), "12345678", 270001, s, s, hook))).andExpect(status().isBadRequest());

        Partner.Account refusedOnce = new Partner.Account("ACB", "12345999", "GIA SU");
        java.util.List<Partner.Line> lines = java.util.List.of(new Partner.Line(s, 170000));
        UUID first = UUID.randomUUID();
        assertEquals("REJECTED", partner.payout(first, UUID.randomUUID(), refusedOnce, 170000, lines, hook));
        assertEquals("REJECTED", partner.payout(first, UUID.randomUUID(), refusedOnce, 170000, lines, hook));
        assertEquals("OK", partner.payout(UUID.randomUUID(), UUID.randomUUID(), refusedOnce, 170000, lines, hook));

        for (String[] c : new String[][] {{"12345678", "VERIFIED"}, {"12345000", "REJECTED"}, {"12ab", "REJECTED"}}) {
            mvc.perform(post("/api/accounts/verify").header("X-Api-Key", "test-key").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"bankCode\":\"ACB\",\"accountNo\":\"" + c[0] + "\",\"holder\":\"GIA SU\"}")).andExpect(jsonPath("$.result").value(c[1]));
        }
        mvc.perform(post("/api/accounts/verify").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }

    /** Payments on this page, refunds and payouts of a period; a payment whose webhook is held back is listed all the same. */
    @Test
    void statementListsWhatHappenedInThePeriod() throws Exception {
        java.time.Instant from = java.time.Instant.now().minusSeconds(60), to = from.plusSeconds(3600);
        UUID charge = UUID.randomUUID(), unpaid = UUID.randomUUID(), refund = UUID.randomUUID(), payout = UUID.randomUUID();
        for (UUID id : java.util.List.of(charge, unpaid)) {
            partner.createCharge(id, 800_000, java.time.OffsetDateTime.now().plusMinutes(10), "http://app/back", "http://127.0.0.1:1/hook", null);
        }
        partner.pay(charge, 800_000, false, "OK");
        String txn = partner.charge(charge).orElseThrow().providerRef();
        partner.refund(refund, "PARTNER_MOCK", txn, null, 800_000, "http://127.0.0.1:1/hook");
        partner.payout(payout, UUID.randomUUID(), new Partner.Account("ACB", "12345678", "GIA SU"), 170000,
                java.util.List.of(new Partner.Line(UUID.randomUUID(), 170000)), "http://127.0.0.1:1/hook");
        String csv = mvc.perform(get("/api/statement").param("from", from.toString()).param("to", to.toString()).header("X-Api-Key", "test-key"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<String> lines = csv.lines().toList();
        assertEquals("type,id,order,amount,status,at", lines.get(0));
        for (String start : java.util.List.of("PAYMENT," + txn + "," + charge + ",800000,PAID,", "REFUND," + refund + "," + txn + ",800000,OK,", "PAYOUT," + payout + ",CHI")) {
            assertEquals(1, lines.stream().filter(l -> l.startsWith(start) && l.endsWith("Z")).count(), start + "\n" + csv);
        }
        org.junit.jupiter.api.Assertions.assertFalse(csv.contains(unpaid.toString()));
        mvc.perform(get("/api/statement").param("from", to.toString()).param("to", to.plusSeconds(1).toString()).header("X-Api-Key", "test-key"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string("type,id,order,amount,status,at\n"));
        mvc.perform(get("/api/statement").param("from", from.toString()).param("to", to.toString())).andExpect(status().isUnauthorized());
    }

    @Test
    void noBalanceChangesNothing() throws Exception {
        UUID id = UUID.randomUUID();
        partner.createCharge(id, 800_000, java.time.OffsetDateTime.now().plusMinutes(10), "http://app/back", "http://127.0.0.1:1/hook", null);
        mvc.perform(post("/pay/" + id).param("action", "poor")).andExpect(status().isSeeOther())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Location", "/pay/" + id + "?error=balance"));
        assertEquals("PENDING", partner.charge(id).orElseThrow().status());
        mvc.perform(get("/pay/" + id).param("error", "balance")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("Số dư không đủ")));
    }

    UUID pending() {
        UUID id = UUID.randomUUID();
        partner.createCharge(id, 800_000, java.time.OffsetDateTime.now().plusMinutes(10), "http://app/back", "http://127.0.0.1:1/hook", "HD-TEST01");
        return id;
    }

    org.springframework.test.web.servlet.ResultActions card(UUID id, String number) throws Exception {
        return mvc.perform(post("/pay/" + id).param("action", "card").param("method", "ATM").param("number", number)
                .param("holder", "NGUYEN VAN A").param("date", "03/24"));
    }

    org.springframework.test.web.servlet.ResultActions otp(UUID id, String code) throws Exception {
        return mvc.perform(post("/pay/" + id).param("action", "otp").param("otp", code));
    }

    static org.springframework.test.web.servlet.ResultMatcher goesTo(String location) {
        return org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Location", location);
    }

    @Test
    void cardThenOtpPays() throws Exception {
        UUID id = pending();
        mvc.perform(get("/pay/" + id).param("step", "atm")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("HD-TEST01"), org.hamcrest.Matchers.containsString("Lumi Pay"))));
        card(id, "9704 0000 0000 0018").andExpect(goesTo("/pay/" + id + "?step=otp"));
        // An OTP before the card form is refused: the step needs a card that passed.
        UUID noCard = pending();
        otp(noCard, "123456").andExpect(goesTo("/pay/" + noCard));
        assertEquals("PENDING", partner.charge(noCard).orElseThrow().status());

        otp(id, "123456").andExpect(goesTo("http://app/back"));
        Partner.Charge c = partner.charge(id).orElseThrow();
        assertEquals("PAID", c.status());
        assertEquals(800_000L, c.paidAmount());
    }

    @Test
    void invalidCardIsOnlyAnError() throws Exception {
        UUID id = pending();
        card(id, "9704000000000042").andExpect(goesTo("/pay/" + id + "?step=atm&error=invalid"));
        assertEquals("PENDING", partner.charge(id).orElseThrow().status());
        mvc.perform(get("/pay/" + id).param("step", "atm").param("error", "invalid"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("Thẻ không hợp lệ")));
    }

    @Test
    void declinedCardsFailWithAReason() throws Exception {
        for (String[] c : new String[][] {{"9704000000000026", Partner.CARD_DECLINED_BALANCE}, {"9704000000000034", Partner.CARD_LOCKED}}) {
            UUID id = pending();
            card(id, c[0]).andExpect(goesTo("http://app/back"));
            assertEquals("FAILED", partner.charge(id).orElseThrow().status());
            mvc.perform(get("/api/charges/" + id).header("X-Api-Key", "test-key"))
                    .andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.reason").value(c[1]));
        }
    }

    /** Two tabs on one charge share the count: two wrong in one tab, one in the other, and the charge is gone for both. */
    @Test
    void threeWrongOtpsFailTheChargeAcrossTabs() throws Exception {
        UUID id = pending();
        card(id, "9704000000000018");
        otp(id, "000000").andExpect(goesTo("/pay/" + id + "?step=otp&error=otp&left=2"));
        otp(id, "111111").andExpect(goesTo("/pay/" + id + "?step=otp&error=otp&left=1"));
        otp(id, "222222").andExpect(goesTo("http://app/back"));
        Partner.Charge c = partner.charge(id).orElseThrow();
        assertEquals("FAILED", c.status());
        assertEquals(Partner.OTP_FAILED, c.failReason());
        otp(id, "123456");
        assertEquals("FAILED", partner.charge(id).orElseThrow().status()); // the right OTP after that pays nothing
    }

    @Test
    void deadlineIsCheckedWhenTheOtpIsConfirmed() throws Exception {
        UUID id = pending();
        card(id, "9704000000000018").andExpect(goesTo("/pay/" + id + "?step=otp"));
        partner.setShift(java.time.Duration.ofMinutes(11).toMillis()); // the page stays open past the deadline
        try {
            otp(id, "123456").andExpect(goesTo("http://app/back"));
            Partner.Charge c = partner.charge(id).orElseThrow();
            assertEquals("FAILED", c.status());
            assertEquals(Partner.EXPIRED, c.failReason());
            UUID qr = pending(); // made at real time, also past due on the shifted clock
            mvc.perform(post("/pay/" + qr).param("action", "qr"));
            assertEquals(Partner.EXPIRED, partner.charge(qr).orElseThrow().failReason());
        } finally {
            partner.setShift(0);
        }
    }

    @Test
    void qrPaysAndCancelFails() throws Exception {
        UUID qr = pending();
        mvc.perform(post("/pay/" + qr).param("action", "qr")).andExpect(goesTo("http://app/back"));
        assertEquals("PAID", partner.charge(qr).orElseThrow().status());
        UUID cancelled = pending();
        mvc.perform(post("/pay/" + cancelled).param("action", "cancel")).andExpect(goesTo("http://app/back"));
        assertEquals(Partner.CANCELLED, partner.charge(cancelled).orElseThrow().failReason());
        // The scripted direct payment of the demo script and the Postman collection still works.
        UUID direct = pending();
        mvc.perform(post("/pay/" + direct).param("action", "pay")).andExpect(status().isSeeOther());
        assertEquals("PAID", partner.charge(direct).orElseThrow().status());
    }

    @Test
    void webhookSignatureIsHmacOfTheBody() {
        // Known HMAC-SHA256("test-secret", "{}"), computed independently with openssl.
        assertEquals("2f59040b63b7200598444239da2c9a4f3abc5c434259b23126d72514dab8cd09", partner.sign("{}"));
    }
}
