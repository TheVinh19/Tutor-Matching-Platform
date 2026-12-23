package vn.giasu.payment.refunds;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.partner.PaypalClient;

/** The learner's own PayPal account for refunds, so that money someone else paid for them comes to them. */
@RestController
@RequestMapping("/api/v1/payments/learner/refund-account")
@PreAuthorize("hasRole('LEARNER')")
class RefundAccountController {
    record AccountRequest(@NotNull @Size(max = 127) @Pattern(regexp = "[^@\\s]{1,64}@[^@\\s.]+(\\.[^@\\s.]+)+", message = "Email không hợp lệ") String email) {}
    /** paypal: whether an account can be saved. email: masked; null when refunds follow the original transaction. */
    record AccountView(boolean paypal, String email, OffsetDateTime updatedAt) {}
    private record Saved(String email, OffsetDateTime updatedAt) {}

    private final JdbcClient jdbc;
    private final PaypalClient paypal;
    private final Notifier notifier;

    RefundAccountController(JdbcClient jdbc, PaypalClient paypal, Notifier notifier) {
        this.jdbc = jdbc;
        this.paypal = paypal;
        this.notifier = notifier;
    }

    @GetMapping
    AccountView get(@AuthenticationPrincipal Jwt jwt) {
        Saved saved = jdbc.sql("SELECT " + Refunds.MASKED + " AS email, updated_at FROM learner_refund_accounts WHERE learner_id = ?")
                .param(UUID.fromString(jwt.getSubject())).query(Saved.class).optional().orElse(new Saved(null, null));
        return new AccountView(paypal.configured(), saved.email(), saved.updatedAt());
    }

    /** PayPal cannot check an email beforehand: a wrong one shows when a refund is sent, and the money then waits for an admin. */
    @PutMapping
    @Transactional
    public AccountView save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AccountRequest r) {
        if (!paypal.configured()) throw new ApiException(HttpStatus.CONFLICT, "PAYPAL_UNAVAILABLE", "Lumi chưa bật hoàn tiền qua PayPal");
        UUID learner = UUID.fromString(jwt.getSubject());
        jdbc.sql("""
                INSERT INTO learner_refund_accounts (learner_id, paypal_email) VALUES (?, ?)
                ON CONFLICT (learner_id) DO UPDATE SET paypal_email = excluded.paypal_email, updated_at = app_now()""").params(learner, r.email()).update();
        AccountView view = get(jwt);
        changed(learner, "Các khoản hoàn mới sẽ về PayPal " + view.email() + ".");
        return view;
    }

    @DeleteMapping
    @Transactional
    public AccountView remove(@AuthenticationPrincipal Jwt jwt) {
        UUID learner = UUID.fromString(jwt.getSubject());
        if (jdbc.sql("DELETE FROM learner_refund_accounts WHERE learner_id = ?").param(learner).update() > 0) {
            changed(learner, "Các khoản hoàn mới sẽ về giao dịch đã thanh toán.");
        }
        return get(jwt);
    }

    /** Whoever gets into the account could send the refunds elsewhere: the owner is always told. */
    private void changed(UUID learner, String now) {
        notifier.send(learner, "REFUND_ACCOUNT_CHANGED", "Nơi nhận tiền hoàn đã thay đổi", now + " Nếu không phải bạn đổi, hãy đổi mật khẩu và liên hệ Hỗ trợ.",
                "PROFILE", null);
    }
}
