package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** V21 and V22 on a database that is in use: reports keep their minutes, lessons their state. */
@Testcontainers(disabledWithoutDocker = true)
class MigrationPostgresTest {
    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void whatWasThereStaysAsItWas() {
        DriverManagerDataSource source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("20").load().migrate();
        JdbcClient jdbc = JdbcClient.create(source);
        jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status)
                VALUES ('10000000-0000-0000-0000-0000000000aa', gen_random_uuid(), gen_random_uuid(), 'TOAN', 'THPT', 'ONLINE', 'CONFIRMED')""").update();
        jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, started_at, refund_minutes)
                SELECT gen_random_uuid(), id, tutor_id, learner_id, t, t + interval '2 hours', t + interval '3 hours', s, CASE WHEN s <> 'SCHEDULED' THEN t END, CASE s WHEN 'PARTIAL_REFUND' THEN 30 END
                FROM plans, (VALUES ('CONFIRMED', now() - interval '3 days'), ('PARTIAL_REFUND', now() - interval '2 days'), ('SCHEDULED', now() + interval '1 day')) v (s, t)""").update();
        jdbc.sql("""
                INSERT INTO session_reports (session_id, version, content, actual_start, actual_end, edit_reason, author_id)
                SELECT s.id, v, 'x', start_at, start_at + (100 + v * 10) * interval '1 minute', CASE WHEN v > 1 THEN 'sửa' END, tutor_id FROM sessions s, generate_series(1, 2) v WHERE status <> 'SCHEDULED'""").update();
        jdbc.sql("""
                INSERT INTO minute_promises (id, from_session, to_session, minutes)
                SELECT gen_random_uuid(), a.id, b.id, 10 FROM sessions a, sessions b WHERE a.status = 'CONFIRMED' AND b.status = 'SCHEDULED'""").update();
        String facts = """
                SELECT s.status, s.start_at, s.started_at, s.refund_minutes, r.version, r.minutes, p.status AS promise FROM sessions s
                LEFT JOIN session_reports r ON r.session_id = s.id LEFT JOIN minute_promises p ON p.from_session = s.id ORDER BY s.start_at, r.version""";
        List<Map<String, Object>> before = jdbc.sql(facts).query().listOfRows();
        assertEquals(5, before.size());

        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();

        assertEquals(before, jdbc.sql(facts).query().listOfRows());
        assertEquals(2L, jdbc.sql("SELECT count(*) FROM sessions WHERE start_nudged_for = start_at").query(Long.class).single()); // the old lessons are not reminded of
    }
}
