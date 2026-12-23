package vn.giasu.payment.partner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

/** The answers are the ones PayPal Sandbox gave on 2026-12-24, shortened. */
class PaypalClientTest {
    private record Answer(int status, String body) {}

    private final Map<String, Answer> answers = new ConcurrentHashMap<>();
    private final List<String> bodies = new ArrayList<>();
    private final UUID id = UUID.randomUUID();
    private HttpServer server;
    private PaypalClient paypal;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", e -> {
            bodies.add(new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Answer a = answers.get(e.getRequestMethod() + " " + e.getRequestURI().getPath());
            byte[] body = a.body().getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().add("Content-Type", "application/json");
            e.sendResponseHeaders(a.status(), body.length);
            e.getResponseBody().write(body);
            e.close();
        });
        server.start();
        paypal = client("id");
        answers.put("POST /v1/oauth2/token", new Answer(200, "{\"access_token\":\"T\",\"token_type\":\"Bearer\"}"));
    }

    @AfterEach
    void stop() { server.stop(0); }

    private PaypalClient client(String clientId) {
        return new PaypalClient("http://localhost:" + server.getAddress().getPort(), clientId, "secret", new BigDecimal("25000"));
    }

    private void created(int status, String body) { answers.put("POST /v1/payments/payouts", new Answer(status, body)); }

    private void item(String status) { item(status, "SUCCESS"); }

    private void item(String status, String batch) {
        answers.put("GET /v1/payments/payouts/B1", new Answer(200, "{\"batch_header\":{\"payout_batch_id\":\"B1\",\"batch_status\":\"" + batch + "\"},\"items\":[{"
                + "\"payout_item_id\":\"I1\",\"transaction_id\":\"5UW641433N663304B\",\"transaction_status\":\"" + status + "\"}]}"));
    }

    @Test
    void sendsDollarsUnderThePayoutId() {
        created(201, "{\"batch_header\":{\"payout_batch_id\":\"B1\",\"batch_status\":\"PENDING\"},\"links\":[]}");
        assertEquals(new PaypalClient.Order("B1", new BigDecimal("27.20")), paypal.pay(id, "gs@example.com", 680000, "Lumi hoàn tiền học").orElseThrow());
        String sent = bodies.getLast();
        assertTrue(sent.contains("\"sender_batch_id\":\"" + id + "\"") && sent.contains("\"27.20\"") && sent.contains("gs@example.com") && sent.contains("Lumi hoàn tiền học"), sent);
        assertEquals(new BigDecimal("0.01"), paypal.usd(1)); // never nothing
    }

    @Test
    void anOrderPaypalAlreadyHasIsFoundNotRefused() {
        created(400, "{\"name\":\"USER_BUSINESS_ERROR\",\"details\":[{\"field\":\"SENDER_BATCH_ID\",\"location\":\"body\",\"issue\":\"Batch with given sender_batch_id already exists\","
                + "\"link\":[{\"href\":\"https://api.sandbox.paypal.com/v1/payments/payouts/B1\",\"rel\":\"self\"}]}],\"links\":[]}");
        assertEquals("B1", paypal.pay(id, "gs@example.com", 680000, "Lumi hoàn tiền học").orElseThrow().batchId());
    }

    @Test
    void refusedForGoodOrTriedAgain() {
        created(422, "{\"name\":\"INSUFFICIENT_FUNDS\",\"message\":\"x\"}");
        assertTrue(paypal.pay(id, "gs@example.com", 680000, "Lumi hoàn tiền học").isEmpty());
        for (int status : List.of(403, 429, 500)) {
            created(status, "{\"name\":\"X\"}");
            assertThrows(RestClientException.class, () -> paypal.pay(id, "gs@example.com", 680000, "Lumi hoàn tiền học"));
        }
        assertThrows(RestClientException.class, () -> client("").pay(id, "gs@example.com", 680000, "Lumi hoàn tiền học"));
    }

    @Test
    void answers() {
        item("SUCCESS");
        assertEquals(new PartnerClient.CommandResult(id, "OK", "5UW641433N663304B"), paypal.answer(id, "B1"));
        item("PENDING");
        assertEquals("PENDING", paypal.answer(id, "B1").result());
        item("FAILED");
        assertEquals("REJECTED", paypal.answer(id, "B1").result());
        // No PayPal account behind the email: called back.
        item("UNCLAIMED", "PROCESSING"); // PayPal would answer BATCH_NOT_COMPLETED to a cancel
        assertEquals("PENDING", paypal.answer(id, "B1").result());
        item("UNCLAIMED");
        answers.put("POST /v1/payments/payouts-item/I1/cancel", new Answer(200, "{\"payout_item_id\":\"I1\",\"transaction_status\":\"RETURNED\"}"));
        assertEquals("REJECTED", paypal.answer(id, "B1").result());
        answers.put("GET /v1/payments/payouts/B1", new Answer(200, "{\"batch_header\":{\"payout_batch_id\":\"B1\",\"batch_status\":\"DENIED\"}}"));
        assertEquals("REJECTED", paypal.answer(id, "B1").result());
    }
}
