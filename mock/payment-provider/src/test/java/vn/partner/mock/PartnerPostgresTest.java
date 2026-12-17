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

/** API key, idempotent commands, hold modes and the held-back webhook. Skipped without Docker. */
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

        UUID hold = UUID.randomUUID();
        assertEquals("REJECTED", partner.command(hold, "HOLD", id, 750_000, "http://127.0.0.1:1/hook"));
        assertEquals("REJECTED", partner.command(hold, "HOLD", id, 750_000, "http://127.0.0.1:1/hook"));
        UUID refund = UUID.randomUUID();
        assertEquals("OK", partner.command(refund, "REFUND_CHARGE", id, 750_000, "http://127.0.0.1:1/hook"));
        mvc.perform(get("/api/commands/" + refund).header("X-Api-Key", "test-key")).andExpect(jsonPath("$.result").value("OK"));
        mvc.perform(get("/api/commands/" + UUID.randomUUID()).header("X-Api-Key", "test-key")).andExpect(jsonPath("$.result").value("NOT_FOUND"));
    }

    @Test
    void webhookSignatureIsHmacOfTheBody() {
        // Known HMAC-SHA256("test-secret", "{}"), computed independently with openssl.
        assertEquals("2f59040b63b7200598444239da2c9a4f3abc5c434259b23126d72514dab8cd09", partner.sign("{}"));
    }
}
