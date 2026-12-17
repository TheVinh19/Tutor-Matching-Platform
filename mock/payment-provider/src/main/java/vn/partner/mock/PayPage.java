package vn.partner.mock;

import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;

/**
 * The partner's payment page. Besides a normal payment it has a demo area for the error cases a real gateway cannot produce on
 * demand: underpay, no balance, failure, a payment reported late, a resent webhook, and how the next refund is answered.
 */
@RestController
class PayPage {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");
    private static final long UNDERPAY = 50_000;

    private final Partner partner;

    PayPage(Partner partner) { this.partner = partner; }

    @GetMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    String page(@PathVariable UUID id, @RequestParam(required = false) String error) {
        Partner.Charge c = partner.charge(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không có giao dịch"));
        StringBuilder body = new StringBuilder();
        body.append("<h1>Cổng thanh toán đối tác (giả lập)</h1>")
                .append("<p class=muted>Chuyển vào tài khoản Lumi. Không dùng tiền thật.</p>")
                .append("<dl><dt>Số tiền</dt><dd class=big>").append(money(c.amount())).append("</dd>")
                .append("<dt>Hạn thanh toán</dt><dd>").append(TIME.format(c.expiresAt().atZoneSameInstant(VN))).append("</dd>")
                .append("<dt>Giờ đối tác</dt><dd>").append(TIME.format(partner.now().atZoneSameInstant(VN))).append("</dd>")
                .append("<dt>Trạng thái</dt><dd>").append(status(c)).append("</dd></dl>");
        String action = "/pay/" + id;
        if (error != null) body.append("<p class=error>Số dư không đủ, giao dịch không thực hiện được. Không có tiền nào bị trừ.</p>");
        if ("PENDING".equals(c.status())) {
            body.append("<form method=post action='").append(action).append("'>")
                    .append("<button name=action value=pay class=primary>Trả đúng ").append(money(c.amount())).append("</button>")
                    .append("<details").append(error != null ? " open" : "").append("><summary>Khu vực demo: tạo ca lỗi</summary>")
                    .append("<button name=action value=underpay>Trả thiếu (").append(money(Math.max(1, c.amount() - UNDERPAY))).append(")</button>")
                    .append("<button name=action value=poor>Thiếu số dư</button>")
                    .append("<button name=action value=late>Trả, gửi xác nhận muộn</button>")
                    .append("<button name=action value=fail>Thanh toán thất bại</button>")
                    .append("<fieldset><legend>Nếu sau đó nền tảng ra lệnh hoàn tiền</legend>")
                    .append("<label><input type=radio name=refundMode value=OK checked> Hoàn thành công</label>")
                    .append("<label><input type=radio name=refundMode value=REJECT> Từ chối hoàn lần đầu</label>")
                    .append("<label><input type=radio name=refundMode value=LATE> Hoàn xong nhưng không báo</label></fieldset>")
                    .append("</details></form>");
        } else {
            body.append("<form method=post action='").append(action).append("'>");
            if (c.webhookHeld()) body.append("<button name=action value=send class=primary>Gửi xác nhận cho nền tảng</button>");
            else body.append("<button name=action value=send>Gửi lại webhook (trùng mã)</button>");
            body.append("</form>");
        }
        body.append("<p><a href='").append(HtmlUtils.htmlEscape(c.returnUrl())).append("'>Quay về ứng dụng</a></p>");
        return "<!doctype html><html lang=vi><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>Thanh toán · Đối tác giả lập</title><style>" + CSS + "</style></head><body><main>" + body + "</main></body></html>";
    }

    @PostMapping("/pay/{id}")
    ResponseEntity<Void> act(@PathVariable UUID id, @RequestParam String action, @RequestParam(defaultValue = "OK") String refundMode) {
        Partner.Charge c = partner.charge(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không có giao dịch"));
        String mode = switch (refundMode) { case "REJECT", "LATE" -> refundMode; default -> "OK"; };
        boolean back = true;
        switch (action) {
            case "pay" -> partner.pay(id, c.amount(), true, mode);
            case "underpay" -> partner.pay(id, Math.max(1, c.amount() - UNDERPAY), true, mode);
            case "late" -> { partner.pay(id, c.amount(), false, mode); back = false; }
            // The bank refuses before any money moves: nothing is recorded or reported, and the learner can try again.
            case "poor" -> { return ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", "/pay/" + id + "?error=balance").build(); }
            case "fail" -> partner.fail(id);
            case "send" -> { if (!"PENDING".equals(c.status())) partner.sendPaymentWebhook(id); back = false; }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown action");
        }
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", back ? c.returnUrl() : "/pay/" + id).build();
    }

    private static String status(Partner.Charge c) {
        return switch (c.status()) {
            case "PAID" -> "Đã trả " + money(c.paidAmount()) + " lúc " + TIME.format(c.paidAt().atZoneSameInstant(VN)) + " · mã " + c.providerRef()
                    + (c.webhookHeld() ? " · <strong>chưa báo cho nền tảng</strong>" : "");
            case "FAILED" -> "Thất bại";
            default -> "Chờ thanh toán";
        };
    }

    private static String money(long amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + "đ"; }

    private static final String CSS = """
            body{font-family:system-ui,sans-serif;background:#f4f1ea;margin:0;color:#1f2933}main{max-width:560px;margin:40px auto;background:#fff;
            padding:28px;border-radius:14px;border:1px solid #e5e0d5}h1{font-size:20px;margin:0 0 4px}.muted{color:#6b7280;margin:0 0 20px}
            dl{display:grid;grid-template-columns:140px 1fr;gap:8px;margin:0 0 20px}dt{color:#6b7280}dd{margin:0}.big{font-size:22px;font-weight:700}
            fieldset{border:1px solid #e5e0d5;border-radius:10px;margin:0 0 16px;display:grid;gap:6px}button{display:block;width:100%;margin:8px 0;
            padding:11px;border-radius:10px;border:1px solid #d6d0c4;background:#fff;font-size:15px;cursor:pointer}button.primary{background:#0f766e;
            color:#fff;border-color:#0f766e}a{color:#0f766e}.error{background:#fdecea;color:#8a1c12;padding:10px 12px;
            border-radius:10px}details{margin-top:16px;border-top:1px solid #e5e0d5;padding-top:12px}summary{cursor:pointer;color:#6b7280}
            details fieldset{margin:12px 0 0}""";
}
