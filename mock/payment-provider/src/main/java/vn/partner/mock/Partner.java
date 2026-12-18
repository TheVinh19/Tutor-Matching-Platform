package vn.partner.mock;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

/** The partner's books: charges paid on its page, refund orders, and the webhooks it sends back. It holds no money. */
@Service
public class Partner {
    private static final Logger log = LoggerFactory.getLogger(Partner.class);
    /** The name the platform gives to payments made here. */
    private static final String OWN = "PARTNER_MOCK";

    public record Charge(UUID chargeId, long amount, OffsetDateTime expiresAt, String returnUrl, String webhookUrl, String status,
                         String providerRef, Long paidAmount, OffsetDateTime paidAt, String refundMode, boolean webhookHeld) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final RestClient http = RestClient.create();
    private final byte[] secret;

    Partner(JdbcClient jdbc, JsonMapper json, @Value("${partner.webhook-secret}") String secret) {
        this.jdbc = jdbc;
        this.json = json;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    /** Partner time: real time plus the platform's demo shift, so paid_at and the platform's deadlines share one time line. */
    public OffsetDateTime now() {
        long shift = jdbc.sql("SELECT shift_ms FROM demo_clock").query(Long.class).single();
        return Instant.now().plusMillis(shift).atOffset(ZoneOffset.UTC);
    }

    public long shiftMillis() { return jdbc.sql("SELECT shift_ms FROM demo_clock").query(Long.class).single(); }

    public void setShift(long millis) { jdbc.sql("UPDATE demo_clock SET shift_ms = ?").param(millis).update(); }

    public void reset() {
        jdbc.sql("DELETE FROM commands").update();
        jdbc.sql("DELETE FROM charges").update();
        setShift(0);
    }

    /** Same chargeId again returns the existing charge: the platform may retry. */
    public void createCharge(UUID chargeId, long amount, OffsetDateTime expiresAt, String returnUrl, String webhookUrl) {
        jdbc.sql("""
                INSERT INTO charges (charge_id, amount, expires_at, return_url, webhook_url) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (charge_id) DO NOTHING""").params(chargeId, amount, expiresAt, returnUrl, webhookUrl).update();
    }

    public Optional<Charge> charge(UUID chargeId) {
        return jdbc.sql("""
                SELECT charge_id, amount, expires_at, return_url, webhook_url, status, provider_ref, paid_amount, paid_at, refund_mode, webhook_held
                FROM charges WHERE charge_id = ?""").param(chargeId).query(Charge.class).optional();
    }

    /**
     * The learner pays on the page. The partner does not refuse a payment after the deadline (a real QR may be paid just in time
     * and reported late): it reports paid_at and the platform judges. sendWebhook=false keeps the webhook for "Gửi xác nhận".
     */
    public void pay(UUID chargeId, long paidAmount, boolean sendWebhook, String refundMode) {
        int updated = jdbc.sql("""
                UPDATE charges SET status = 'PAID', paid_amount = ?, paid_at = ?, provider_ref = ?, refund_mode = ?, webhook_held = ?
                WHERE charge_id = ? AND status = 'PENDING'""")
                .params(paidAmount, now(), "PAY" + ThreadLocalRandom.current().nextLong(10_000_000L, 99_999_999L), refundMode, !sendWebhook, chargeId)
                .update();
        if (updated == 1 && sendWebhook) sendPaymentWebhook(chargeId);
    }

    public void fail(UUID chargeId) {
        int updated = jdbc.sql("UPDATE charges SET status = 'FAILED', provider_ref = ? WHERE charge_id = ? AND status = 'PENDING'")
                .params("FAIL" + ThreadLocalRandom.current().nextLong(10_000_000L, 99_999_999L), chargeId).update();
        if (updated == 1) sendPaymentWebhook(chargeId);
    }

    /** Sends (or resends) the payment result. A resend carries the same providerRef, so the platform sees a duplicate. */
    public void sendPaymentWebhook(UUID chargeId) {
        Charge c = charge(chargeId).orElseThrow();
        jdbc.sql("UPDATE charges SET webhook_held = false WHERE charge_id = ?").param(chargeId).update();
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("type", "PAYMENT");
        body.put("chargeId", c.chargeId());
        body.put("providerRef", c.providerRef());
        body.put("status", c.status());
        body.put("paidAmount", c.paidAmount());
        body.put("paidAt", c.paidAt() == null ? null : c.paidAt().toInstant().toString());
        post(c.webhookUrl(), body);
    }

    /**
     * A refund of an original transaction, of this partner or of another provider. Same commandId again does nothing new: the first
     * result stands. A payment made on this page can ask for its next refund to be refused, or done without a webhook (LATE), so the
     * platform has to look it up.
     */
    public String refund(UUID commandId, String provider, String providerTxn, long amount, String webhookUrl) {
        Optional<String> done = result(commandId);
        if (done.isPresent()) return done.get();
        if (amount <= 0 || provider == null || providerTxn == null) throw new IllegalArgumentException("provider, providerTxn and amount > 0 are required");
        String mode = OWN.equals(provider)
                ? jdbc.sql("SELECT refund_mode FROM charges WHERE provider_ref = ?").param(providerTxn).query(String.class).optional().orElse("OK") : "OK";
        String result = "REJECT".equals(mode) ? "REJECTED" : "OK";
        jdbc.sql("""
                INSERT INTO commands (command_id, kind, provider, provider_txn, amount, result, webhook_url) VALUES (?, 'REFUND', ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING""").params(commandId, provider, providerTxn, amount, result, webhookUrl).update();
        // Refused once only: the admin's new order for the same payment goes through.
        if ("REJECT".equals(mode)) jdbc.sql("UPDATE charges SET refund_mode = 'OK' WHERE provider_ref = ?").param(providerTxn).update();
        if (!"LATE".equals(mode)) post(webhookUrl, Map.of("type", "COMMAND", "commandId", commandId, "kind", "REFUND", "result", result));
        return result;
    }

    public Optional<String> result(UUID commandId) {
        return jdbc.sql("SELECT result FROM commands WHERE command_id = ?").param(commandId).query(String.class).optional();
    }

    private void post(String url, Object body) {
        String text = json.writeValueAsString(body);
        try {
            http.post().uri(url).contentType(MediaType.APPLICATION_JSON).header("X-Partner-Signature", sign(text)).body(text)
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            // The platform finds the result by lookup when a webhook is lost.
            log.warn("Webhook to {} failed: {}", url, e.getMessage());
        }
    }

    String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }
}
