package vn.giasu.payment.charges;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.SepayClient;
import vn.giasu.payment.payouts.Payouts;
import vn.giasu.payment.refunds.Refunds;

/** Signed webhooks of the mock partner (payment and refund results) of SePay (transfers) and of VNPAY (payments). A repeat is answered OK and ignored. */
@RestController
class WebhookController {
    private final Receipts receipts;
    private final Refunds refunds;
    private final Payouts payouts;
    private final PartnerClient partner;
    private final SepayClient sepay;
    private final SepayPayments sepayPayments;
    private final VnpayPayments vnpayPayments;
    private final JsonMapper json;

    WebhookController(Receipts receipts, Refunds refunds, Payouts payouts, PartnerClient partner, SepayClient sepay, SepayPayments sepayPayments,
                      VnpayPayments vnpayPayments, JsonMapper json) {
        this.receipts = receipts;
        this.refunds = refunds;
        this.payouts = payouts;
        this.partner = partner;
        this.sepay = sepay;
        this.sepayPayments = sepayPayments;
        this.vnpayPayments = vnpayPayments;
        this.json = json;
    }

    @PostMapping("/api/v1/payments/webhooks/partner")
    Map<String, Boolean> partner(@RequestBody String body, @RequestHeader(name = "X-Partner-Signature", required = false) String signature) {
        if (!partner.verify(body, signature)) throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Chữ ký webhook không hợp lệ");
        JsonNode node = json.readTree(body);
        switch (node.path("type").asString("")) {
            case "PAYMENT" -> receipts.onPartnerReport(json.treeToValue(node, PartnerClient.PaymentReport.class), body);
            case "COMMAND" -> {
                UUID id = UUID.fromString(node.get("commandId").asString());
                if ("PAYOUT".equals(node.path("kind").asString(""))) payouts.answered(id, node.get("result").asString(), node.path("reference").asString(null));
                else refunds.answered(id, node.get("result").asString());
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_WEBHOOK", "Loại webhook không hỗ trợ");
        }
        return Map.of("ok", true);
    }

    /** SePay counts a delivery as done only on this exact answer. */
    @PostMapping("/api/v1/payments/webhooks/sepay")
    Map<String, Boolean> sepay(@RequestBody String body, @RequestHeader(name = "X-SePay-Signature", required = false) String signature,
                               @RequestHeader(name = "X-SePay-Timestamp", required = false) String timestamp) {
        if (!sepay.verify(body, signature, timestamp)) throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Chữ ký webhook không hợp lệ");
        sepayPayments.onWebhook(body);
        return Map.of("success", true);
    }

    /** VNPAY's IPN: always HTTP 200, the outcome is in RspCode. */
    @GetMapping("/api/v1/payments/webhooks/vnpay")
    Map<String, String> vnpay(@RequestParam Map<String, String> params) {
        VnpayPayments.Answer a = vnpayPayments.onIpn(params);
        return Map.of("RspCode", a.code(), "Message", a.message());
    }
}
