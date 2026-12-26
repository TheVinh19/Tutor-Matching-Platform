package vn.giasu.ai.control;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.control.AiLimits.Rule;
import vn.giasu.ai.control.AiLimits.State;
import vn.giasu.ai.control.AiRollout.Scope;
import vn.giasu.ai.control.AiService.Status;
import vn.giasu.ai.control.AiSettings.Config;
import vn.giasu.common.web.ApiException;

/** P17 admin control: settings, features, prompt test, call log and usage; and what AI the caller may use today, for everyone signed in. */
@RestController
class AiAdminController {
    static final int SUMMARY_DAYS = 14;
    static final int MAX_SUMMARY_DAYS = 92;

    record ProviderOption(AiProvider provider, String defaultModel, boolean keyConfigured) {}
    record ConfigView(@JsonUnwrapped Config config, BigDecimal costTodayUsd, List<ProviderOption> providers) {}
    record ConfigRequest(@NotNull AiProvider provider, @Size(max = 100) String model,
                         @DecimalMin("0") @DecimalMax("2") @Digits(integer = 1, fraction = 2) BigDecimal temperature,
                         @NotNull @Min(1) @Max(8192) Integer maxTokens, @NotNull @Min(1) @Max(10000) Integer dailyLimitPerUser,
                         @NotNull Boolean enabled, @NotNull Scope rollout, @NotNull Boolean hasMinors,
                         @DecimalMin("0.01") @DecimalMax("100000") @Digits(integer = 6, fraction = 2) BigDecimal dailyCostLimitUsd) {}
    record FeatureRequest(@NotNull AiFeature feature, @NotNull @Pattern(regexp = "LEARNER|TUTOR|SUPPORT") String role, @NotNull Boolean enabled,
                          @NotNull @Min(1) @Max(10000) Integer dailyLimit, @Min(1) @Max(50) Integer maxItems, @Min(256) @Max(65536) Integer maxOutputTokens) {}
    /** With a provider: these settings, temperature left out for the model's own. Without: the saved ones. guidance: tried with the fixed rules. */
    record PromptRequest(@NotBlank @Size(max = 4000) String prompt, AiProvider provider, @Size(max = 100) String model,
                         @DecimalMin("0") @DecimalMax("2") @Digits(integer = 1, fraction = 2) BigDecimal temperature, @Min(1) @Max(8192) Integer maxTokens,
                         @Size(max = 4000) String guidance) {}
    record PromptReply(String maskedPrompt, String response) {}
    /**
     * step and accountRole are null on rows from before features had steps. tokensOut includes tokensThinking. costUsd: an estimate; null when the
     * model has no price or the provider named no tokens. promptVersion: the admin's guidance the call went out with. The texts go after 90 days.
     */
    record Entry(long id, UUID userId, String accountRole, AiFeature feature, AiStep step, UUID operationId, String provider, String model, String promptMasked,
                 String response, Integer tokensIn, Integer tokensOut, Integer tokensThinking, BigDecimal costUsd, Integer latencyMs, Status status,
                 String errorMessage, Integer promptVersion, boolean outOfScope, OffsetDateTime createdAt) {}
    record EntryPage(List<Entry> items, int page, int size, long total) {}
    /** key: the day (byDay) or the feature (byFeature). error counts answers in the wrong form too. unpriced: calls costUsd leaves out. */
    record Usage(String key, long total, long ok, long error, long blocked, long tokensIn, long tokensOut, BigDecimal costUsd, long unpriced) {}
    /** Calls of one kind that failed the same way; lastReason: of the latest one. */
    record Failures(AiFeature feature, AiStep step, String provider, Status status, long total, String lastReason, OffsetDateTime lastAt) {}
    record Days(LocalDate from, LocalDate to) {
        Map<String, Object> params() { return range(from, to); }
    }
    record Summary(LocalDate from, LocalDate to, Usage total, List<Usage> byDay, List<Usage> byFeature) {}
    /**
     * enabled: false for an account an admin has blocked too, message says which. The counts are for all features together; features holds the caller's own. simulated: the caller gets the mock provider's answers.
     * consentRequired: the caller has to agree to the AI terms first. heldOperations: those with a use that is taken but neither spent nor given back.
     */
    record StatusView(boolean enabled, String message, boolean simulated, boolean consentRequired, int dailyLimit, int usedToday, int remainingToday,
                      OffsetDateTime resetAt, List<State> features, List<UUID> heldOperations) {}

