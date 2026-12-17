package vn.giasu.payment.fees;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Admin: the platform fee of new invoices. */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class FeeController {
    /** BigDecimal: as an int, 12.5 would silently become 12. */
    record FeeRequest(@NotNull @Digits(integer = 3, fraction = 0) @DecimalMin("0") @DecimalMax("100") BigDecimal percent) {}
    record FeeView(int percent, List<Fees.Change> history) {}

    private final Fees fees;

    FeeController(Fees fees) { this.fees = fees; }

    @GetMapping("/api/v1/payments/admin/fee")
    FeeView fee() { return new FeeView(fees.current(), fees.history()); }

    @PutMapping("/api/v1/payments/admin/fee")
    FeeView change(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FeeRequest r) {
        fees.change(r.percent().intValueExact(), UUID.fromString(jwt.getSubject()));
        return fee();
    }
}
