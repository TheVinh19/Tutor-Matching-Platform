package vn.giasu.care;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** TH-23: tickets written before support conversations. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
class UpgradePostgresTest {
    @Container static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void oldTicketsKeepTheirPlaceInTheWork() {
        DriverManagerDataSource db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("6").load().migrate();
        JdbcClient jdbc = JdbcClient.create(db);
        UUID staff = UUID.randomUUID();
        UUID waiting = ticket(jdbc, "NEW", "TUTOR", null, "LEARNER");
        UUID answered = ticket(jdbc, "IN_PROGRESS", "FEEDBACK", staff, "SUPPORT");
        UUID resolved = ticket(jdbc, "RESOLVED", "PAYMENT", staff, "SUPPORT");
        UUID faq = UUID.randomUUID();
        jdbc.sql("INSERT INTO faqs (id, question, answer, source_ticket_id, created_by) VALUES (?, 'q', 'a', ?, ?)").params(faq, resolved, staff).update();
        jdbc.sql("INSERT INTO care_tiers (learner_id, tier, reasons, computed_at) VALUES (?, 3, 'cũ', now())").param(staff).update();

        Flyway.configure().dataSource(db).load().migrate();

        OffsetDateTime due = jdbc.sql("SELECT reply_due_at FROM tickets WHERE id = ?").param(waiting).query(OffsetDateTime.class).single();
        assertNotNull(due);
        assertEquals(0, jdbc.sql("SELECT count(*) FROM tickets WHERE reply_due_at < now() + interval '23 hours'").query(Integer.class).single()); // not all late at once
        assertNull(jdbc.sql("SELECT reply_due_at FROM tickets WHERE id = ?").param(answered).query((rs, n) -> new Object[] { rs.getObject(1) }).single()[0]);
        assertEquals(staff, jdbc.sql("SELECT resolved_by FROM tickets WHERE id = ?").param(resolved).query(UUID.class).single());
        assertEquals(3, jdbc.sql("SELECT count(DISTINCT no) FROM tickets").query(Integer.class).single());
        assertEquals(0, jdbc.sql("SELECT staff_read_id FROM tickets WHERE id = ?").param(waiting).query(Integer.class).single()); // still shown as unread
        assertEquals("DRAFT", jdbc.sql("SELECT status FROM faqs WHERE id = ?").param(faq).query(String.class).single()); // nobody reviewed it for the public page
        assertEquals(5, jdbc.sql("SELECT count(*) FROM faqs WHERE status = 'PUBLISHED'").query(Integer.class).single());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM care_tiers").query(Integer.class).single());
    }

    private static UUID ticket(JdbcClient jdbc, String status, String category, UUID staff, String lastRole) {
        UUID id = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        jdbc.sql("INSERT INTO tickets (id, author_id, author_role, category, subject, status, assignee_id, created_at) VALUES (?, ?, 'LEARNER', ?, 's', ?, ?, now() - interval '30 days')")
                .params(id, author, category, status, staff).update();
        jdbc.sql("INSERT INTO ticket_messages (ticket_id, author_id, author_role, body) VALUES (?, ?, ?, 'b')").params(id, author, lastRole).update();
        return id;
    }
}
