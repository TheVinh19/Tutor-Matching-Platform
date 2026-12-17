package vn.giasu.booking.money;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** For payment-service before it closes a month or pays: the outcomes it has not received yet, from booking itself (role SERVICE). */
@RestController
class MoneyOutcomeController {
    record Known(@NotNull UUID id, @Min(0) int version) {}
    record Request(@NotNull @Size(max = 2000) List<@Valid @NotNull Known> subjects) {}

    private final MoneyOutcomes outcomes;

    MoneyOutcomeController(MoneyOutcomes outcomes) { this.outcomes = outcomes; }

    @PostMapping("/api/v1/bookings/internal/money-outcomes")
    @Transactional
    List<MoneyOutcomes.Outcome> newer(@Valid @RequestBody Request r) {
        while (outcomes.publishMissing() > 0) { }
        return r.subjects().stream().flatMap(k -> outcomes.after(k.id(), k.version()).stream()).toList();
    }
}
