package vn.giasu.payment.payouts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.PaypalClient;

/** The tutor's own money: what is expected, locked, earned and paid, how each amount is worked out, and the account it goes to. */
@RestController
@PreAuthorize("hasRole('TUTOR')")
class IncomeController {
    /** accountNo: digits of a bank account, or the email of a PayPal one (bankCode PAYPAL). */
    record AccountRequest(@NotNull @Pattern(regexp = "[A-Z]{2,16}") String bankCode,
                          @NotNull @Size(max = 127) @Pattern(regexp = "\\d{6,19}|[^@\\s]{1,64}@[^@\\s.]+(\\.[^@\\s.]+)+") String accountNo,
                          @NotBlank @Size(max = 100) String holder) {}
    /** accountNo: masked. */
    record AccountView(String bankCode, String accountNo, String holder, OffsetDateTime updatedAt) {}
    /** The tutor's part by where it is. held: taught or not yet, still with Lumi. owed: to be given back after a refund. */
    record Totals(long held, long locked, long eligible, long paying, long paid, long owed) {}
    record FundView(UUID sessionId, UUID planId, String kind, long amount, int feePercent, long tutorAmount, String status, OffsetDateTime plannedAt,
                    LocalDate serviceDate, OffsetDateTime eligibleAt, UUID payoutId, UUID caseId, OffsetDateTime returnedAt) {}
    record PayoutView(UUID id, LocalDate month, long amount, BigDecimal usd, String status, String reference, OffsetDateTime updatedAt) {}
    /** paypal: whether a PayPal account can be saved. */
    record IncomeView(AccountView account, boolean paypal, Totals totals, OffsetDateTime nextCutoff, OffsetDateTime nextPayday, List<FundView> funds, List<PayoutView> payouts) {}

    private final JdbcClient jdbc;
    private final PartnerClient partner;
    private final PaypalClient paypal;

    IncomeController(JdbcClient jdbc, PartnerClient partner, PaypalClient paypal) {
        this.jdbc = jdbc;
        this.partner = partner;
        this.paypal = paypal;
    }

    /** shortcut: the latest 500 amounts; add paging when a tutor has more. Totals cover all of them. */
    @GetMapping("/api/v1/payments/tutor/income")
    IncomeView income(@AuthenticationPrincipal Jwt jwt) {
        UUID tutor = UUID.fromString(jwt.getSubject());
        Totals totals = jdbc.sql("""
                SELECT coalesce(sum(share) FILTER (WHERE status = 'HELD'), 0) AS held, coalesce(sum(share) FILTER (WHERE status = 'LOCKED'), 0) AS locked,
                       coalesce(sum(share) FILTER (WHERE status = 'ELIGIBLE'), 0) AS eligible, coalesce(sum(share) FILTER (WHERE status = 'PAYING'), 0) AS paying,
                       coalesce(sum(share) FILTER (WHERE status = 'PAID_OUT'), 0) AS paid,
                       (SELECT coalesce(sum(amount - recovered), 0) FROM recoveries WHERE tutor_id = :tutor AND direction = 'FROM_TUTOR' AND status = 'DUE'
                           AND NOT appeal_won) AS owed
                FROM (SELECT status, (amount * (100 - fee_percent) + 50) / 100 AS share FROM session_funds WHERE tutor_id = :tutor) f""")
                .param("tutor", tutor).query(Totals.class).single();
        List<FundView> funds = jdbc.sql("""
                SELECT f.session_id, c.plan_id, f.kind, f.amount, f.fee_percent, (f.amount * (100 - f.fee_percent) + 50) / 100 AS tutor_amount, f.status, i.start_at AS planned_at,
                       coalesce(f.service_date, o.service_date) AS service_date, f.eligible_at, f.payout_id, o.case_id, f.returned_at
                FROM session_funds f JOIN charges c ON c.id = f.charge_id LEFT JOIN outcomes o ON o.subject_id = f.subject_id
                LEFT JOIN charge_items i ON i.charge_id = f.charge_id AND i.session_id = f.session_id
                WHERE f.tutor_id = ? ORDER BY coalesce(f.service_date, o.service_date, i.start_at::date) DESC, i.start_at DESC, f.session_id LIMIT 500""").param(tutor).query(FundView.class).list();
        List<PayoutView> payouts = jdbc.sql("""
                SELECT p.id, b.month, p.amount, p.usd, p.status, p.reference, p.updated_at FROM payouts p JOIN payout_batches b ON b.id = p.batch_id
                WHERE p.tutor_id = ? ORDER BY p.created_at DESC, p.id LIMIT 60""").param(tutor).query(PayoutView.class).list();
        OffsetDateTime now = AppTime.now();
        YearMonth month = YearMonth.from(AppTime.today());
        return new IncomeView(account(tutor), paypal.configured(), totals, Payouts.cutoff(Payouts.cutoff(month).isAfter(now) ? month : month.plusMonths(1)),
                Payouts.payday(Payouts.payday(month).isAfter(now) ? month : month.plusMonths(1)), funds, payouts);
    }

    /**
     * The partner checks a bank account before it is kept; a refused one replaces nothing that works. PayPal has no such check: a wrong
     * email shows when it is paid.
     */
    @PutMapping("/api/v1/payments/tutor/payout-account")
    AccountView save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AccountRequest r) {
        UUID tutor = UUID.fromString(jwt.getSubject());
        boolean isPaypal = PaypalClient.BANK.equals(r.bankCode());
        if (isPaypal != r.accountNo().contains("@")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT", "PayPal cần email, ngân hàng cần số tài khoản");
        }
        if (isPaypal && !paypal.configured()) throw new ApiException(HttpStatus.CONFLICT, "PAYPAL_UNAVAILABLE", "Lumi chưa bật chi trả qua PayPal");
        if (!isPaypal && !partner.verifyAccount(new PartnerClient.Account(r.bankCode(), r.accountNo(), r.holder().strip()))) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_REJECTED", "Ngân hàng không xác nhận tài khoản này, kiểm tra lại số tài khoản và tên");
        }
        jdbc.sql("""
                INSERT INTO tutor_payout_accounts (tutor_id, bank_code, account_no, holder) VALUES (?, ?, ?, ?)
                ON CONFLICT (tutor_id) DO UPDATE SET bank_code = excluded.bank_code, account_no = excluded.account_no, holder = excluded.holder,
                    updated_at = app_now()""").params(tutor, r.bankCode(), r.accountNo(), r.holder().strip()).update();
        return account(tutor);
    }

    private AccountView account(UUID tutor) {
        return jdbc.sql("SELECT bank_code, " + Payouts.MASKED + " AS account_no, holder, updated_at FROM tutor_payout_accounts WHERE tutor_id = ?")
                .param(tutor).query(AccountView.class).optional().orElse(null);
    }
}
