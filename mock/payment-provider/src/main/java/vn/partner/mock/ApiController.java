package vn.partner.mock;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** API for the platform. Every call carries X-Api-Key; nothing here is reachable from the learner's browser without it. */
@RestController
@RequestMapping("/api")
class ApiController {
    /** code: the platform's invoice code, shown on the page; may be absent. */
    record CreateCharge(UUID chargeId, long amount, OffsetDateTime expiresAt, String returnUrl, String webhookUrl, String code) {}
    record ChargeCreated(String payUrl) {}
    /** reason: why a FAILED charge failed, null otherwise. */
    record ChargeStatus(UUID chargeId, String status, String providerRef, Long paidAmount, String paidAt, String reason) {}
    /** provider and providerTxn for a REFUND, account when it goes elsewhere than back; tutorId, account and lines for a PAYOUT. */
    record Command(UUID commandId, String kind, String provider, String providerTxn, long amount, String webhookUrl, UUID tutorId, Partner.Account account,
                   List<Partner.Line> lines) {}
    record CommandResult(UUID commandId, String result, String reference) {}
    record AccountCheck(String result) {}
    record Clock(long shiftMillis) {}

    private final Partner partner;
    private final byte[] apiKey;
    private final String publicUrl;

    ApiController(Partner partner, @Value("${partner.api-key}") String apiKey, @Value("${partner.public-url}") String publicUrl) {
        this.partner = partner;
        this.apiKey = apiKey.getBytes(StandardCharsets.UTF_8);
        this.publicUrl = publicUrl;
    }

    @ModelAttribute
    void requireKey(HttpServletRequest request) {
        String key = request.getHeader("X-Api-Key");
        if (apiKey.length == 0 || key == null || !MessageDigest.isEqual(apiKey, key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid API key");
        }
    }

    @PostMapping("/charges")
    ChargeCreated create(@RequestBody CreateCharge r) {
        if (r.amount() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "amount must be > 0");
        partner.createCharge(r.chargeId(), r.amount(), r.expiresAt(), r.returnUrl(), r.webhookUrl(), r.code());
        return new ChargeCreated(publicUrl + "/pay/" + r.chargeId());
    }

    @GetMapping("/charges/{id}")
    ChargeStatus charge(@PathVariable UUID id) {
        Partner.Charge c = partner.charge(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown charge"));
        // A held-back webhook means the partner has not reported yet: the lookup must not leak it either.
        String status = c.webhookHeld() ? "PENDING" : c.status();
        return new ChargeStatus(c.chargeId(), status, c.webhookHeld() ? null : c.providerRef(), c.webhookHeld() ? null : c.paidAmount(),
                c.webhookHeld() || c.paidAt() == null ? null : c.paidAt().toInstant().toString(), c.webhookHeld() ? null : c.failReason());
    }

    /** Accepted, not answered: the result comes by webhook, or by lookup when the webhook does not arrive. */
    @PostMapping("/commands")
    CommandResult command(@RequestBody Command r) {
        switch (r.kind() == null ? "" : r.kind()) {
            case "REFUND" -> partner.refund(r.commandId(), r.provider(), r.providerTxn(), r.account(), r.amount(), r.webhookUrl());
            case "PAYOUT" -> partner.payout(r.commandId(), r.tutorId(), r.account(), r.amount(), r.lines(), r.webhookUrl());
            default -> throw new IllegalArgumentException("Unsupported kind " + r.kind());
        }
        return new CommandResult(r.commandId(), "ACCEPTED", null);
    }

    @GetMapping("/commands/{id}")
    CommandResult lookup(@PathVariable UUID id) {
        return partner.answer(id).map(a -> new CommandResult(id, a.result(), a.reference())).orElse(new CommandResult(id, "NOT_FOUND", null));
    }

    /** What the partner did between two moments, for the platform to compare with its own books. */
    @GetMapping(value = "/statement", produces = "text/csv")
    String statement(@RequestParam OffsetDateTime from, @RequestParam OffsetDateTime to) { return partner.statement(from, to); }

    @PostMapping("/accounts/verify")
    AccountCheck verify(@RequestBody Partner.Account account) { return new AccountCheck(partner.verify(account) ? "VERIFIED" : "REJECTED"); }

    @GetMapping("/demo/clock")
    Clock clock() { return new Clock(partner.shiftMillis()); }

    @PutMapping("/demo/clock")
    Clock setClock(@RequestBody Clock c) {
        partner.setShift(c.shiftMillis());
        return clock();
    }

    @PostMapping("/demo/reset")
    Clock reset() {
        partner.reset();
        return clock();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }
}
