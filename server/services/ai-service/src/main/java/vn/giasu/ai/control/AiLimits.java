package vn.giasu.ai.control;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.ai.control.AiSettings.Config;
import vn.giasu.common.web.ApiException;

/**
 * Who may use AI and how often: a switch and a daily limit for each feature and role, and one limit for an account over all features.
 * Days are real days in Vietnam, not the demo clock's: this is a rate limit.
 */
@Component
class AiLimits {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final String DISABLED = "AI đang tạm tắt, vui lòng thử lại sau.";
    static final String BLOCKED = "Tài khoản của bạn đang bị khóa chức năng AI. Liên hệ CSKH nếu bạn cần hỗ trợ.";

    /** maxItems and maxOutputTokens as in ai_features, null when not set. */
    record Rule(AiFeature feature, String role, boolean enabled, int dailyLimit, Integer maxItems, Integer maxOutputTokens) {}
    /** What is left today for one feature, the account's own limit included. */
    record State(AiFeature feature, boolean enabled, int dailyLimit, int usedToday, int remainingToday, Integer maxItems) {}
    record BlockedAccount(UUID accountId, String reason, UUID blockedBy, OffsetDateTime blockedAt) {}
    private record Used(int all, int feature) {}
    private record Operation(UUID userId, AiFeature feature, String status, String[] steps) {}

    private static final String RULES = "SELECT feature, role, enabled, daily_limit, max_items, max_output_tokens FROM ai_features";

    private final AiSettings settings;
    private final JdbcClient jdbc;

    AiLimits(AiSettings settings, JdbcClient jdbc) {
        this.settings = settings;
        this.jdbc = jdbc;
    }

    List<Rule> rules() { return jdbc.sql(RULES + " ORDER BY feature, role").query(Rule.class).list(); }

    Optional<Rule> rule(AiFeature feature, String role) {
        return jdbc.sql(RULES + " WHERE feature = ? AND role = ?").params(feature.name(), role).query(Rule.class).optional();
    }

