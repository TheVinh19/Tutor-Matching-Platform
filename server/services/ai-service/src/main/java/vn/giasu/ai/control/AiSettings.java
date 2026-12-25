package vn.giasu.ai.control;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Settings in ai_config, read on every call so a change applies at once; API keys come from environment variables only. */
@Component
class AiSettings {
    /** temperature null: the model's own. dailyLimitPerUser: over all features. */
    record Config(AiProvider provider, String model, BigDecimal temperature, int maxTokens, int dailyLimitPerUser, boolean enabled, UUID updatedBy,
                  OffsetDateTime updatedAt) {}

    private static final String SELECT = """
            SELECT provider, model, temperature, max_tokens, daily_limit_per_user, enabled, updated_by, updated_at FROM ai_config""";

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

    Config current() {
        return find().orElseGet(() -> {
            jdbc.sql("""
                    INSERT INTO ai_config (id, provider, model, temperature, max_tokens, daily_limit_per_user, enabled)
                    VALUES (1, ?, ?, NULL, 1024, 100, true) ON CONFLICT DO NOTHING""")
                    .params(firstProvider.name(), model(firstProvider, firstModel)).update();
            return find().orElseThrow();
        });
    }

    Config update(AiProvider provider, String model, BigDecimal temperature, int maxTokens, int dailyLimitPerUser, boolean enabled, UUID by) {
        current();
        jdbc.sql("""
                UPDATE ai_config SET provider = ?, model = ?, temperature = ?, max_tokens = ?, daily_limit_per_user = ?, enabled = ?, updated_by = ?,
                       updated_at = now()""")
                .params(provider.name(), model(provider, model), temperature, maxTokens, dailyLimitPerUser, enabled, by).update();
        return current();
    }

    private Optional<Config> find() { return jdbc.sql(SELECT).query(Config.class).optional(); }

    private static String model(AiProvider provider, String model) { return model == null || model.isBlank() ? provider.defaultModel() : model.strip(); }
}
