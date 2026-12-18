package vn.giasu.payment.charges;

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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.SepayClient;
import vn.giasu.payment.refunds.Refunds;

/** Learner side of paying for a period: the amount, the payment request, and the status page (reopenable from the plan). */
@RestController
class ChargeController {
    enum Provider { PARTNER_MOCK, SEPAY_SANDBOX }
    record StartRequest(Provider provider) {}
    /** payUrl (partner) or transfer (SePay) only while the request can still be paid. heldAmount: what Lumi holds for its sessions now. refunds: of all the plan's invoices. */
    record ChargeView(UUID id, String code, UUID planId, String planVersion, String kind, long amount, String provider, String payUrl,
                      OffsetDateTime expiresAt, String status, String providerTxn, Long paidAmount, OffsetDateTime paidAt, long heldAmount,
                      OffsetDateTime planConfirmedAt, OffsetDateTime createdAt, List<Charges.Item> items, List<Refunds.Returned> refunds,
                      SepayClient.Transfer transfer) {}
    record Paid(String providerTxn, Long amount, OffsetDateTime paidAt) {}

    private final JdbcClient jdbc;
    private final Receipts receipts;
    private final Refunds refunds;
    private final Charges charges;
    private final PaymentJobs jobs;
    private final PartnerClient partner;
    private final SepayClient sepay;
    private final SepayPayments sepayPayments;

    ChargeController(JdbcClient jdbc, Receipts receipts, Refunds refunds, Charges charges, PaymentJobs jobs, PartnerClient partner,
                     SepayClient sepay, SepayPayments sepayPayments) {
        this.jdbc = jdbc;
        this.receipts = receipts;
        this.refunds = refunds;
        this.charges = charges;
        this.jobs = jobs;
        this.partner = partner;
        this.sepay = sepay;
        this.sepayPayments = sepayPayments;
    }

    @GetMapping("/api/v1/payments/plans/{planId}/quote")
    @PreAuthorize("hasRole('LEARNER')")
    Charges.Quote quote(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        return charges.quote(caller(jwt), planId);
    }

    @PostMapping("/api/v1/payments/plans/{planId}/charges")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId, @RequestBody(required = false) StartRequest r) {
        Provider provider = r == null || r.provider() == null ? Provider.PARTNER_MOCK : r.provider();
        return view(charges.start(caller(jwt), planId, provider.name()));
    }

    /** The invoice that matters now: the paid one, otherwise the latest. */
    @GetMapping("/api/v1/payments/plans/{planId}/charge")
    @PreAuthorize("hasAnyRole('LEARNER', 'ADMIN')")
    ChargeView latest(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        Charges.Charge c = charges.latest(planId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_CHARGE", "Kế hoạch chưa có giao dịch thanh toán"));
        return view(owned(jwt, c));
    }

    /**
     * "Kiểm tra trạng thái": asks the partner or SePay instead of waiting for its webhook, and handles the answer the same way (a report
     * already received is ignored). Also stands in for the webhook when the partner cannot reach this service.
     */
    @PostMapping("/api/v1/payments/charges/{id}/check")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView check(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Charges.Charge c = owned(jwt, charges.get(id));
        if (List.of("PENDING", "EXPIRED").contains(c.status())) {
            if (Charges.SEPAY_SANDBOX.equals(c.provider())) sepayPayments.recover(c);
            else receipts.onPartnerReport(partner.query(id), "query");
        }
        refunds.find("f.status = 'SENT' AND r.charge_id = ?", id).forEach(jobs::lookup);
        return view(charges.get(id));
    }

    private ChargeView view(Charges.Charge c) {
        boolean payable = "PENDING".equals(c.status()) && c.expiresAt().isAfter(AppTime.now());
        // The transaction that paid it, also after booking refused the schedule; late and wrong payments are only in refunds.
        Paid paid = jdbc.sql("""
                SELECT provider_txn, amount, paid_at FROM receipts r WHERE charge_id = ?
                  AND EXISTS (SELECT 1 FROM session_funds f WHERE f.receipt_id = r.id)""").param(c.id()).query(Paid.class).optional()
                .orElse(new Paid(null, null, null));
        long held = jdbc.sql("SELECT coalesce(sum(amount), 0) FROM session_funds WHERE charge_id = ? AND status = 'HELD'").param(c.id())
                .query(Long.class).single();
        return new ChargeView(c.id(), c.code(), c.planId(), c.planVersion(), c.kind(), c.amount(), c.provider(), payable ? c.payUrl() : null,
                c.expiresAt(), c.status(), paid.providerTxn(), paid.amount(), paid.paidAt(), held, c.planConfirmedAt(), c.createdAt(),
                charges.items(c.id()), refunds.ofPlan(c.planId()),
                payable && Charges.SEPAY_SANDBOX.equals(c.provider()) ? sepay.transfer(c.code(), c.amount()) : null);
    }

    private static Charges.Charge owned(Jwt jwt, Charges.Charge c) {
        if (!"ADMIN".equals(jwt.getClaimAsString("role")) && !c.learnerId().equals(caller(jwt))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_CHARGE_OWNER", "Không phải giao dịch của tài khoản này");
        }
        return c;
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
