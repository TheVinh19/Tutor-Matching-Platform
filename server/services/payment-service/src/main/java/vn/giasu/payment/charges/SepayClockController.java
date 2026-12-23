package vn.giasu.payment.charges;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/** Asked by identity before the demo clock moves in any service: a transfer made on real time must not meet an invoice on demo time. */
@RestController
@Profile("demo")
class SepayClockController {
    private final JdbcClient jdbc;

    SepayClockController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** The block only has to last until this service's own clock has moved; from then on the shift itself rules SePay and VNPAY out. */
    @PostMapping("/api/v1/payments/internal/demo/clock/prepare")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void prepare() {
        // Takes the row Charges.sepayState reads FOR SHARE: an invoice being created is either seen below or refused.
        // shortcut: one minute covers the jump's few calls; if they ever take longer, an invoice opened meanwhile is judged late and
        // refunded. Tie the block to the jump's id when that happens.
        jdbc.sql("UPDATE demo_clock SET sepay_blocked_until = app_now() + interval '1 minute'").update();
        boolean open = jdbc.sql("SELECT EXISTS (SELECT 1 FROM charges WHERE provider IN ('SEPAY_SANDBOX', 'VNPAY_SANDBOX') AND status = 'PENDING' AND expires_at > app_now())")
                .query(Boolean.class).single();
        if (open) {
            throw new ApiException(HttpStatus.CONFLICT, "SEPAY_PENDING", "Còn hóa đơn SePay hoặc VNPAY đang chờ thanh toán, chưa tua được. Chờ thanh toán xong hoặc hết hạn (tối đa 10 phút)");
        }
    }
}
