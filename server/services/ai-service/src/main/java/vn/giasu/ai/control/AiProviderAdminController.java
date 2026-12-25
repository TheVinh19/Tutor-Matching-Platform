package vn.giasu.ai.control;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.control.AiCosts.Price;
import vn.giasu.ai.control.AiRollout.MinorsRule;
import vn.giasu.ai.control.AiRollout.ProviderRule;
import vn.giasu.ai.control.AiRollout.TestAccount;
import vn.giasu.common.web.ApiException;

/** What an admin keeps about the real providers: their terms, the accounts that try them, the prices of their models. */
@RestController
@RequestMapping("/api/v1/ai/admin")
@PreAuthorize("hasRole('ADMIN')")
class AiProviderAdminController {
    /** confirmed: the caller says Lumi meets these terms. */
    record RuleRequest(@NotNull MinorsRule minorsRule, @Size(max = 500) @Pattern(regexp = "https?://\\S+") String termsUrl, LocalDate reviewedOn,
                       @Size(max = 1000) String note, @NotNull Boolean confirmed) {}
    /** adult: the caller says the account belongs to an adult, who tries AI with made-up data only. */
    record AccountRequest(@NotNull UUID accountId, @NotNull @AssertTrue Boolean adult) {}
    record PriceRequest(@NotNull AiProvider provider, @NotBlank @Size(max = 100) String model,
                        @NotNull @DecimalMin("0") @DecimalMax("100000") @Digits(integer = 6, fraction = 4) BigDecimal inputUsdPerMillion,
                        @NotNull @DecimalMin("0") @DecimalMax("100000") @Digits(integer = 6, fraction = 4) BigDecimal outputUsdPerMillion,
                        LocalDate effectiveFrom) {}

    private final AiRollout rollout;
    private final AiCosts costs;

    AiProviderAdminController(AiRollout rollout, AiCosts costs) {
        this.rollout = rollout;
        this.costs = costs;
    }

    @GetMapping("/provider-rules")
    List<ProviderRule> rules() { return rollout.rules(); }

    /** 409 PROVIDER_NOT_ALLOWED when the provider is open to everyone and would no longer be allowed to be. */
    @PutMapping("/provider-rules/{provider}")
    ProviderRule rule(@AuthenticationPrincipal Jwt jwt, @PathVariable AiProvider provider, @Valid @RequestBody RuleRequest r) {
        return rollout.save(new ProviderRule(provider, r.minorsRule(), r.termsUrl(), r.reviewedOn(), r.note(), r.confirmed() ? caller(jwt) : null,
                r.confirmed() ? OffsetDateTime.now() : null));
    }

    @GetMapping("/test-accounts")
    List<TestAccount> testAccounts() { return rollout.testAccounts(); }

    @PostMapping("/test-accounts")
    List<TestAccount> addTestAccount(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AccountRequest r) {
        rollout.addTestAccount(r.accountId(), caller(jwt));
        return rollout.testAccounts();
    }

    @DeleteMapping("/test-accounts/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeTestAccount(@PathVariable UUID accountId) { rollout.removeTestAccount(accountId); }

    @GetMapping("/prices")
    List<Price> prices() { return costs.prices(); }

    /** In force from today unless a day is given; the same model and day again corrects the price. */
    @PostMapping("/prices")
    List<Price> price(@Valid @RequestBody PriceRequest r) {
        if (r.provider() == AiProvider.MOCK) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PROVIDER", "Bản mô phỏng không có giá");
        costs.save(new Price(r.provider(), r.model().strip(), r.inputUsdPerMillion(), r.outputUsdPerMillion(),
                r.effectiveFrom() == null ? AiLimits.today() : r.effectiveFrom()));
        return costs.prices();
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
