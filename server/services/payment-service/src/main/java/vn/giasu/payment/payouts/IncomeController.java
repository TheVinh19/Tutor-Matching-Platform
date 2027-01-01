package vn.giasu.payment.payouts;

import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.payment.partner.Accounts;

/** The tutor's own money: what is expected, locked, earned and paid, how each amount is worked out, and the account it goes to. */
@RestController
@PreAuthorize("hasRole('TUTOR')")
class IncomeController {
    /** The tutor's part by where it is. held: taught or not yet, still with Lumi. owed: to be given back after a refund. */
    record Totals(long held, long locked, long eligible, long paying, long paid, long owed) {}
    record FundView(UUID sessionId, UUID planId, String kind, long amount, int feePercent, long tutorAmount, String status, OffsetDateTime plannedAt,
                    LocalDate serviceDate, OffsetDateTime eligibleAt, UUID payoutId, UUID caseId, OffsetDateTime returnedAt) {}
    record PayoutView(UUID id, LocalDate month, long amount, BigDecimal usd, String status, String reference, OffsetDateTime updatedAt) {}
    /** paypal: whether a PayPal account can be saved. */
    record IncomeView(Accounts.View account, boolean paypal, Totals totals, OffsetDateTime nextCutoff, OffsetDateTime nextPayday, List<FundView> funds, List<PayoutView> payouts) {}

    private final JdbcClient jdbc;
    private final Accounts accounts;

    IncomeController(JdbcClient jdbc, Accounts accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    /** shortcut: the latest 500 amounts; add paging when a tutor has more. Totals cover all of them. */
    @GetMapping("/api/v1/payments/tutor/income")
    IncomeView income(@AuthenticationPrincipal Jwt jwt) {
        UUID tutor = UUID.fromString(jwt.getSubject());
        Totals totals = jdbc.sql("""
                SELECT coalesce(sum(share) FILTER (WHERE status = 'HELD'), 0) AS held, coalesce(sum(share) FILTER (WHERE status = 'LOCKED'), 0) AS locked,
                       coalesce(sum(share) FILTER (WHERE status = 'ELIGIBLE'), 0) AS eligible, coalesce(sum(share) FILTER (WHERE status = 'PAYING'), 0) AS paying,
                       coalesce(sum(share) FILTER (WHERE status = 'PAID_OUT'), 0) AS paid,
                       (SELECT coalesce(sum(CASE direction WHEN 'FROM_TUTOR' THEN amount - recovered ELSE greatest(recovered - amount, 0) END), 0)
                           FROM recoveries WHERE tutor_id = :tutor AND status = 'DUE' AND NOT appeal_won) AS owed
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
        return new IncomeView(account(tutor), accounts.paypal(), totals, Payouts.cutoff(Payouts.cutoff(month).isAfter(now) ? month : month.plusMonths(1)),
                Payouts.payday(Payouts.payday(month).isAfter(now) ? month : month.plusMonths(1)), funds, payouts);
    }

    @PutMapping("/api/v1/payments/tutor/payout-account")
    Accounts.View save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Accounts.Request r) {
        accounts.check(r);
        UUID tutor = UUID.fromString(jwt.getSubject());
        jdbc.sql("""
                INSERT INTO tutor_payout_accounts (tutor_id, bank_code, account_no, holder) VALUES (?, ?, ?, ?)
                ON CONFLICT (tutor_id) DO UPDATE SET bank_code = excluded.bank_code, account_no = excluded.account_no, holder = excluded.holder,
                    updated_at = app_now()""").params(tutor, r.bankCode(), r.accountNo(), r.holder().strip()).update();
        return account(tutor);
    }

    private Accounts.View account(UUID tutor) {
        return jdbc.sql("SELECT bank_code, " + Accounts.MASKED + " AS account_no, holder, updated_at FROM tutor_payout_accounts WHERE tutor_id = ?")
                .param(tutor).query(Accounts.View.class).optional().orElse(null);
    }
}