    private static final String COUNTS = """
             count(l.id) AS total, count(*) FILTER (WHERE l.status = 'OK') AS ok, count(*) FILTER (WHERE l.status IN ('ERROR', 'INVALID')) AS error,
             count(*) FILTER (WHERE l.status = 'BLOCKED') AS blocked, coalesce(sum(l.tokens_in), 0) AS tokens_in,
             coalesce(sum(l.tokens_out), 0) AS tokens_out,\s""" + "coalesce(sum(" + AiCosts.COST + "), 0) AS cost_usd, count(*) FILTER (WHERE " + AiCosts.UNPRICED
            + ") AS unpriced";
    private static final String LOGS = " FROM ai_logs l ";
    private static final String RANGE = " WHERE l.created_at >= :start AND l.created_at < :end";

    private final AiSettings settings;
    private final AiRollout rollout;
    private final AiLimits limits;
    private final AiCosts costs;
    private final AiService ai;
    private final JdbcClient jdbc;

    AiAdminController(AiSettings settings, AiRollout rollout, AiLimits limits, AiCosts costs, AiService ai, JdbcClient jdbc) {
        this.settings = settings;
        this.rollout = rollout;
        this.limits = limits;
        this.costs = costs;
        this.ai = ai;
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/ai/status")
    StatusView status(@AuthenticationPrincipal Jwt jwt) {
        Config c = settings.current();
        int used = limits.usedToday(caller(jwt));
        List<State> features = limits.states(caller(jwt), jwt.getClaimAsString("role"));
        boolean mockOnly = !features.isEmpty() && features.stream().allMatch(f -> f.feature().mockOnly());
        boolean asked = !mockOnly && rollout.needsConsent(c, caller(jwt));
        boolean blocked = limits.isBlocked(caller(jwt));
        return new StatusView(c.enabled() && !blocked, !c.enabled() ? AiLimits.DISABLED : blocked ? AiLimits.BLOCKED : null,
                mockOnly || !asked && rollout.pick(c, caller(jwt)).simulated(),
                asked && !features.isEmpty(), c.dailyLimitPerUser(), used, Math.max(0, c.dailyLimitPerUser() - used), AiLimits.resetAt(), features,
                limits.held(caller(jwt)));
    }

    @GetMapping("/api/v1/ai/admin/config")
    @PreAuthorize("hasRole('ADMIN')")
    ConfigView config() { return view(settings.current()); }

    @PutMapping("/api/v1/ai/admin/config")
    @PreAuthorize("hasRole('ADMIN')")
    ConfigView update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ConfigRequest r) {
        return view(rollout.save(new Config(r.provider(), r.model(), r.temperature(), r.maxTokens(), r.dailyLimitPerUser(), r.enabled(), r.rollout(),
                r.hasMinors(), r.dailyCostLimitUsd(), null, null), caller(jwt)));
    }

    @GetMapping("/api/v1/ai/admin/features")
    @PreAuthorize("hasRole('ADMIN')")
    List<Rule> features() { return limits.rules(); }

    /** Any number of rows; maxItems and maxOutputTokens left out keep their value. Returns all rows. */
    @PutMapping("/api/v1/ai/admin/features")
    @PreAuthorize("hasRole('ADMIN')")
    List<Rule> updateFeatures(@RequestBody @NotEmpty List<@Valid FeatureRequest> changes) {
        limits.update(changes.stream().map(r -> new Rule(r.feature(), r.role(), r.enabled(), r.dailyLimit(), r.maxItems(), r.maxOutputTokens())).toList());
        return limits.rules();
    }

