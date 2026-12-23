package vn.giasu.payment.partner;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/** Accounts people type in to receive money: a tutor's payouts, a learner's refunds. */
@Component
public class Accounts {
    /** accountNo: digits of a bank account, or the email of a PayPal one (bankCode PAYPAL). */
    public record Request(@NotNull @Pattern(regexp = "[A-Z]{2,16}") String bankCode,
                          @NotNull @Size(max = 127) @Pattern(regexp = "\\d{6,19}|[^@\\s]{1,64}@[^@\\s.]+(\\.[^@\\s.]+)+") String accountNo,
                          @NotBlank @Size(max = 100) String holder) {}
    /** accountNo: masked. */
    public record View(String bankCode, String accountNo, String holder, OffsetDateTime updatedAt) {}

    /** An account as the screens show it: the last four digits, or a PayPal email without most of its name. */
    public static final String MASKED = """
            CASE WHEN bank_code = 'PAYPAL' THEN left(account_no, 2) || '•••' || substring(account_no FROM '@.*$') ELSE '•••• ' || right(account_no, 4) END""";
    /** The same with the bank before it, NULL without an account. */
    public static final String NAMED = "CASE WHEN bank_code = 'PAYPAL' THEN 'PayPal' ELSE bank_code END || ' ' || " + MASKED;

    private final PartnerClient partner;
    private final PaypalClient paypal;

    Accounts(PartnerClient partner, PaypalClient paypal) {
        this.partner = partner;
        this.paypal = paypal;
    }

    /** Whether a PayPal account can be saved. */
    public boolean paypal() { return paypal.configured(); }

    /**
     * The partner checks a bank account before it is kept; a refused one replaces nothing that works. PayPal has no such check: a wrong
     * email shows when money is sent.
     */
    public void check(Request r) {
        boolean isPaypal = PaypalClient.BANK.equals(r.bankCode());
        if (isPaypal != r.accountNo().contains("@")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT", "PayPal cần email, ngân hàng cần số tài khoản");
        }
        if (isPaypal && !paypal.configured()) throw new ApiException(HttpStatus.CONFLICT, "PAYPAL_UNAVAILABLE", "Lumi chưa bật chuyển tiền qua PayPal");
        if (!isPaypal && !partner.verifyAccount(new PartnerClient.Account(r.bankCode(), r.accountNo(), r.holder().strip()))) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_REJECTED", "Ngân hàng không xác nhận tài khoản này, kiểm tra lại số tài khoản và tên");
        }
    }
}
