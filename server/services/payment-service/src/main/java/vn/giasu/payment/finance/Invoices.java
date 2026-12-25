package vn.giasu.payment.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.Accounts;

/** One invoice from the money that came in to where each session's part went (TASK 6.9.1). */
@Component
class Invoices {
    record Head(UUID id, String code, String kind, UUID planId, UUID learnerId, UUID tutorId, long amount, int feePercent, String provider, String status,
                OffsetDateTime createdAt, OffsetDateTime expiresAt, OffsetDateTime planConfirmedAt) {}
    record Receipt(UUID id, String provider, String providerTxn, long amount, OffsetDateTime paidAt, String status, String reviewReason) {}
    /** account: the masked one of a refund that does not follow the original transaction. usd: what was sent to PayPal. */
    record Refund(UUID id, String providerTxn, UUID sessionId, long amount, String status, String reason, UUID requestedBy, String note, OffsetDateTime createdAt,
                  OffsetDateTime updatedAt, String account, BigDecimal usd) {}
    /** tutorAmount and fee: how the amount is split if the session is paid to the tutor. */
    record Part(UUID sessionId, String kind, OffsetDateTime plannedAt, long amount, long tutorAmount, long fee, String status, LocalDate serviceDate,
                OffsetDateTime eligibleAt, OffsetDateTime returnedAt, UUID caseId, UUID payoutId, UUID batchId, String payoutReference) {}
    /** One movement of the ledger; sessionId is empty when the whole transaction moved. */
    record Move(OffsetDateTime at, String fromState, String toState, long amount, UUID sessionId, String reason, UUID actorId) {}
    record Detail(Head charge, List<Receipt> receipts, List<Refund> refunds, List<Part> sessions, List<Move> timeline) {}
    /** For support: what the learner can see too, without the tutor's share, fees, payouts and admin notes. */
    record SupportPart(UUID sessionId, String kind, OffsetDateTime plannedAt, long amount, String status) {}
    record SupportRefund(String providerTxn, UUID sessionId, long amount, String status, String reason, OffsetDateTime updatedAt) {}
    record SupportView(UUID id, String code, String kind, UUID planId, UUID learnerId, long amount, String provider, String status, OffsetDateTime createdAt,
                       OffsetDateTime planConfirmedAt, List<Receipt> receipts, List<SupportRefund> refunds, List<SupportPart> sessions) {}

    private final JdbcClient jdbc;

    Invoices(JdbcClient jdbc) { this.jdbc = jdbc; }

    Detail detail(UUID id) {
        Head head = jdbc.sql("""
                SELECT id, code, kind, plan_id, learner_id, tutor_id, amount, fee_percent, provider, status, created_at, expires_at, plan_confirmed_at
                FROM charges WHERE id = ?""").param(id).query(Head.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CHARGE_NOT_FOUND", "Không tìm thấy hóa đơn"));
        return new Detail(head,
                jdbc.sql("SELECT id, provider, provider_txn, amount, paid_at, status, review_reason FROM receipts WHERE charge_id = ? ORDER BY paid_at, id")
                        .param(id).query(Receipt.class).list(),
                jdbc.sql("""
                        SELECT f.id, r.provider_txn, f.session_id, f.amount, f.status, f.reason, f.requested_by, f.note, f.created_at, f.updated_at, %s AS account, f.usd
                        FROM refunds f JOIN receipts r ON r.id = f.receipt_id WHERE r.charge_id = ? ORDER BY f.created_at, f.id""".formatted(Accounts.NAMED)).param(id).query(Refund.class).list(),
                jdbc.sql("""
                        SELECT f.session_id, f.kind, i.start_at AS planned_at, f.amount, s.tutor_amount, f.amount - s.tutor_amount AS fee, f.status,
                               coalesce(f.service_date, o.service_date) AS service_date, f.eligible_at, f.returned_at, o.case_id, f.payout_id, p.batch_id,
                               p.reference AS payout_reference
                        FROM session_funds f JOIN charge_items i ON i.charge_id = f.charge_id AND i.session_id = f.session_id
                        CROSS JOIN LATERAL (SELECT (f.amount * (100 - f.fee_percent) + 50) / 100 AS tutor_amount) s
                        LEFT JOIN outcomes o ON o.subject_id = f.subject_id LEFT JOIN payouts p ON p.id = f.payout_id
                        WHERE f.charge_id = ? ORDER BY i.start_at, f.session_id""").param(id).query(Part.class).list(),
                jdbc.sql("""
                        SELECT l.at, l.from_state, l.to_state, l.amount, l.session_id, l.reason, l.actor_id
                        FROM ledger_entries l JOIN receipts r ON r.id = l.receipt_id WHERE r.charge_id = ? ORDER BY l.at, l.id""").param(id).query(Move.class).list());
    }

    /** One learner's own invoices, for the support request of that learner. code: exactly an invoice code or a transaction of theirs. */
    List<SupportView> forSupport(UUID accountId, UUID planId, String code) {
        return jdbc.sql("""
                SELECT DISTINCT c.id, c.created_at FROM charges c LEFT JOIN receipts r ON r.charge_id = c.id
                WHERE c.learner_id = :account AND (cast(:plan AS uuid) IS NULL OR c.plan_id = :plan)
                  AND (cast(:code AS varchar) IS NULL OR upper(c.code) = upper(:code) OR r.provider_txn = :code) ORDER BY c.created_at DESC LIMIT 20""")
                .param("account", accountId).param("plan", planId).param("code", code == null || code.isBlank() ? null : code.strip()).query((rs, n) -> rs.getObject("id", UUID.class)).list().stream().map(this::detail)
                .map(d -> new SupportView(d.charge().id(), d.charge().code(), d.charge().kind(), d.charge().planId(), d.charge().learnerId(), d.charge().amount(),
                        d.charge().provider(), d.charge().status(), d.charge().createdAt(), d.charge().planConfirmedAt(), d.receipts(),
                        d.refunds().stream().map(f -> new SupportRefund(f.providerTxn(), f.sessionId(), f.amount(), f.status(), f.reason(), f.updatedAt())).toList(),
                        d.sessions().stream().map(p -> new SupportPart(p.sessionId(), p.kind(), p.plannedAt(), p.amount(), p.status())).toList())).toList();
    }
}
