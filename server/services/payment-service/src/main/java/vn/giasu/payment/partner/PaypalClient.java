package vn.giasu.payment.partner;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** PayPal Sandbox Payouts (docs/mock-contract.md): pays a tutor's test PayPal account in USD. Follows real time, not the demo clock. */
@Component
public class PaypalClient {
    private static final Logger log = LoggerFactory.getLogger(PaypalClient.class);
    /** The bank code of an account that is a PayPal email. */
    public static final String BANK = "PAYPAL";
    private static final BigDecimal CENT = new BigDecimal("0.01");

    /** An order PayPal took: its id there and the amount sent. */
    public record Order(String batchId, BigDecimal usd) {}

    record Token(@JsonProperty("access_token") String value) {}
    record Created(@JsonProperty("batch_header") Header header) {}
    record Header(@JsonProperty("payout_batch_id") String id, @JsonProperty("batch_status") String status) {}
    record Batch(@JsonProperty("batch_header") Header header, List<Item> items) {}
    record Item(@JsonProperty("payout_item_id") String id, @JsonProperty("transaction_id") String transaction, @JsonProperty("transaction_status") String status) {}
    record Problem(String name, List<Detail> details) {}
    record Detail(String field, String issue, List<Link> link) {}
    record Link(String href) {}

    private final RestClient http;
    private final String clientId;
    private final String secret;
    private final BigDecimal vndPerUsd;

    PaypalClient(@Value("${payment.paypal.api-url}") String url, @Value("${payment.paypal.client-id}") String clientId,
                 @Value("${payment.paypal.client-secret}") String secret, @Value("${payment.paypal.vnd-per-usd}") BigDecimal vndPerUsd) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        requests.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().baseUrl(url).requestFactory(requests).build();
        this.clientId = clientId;
        this.secret = secret;
        this.vndPerUsd = vndPerUsd;
    }

    public boolean configured() { return !clientId.isBlank() && !secret.isBlank(); }

    BigDecimal usd(long vnd) { return BigDecimal.valueOf(vnd).divide(vndPerUsd, 2, RoundingMode.HALF_UP).max(CENT); }

    /**
     * Sends one order (payoutId: a payout or a refund of ours; subject: of PayPal's mail to them); empty when PayPal refuses it for good. PayPal takes a payoutId once (for 30 days), so after a lost answer the same
     * call finds the first order instead of paying twice.
     */
    public Optional<Order> pay(UUID payoutId, String email, long vnd, String subject) {
        String token = token();
        BigDecimal usd = usd(vnd);
        try {
            Created created = http.post().uri("/v1/payments/payouts").headers(h -> h.setBearerAuth(token)).contentType(MediaType.APPLICATION_JSON).body(Map.of(
                    "sender_batch_header", Map.of("sender_batch_id", payoutId.toString(), "email_subject", subject),
                    "items", List.of(Map.of("recipient_type", "EMAIL", "receiver", email, "sender_item_id", payoutId.toString(), "note", "Lumi " + payoutId,
                            "amount", Map.of("value", usd.toPlainString(), "currency", "USD"))))).retrieve().body(Created.class);
            return Optional.of(new Order(created.header().id(), usd));
        } catch (HttpClientErrorException e) {
            // Our keys, their limits: not about this order, so it is tried again.
            if (List.of(401, 403, 408, 429).contains(e.getStatusCode().value())) throw e;
            Problem problem = e.getResponseBodyAs(Problem.class);
            Optional<String> first = duplicateOf(problem);
            if (first.isEmpty()) log.warn("PayPal refused payout {}: {} {}", payoutId, e.getStatusCode(), problem == null ? "" : problem.name());
            return first.map(id -> new Order(id, usd));
        }
    }

    /**
     * OK, REJECTED, or PENDING while PayPal is still at it. Money for an email without a PayPal account would wait there for 30 days:
     * it is called back, so that an admin can pay again once the email is corrected.
     */
    public PartnerClient.CommandResult answer(UUID payoutId, String batchId) {
        String token = token();
        Batch batch = http.get().uri("/v1/payments/payouts/{id}", batchId).headers(h -> h.setBearerAuth(token)).retrieve().body(Batch.class);
        if (batch.items() == null || batch.items().isEmpty()) {
            return new PartnerClient.CommandResult(payoutId, List.of("DENIED", "CANCELED").contains(batch.header().status()) ? "REJECTED" : "PENDING", null);
        }
        Item item = batch.items().getFirst();
        // PayPal lets go of an item only once the whole batch is done.
        if ("UNCLAIMED".equals(item.status()) && "SUCCESS".equals(batch.header().status())) {
            item = http.post().uri("/v1/payments/payouts-item/{id}/cancel", item.id()).headers(h -> h.setBearerAuth(token)).retrieve().body(Item.class);
        }
        String result = switch (Objects.toString(item.status(), "")) {
            case "SUCCESS" -> "OK";
            case "FAILED", "DENIED", "BLOCKED", "RETURNED", "REFUNDED", "REVERSED" -> "REJECTED";
            default -> "PENDING";
        };
        if ("REJECTED".equals(result)) log.warn("PayPal did not pay {}: {}", payoutId, item.status());
        return new PartnerClient.CommandResult(payoutId, result, item.transaction());
    }

    /** shortcut: a new token for every call; keep it for its nine hours when there are many payouts. */
    private String token() {
        if (!configured()) throw new RestClientException("PayPal is not configured");
        return http.post().uri("/v1/oauth2/token").headers(h -> h.setBasicAuth(clientId, secret)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body("grant_type=client_credentials").retrieve().body(Token.class).value();
    }

    /** The order PayPal already has under this payoutId; it answers with a link to it. */
    private static Optional<String> duplicateOf(Problem problem) {
        if (problem == null || problem.details() == null) return Optional.empty();
        return problem.details().stream().filter(d -> "SENDER_BATCH_ID".equalsIgnoreCase(d.field()) && d.link() != null).flatMap(d -> d.link().stream())
                .map(l -> l.href().substring(l.href().lastIndexOf('/') + 1)).findFirst();
    }
}
