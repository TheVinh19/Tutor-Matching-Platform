package vn.partner.mock;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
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
 * "Lumi Pay (giả lập)", the partner's checkout page: choose QR, domestic card or international card, then the OTP, then back to Lumi.
 * A hidden "Tình huống kiểm thử" area keeps the error cases a real gateway cannot produce on demand: underpay, no balance, failure,
 * a payment reported late, a resent webhook, and how the next refund is answered. Its actions (action=pay and the others) are also
 * what the demo script and the Postman collection post directly.
 */
@RestController
class PayPage {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");
    private static final long UNDERPAY = 50_000;

    private final Partner partner;

    PayPage(Partner partner) { this.partner = partner; }

    @GetMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    String page(@PathVariable UUID id, @RequestParam(required = false) String step, @RequestParam(required = false) String error,
                @RequestParam(required = false) Integer left) {
        Partner.Charge c = charge(id);
        String action = "/pay/" + id;
        boolean pending = "PENDING".equals(c.status());
        String cancel = "<form method=post action='" + action + "' class=inline><button name=action value=cancel class=ghost>Hủy thanh toán</button></form>";
        StringBuilder body = new StringBuilder();
        if (!pending) {
            body.append(top(c.returnUrl(), "Quay về Lumi")).append("<div class=box>").append(LOGO).append("<div class=result><h1>").append(status(c)).append("</h1>")
                    .append("<form method=post action='").append(action).append("'>")
                    .append(c.webhookHeld() ? "<button name=action value=send class=primary>Gửi xác nhận cho nền tảng</button>"
                            : "<button name=action value=send class=ghost>Gửi lại webhook (trùng mã)</button>")
                    .append("</form><a class='button primary' href='").append(esc(c.returnUrl())).append("'>Quay về Lumi</a></div>").append(FOOTER).append("</div>");
        } else if ("qr".equals(step) || "atm".equals(step) || "intl".equals(step) || "otp".equals(step) && c.method() != null) {
            StringBuilder form = new StringBuilder();
            switch (step) {
                case "qr" -> form.append("<h2>Quét mã QR để thanh toán</h2><div class=qr><img src='/qr-sample.svg' alt='Mã QR minh họa' width=220 height=220>")
                        .append("<p class=muted>Mã minh họa, không quét bằng ứng dụng ngân hàng được.</p></div>")
                        .append("<div class=actions>").append(cancel).append("<form method=post action='").append(action)
                        .append("' class=inline><button name=action value=qr class=primary>Mô phỏng: đã quét và thanh toán</button></form></div>");
                case "otp" -> {
                    form.append("<h2>Xác thực OTP</h2><p>Mã OTP đã gửi tới số điện thoại đăng ký thẻ. OTP thử: <b class=mono>").append(Cards.OTP).append("</b></p>");
                    if ("otp".equals(error)) form.append("<p class=error>Mã OTP không đúng. Còn ").append(left == null ? "" : left).append(" lần thử.</p>");
                    form.append("<form method=post action='").append(action).append("' class=fields autocomplete=off>")
                            .append("<label>Mã OTP<input name=otp inputmode=numeric maxlength=6 required autofocus></label>")
                            .append("<div class=actions><button name=action value=otp class=primary>Thanh toán</button>")
                            .append("<button name=action value=cancel formnovalidate class=ghost>Hủy thanh toán</button></div></form>")
                            .append("<p class=muted>Nhập sai ").append(Cards.OTP_TRIES).append(" lần thì giao dịch bị hủy.</p>");
                }
                default -> {
                    boolean atm = "atm".equals(step);
                    form.append("<h2>").append(atm ? "Thanh toán qua Ngân hàng nội địa" : "Thanh toán bằng thẻ quốc tế").append("</h2>");
                    if ("invalid".equals(error)) form.append("<p class=error>Thẻ không hợp lệ. Kiểm tra lại thông tin thẻ.</p>");
                    form.append("<form method=post action='").append(action).append("' class=fields autocomplete=off>")
                            .append("<input type=hidden name=method value=").append(atm ? "ATM" : "INTL").append(">")
                            .append("<label>Số thẻ<input name=number inputmode=numeric maxlength=23 required placeholder='Nhập số thẻ'></label>")
                            .append("<label>Tên chủ thẻ<input name=holder required placeholder='Nhập tên chủ thẻ (không dấu)'></label>")
                            .append("<label>").append(atm ? "Ngày phát hành" : "Ngày hết hạn")
                            .append("<input name=date required pattern='(0[1-9]|1[0-2])/[0-9]{2}' placeholder='MM/YY'></label>");
                    if (!atm) form.append("<label>CVV<input name=cvv inputmode=numeric maxlength=3 required pattern='[0-9]{3}' placeholder='3 số mặt sau thẻ'></label>");
                    form.append("<div class=actions><button name=action value=card class=primary>Tiếp tục</button>")
                            .append("<button name=action value=cancel formnovalidate class=ghost>Hủy thanh toán</button></div></form><table><caption>Thẻ thử</caption>");
                    for (Map.Entry<String, String> row : (atm ? Map.of("9704000000000018", "Thành công", "9704000000000026", "Không đủ số dư",
                            "9704000000000034", "Thẻ bị khóa") : Map.of("4111111111111111", "Visa thành công")).entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                        form.append("<tr><td class=mono>").append(row.getKey()).append("</td><td>").append(row.getValue()).append("</td></tr>");
                    }
                    form.append("</table><p class=muted>Tên chủ thẻ bất kỳ, ngày dạng MM/YY").append(atm ? "" : ", CVV 3 số bất kỳ").append(".</p>");
                }
            }
            long seconds = Math.max(0, Duration.between(partner.now(), c.expiresAt()).toSeconds());
            body.append(top(action, "Quay lại")).append("<div class='box wide'>").append(LOGO).append("<div class=split><aside><h3>Thông tin đơn hàng</h3>")
                    .append("<dl><dt>Số tiền thanh toán</dt><dd class=big>").append(money(c.amount())).append("</dd>")
                    .append("<dt>Giá trị đơn hàng</dt><dd>").append(money(c.amount())).append("</dd><dt>Phí giao dịch</dt><dd>0 VND</dd>")
                    .append("<dt>Mã đơn hàng</dt><dd class=mono>").append(esc(code(c))).append("</dd><dt>Nhà cung cấp</dt><dd>Lumi</dd></dl>")
                    .append("<p class=timer>Giao dịch hết hạn sau <b id=left data-s=").append(seconds).append("></b></p></aside>")
                    .append("<section>").append(form).append("</section></div>").append(FOOTER).append("</div>");
        } else {
            body.append(top(c.returnUrl(), "Quay lại")).append("<div class=box>").append(LOGO).append("<h1>Chọn phương thức thanh toán (Test)</h1><nav class=methods>")
                    .append("<a href='").append(action).append("?step=qr'><span>App Ngân hàng và Ví điện tử (<b class=accent>QR</b>)</span>").append(ICON_QR).append("</a>")
                    .append("<a href='").append(action).append("?step=atm'><span>Thẻ nội địa và tài khoản ngân hàng</span>").append(ICON_BANK).append("</a>")
                    .append("<a href='").append(action).append("?step=intl'><span>Thẻ thanh toán quốc tế</span>").append(ICON_CARD).append("</a></nav>")
                    .append(FOOTER).append("</div><div class=below>").append(cancel).append("</div>");
        }
        if (pending) body.append("<div class=below>").append(testCases(c, action, error)).append("</div>");
        return "<!doctype html><html lang=vi><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>Lumi Pay (giả lập)</title><style>" + CSS + "</style></head><body>" + body + "<script>" + TIMER + "</script></body></html>";
    }

