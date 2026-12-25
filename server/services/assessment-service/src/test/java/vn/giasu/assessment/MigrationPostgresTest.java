package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Data written by the version already deployed (schema V2) survives the later migrations. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
class MigrationPostgresTest {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    DriverManagerDataSource db;
    JdbcClient jdbc;

    @BeforeEach
    void schemaV2() {
        db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = JdbcClient.create(db);
        Flyway v2 = Flyway.configure().dataSource(db).target("2").cleanDisabled(false).load();
        v2.clean();
        v2.migrate();
    }

    void migrate() { Flyway.configure().dataSource(db).load().migrate(); }

    UUID question(String subject, String topic, String correct) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO questions (id, subject_code, level_code, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                    explanation, origin, status, created_by) VALUES (?, ?, 'THCS', ?, 2, 'Câu hỏi cũ', 'một', 'hai', 'ba', 'bốn', ?, 'Vì vậy',
                    'MANUAL', 'APPROVED', gen_random_uuid())""").params(id, subject, topic, correct).update();
        return id;
    }

    @Test
    void everyOldTopicStringIsLinkedToOneTopic() {
        question("TOAN", "Hình học", "A");
        question("TOAN", " hình  học", "A");
        question("TOAN", "HÌNH HỌC", "A");
        question("TOAN", "Đại số", "A");
        question("ANH", "Hình học", "A");
        migrate();
        assertEquals(0, jdbc.sql("SELECT count(*) FROM questions WHERE topic_id IS NULL").query(Integer.class).single());
        assertEquals(List.of("ANH:1", "TOAN:2"), jdbc.sql("SELECT subject_code || ':' || count(*) FROM topics GROUP BY subject_code ORDER BY 1")
                .query(String.class).list());
        assertEquals(3, jdbc.sql("""
                SELECT count(*) FROM questions q JOIN topics t ON t.id = q.topic_id AND t.name = q.topic
                WHERE q.subject_code = 'TOAN' AND topic_key(q.topic) = 'hình học'""").query(Integer.class).single());
    }
}
