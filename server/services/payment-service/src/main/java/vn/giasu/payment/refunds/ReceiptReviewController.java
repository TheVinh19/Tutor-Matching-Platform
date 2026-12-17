package vn.giasu.payment.refunds;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Admin: money received without a usable invoice code, and refunds the partner refused. */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class ReceiptReviewController {
    /** sessionId: as in the waiting list, empty for a whole transaction. */
    record RefundRequest(UUID sessionId, @NotBlank @Size(max = 1000) String note) {}

    private final Refunds refunds;

    ReceiptReviewController(Refunds refunds) { this.refunds = refunds; }

    @GetMapping("/api/v1/payments/admin/receipts/waiting")
    List<Refunds.Waiting> waiting() { return refunds.waiting(); }

    @PostMapping("/api/v1/payments/admin/receipts/{id}/refund")
    List<Refunds.Waiting> refund(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody RefundRequest r) {
        refunds.byHand(id, r.sessionId(), UUID.fromString(jwt.getSubject()), r.note().strip());
        return refunds.waiting();
    }
}