    private static String top(String href, String label) {
        return "<div class=top><a href='" + esc(href) + "'>&#8249; " + label + "</a><span class=lang>VI</span></div>";
    }

    /** Own brand only: no name, logo or seal of a real gateway. */
    private static final String LOGO = "<header class=logo><svg width=34 height=34 viewBox='0 0 34 34' aria-hidden=true><rect width=34 height=34 rx=8 fill='#0f766e'/>"
            + "<path d='M11 8v18h13' stroke='#fff' stroke-width=4 fill=none stroke-linecap=round stroke-linejoin=round/></svg>"
            + "<div><small>CỔNG THANH TOÁN</small><b>Lumi Pay</b></div></header>";
    private static final String FOOTER = "<footer><span>&#9993; <u>hotro@lumi.test</u></span><span class=muted>Môi trường thử nghiệm · không dùng tiền thật</span></footer>";
    private static final String ICON_QR = "<svg width=34 height=34 viewBox='0 0 34 34' aria-hidden=true fill='#0f766e'><path d='M3 3h11v11H3zm3 3v5h5V6zM20 3h11v11H20zm3 3v5h5V6zM3 20h11v11H3zm3 3v5h5v-5zM20 20h4v4h-4zm7 0h4v4h-4zm-7 7h4v4h-4zm7 0h4v4h-4zm-3.5-3.5h4v4h-4z'/></svg>";
    private static final String ICON_BANK = "<svg width=34 height=34 viewBox='0 0 34 34' aria-hidden=true fill='#3b82f6'><path d='M17 3 3 10v3h28v-3zM6 15h4v11H6zm9 0h4v11h-4zm9 0h4v11h-4zM3 28h28v3H3z'/></svg>";
    private static final String ICON_CARD = "<svg width=40 height=30 viewBox='0 0 40 30' aria-hidden=true><rect x=6 y=1 width=33 height=21 rx=3 fill='#93c5fd'/>"
            + "<rect x=1 y=7 width=33 height=21 rx=3 fill='#60a5fa'/><rect x=1 y=11 width=33 height=4 fill='#1e3a8a'/><rect x=5 y=20 width=10 height=3 rx=1 fill='#e0f2fe'/></svg>";

