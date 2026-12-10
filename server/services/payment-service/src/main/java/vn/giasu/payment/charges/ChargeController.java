package vn.giasu.payment.charges;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;

/** Learner side of paying for a period: the amount, the payment request, and the status page (reopenable from the plan). */
@RestController
class ChargeController {
    /** payUrl only while the request can still be paid. */
    record ChargeView(UUID id, UUID planId, String planVersion, String kind, long amount, String provider, String payUrl,
                      OffsetDateTime expiresAt, String status, String providerRef, Long paidAmount, OffsetDateTime paidAt, String refundReason,
                      OffsetDateTime planConfirmedAt, OffsetDateTime createdAt, List<Charges.Item> items) {}

    private final Charges charges;
    private final PaymentJobs jobs;
    private final PartnerClient partner;

    ChargeController(Charges charges, PaymentJobs jobs, PartnerClient partner) {
        this.charges = charges;
        this.jobs = jobs;
        this.partner = partner;
    }

    @GetMapping("/api/v1/payments/plans/{planId}/quote")
    @PreAuthorize("hasRole('LEARNER')")
    Charges.Quote quote(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        return charges.quote(caller(jwt), planId);
    }

    @PostMapping("/api/v1/payments/plans/{planId}/charges")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        return view(charges.start(caller(jwt), planId));
    }

    /** Latest charge of the plan. */
    @GetMapping("/api/v1/payments/plans/{planId}/charge")
    @PreAuthorize("hasAnyRole('LEARNER', 'ADMIN')")
    ChargeView latest(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        Charges.Charge c = charges.latest(planId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_CHARGE", "Kế hoạch chưa có giao dịch thanh toán"));
        return view(owned(jwt, c));
    }

    /**
     * "Kiểm tra trạng thái": asks the partner instead of waiting for its webhook, and handles the answer the same way (a report
     * already received is ignored). Also stands in for the webhook when the partner cannot reach this service.
     */
    @PostMapping("/api/v1/payments/charges/{id}/check")
    @PreAuthorize("hasRole('LEARNER')")
    ChargeView check(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Charges.Charge c = owned(jwt, charges.get(id));
        switch (c.status()) {
            case "PENDING", "EXPIRED" -> charges.onPayment(partner.query(id), "query");
            case "HOLD_UNKNOWN" -> jobs.lookupHold(c);
            case "PAID_AWAITING_HOLD" -> { if (c.holdSentAt() != null) jobs.lookupHold(c); }
            case "REFUNDING" -> { if (c.refundSentAt() != null) jobs.lookupRefund(c); }
            default -> { }
        }
        return view(charges.get(id));
    }

    private ChargeView view(Charges.Charge c) {
        boolean payable = "PENDING".equals(c.status()) && c.expiresAt().isAfter(AppTime.now());
        return new ChargeView(c.id(), c.planId(), c.planVersion(), c.kind(), c.amount(), c.provider(), payable ? c.payUrl() : null, c.expiresAt(),
                c.status(), c.providerRef(), c.paidAmount(), c.paidAt(), c.refundReason(), c.planConfirmedAt(), c.createdAt(), charges.items(c.id()));
    }

    private static Charges.Charge owned(Jwt jwt, Charges.Charge c) {
        if (!"ADMIN".equals(jwt.getClaimAsString("role")) && !c.learnerId().equals(caller(jwt))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_CHARGE_OWNER", "Không phải giao dịch của tài khoản này");
        }
        return c;
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
