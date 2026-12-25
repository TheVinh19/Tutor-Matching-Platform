package vn.giasu.ai.control;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.ai.control.AiRollout.Scope;
import vn.giasu.common.web.ApiException;

/** Settings in ai_config, read on every call so a change applies at once; API keys come from environment variables only. */
@Component
class AiSettings {
    /**
     * temperature null: the model's own. dailyLimitPerUser: over all features. rollout: who reaches the real provider. hasMinors: some users are
     * under 18. dailyCostLimitUsd null: no limit.
     */
    record Config(AiProvider provider, String model, BigDecimal temperature, int maxTokens, int dailyLimitPerUser, boolean enabled, Scope rollout,
                  boolean hasMinors, BigDecimal dailyCostLimitUsd, UUID updatedBy, OffsetDateTime updatedAt) {
        Config {
            model = model == null || model.isBlank() ? provider.defaultModel() : model.strip();
        }

        /** The same settings with another provider; model null: its default one. */
        Config with(AiProvider provider, String model, BigDecimal temperature, int maxTokens) {
            return new Config(provider, model, temperature, maxTokens, dailyLimitPerUser, enabled, rollout, hasMinors, dailyCostLimitUsd, updatedBy, updatedAt);
        }

        boolean simulated() { return provider == AiProvider.MOCK; }
    }

    private static final String SELECT = """
            SELECT provider, model, temperature, max_tokens, daily_limit_per_user, enabled, rollout, has_minors, daily_cost_limit_usd, updated_by, updated_at
            FROM ai_config""";

    private final JdbcClient jdbc;
    private final AiProvider firstProvider;
    private final String firstModel;
    private final Map<AiProvider, String> keys;

    AiSettings(JdbcClient jdbc, @Value("${AI_PROVIDER:MOCK}") String provider, @Value("${AI_MODEL:}") String model,
               @Value("${AI_OPENAI_API_KEY:}") String openAi, @Value("${AI_GEMINI_API_KEY:}") String gemini, @Value("${AI_CLAUDE_API_KEY:}") String claude) {
        this.jdbc = jdbc;
        this.firstProvider = AiProvider.valueOf(provider.strip().toUpperCase());
        this.firstModel = model;
        this.keys = Map.of(AiProvider.OPENAI, openAi.strip(), AiProvider.GEMINI, gemini.strip(), AiProvider.CLAUDE, claude.strip());
    }

    /** Null when the provider has no key. */
    String apiKey(AiProvider provider) {
        String key = keys.getOrDefault(provider, "");
        return key.isEmpty() ? null : key;
    }

    boolean ready(AiProvider provider) { return provider == AiProvider.MOCK || apiKey(provider) != null; }

    void requireKey(AiProvider provider) {
        if (!ready(provider)) {
            throw new ApiException(HttpStatus.CONFLICT, "AI_KEY_MISSING", "Chưa có API key cho " + provider + " trong biến môi trường của ai-service.");
        }
    }

    Config current() {
        return find("").orElseGet(() -> {
            jdbc.sql("""
                    INSERT INTO ai_config (id, provider, model, temperature, max_tokens, daily_limit_per_user, enabled)
                    VALUES (1, ?, ?, NULL, 1024, 100, true) ON CONFLICT DO NOTHING""")
                    .params(firstProvider.name(), firstModel == null || firstModel.isBlank() ? firstProvider.defaultModel() : firstModel.strip()).update();
            return find("").orElseThrow();
        });
    }

    /** Holds the row until the transaction ends, so the settings and the terms they rest on do not change past each other. */
    Config lock() {
        current();
        return find(" FOR UPDATE").orElseThrow();
    }

    /** Goes through {@link AiRollout#save}, which checks that the provider may be used that way. */
    Config update(Config c, UUID by) {
        jdbc.sql("""
                UPDATE ai_config SET provider = ?, model = ?, temperature = ?, max_tokens = ?, daily_limit_per_user = ?, enabled = ?, rollout = ?,
                       has_minors = ?, daily_cost_limit_usd = ?, updated_by = ?, updated_at = now()""")
                .params(c.provider().name(), c.model(), c.temperature(), c.maxTokens(), c.dailyLimitPerUser(), c.enabled(), c.rollout().name(), c.hasMinors(),
                        c.dailyCostLimitUsd(), by).update();
        jdbc.sql("INSERT INTO ai_config_history (snapshot, changed_by) SELECT to_jsonb(c) - '{id,updated_by,updated_at}'::text[], ? FROM ai_config c")
                .param(by).update();
        return current();
    }

    private Optional<Config> find(String lock) { return jdbc.sql(SELECT + lock).query(Config.class).optional(); }
}