    @PostMapping("/pay/{id}")
    ResponseEntity<Void> act(@PathVariable UUID id, @RequestParam String action, @RequestParam(defaultValue = "OK") String refundMode,
                             @RequestParam(required = false) String method, @RequestParam(required = false) String number,
                             @RequestParam(required = false) String holder, @RequestParam(required = false) String date,
                             @RequestParam(required = false) String cvv, @RequestParam(required = false) String otp) {
        Partner.Charge c = charge(id);
        String page = "/pay/" + id;
        String mode = switch (refundMode) { case "REJECT", "LATE" -> refundMode; default -> "OK"; };
        boolean back = true;
        switch (action) {
            case "qr" -> partner.payByQr(id);
            case "card" -> {
                Cards.Method m = "INTL".equals(method) ? Cards.Method.INTL : Cards.Method.ATM;
                Cards.Outcome outcome = partner.card(id, m, number, holder, date, cvv);
                if (outcome == Cards.Outcome.INVALID) return see(page + "?step=" + m.name().toLowerCase(Locale.ROOT) + "&error=invalid");
                if ("PENDING".equals(charge(id).status())) return see(page + "?step=otp");
            }
            case "otp" -> {
                if ("PENDING".equals(c.status()) && c.method() == null) return see(page); // no card passed yet: back to the methods
                int left = partner.otp(id, otp);
                if ("PENDING".equals(charge(id).status())) return see(page + "?step=otp&error=otp&left=" + left);
            }
            case "cancel" -> partner.fail(id, Partner.CANCELLED);
            case "pay" -> partner.pay(id, c.amount(), true, mode);
            case "underpay" -> partner.pay(id, Math.max(1, c.amount() - UNDERPAY), true, mode);
            case "late" -> { partner.pay(id, c.amount(), false, mode); back = false; }
            // The bank refuses before any money moves: nothing is recorded or reported, and the learner can try again.
            case "poor" -> { return see(page + "?error=balance"); }
            case "fail" -> partner.fail(id, null);
            case "send" -> { if (!"PENDING".equals(c.status())) partner.sendPaymentWebhook(id); back = false; }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown action");
        }
        return see(back ? c.returnUrl() : page);
    }

