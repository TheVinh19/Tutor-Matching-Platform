package vn.partner.mock;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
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

/** The partner's books: charges paid on its page, refund and payout orders, and the webhooks it sends back. It holds no money. */
@Service
public class Partner {
    private static final Logger log = LoggerFactory.getLogger(Partner.class);
    /** The name the platform gives to payments made here. */
    private static final String OWN = "PARTNER_MOCK";

    public record Charge(UUID chargeId, long amount, OffsetDateTime expiresAt, String returnUrl, String webhookUrl, String status,
                         String providerRef, Long paidAmount, OffsetDateTime paidAt, String refundMode, boolean webhookHeld) {}

    public record Account(String bankCode, String accountNo, String holder) {}
    public record Line(UUID sessionId, long amount) {}
    public record Answer(String result, String reference) {}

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
        Map<String, Object> body = new LinkedHashMap<>();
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
                INSERT INTO commands (command_id, kind, provider, provider_txn, amount, result, webhook_url, created_at) VALUES (?, 'REFUND', ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING""").params(commandId, provider, providerTxn, amount, result, webhookUrl, now()).update();
        // Refused once only: the admin's new order for the same payment goes through.
        if ("REJECT".equals(mode)) jdbc.sql("UPDATE charges SET refund_mode = 'OK' WHERE provider_ref = ?").param(providerTxn).update();
        if (!"LATE".equals(mode)) post(webhookUrl, Map.of("type", "COMMAND", "commandId", commandId, "kind", "REFUND", "result", result));
        return result;
    }

    /** Pretends to look the account up at its bank: well formed, and not one of the demo numbers ending in 000. */
    public boolean verify(Account a) {
        return a.bankCode() != null && !a.bankCode().isBlank() && a.holder() != null && !a.holder().isBlank()
                && a.accountNo() != null && a.accountNo().matches("\\d{6,19}") && !a.accountNo().endsWith("000");
    }

    /**
     * Pays a tutor for several sessions at once. Same commandId again does nothing new. The account number picks the demo case, since
     * nobody opens a page for a payout: ending in 999 the first order is refused, ending in 888 it is paid but no webhook comes.
     */
    public String payout(UUID commandId, UUID tutorId, Account account, long amount, List<Line> lines, String webhookUrl) {
        Optional<String> done = result(commandId);
        if (done.isPresent()) return done.get();
        if (tutorId == null || account == null || !verify(account)) throw new IllegalArgumentException("tutorId and a valid account are required");
        if (amount <= 0 || lines == null || lines.stream().mapToLong(Line::amount).sum() != amount) {
            throw new IllegalArgumentException("amount must be > 0 and equal the sum of the lines");
        }
        boolean refusedBefore = jdbc.sql("SELECT count(*) FROM commands WHERE kind = 'PAYOUT' AND account_no = ? AND result = 'REJECTED'")
                .param(account.accountNo()).query(Long.class).single() > 0;
        String result = account.accountNo().endsWith("999") && !refusedBefore ? "REJECTED" : "OK";
        String reference = "OK".equals(result) ? "CHI" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L) : null;
        jdbc.sql("""
                INSERT INTO commands (command_id, kind, amount, result, webhook_url, reference, tutor_id, bank_code, account_no, holder, lines, created_at)
                VALUES (?, 'PAYOUT', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (command_id) DO NOTHING""")
                .params(commandId, amount, result, webhookUrl, reference, tutorId, account.bankCode(), account.accountNo(), account.holder(),
                        json.writeValueAsString(lines), now()).update();
        if (!account.accountNo().endsWith("888")) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("type", "COMMAND");
            body.put("commandId", commandId);
            body.put("kind", "PAYOUT");
            body.put("result", result);
            body.put("reference", reference);
            post(webhookUrl, body);
        }
        return result;
    }

    public Optional<String> result(UUID commandId) { return answer(commandId).map(Answer::result); }

    public Optional<Answer> answer(UUID commandId) {
        return jdbc.sql("SELECT result, reference FROM commands WHERE command_id = ?").param(commandId).query(Answer.class).optional();
    }

    /**
     * CSV, oldest first: payments received here (also one whose webhook is held back), refunds and payouts carried out or refused.
     * id: the payment's reference or the platform's order. order: the charge, the refunded transaction, or the payout's own reference.
     */
    public String statement(OffsetDateTime from, OffsetDateTime to) {
        StringBuilder csv = new StringBuilder("type,id,order,amount,status,at\n");
        jdbc.sql("""
                SELECT * FROM (
                    SELECT 'PAYMENT' AS type, provider_ref AS id, charge_id::text AS ref, paid_amount AS amount, status, paid_at AS at FROM charges WHERE status = 'PAID'
                    UNION ALL SELECT kind, command_id::text, coalesce(provider_txn, reference, ''), amount, result, created_at FROM commands
                        WHERE kind IN ('REFUND', 'PAYOUT')) s
                WHERE at >= ? AND at < ? ORDER BY at, id""").params(from, to)
                .query(rs -> {
                    csv.append(String.join(",", rs.getString("type"), rs.getString("id"), rs.getString("ref"), rs.getString("amount"), rs.getString("status"),
                            rs.getObject("at", OffsetDateTime.class).toInstant().toString())).append('\n');
                });
        return csv.toString();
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
