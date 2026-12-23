package vn.giasu.payment.charges;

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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.SepayClient;
import vn.giasu.payment.refunds.Refunds;

/** Learner side of paying for a period or a penalty: the amount, the payment request, and the status page (reopenable from the plan). */
@RestController
class ChargeController {
    enum Provider { PARTNER_MOCK, SEPAY_SANDBOX, VNPAY_SANDBOX }
    record StartRequest(Provider provider) {}
    /** payUrl (partner, VNPAY) or transfer (SePay) only while the request can still be paid. heldAmount: what Lumi holds for its sessions now. refunds: of all the plan's invoices. */
    record ChargeView(UUID id, String code, UUID planId, String planVersion, String kind, long amount, String provider, String payUrl,
                      OffsetDateTime expiresAt, String status, String providerTxn, Long paidAmount, OffsetDateTime paidAt, long heldAmount,
                      OffsetDateTime planConfirmedAt, OffsetDateTime createdAt, List<Charges.Item> items, List<Refunds.Returned> refunds,
                      SepayClient.Transfer transfer, String failReason) {}
    /** charge: the invoice that matters now, empty before the first one. sepay: whether that channel can be chosen. */
    record PenaltyView(Penalties.Penalty penalty, Charges.Sepay sepay, ChargeView charge) {}
    /** The same for what an agreed slot change costs more. */
    record TopUpView(TopUps.Change change, Charges.Sepay sepay, ChargeView charge) {}
    enum Mode { ONLINE, OFFLINE }
    /** Where the money of each session is. */
    record FundView(UUID sessionId, String kind, long amount, String status, LocalDate serviceDate, OffsetDateTime eligibleAt, OffsetDateTime returnedAt,
                    OffsetDateTime updatedAt) {}
    record Paid(String providerTxn, Long amount, OffsetDateTime paidAt) {}

    private final JdbcClient jdbc;
    private final Receipts receipts;
    private final Refunds refunds;
    private final Charges charges;
    private final Penalties penalties;
    private final TopUps topUps;
    private final PaymentJobs jobs;
    private final PartnerClient partner;
    private final SepayClient sepay;
    private final SepayPayments sepayPayments;
    private final VnpayPayments vnpayPayments;

    ChargeController(JdbcClient jdbc, Receipts receipts, Refunds refunds, Charges charges, Penalties penalties, TopUps topUps, PaymentJobs jobs, PartnerClient partner,
                     SepayClient sepay, SepayPayments sepayPayments, VnpayPayments vnpayPayments) {
        this.jdbc = jdbc;
        this.receipts = receipts;
        this.refunds = refunds;
        this.charges = charges;
        this.penalties = penalties;
        this.topUps = topUps;
        this.jobs = jobs;
        this.partner = partner;
        this.sepay = sepay;
        this.sepayPayments = sepayPayments;
        this.vnpayPayments = vnpayPayments;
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
        Charges.Charge c = charges.latest(planId, null)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_CHARGE", "Kế hoạch chưa có giao dịch thanh toán"));
        return view(owned(jwt, c));
    }

    /** What became of the money of each session of the plan, penalties included. */
    @GetMapping("/api/v1/payments/plans/{planId}/funds")
    @PreAuthorize("hasAnyRole('LEARNER', 'ADMIN')")
    List<FundView> funds(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        charges.latest(planId, null).ifPresent(c -> owned(jwt, c));
        return jdbc.sql("""
                SELECT f.session_id, f.kind, f.amount, f.status, f.service_date, f.eligible_at, f.returned_at, f.updated_at
                FROM session_funds f JOIN charges c ON c.id = f.charge_id WHERE c.plan_id = ? ORDER BY f.session_id, f.kind DESC, f.updated_at""")
                .param(planId).query(FundView.class).list();
    }

    @GetMapping("/api/v1/payments/penalties/{id}")
    @PreAuthorize("hasRole('LEARNER')")
    PenaltyView penalty(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Penalties.Penalty p = penalties.get(caller(jwt), id);
        return new PenaltyView(p, charges.sepayState(), charges.latest(p.planId(), id).map(this::view).orElse(null));
    }

    @PostMapping("/api/v1/payments/penalties/{id}/charges")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView startPenalty(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody(required = false) StartRequest r) {
        Provider provider = r == null || r.provider() == null ? Provider.PARTNER_MOCK : r.provider();
        return view(penalties.start(caller(jwt), id, provider.name()));
    }

    @GetMapping("/api/v1/payments/slot-changes/{id}")
    @PreAuthorize("hasRole('LEARNER')")
    TopUpView topUp(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        TopUps.Change c = topUps.get(caller(jwt), id);
        return new TopUpView(c, charges.sepayState(), charges.latest(c.planId(), id).map(this::view).orElse(null));
    }

    @PostMapping("/api/v1/payments/slot-changes/{id}/charges")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView startTopUp(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody(required = false) StartRequest r) {
        Provider provider = r == null || r.provider() == null ? Provider.PARTNER_MOCK : r.provider();
        return view(topUps.start(caller(jwt), id, provider.name()));
    }

    /** For booking-service: what each paid, unsettled session of the period costs in a study mode, and what was paid for it. */
    @GetMapping("/api/v1/payments/internal/plans/{planId}/mode-prices")
    List<TopUps.ModePrice> modePrices(@PathVariable UUID planId, @RequestParam Mode mode) { return topUps.modePrices(planId, mode.name()); }

    /**
     * "Kiểm tra trạng thái": asks the partner, SePay or VNPAY instead of waiting for its webhook, and handles the answer the same way (a report
     * already received is ignored). Also stands in for the webhook when the partner cannot reach this service.
     */
    @PostMapping("/api/v1/payments/charges/{id}/check")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView check(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Charges.Charge c = owned(jwt, charges.get(id));
        // A QR can be paid again after the invoice is paid: SePay is always asked, each transfer it lists is recorded once.
        if (Charges.SEPAY_SANDBOX.equals(c.provider())) sepayPayments.recover(c);
        else if (List.of("PENDING", "EXPIRED").contains(c.status())) {
            if (Charges.VNPAY_SANDBOX.equals(c.provider())) vnpayPayments.recover(id);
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
        long held = jdbc.sql("SELECT coalesce(sum(amount), 0) FROM session_funds WHERE charge_id = ? AND status IN ('HELD', 'LOCKED', 'ELIGIBLE', 'PAYING')").param(c.id())
                .query(Long.class).single();
        return new ChargeView(c.id(), c.code(), c.planId(), c.planVersion(), c.kind(), c.amount(), c.provider(), payable ? c.payUrl() : null,
                c.expiresAt(), c.status(), paid.providerTxn(), paid.amount(), paid.paidAt(), held, c.planConfirmedAt(), c.createdAt(),
                charges.items(c.id()), refunds.ofPlan(c.planId(), List.of("PLAN", "RENEWAL").contains(c.kind()) ? null : UUID.fromString(c.planVersion())),
                payable && Charges.SEPAY_SANDBOX.equals(c.provider()) ? sepay.transfer(c.code(), c.amount()) : null,
                "FAILED".equals(c.status()) ? jdbc.sql("SELECT fail_reason FROM charges WHERE id = ?").param(c.id()).query(String.class).optional().orElse(null) : null);
    }

    private static Charges.Charge owned(Jwt jwt, Charges.Charge c) {
        if (!"ADMIN".equals(jwt.getClaimAsString("role")) && !c.learnerId().equals(caller(jwt))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_CHARGE_OWNER", "Không phải giao dịch của tài khoản này");
        }
        return c;
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