    /** The demo area of the old page, unchanged in what it posts. */
    private static String testCases(Partner.Charge c, String action, String error) {
        boolean poor = "balance".equals(error);
        return (poor ? "<p class=error>Số dư không đủ, giao dịch không thực hiện được. Không có tiền nào bị trừ.</p>" : "")
                + "<details" + (poor ? " open" : "") + "><summary>Tình huống kiểm thử</summary><form method=post action='" + action + "'>"
                + "<button name=action value=pay>Trả đúng " + money(c.amount()) + " (bỏ qua thẻ)</button>"
                + "<button name=action value=underpay>Trả thiếu (" + money(Math.max(1, c.amount() - UNDERPAY)) + ")</button>"
                + "<button name=action value=poor>Thiếu số dư</button>"
                + "<button name=action value=late>Trả, gửi xác nhận muộn</button>"
                + "<button name=action value=fail>Thanh toán thất bại</button>"
                + "<fieldset><legend>Nếu sau đó nền tảng ra lệnh hoàn tiền</legend>"
                + "<label><input type=radio name=refundMode value=OK checked> Hoàn thành công</label>"
                + "<label><input type=radio name=refundMode value=REJECT> Từ chối hoàn lần đầu</label>"
                + "<label><input type=radio name=refundMode value=LATE> Hoàn xong nhưng không báo</label></fieldset></form></details>";
    }

