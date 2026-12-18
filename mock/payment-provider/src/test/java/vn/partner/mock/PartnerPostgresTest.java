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
        assertEquals("REJECTED", partner.refund(refused, "PARTNER_MOCK", txn, 750_000, hook));
        assertEquals("REJECTED", partner.refund(refused, "PARTNER_MOCK", txn, 750_000, hook)); // same order, same answer
        UUID refund = UUID.randomUUID();
        assertEquals("OK", partner.refund(refund, "PARTNER_MOCK", txn, 750_000, hook)); // a new order goes through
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
            partner.createCharge(id, 800_000, java.time.OffsetDateTime.now().plusMinutes(10), "http://app/back", "http://127.0.0.1:1/hook");
        }
        partner.pay(charge, 800_000, false, "OK");
        String txn = partner.charge(charge).orElseThrow().providerRef();
        partner.refund(refund, "PARTNER_MOCK", txn, 800_000, "http://127.0.0.1:1/hook");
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
        partner.createCharge(id, 800_000, java.time.OffsetDateTime.now().plusMinutes(10), "http://app/back", "http://127.0.0.1:1/hook");
        mvc.perform(post("/pay/" + id).param("action", "poor")).andExpect(status().isSeeOther())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Location", "/pay/" + id + "?error=balance"));
        assertEquals("PENDING", partner.charge(id).orElseThrow().status());
        mvc.perform(get("/pay/" + id).param("error", "balance")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(org.hamcrest.Matchers.containsString("Số dư không đủ")));
    }

    @Test
    void webhookSignatureIsHmacOfTheBody() {
        // Known HMAC-SHA256("test-secret", "{}"), computed independently with openssl.
        assertEquals("2f59040b63b7200598444239da2c9a4f3abc5c434259b23126d72514dab8cd09", partner.sign("{}"));
    }
}
