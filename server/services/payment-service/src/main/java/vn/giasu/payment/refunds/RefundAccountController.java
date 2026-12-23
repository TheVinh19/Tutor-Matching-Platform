package vn.giasu.payment.refunds;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.partner.Accounts;

/** The learner's own PayPal or bank account for refunds, so that money someone else paid for them comes to them. */
@RestController
@RequestMapping("/api/v1/payments/learner/refund-account")
@PreAuthorize("hasRole('LEARNER')")
class RefundAccountController {
    /** paypal: whether a PayPal account can be saved. account: null when refunds follow the original transaction. */
    record RefundAccountView(boolean paypal, Accounts.View account) {}

    private final JdbcClient jdbc;
    private final Accounts accounts;
    private final Notifier notifier;
    private final TransactionTemplate tx;

    RefundAccountController(JdbcClient jdbc, Accounts accounts, Notifier notifier, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.notifier = notifier;
        this.tx = tx;
    }

    @GetMapping
    RefundAccountView get(@AuthenticationPrincipal Jwt jwt) {
        return new RefundAccountView(accounts.paypal(), jdbc.sql("SELECT bank_code, " + Accounts.MASKED + " AS account_no, holder, updated_at FROM learner_refund_accounts WHERE learner_id = ?")
                .param(UUID.fromString(jwt.getSubject())).query(Accounts.View.class).optional().orElse(null));
    }

    /** The bank is asked before the transaction, so that a slow answer holds no database connection. */
    @PutMapping
    RefundAccountView save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Accounts.Request r) {
        accounts.check(r);
        UUID learner = UUID.fromString(jwt.getSubject());
        return tx.execute(status -> {
            jdbc.sql("""
                    INSERT INTO learner_refund_accounts (learner_id, bank_code, account_no, holder) VALUES (?, ?, ?, ?)
                    ON CONFLICT (learner_id) DO UPDATE SET bank_code = excluded.bank_code, account_no = excluded.account_no, holder = excluded.holder,
                        updated_at = app_now()""").params(learner, r.bankCode(), r.accountNo(), r.holder().strip()).update();
            String shown = jdbc.sql("SELECT " + Accounts.NAMED + " FROM learner_refund_accounts WHERE learner_id = ?").param(learner).query(String.class).single();
            changed(learner, "Các khoản hoàn mới sẽ về " + shown + ".");
            return get(jwt);
        });
    }

    @DeleteMapping
    @Transactional
    public RefundAccountView remove(@AuthenticationPrincipal Jwt jwt) {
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
