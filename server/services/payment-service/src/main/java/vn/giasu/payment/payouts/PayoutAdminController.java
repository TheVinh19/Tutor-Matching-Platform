package vn.giasu.payment.payouts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.Accounts;

/** Admin: the monthly closings, what payday did with every line, and paying a refused order again. */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class PayoutAdminController {
    /** tutorAmount and feeAmount: of the closed list. paid: confirmed by the partner. failed: orders nobody has paid again. */
    record BatchView(UUID id, LocalDate month, OffsetDateTime cutoff, OffsetDateTime payAt, OffsetDateTime paidAt, long lines, long tutorAmount, long feeAmount,
                     long paid, long failed) {}
    record PayoutView(UUID id, UUID tutorId, long amount, BigDecimal usd, String bankCode, String accountNo, String holder, String status, String reference, UUID requestedBy,
                      OffsetDateTime createdAt, OffsetDateTime updatedAt, boolean retryable) {}
    record LineView(UUID sessionId, UUID planId, UUID tutorId, String kind, long amount, int feePercent, long tutorAmount, LocalDate serviceDate,
                    OffsetDateTime eligibleAt, String result, UUID payoutId, UUID caseId) {}
    record BatchDetail(BatchView batch, List<PayoutView> payouts, List<LineView> lines) {}

    private static final String BATCHES = """
            SELECT b.id, b.month, b.cutoff, b.pay_at, b.paid_at, l.lines, l.tutor_amount, l.fee_amount,
                   (SELECT coalesce(sum(amount), 0) FROM payouts p WHERE p.batch_id = b.id AND p.status = 'DONE') AS paid,
                   (SELECT count(*) FROM payouts p WHERE p.batch_id = b.id AND p.status = 'FAILED' AND EXISTS (SELECT 1 FROM payout_lines x WHERE x.payout_id = p.id))
                       AS failed
            FROM payout_batches b CROSS JOIN LATERAL (SELECT count(*) AS lines, coalesce(sum(tutor_amount), 0) AS tutor_amount,
                coalesce(sum(amount - tutor_amount), 0) AS fee_amount FROM payout_lines WHERE batch_id = b.id) l""";

    private final JdbcClient jdbc;
    private final Payouts payouts;
    private final PayoutJobs jobs;

    PayoutAdminController(JdbcClient jdbc, Payouts payouts, PayoutJobs jobs) {
        this.jdbc = jdbc;
        this.payouts = payouts;
        this.jobs = jobs;
    }

    @GetMapping("/api/v1/payments/admin/payout-batches")
    List<BatchView> batches() { return jdbc.sql(BATCHES + " ORDER BY b.month DESC").query(BatchView.class).list(); }

    @GetMapping("/api/v1/payments/admin/payout-batches/{id}")
    BatchDetail batch(@PathVariable UUID id) {
        BatchView b = jdbc.sql(BATCHES + " WHERE b.id = ?").param(id).query(BatchView.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BATCH_NOT_FOUND", "Không tìm thấy đợt chi"));
        List<PayoutView> orders = jdbc.sql("""
                SELECT id, tutor_id, amount, usd, bank_code, """ + Accounts.MASKED + """
                 AS account_no, holder, status, reference, requested_by, created_at,
                       updated_at, status = 'FAILED' AND EXISTS (SELECT 1 FROM payout_lines l WHERE l.payout_id = payouts.id) AS retryable
                FROM payouts WHERE batch_id = ? ORDER BY created_at, id""").param(id).query(PayoutView.class).list();
        List<LineView> lines = jdbc.sql("""
                SELECT l.session_id, c.plan_id, l.tutor_id, l.kind, l.amount, l.fee_percent, l.tutor_amount, l.service_date, l.eligible_at, l.result, l.payout_id,
                       o.case_id
                FROM payout_lines l JOIN session_funds f ON f.receipt_id = l.receipt_id AND f.session_id = l.session_id JOIN charges c ON c.id = f.charge_id
                LEFT JOIN outcomes o ON o.subject_id = f.subject_id
                WHERE l.batch_id = ? ORDER BY l.tutor_id, l.service_date, l.session_id""").param(id).query(LineView.class).list();
        return new BatchDetail(b, orders, lines);
    }

    /** "Chi lại": a new order for what the refused one should have paid. */
    @PostMapping("/api/v1/payments/admin/payouts/{id}/retry")
    BatchDetail retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        payouts.retry(id, UUID.fromString(jwt.getSubject()));
        jobs.runDue(); // sends it now
        return batch(jdbc.sql("SELECT batch_id FROM payouts WHERE id = ?").param(id).query(UUID.class).single());
    }
}