    /** Like any feature: masked, counted against the admin's own limit, logged as TEST. Says why the model failed. */
    @PostMapping("/api/v1/ai/admin/config/test-prompt")
    @PreAuthorize("hasRole('ADMIN')")
    PromptReply testPrompt(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PromptRequest r) {
        Config c = settings.current();
        if (r.provider() != null) {
            settings.requireKey(r.provider());
            c = c.with(r.provider(), r.model(), r.temperature(), r.maxTokens() == null ? c.maxTokens() : r.maxTokens());
        }
        try {
            return new PromptReply(PiiMasker.mask(r.prompt()), ai.tryOut(caller(jwt), c, r.prompt(), r.guidance()));
        } catch (AiFailure e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI đang gặp sự cố, vui lòng thử lại sau.",
                    Map.of("reason", PiiMasker.mask(e.getMessage())));
        }
    }

    /** Newest first; from and to are Vietnam days, both included. */
    @GetMapping("/api/v1/ai/admin/logs")
    @PreAuthorize("hasRole('ADMIN')")
    EntryPage logs(@RequestParam(required = false) AiFeature feature, @RequestParam(required = false) UUID userId,
                   @RequestParam(required = false) Status status, @RequestParam(required = false) AiProvider provider,
                   @RequestParam(defaultValue = "1970-01-01") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                   @RequestParam(defaultValue = "9999-12-30") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                   @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        StringBuilder which = new StringBuilder(RANGE);
        Map<String, Object> params = new HashMap<>(range(from, to));
        if (feature != null) { which.append(" AND l.feature = :feature"); params.put("feature", feature.name()); }
        if (userId != null) { which.append(" AND l.user_id = :user"); params.put("user", userId); }
        if (status != null) { which.append(" AND l.status = :status"); params.put("status", status.name()); }
        if (provider != null) { which.append(" AND l.provider = :provider"); params.put("provider", provider.name()); }
        long total = jdbc.sql("SELECT count(*)" + LOGS + which).params(params).query(Long.class).single();
        List<Entry> items = jdbc.sql("SELECT l.*, " + AiCosts.COST + " AS cost_usd" + LOGS + AiCosts.PRICE + which
                        + " ORDER BY l.created_at DESC, l.id DESC LIMIT :limit OFFSET :offset").params(params)
                .param("limit", size).param("offset", (long) page * size).query(Entry.class).list();
        return new EntryPage(items, page, size, total);
    }

    /** The last 14 days unless given, 92 at most; byDay also holds the days without calls. */
    @GetMapping("/api/v1/ai/admin/usage/summary")
    @PreAuthorize("hasRole('ADMIN')")
    Summary summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Days days = lastDays(from, to);
        Map<String, Object> range = days.params();
        String priced = LOGS + AiCosts.PRICE + RANGE;
        Usage total = jdbc.sql("SELECT 'TOTAL' AS key, " + COUNTS + priced).params(range).query(Usage.class).single();
        List<Usage> byFeature = jdbc.sql("SELECT l.feature AS key, " + COUNTS + priced + " GROUP BY l.feature ORDER BY l.feature").params(range)
                .query(Usage.class).list();
        List<Usage> byDay = jdbc.sql("SELECT to_char(d, 'YYYY-MM-DD') AS key, " + COUNTS + """
                 FROM generate_series(cast(:from AS timestamp), cast(:to AS timestamp), interval '1 day') d
                 LEFT JOIN ai_logs l ON l.created_at >= d AT TIME ZONE 'Asia/Ho_Chi_Minh'
                                    AND l.created_at < (d + interval '1 day') AT TIME ZONE 'Asia/Ho_Chi_Minh'
                """ + AiCosts.PRICE + " GROUP BY d ORDER BY d").param("from", days.from()).param("to", days.to()).query(Usage.class).list();
        return new Summary(days.from(), days.to(), total, byDay, byFeature);
    }

    /** What failed, the most frequent first; the same days as the summary. */
    @GetMapping("/api/v1/ai/admin/usage/errors")
    @PreAuthorize("hasRole('ADMIN')")
    List<Failures> errors(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return jdbc.sql("SELECT l.feature, l.step, l.provider, l.status, count(*) AS total, (array_agg(l.error_message ORDER BY l.created_at DESC))[1] AS last_reason,"
                + " max(l.created_at) AS last_at" + LOGS + RANGE + " AND l.status IN ('ERROR', 'INVALID') GROUP BY l.feature, l.step, l.provider, l.status"
                + " ORDER BY total DESC, last_at DESC").params(lastDays(from, to).params()).query(Failures.class).list();
    }

    /** The last 14 days unless given; 400 INVALID_RANGE for more than 92. */
    static Days lastDays(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(AiLimits.ZONE);
        LocalDate start = from != null ? from : end.minusDays(SUMMARY_DAYS - 1);
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= MAX_SUMMARY_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Khoảng ngày phải từ 1 đến " + MAX_SUMMARY_DAYS + " ngày");
        }
        return new Days(start, end);
    }

    private ConfigView view(Config c) {
        return new ConfigView(c, costs.today(), Arrays.stream(AiProvider.values()).map(p -> new ProviderOption(p, p.defaultModel(), settings.ready(p))).toList());
    }

    private static Map<String, Object> range(LocalDate from, LocalDate to) {
        return Map.of("start", from.atStartOfDay(AiLimits.ZONE).toOffsetDateTime(), "end", to.plusDays(1).atStartOfDay(AiLimits.ZONE).toOffsetDateTime());
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
