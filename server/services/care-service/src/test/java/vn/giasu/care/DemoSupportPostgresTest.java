package vn.giasu.care;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.time.DemoReset;

/** The demo has a request in every state, also after a reset. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("demo")
@DirtiesContext // AppTime is static: a class run after this one would keep reading the clock of its stopped database
@SpringBootTest(classes = CareApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "spring.kafka.listener.auto-startup=false"})
class DemoSupportPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;
    @Autowired DemoJob job;
    @MockitoBean Notifier notifier;

    @Test
    void everyStateIsThereAndComesBack() {
        List<String> seeded = statuses();
        assertEquals(List.of("CLOSED", "IN_PROGRESS", "NEW", "NEW", "RESOLVED", "WAITING_ADMIN", "WAITING_USER"), seeded);
        job.runDue();
        assertEquals(seeded, statuses()); // nothing is due from the start
        UUID extra = UUID.randomUUID();
        jdbc.sql("INSERT INTO tickets (id, author_id, author_role, category, subject, previous_id) SELECT ?, author_id, author_role, category, 'x', id FROM tickets WHERE status = 'CLOSED'").param(extra).update();
        jdbc.sql("UPDATE tickets SET status = 'CLOSED' WHERE status = 'NEW'").update();
        List<String> faqs = faqs(); // as the migrations left them
        jdbc.sql("UPDATE faqs SET status = 'DRAFT', question = 'Riêng', answer = 'Chưa duyệt', tags = '', category = 'REFUND', updated_by = gen_random_uuid()").update();
        DemoReset.run(dataSource);
        assertEquals(seeded, statuses());
        assertEquals(5, faqs.size());
        assertEquals(faqs, faqs());
    }

    private List<String> faqs() {
        return jdbc.sql("SELECT concat_ws('|', id, question, answer, tags, category, status, created_by, updated_by) FROM faqs ORDER BY id").query(String.class).list();
    }
    private List<String> statuses() { return jdbc.sql("SELECT status FROM tickets ORDER BY status").query(String.class).list(); }
}
