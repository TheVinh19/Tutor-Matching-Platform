package vn.giasu.payment.charges;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.payment.partner.VnpayClient;

/** Turns VNPAY's answers, from its IPN or from a lookup, into the receipt or the failure of the invoice they name. */
@Service
public class VnpayPayments {
    private static final Logger log = LoggerFactory.getLogger(VnpayPayments.class);
    private static final String OK = "00";
    /** The response code of a payment VNPAY took the money for and then stopped to look into. Kept as the reason of the invoice. */
    static final String SUSPICIOUS = "07";
    /** Reasons the web has words for; any other code is kept as it came. */
    private static final Map<String, String> REASONS = Map.of("24", "CANCELLED", "11", "EXPIRED", "51", "CARD_DECLINED_BALANCE", "12", "CARD_LOCKED",
            "13", "OTP_FAILED", "79", "OTP_FAILED");

    /** What VNPAY expects back: it stops on 00 and 02, and sends the report again on anything else. */
    record Answer(String code, String message) {}
    /** A payment VNPAY confirms. */
    public record Paid(String transactionNo, long amount) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final VnpayClient vnpay;
    private final Receipts receipts;
    private final Charges charges;

    VnpayPayments(JdbcClient jdbc, JsonMapper json, VnpayClient vnpay, Receipts receipts, Charges charges) {
        this.jdbc = jdbc;
        this.json = json;
        this.vnpay = vnpay;
        this.receipts = receipts;
        this.charges = charges;
    }

    Answer onIpn(Map<String, String> params) {
        if (!vnpay.verify(params)) return new Answer("97", "Invalid signature");
        try {
            Charges.Charge c = jdbc.sql(Charges.SELECT + " WHERE code = ? AND provider = ?").params(params.get("vnp_TxnRef"), Charges.VNPAY_SANDBOX)
                    .query(Charges.Charge.class).optional().orElse(null);
            if (c == null) return new Answer("01", "Order not found");
            if (Long.parseLong(params.get("vnp_Amount")) != c.amount() * 100) {
                log.error("VNPAY reports {} for invoice {} of {} VND, not recorded", params.get("vnp_Amount"), c.code(), c.amount());
                return new Answer("04", "Invalid amount");
            }
            String code = params.get("vnp_ResponseCode");
            String status = params.get("vnp_TransactionStatus");
            String reason = OK.equals(code) ? status : code;
            boolean changed = OK.equals(reason) ? record(c, params)
                    : SUSPICIOUS.equals(reason) ? charges.suspect(c.id()) : charges.fail(c.id(), REASONS.getOrDefault(reason, reason));
            return changed ? new Answer(OK, "Confirm success") : new Answer("02", "Order already confirmed");
        } catch (RuntimeException e) {
            log.error("VNPAY report on {} not handled", params.get("vnp_TxnRef"), e);
            return new Answer("99", "Unknown error");
        }
    }

    /** Asks VNPAY about one invoice and handles the answer like its IPN. Returns the payment if there is one, also when already recorded. */
    public Optional<Paid> recover(UUID chargeId) {
        Charges.Charge c = charges.get(chargeId);
        Map<String, String> found = vnpay.query(c.code(), c.createdAt()).orElse(Map.of());
        String status = found.getOrDefault("vnp_TransactionStatus", "");
        if (SUSPICIOUS.equals(status)) charges.suspect(c.id());
        if ("02".equals(status)) charges.fail(c.id(), null); // the lookup does not say why
        if (!OK.equals(status)) return Optional.empty();
        record(c, found);
        return Optional.of(new Paid(found.get("vnp_TransactionNo"), Long.parseLong(found.get("vnp_Amount")) / 100));
    }

    private boolean record(Charges.Charge c, Map<String, String> report) {
        return receipts.record(new Receipts.Incoming(Charges.VNPAY_SANDBOX, report.get("vnp_TransactionNo"), c.id(), Long.parseLong(report.get("vnp_Amount")) / 100,
                VnpayClient.time(report.get("vnp_PayDate")), "", "", json.writeValueAsString(report)));
    }
}
