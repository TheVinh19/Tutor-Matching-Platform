package vn.giasu.payment.partner;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * The mock partner (mock/payment-provider): fallback payment page (PARTNER_MOCK), and the one who carries out refunds and payouts. Holds no money.
 * Every call carries the API key; every webhook it sends is HMAC-SHA256 signed with the shared secret.
 */
@Component
public class PartnerClient {
    private static final Logger log = LoggerFactory.getLogger(PartnerClient.class);

    /** What the partner knows about a charge. providerRef is null while nothing is reported; paidAt is the signed payment time. */
    public record PaymentReport(UUID chargeId, String providerRef, String status, Long paidAmount, OffsetDateTime paidAt, String reason) {
        public PaymentReport(UUID chargeId, String providerRef, String status, Long paidAmount, OffsetDateTime paidAt) {
            this(chargeId, providerRef, status, paidAmount, paidAt, null);
        }
    }
    record ChargeCreated(String payUrl) {}
    /** reference: the partner's own code of a payout, empty for a refund. */
    public record CommandResult(UUID commandId, String result, String reference) {}
    public record Account(String bankCode, String accountNo, String holder) {}
    record AccountCheck(String result) {}
    /** One line of the partner's statement. order: the charge of a PAYMENT, the refunded transaction, or the payout's reference. */
    public record Line(String type, String id, String order, long amount, String status, OffsetDateTime at) {}

    private final RestClient http;
    private final byte[] secret;
    private final String webhookUrl;
    private volatile long partnerShift = Long.MIN_VALUE;

    PartnerClient(@Value("${payment.partner.url}") String url, @Value("${payment.partner.api-key}") String apiKey,
                  @Value("${payment.partner.webhook-secret}") String secret, @Value("${payment.webhook-url}") String webhookUrl) {
        this.http = RestClient.builder().baseUrl(url).defaultHeader("X-Api-Key", apiKey).build();
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.webhookUrl = webhookUrl;
    }

    /** Same chargeId again returns the same page: safe to retry. code: the invoice code the page shows. */
    public String createCharge(UUID chargeId, long amount, OffsetDateTime expiresAt, String returnUrl, String code) {
        try {
            return http.post().uri("/api/charges").body(Map.of("chargeId", chargeId, "amount", amount, "expiresAt", expiresAt,
                    "returnUrl", returnUrl, "webhookUrl", webhookUrl, "code", code)).retrieve().body(ChargeCreated.class).payUrl();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public PaymentReport query(UUID chargeId) {
        try {
            return http.get().uri("/api/charges/{id}", chargeId).retrieve().body(PaymentReport.class);
        } catch (HttpClientErrorException.NotFound e) {
            return new PaymentReport(chargeId, null, "PENDING", null, null);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /**
     * Refund by original transaction, of any provider. The partner only accepts it here; the result comes by webhook or lookup.
     * Same refundId = same order.
     */
    public void refund(UUID refundId, String provider, String providerTxn, long amount) {
        followClock();
        http.post().uri("/api/commands").body(Map.of("commandId", refundId, "kind", "REFUND", "provider", provider, "providerTxn", providerTxn,
                "amount", amount, "webhookUrl", webhookUrl)).retrieve().toBodilessEntity();
    }

    /** The same order, but the money goes to a bank account instead of back to whoever paid. */
    public void refundTo(Account account, UUID refundId, String provider, String providerTxn, long amount) {
        followClock();
        http.post().uri("/api/commands").body(Map.of("commandId", refundId, "kind", "REFUND", "provider", provider, "providerTxn", providerTxn,
                "account", account, "amount", amount, "webhookUrl", webhookUrl)).retrieve().toBodilessEntity();
    }

    /** Pays one tutor for several sessions; amount is the sum of the lines. Accepted here, answered like a refund. */
    public void payout(UUID payoutId, UUID tutorId, Account account, long amount, List<?> lines) {
        followClock();
        http.post().uri("/api/commands").body(Map.of("commandId", payoutId, "kind", "PAYOUT", "tutorId", tutorId, "account", account, "amount", amount,
                "lines", lines, "webhookUrl", webhookUrl)).retrieve().toBodilessEntity();
    }

    /** OK, REJECTED, or NOT_FOUND when the partner never received the command. */
    public String lookup(UUID commandId) { return answer(commandId).result(); }

    public CommandResult answer(UUID commandId) {
        return http.get().uri("/api/commands/{id}", commandId).retrieve().body(CommandResult.class);
    }

    /** Everything the partner did from one moment up to another. */
    public List<Line> statement(OffsetDateTime from, OffsetDateTime to) {
        try {
            String csv = http.get().uri("/api/statement?from={from}&to={to}", from.toInstant(), to.toInstant()).retrieve().body(String.class);
            return csv.lines().skip(1).map(l -> l.split(",", -1))
                    .map(c -> new Line(c[0], c[1], c[2], Long.parseLong(c[3]), c[4], OffsetDateTime.parse(c[5]))).toList();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** Whether the bank knows this account. */
    public boolean verifyAccount(Account account) {
        try {
            return "VERIFIED".equals(http.post().uri("/api/accounts/verify").body(account).retrieve().body(AccountCheck.class).result());
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public boolean verify(String body, String signature) {
        if (secret.length == 0 || signature == null) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] expected = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Demo clock: the partner stamps paidAt on the platform's time line. */
    public void setShift(long millis) {
        try {
            http.put().uri("/api/demo/clock").body(Map.of("shiftMillis", millis)).retrieve().toBodilessEntity();
            partnerShift = millis;
        } catch (RestClientException e) {
            log.warn("Partner demo clock not updated: {}", e.getMessage());
        }
    }

    /** An order sent between two steps of a demo jump is dated like the platform dates it. */
    private void followClock() {
        long shift = AppTime.shift().toMillis();
        if (shift != partnerShift) setShift(shift);
    }

    public void reset() {
        partnerShift = Long.MIN_VALUE;
        try {
            http.post().uri("/api/demo/reset").retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Partner demo data not reset: {}", e.getMessage());
        }
    }

    private static ApiException unavailable(RestClientException e) {
        log.warn("Partner call failed: {}", e.getMessage());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PARTNER_UNAVAILABLE", "Cổng thanh toán tạm thời không phản hồi, thử lại sau");
    }
}
