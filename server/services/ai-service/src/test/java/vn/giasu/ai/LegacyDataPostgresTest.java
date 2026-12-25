package vn.giasu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Data written by the version already deployed (schema V2) goes through the later migrations. */
@Testcontainers(disabledWithoutDocker = true)
class LegacyDataPostgresTest {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static final UUID USER = UUID.randomUUID();
    DriverManagerDataSource db;
    JdbcClient jdbc;

    @BeforeEach
    void versionTwo() {
        db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = JdbcClient.create(db);
        Flyway.configure().dataSource(db).target("2").load().migrate();
        jdbc.sql("INSERT INTO ai_usage (user_id, usage_date, used) VALUES (?, date '2026-12-24', 4), (?, date '2026-12-25', 7)").params(USER, USER).update();
        jdbc.sql("INSERT INTO ai_logs (user_id, feature, provider, model, prompt_masked, status) VALUES (?, 'CHAT', 'MOCK', 'mock', 'hỏi', 'OK')").param(USER).update();
    }

    @AfterEach
    void clean() { Flyway.configure().dataSource(db).cleanDisabled(false).load().clean(); }

    void config(UUID savedBy) {
        jdbc.sql("""
                INSERT INTO ai_config (id, provider, model, temperature, max_tokens, daily_limit_per_user, enabled, updated_by)
                VALUES (1, 'GEMINI', 'gemini-flash-latest', 0.3, 1024, 30, true, ?)""").param(savedBy).update();
    }

    String migrated() {
        Flyway.configure().dataSource(db).load().migrate();
        return jdbc.sql("SELECT concat_ws(' ', provider, model, coalesce(temperature::text, '-'), max_tokens, daily_limit_per_user, enabled) FROM ai_config")
                .query(String.class).single();
    }

    @Test
    void usesBecomeChatUsesAndUntouchedSettingsGetTheNewDefaults() {
        config(null);
        assertEquals("GEMINI gemini-flash-latest - 1024 100 t", migrated());
        assertEquals(List.of("CHAT 4", "CHAT 7"), jdbc.sql("SELECT feature || ' ' || used FROM ai_usage ORDER BY usage_date").query(String.class).list());
        assertEquals("CHAT", jdbc.sql("SELECT feature FROM ai_logs").query(String.class).single());
    }

    @Test
    void whatAnAdminSavedStays() {
        config(UUID.randomUUID());
        assertEquals("GEMINI gemini-flash-latest 0.30 1024 30 t", migrated());
        // a real provider goes on for test accounts only, until its terms are confirmed
        assertEquals("TEST_ACCOUNTS t -", jdbc.sql("SELECT concat_ws(' ', rollout, has_minors, coalesce(daily_cost_limit_usd::text, '-')) FROM ai_config")
                .query(String.class).single());
        assertEquals(List.of("CLAUDE SAFEGUARDS", "GEMINI NOT_ALLOWED", "MOCK NONE", "OPENAI GUARDIAN_CONSENT"),
                jdbc.sql("SELECT provider || ' ' || minors_rule FROM ai_provider_rules WHERE confirmed_at IS NULL ORDER BY provider").query(String.class).list());
    }
}
