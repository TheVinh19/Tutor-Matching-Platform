package vn.giasu.payment.charges;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.refunds.Refunds;

/** Signed webhooks of the mock partner: payment results and refund results. A repeat is answered OK and ignored. */
@RestController
class WebhookController {
    private final Receipts receipts;
    private final Refunds refunds;
    private final PartnerClient partner;
    private final JsonMapper json;

    WebhookController(Receipts receipts, Refunds refunds, PartnerClient partner, JsonMapper json) {
        this.receipts = receipts;
        this.refunds = refunds;
        this.partner = partner;
        this.json = json;
    }

    @PostMapping("/api/v1/payments/webhooks/partner")
    Map<String, Boolean> partner(@RequestBody String body, @RequestHeader(name = "X-Partner-Signature", required = false) String signature) {
        if (!partner.verify(body, signature)) throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Chữ ký webhook không hợp lệ");
        JsonNode node = json.readTree(body);
        switch (node.path("type").asString("")) {
            case "PAYMENT" -> receipts.onPartnerReport(json.treeToValue(node, PartnerClient.PaymentReport.class), body);
            case "COMMAND" -> refunds.answered(UUID.fromString(node.get("commandId").asString()), node.get("result").asString());
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_WEBHOOK", "Loại webhook không hỗ trợ");
        }
        return Map.of("ok", true);
    }
}