    private Partner.Charge charge(UUID id) {
        return partner.charge(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không có giao dịch"));
    }

    private static ResponseEntity<Void> see(String location) { return ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", location).build(); }

    /** Charges made before the platform sent its code show the partner's own id. */
    private static String code(Partner.Charge c) { return c.code() == null ? c.chargeId().toString().substring(0, 8).toUpperCase(Locale.ROOT) : c.code(); }

    private static String esc(String s) { return HtmlUtils.htmlEscape(s); }

    private static String status(Partner.Charge c) {
        return switch (c.status()) {
            case "PAID" -> "Đã trả " + money(c.paidAmount()) + " lúc " + TIME.format(c.paidAt().atZoneSameInstant(VN)) + " · mã " + c.providerRef()
                    + (c.webhookHeld() ? " · <strong>chưa báo cho nền tảng</strong>" : "");
            case "FAILED" -> "Thất bại" + (c.failReason() == null ? "" : switch (c.failReason()) {
                case Partner.CARD_DECLINED_BALANCE -> ": thẻ không đủ số dư";
                case Partner.CARD_LOCKED -> ": thẻ bị khóa";
                case Partner.OTP_FAILED -> ": nhập sai OTP quá số lần cho phép";
                case Partner.CANCELLED -> ": đã hủy thanh toán";
                case Partner.EXPIRED -> ": hóa đơn đã hết hạn";
                default -> "";
            });
            default -> "Chờ thanh toán";
        };
    }

    private static String money(long amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + "đ"; }

    /** Counts down from the partner's own clock at render time; at zero the forms stop, and the server checks the deadline anyway. */
    private static final String TIMER = """
            const el=document.getElementById('left');if(el){let s=+el.dataset.s;const tick=()=>{el.textContent=Math.floor(s/60)+':'+String(s%60).padStart(2,'0');
            if(s<=0){el.textContent='0:00';document.querySelectorAll('main button,main input').forEach(b=>b.disabled=true);
            el.parentElement.textContent='Hóa đơn đã hết hạn';return}s--;setTimeout(tick,1000)};tick()}""";

    private static final String CSS = """
            *{box-sizing:border-box}body{font-family:system-ui,-apple-system,"Segoe UI",sans-serif;background:#f1f3f6;margin:0;color:#1f2933;padding:0 12px 40px}
            .top{max-width:440px;margin:0 auto;display:flex;justify-content:space-between;align-items:center;padding:14px 2px;font-size:14px}
            .top a{color:#1f2933;text-decoration:none}.lang{font-size:12px;border:1px solid #d6d9de;border-radius:4px;padding:2px 6px;color:#4b5563}
            .box{max-width:440px;margin:0 auto;background:#fff;border-radius:6px;box-shadow:0 1px 4px #0000001a;overflow:hidden}
            .box.wide,.top:has(+.wide){max-width:880px}
            .logo{display:flex;justify-content:center;align-items:center;gap:8px;padding:14px;border-bottom:1px solid #eceef1}
            .logo div{display:grid;line-height:1.1}.logo small{font-size:9px;letter-spacing:.08em;color:#6b7280}.logo b{font-size:19px;color:#0f766e}
            h1{font-size:19px;font-weight:500;text-align:center;margin:22px 16px 18px}h2{font-size:17px;font-weight:600;margin:0 0 14px}
            h3{font-size:15px;margin:0 0 12px}.methods{display:grid;gap:12px;padding:0 16px 20px}
            .methods a{display:flex;justify-content:space-between;align-items:center;gap:12px;min-height:56px;padding:10px 16px;border:1px solid #eceef1;
            border-radius:4px;color:#1f2933;text-decoration:none;font-size:14px;box-shadow:0 1px 3px #0000000f}
            .methods a:hover,.methods a:focus-visible{box-shadow:0 2px 8px #0000002b;outline:none;border-color:#d6d9de}.accent{color:#0f766e}
            footer{display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px;padding:14px 16px;border-top:1px solid #eceef1;font-size:13px;color:#2563eb}
            footer .muted{color:#6b7280;font-size:12px}
            .split{display:grid;grid-template-columns:300px 1fr}@media(max-width:760px){.split{grid-template-columns:1fr}}
            aside{background:#f8f9fb;padding:20px;border-right:1px solid #eceef1}section{padding:20px}
            dl{display:grid;gap:2px;margin:0 0 14px;font-size:14px}dt{color:#6b7280;font-size:12px}dd{margin:0 0 10px}.big{font-size:22px;font-weight:700;color:#0f766e}
            .timer{background:#fff7e6;padding:10px 12px;border-radius:6px;font-size:13px;margin:0}
            .mono{font-family:ui-monospace,monospace}.muted{color:#6b7280;font-size:13px}
            .fields{display:grid;gap:12px}label{display:grid;gap:4px;font-size:13px;color:#374151}
            input:not([type=radio]){padding:10px;border:1px solid #d6d9de;border-radius:4px;font-size:15px}
            .actions{display:flex;flex-direction:row-reverse;gap:10px;margin-top:6px}.actions>*{flex:1}.inline{margin:0}.inline button{width:100%}
            button,.button{display:block;width:100%;margin:6px 0;padding:11px;border-radius:4px;border:1px solid #d6d9de;background:#fff;font-size:14px;
            cursor:pointer;text-align:center;color:#1f2933;text-decoration:none}button.primary,.button.primary{background:#0f766e;color:#fff;border-color:#0f766e}
            button.ghost{background:#fff}button:disabled{opacity:.5;cursor:not-allowed}a{color:#0f766e}
            table{width:100%;border-collapse:collapse;margin:16px 0 4px;font-size:13px}caption{text-align:left;color:#6b7280;margin-bottom:4px}
            td{padding:6px 0;border-top:1px solid #eee}.qr{text-align:center}.qr img{border:1px solid #eceef1;border-radius:6px;padding:8px}
            .result{padding:24px 16px;text-align:center}.result h1{margin:0 0 16px}
            .error{background:#fdecea;color:#8a1c12;padding:10px 12px;border-radius:4px;font-size:14px}
            .below{max-width:440px;margin:12px auto 0}.below .inline button{background:none;border:none;color:#6b7280;text-decoration:underline}
            details{border-top:1px solid #d6d9de;padding-top:10px;font-size:14px}summary{cursor:pointer;color:#6b7280}
            fieldset{border:1px solid #d6d9de;border-radius:6px;margin:12px 0 0;display:grid;gap:6px;background:#fff}""";
}
