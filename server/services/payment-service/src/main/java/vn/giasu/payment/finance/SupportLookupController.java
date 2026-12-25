package vn.giasu.payment.finance;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/** What care-service may read about the author of a support request (P18). It keeps the log of who looked. */
@RestController
class SupportLookupController {
    record ChargeRef(UUID id, String code, UUID planId) {}
    /** One order, or what payday left out and why (LOCKED, CHANGED, NO_ACCOUNT; no reference). Never the PayPal address or account number. */
    record SupportPayout(LocalDate month, long amount, String status, String reference, OffsetDateTime updatedAt) {}

    private final JdbcClient jdbc;
    private final Invoices invoices;

    SupportLookupController(JdbcClient jdbc, Invoices invoices) {
        this.jdbc = jdbc;
        this.invoices = invoices;
    }

    /** 404 when the invoice is not this account's. */
    @GetMapping("/api/v1/payments/internal/support/charges/{id}")
    ChargeRef charge(@PathVariable UUID id, @RequestParam UUID accountId) {
        return jdbc.sql("SELECT id, code, plan_id FROM charges WHERE id = ? AND learner_id = ?").params(id, accountId).query(ChargeRef.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CHARGE_NOT_FOUND", "Không tìm thấy hóa đơn"));
    }

    @GetMapping("/api/v1/payments/internal/support/charges")
    List<Invoices.SupportView> charges(@RequestParam UUID accountId, @RequestParam(required = false) UUID planId, @RequestParam(required = false) String code) {
        List<Invoices.SupportView> found = invoices.forSupport(accountId, planId, code);
        if (found.isEmpty() && code != null && !code.isBlank()) throw new ApiException(HttpStatus.NOT_FOUND, "CHARGE_NOT_FOUND", "Không tìm thấy hóa đơn");
        return found;
    }

    @GetMapping("/api/v1/payments/internal/support/payouts")
    List<SupportPayout> payouts(@RequestParam UUID tutorId) {
        return jdbc.sql("""
                SELECT b.month, p.amount, p.status, p.reference, p.updated_at FROM payouts p JOIN payout_batches b ON b.id = p.batch_id WHERE p.tutor_id = :tutor
                UNION ALL
                SELECT b.month, sum(l.tutor_amount)::bigint, l.result, NULL, NULL FROM payout_lines l JOIN payout_batches b ON b.id = l.batch_id
                WHERE l.tutor_id = :tutor AND l.result IN ('LOCKED', 'CHANGED', 'NO_ACCOUNT') GROUP BY b.month, l.result
                ORDER BY month DESC, updated_at DESC NULLS LAST LIMIT 24""").param("tutor", tutorId).query(SupportPayout.class).list();
    }
}