    /** maxItems and maxOutputTokens left out keep their value. */
    @Transactional
    void update(List<Rule> rules) {
        for (Rule r : rules) {
            int rows = jdbc.sql("""
                    UPDATE ai_features SET enabled = ?, daily_limit = ?, max_items = coalesce(?, max_items), max_output_tokens = coalesce(?, max_output_tokens)
                    WHERE feature = ? AND role = ?""").params(r.enabled(), r.dailyLimit(), r.maxItems(), r.maxOutputTokens(), r.feature().name(), r.role()).update();
            if (rows == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_FEATURE", "Vai trò " + r.role() + " không có chức năng " + r.feature());
        }
    }

    /** 503 when AI or this feature is off. A feature the role does not have counts as off; TEST has no switch of its own. */
    void requireOn(AiFeature feature, String role) {
        if (!settings.current().enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_DISABLED", DISABLED);
        if (feature != AiFeature.TEST && !rule(feature, role).map(Rule::enabled).orElse(false)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "FEATURE_DISABLED", "Chức năng AI này đang tạm tắt.");
        }
    }

    /** 403 AI_BLOCKED for an account an admin keeps away from AI. The reason is for admins only. */
    void requireNotBlocked(UUID user) { if (isBlocked(user)) throw new ApiException(HttpStatus.FORBIDDEN, "AI_BLOCKED", BLOCKED); }

    boolean isBlocked(UUID user) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_blocked_accounts WHERE account_id = ?)").param(user).query(Boolean.class).single();
    }

    List<BlockedAccount> blockedAccounts() {
        return jdbc.sql("SELECT account_id, reason, blocked_by, blocked_at FROM ai_blocked_accounts ORDER BY blocked_at DESC").query(BlockedAccount.class).list();
    }

    void block(UUID account, String reason, UUID by) {
        jdbc.sql("INSERT INTO ai_blocked_accounts (account_id, reason, blocked_by) VALUES (?, ?, ?) ON CONFLICT (account_id) DO UPDATE SET reason = excluded.reason")
                .params(account, reason, by).update();
    }

    void unblock(UUID account) { jdbc.sql("DELETE FROM ai_blocked_accounts WHERE account_id = ?").param(account).update(); }

    /** Takes one of today's uses and returns how many are left; 429 DAILY_LIMIT when there is none. */
    @Transactional
    int take(UUID user, String role, AiFeature feature) {
        requireOn(feature, role);
        // One caller at a time per account: two limits are checked before the use is taken.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").param(user.toString()).query((rs, i) -> 0).single();
        Used used = used(user, feature);
        int all = settings.current().dailyLimitPerUser();
        int own = feature == AiFeature.TEST ? all : rule(feature, role).orElseThrow().dailyLimit();
        if (used.feature() >= own) throw over("Bạn đã dùng hết " + own + " lượt hôm nay cho chức năng này");
        if (used.all() >= all) throw over("Bạn đã dùng hết " + all + " lượt AI hôm nay");
        jdbc.sql("""
                INSERT INTO ai_usage (user_id, usage_date, feature, used) VALUES (?, ?, ?, 1)
                ON CONFLICT (user_id, usage_date, feature) DO UPDATE SET used = ai_usage.used + 1""").params(user, today(), feature.name()).update();
        return Math.min(own - used.feature(), all - used.all()) - 1;
    }

    /**
     * Holds one use for an operation of several calls. Each step of an operation runs once: 409 OPERATION_REPEATED for one sent again. Another
     * step costs nothing more, unless the use has been given back in the meantime, and starts the time after which it would be.
     */
    @Transactional
    void hold(UUID operation, UUID user, String role, AiFeature feature, AiStep step) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 1))").param(operation.toString()).query((rs, i) -> 0).single();
        Operation before = jdbc.sql("SELECT user_id, feature, status, steps FROM ai_operations WHERE operation_id = ? FOR UPDATE").param(operation)
                .query((rs, i) -> new Operation(rs.getObject("user_id", UUID.class), AiFeature.valueOf(rs.getString("feature")), rs.getString("status"),
                        (String[]) rs.getArray("steps").getArray())).optional().orElse(null);
        if (before == null) {
            take(user, role, feature);
            jdbc.sql("INSERT INTO ai_operations (operation_id, user_id, feature, usage_date, status, steps) VALUES (?, ?, ?, ?, 'HELD', ARRAY[?])")
                    .params(operation, user, feature.name(), today(), step.name()).update();
            return;
        }
        if (!before.userId().equals(user) || before.feature() != feature || Arrays.asList(before.steps()).contains(step.name())) {
            throw new ApiException(HttpStatus.CONFLICT, "OPERATION_REPEATED", "Yêu cầu này đã được xử lý");
        }
        requireOn(feature, role);
        jdbc.sql("UPDATE ai_operations SET steps = steps || ?::text, held_at = now() WHERE operation_id = ?").params(step.name(), operation).update();
        if (before.status().equals("REFUNDED")) {
            take(user, role, feature);
            jdbc.sql("UPDATE ai_operations SET status = 'HELD', usage_date = ? WHERE operation_id = ?").params(today(), operation).update();
        }
    }

    /** Ends an operation: its use counts, or goes back to the day it was taken when nothing came of it. Only the first call has an effect. */
    @Transactional
    void settle(UUID operation, boolean usable) {
        if (usable) jdbc.sql("UPDATE ai_operations SET status = 'COUNTED' WHERE operation_id = ? AND status = 'HELD'").param(operation).update();
        else refund("operation_id = ?", operation);
    }

    /** A step runs for 150 seconds at most, so an operation still held ten minutes after its last one was lost, for example by a restart. */
    @Scheduled(fixedDelayString = "${ai.jobs.delay:60000}")
    @Transactional
    void releaseStale() { refund("held_at < now() - interval '10 minutes'"); }

    private void refund(String which, Object... params) {
        jdbc.sql("""
                WITH back AS (UPDATE ai_operations SET status = 'REFUNDED' WHERE status = 'HELD' AND %s RETURNING user_id, usage_date, feature),
                     uses AS (SELECT user_id, usage_date, feature, count(*) AS n FROM back GROUP BY user_id, usage_date, feature)
                UPDATE ai_usage u SET used = u.used - uses.n FROM uses
                WHERE u.user_id = uses.user_id AND u.usage_date = uses.usage_date AND u.feature = uses.feature""".formatted(which)).params(params).update();
    }

    /** Operations whose use can still be spent on their next step. */
    List<UUID> held(UUID user) {
        return jdbc.sql("SELECT operation_id FROM ai_operations WHERE user_id = ? AND status = 'HELD' ORDER BY held_at").param(user).query(UUID.class).list();
    }

    int usedToday(UUID user) { return used(user, AiFeature.TEST).all(); }

    List<State> states(UUID user, String role) {
        Config c = settings.current();
        return rules().stream().filter(r -> r.role().equals(role)).map(r -> {
            Used used = used(user, r.feature());
            int left = Math.max(0, Math.min(r.dailyLimit() - used.feature(), c.dailyLimitPerUser() - used.all()));
            return new State(r.feature(), c.enabled() && r.enabled(), r.dailyLimit(), used.feature(), left, r.maxItems());
        }).toList();
    }

    /** When new uses come: the next midnight in Vietnam. */
    static OffsetDateTime resetAt() { return today().plusDays(1).atStartOfDay(ZONE).toOffsetDateTime(); }

    private Used used(UUID user, AiFeature feature) {
        return jdbc.sql("""
                SELECT coalesce(sum(used), 0)::int AS "all", coalesce(sum(used) FILTER (WHERE feature = ?), 0)::int AS feature
                FROM ai_usage WHERE user_id = ? AND usage_date = ?""").params(feature.name(), user, today()).query(Used.class).single();
    }

    private static ApiException over(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", message + ", lượt mới có từ 0 giờ.", Map.of("resetAt", resetAt()));
    }

    static LocalDate today() { return LocalDate.now(ZONE); }
}
