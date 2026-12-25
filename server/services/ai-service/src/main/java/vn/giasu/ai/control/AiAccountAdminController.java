package vn.giasu.ai.control;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.control.AiLimits.BlockedAccount;

/** Accounts that are refused often, and the ones an admin keeps away from AI. */
@RestController
@RequestMapping("/api/v1/ai/admin")
@PreAuthorize("hasRole('ADMIN')")
class AiAccountAdminController {
    record BlockRequest(@NotNull UUID accountId, @NotBlank @Size(max = 500) String reason) {}
    /** blocked: calls stopped by a switch, a limit or a missing consent. outOfScope: requests that do not belong here, the assistant's included. */
    record AccountUsage(UUID accountId, long total, long blocked, long outOfScope, boolean blockedByAdmin) {}

    private final AiLimits limits;
    private final JdbcClient jdbc;

    AiAccountAdminController(AiLimits limits, JdbcClient jdbc) {
        this.limits = limits;
        this.jdbc = jdbc;
    }

    @GetMapping("/blocked-accounts")
    List<BlockedAccount> blocked() { return limits.blockedAccounts(); }

    /** The account's next call is refused, also one of an operation under way. Again for the same account: only the reason changes. */
    @PostMapping("/blocked-accounts")
    List<BlockedAccount> block(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BlockRequest r) {
        limits.block(r.accountId(), r.reason().strip(), UUID.fromString(jwt.getSubject()));
        return limits.blockedAccounts();
    }

    @DeleteMapping("/blocked-accounts/{accountId}")
    List<BlockedAccount> unblock(@PathVariable UUID accountId) {
        limits.unblock(accountId);
        return limits.blockedAccounts();
    }

    /** The 20 accounts refused most often in this range, same days as /admin/usage/summary. */
    @GetMapping("/usage/accounts")
    List<AccountUsage> accounts(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        // Without a source the assistant sorts the question itself, so its refusals are in chat_turns and not all marked in the log.
        return jdbc.sql("""
                WITH calls AS (SELECT user_id AS id, 1 AS n, (status = 'BLOCKED')::int AS blocked, (out_of_scope AND feature <> 'CHAT')::int AS outside
                               FROM ai_logs WHERE created_at >= :start AND created_at < :end AND feature <> 'TEST'
                               UNION ALL
                               SELECT account_id, 0, 0, 1 FROM chat_turns WHERE created_at >= :start AND created_at < :end AND scope = 'OUT_OF_SCOPE')
                SELECT id AS account_id, sum(n) AS total, sum(blocked) AS blocked, sum(outside) AS out_of_scope,
                       EXISTS (SELECT 1 FROM ai_blocked_accounts b WHERE b.account_id = calls.id) AS blocked_by_admin
                FROM calls GROUP BY id HAVING sum(blocked) + sum(outside) > 0 ORDER BY sum(blocked) + sum(outside) DESC, id LIMIT 20""")
                .params(AiAdminController.lastDays(from, to).params()).query(AccountUsage.class).list();
    }
}
