package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Charges of the hold-at-the-partner model (V3) become invoices, receipts, session funds and refunds without losing a đồng. */
@Testcontainers(disabledWithoutDocker = true)
class UpgradePostgresTest {
    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    JdbcClient jdbc;

    /** Two sessions of 200.000đ; refundReason null unless refunded. */
    UUID old(String status, Long paid, String refundReason, boolean refundSent, boolean confirmed) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO charges (id, plan_id, plan_version, learner_id, tutor_id, amount, provider, expires_at, status, provider_ref, paid_amount,
                    paid_at, hold_command_id, refund_command_id, refund_sent_at, refund_reason, plan_confirmed_at)
                VALUES (:id, gen_random_uuid(), 'v1', gen_random_uuid(), gen_random_uuid(), 400000, 'PARTNER_MOCK', now(), :status, :ref, :paid,
                    CASE WHEN :paid::bigint IS NULL THEN NULL ELSE now() END, gen_random_uuid(),
                    CASE WHEN :reason::text IS NULL THEN NULL ELSE gen_random_uuid() END, CASE WHEN :sent THEN now() END, :reason,
                    CASE WHEN :confirmed THEN now() END)""")
                .param("id", id).param("status", status).param("ref", "PAY" + id.toString().substring(0, 8)).param("paid", paid)
                .param("reason", refundReason).param("sent", refundSent).param("confirmed", confirmed).update();
        for (int i = 0; i < 2; i++) {
            jdbc.sql("INSERT INTO charge_items VALUES (?, gen_random_uuid(), now(), 1, 'ONLINE', 200000, 200000)").param(id).update();
        }
        return id;
    }

    String one(String sql, UUID charge) { return jdbc.sql(sql).param(charge).query(String.class).optional().orElse(null); }

    void assertState(UUID charge, String invoice, String receipt, String refund, long held) {
        assertEquals(invoice, one("SELECT status FROM charges WHERE id = ?", charge));
        assertEquals(receipt, one("SELECT status FROM receipts WHERE charge_id = ?", charge));
        assertEquals(refund, one("SELECT f.status FROM refunds f JOIN receipts r ON r.id = f.receipt_id WHERE r.charge_id = ?", charge));
        assertEquals(held, jdbc.sql("SELECT coalesce(sum(amount), 0) FROM session_funds WHERE charge_id = ? AND status = 'HELD'").param(charge)
                .query(Long.class).single());
    }

    long events(UUID charge) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE body::jsonb ->> 'type' = 'PaymentSucceeded' AND body::jsonb ->> 'eventId' = id::text"
                + " AND body::jsonb -> 'payload' ->> 'chargeId' = ?").param(charge.toString()).query(Long.class).single();
    }

    @Test
    void everyOldChargeKeepsItsMoney() {
        DataSource db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).locations("classpath:db/migration").target("3").load().migrate();
        jdbc = JdbcClient.create(db);
        UUID pending = old("PENDING", null, null, false, false);
        UUID expired = old("EXPIRED", null, null, false, false);
        UUID awaiting = old("PAID_AWAITING_HOLD", 400000L, null, false, false);
        UUID unknown = old("HOLD_UNKNOWN", 400000L, null, false, false);
        UUID confirmed = old("HELD", 400000L, null, false, true);
        UUID unanswered = old("HELD", 400000L, null, false, false);
        UUID late = old("REFUNDING", 400000L, "LATE", true, false);
        UUID refused = old("REFUNDING", 400000L, "PLAN_EXPIRED", false, false);
        UUID refunded = old("REFUNDED", 350000L, "MISMATCH", true, false);
        UUID failed = old("REFUND_FAILED", 350000L, "MISMATCH", true, false);
        long before = jdbc.sql("SELECT sum(paid_amount) FROM charges").query(Long.class).single();
        UUID lateCommand = UUID.fromString(one("SELECT refund_command_id FROM charges WHERE id = ?", late));

        Flyway.configure().dataSource(db).locations("classpath:db/migration").load().migrate();

        assertState(pending, "PENDING", null, null, 0);
        assertState(expired, "EXPIRED", null, null, 0);
        assertState(awaiting, "PAID", "ALLOCATED", null, 400000);
        assertState(unknown, "PAID", "ALLOCATED", null, 400000);
        assertState(confirmed, "PAID", "ALLOCATED", null, 400000);
        assertState(unanswered, "PAID", "ALLOCATED", null, 400000);
        assertState(late, "EXPIRED", "REFUNDING", "SENT", 0);
        assertState(refused, "VOID", "REFUNDING", "PENDING", 0);
        assertState(refunded, "EXPIRED", "REFUNDED", "DONE", 0);
        assertState(failed, "EXPIRED", "REVIEW", "FAILED", 0);
        // The order already at the partner keeps its id, so the partner never refunds twice.
        assertEquals(lateCommand.toString(), one("SELECT f.id FROM refunds f JOIN receipts r ON r.id = f.receipt_id WHERE r.charge_id = ?", late));

        // Booking was never told about the two waiting for a hold; a confirmed or reported one is not told again.
        assertEquals(List.of(1L, 1L, 0L, 0L), List.of(events(awaiting), events(unknown), events(confirmed), events(unanswered)));
        assertEquals(before, jdbc.sql("SELECT sum(amount) FROM receipts").query(Long.class).single());
        assertEquals(before, jdbc.sql("SELECT sum(amount) FROM ledger_entries WHERE from_state = 'EXTERNAL'").query(Long.class).single());
        assertEquals(10L, jdbc.sql("SELECT count(*) FROM charges_legacy").query(Long.class).single());
        assertEquals(15, jdbc.sql("SELECT fee_percent FROM charges WHERE id = ?").param(confirmed).query(Integer.class).single());
        assertNull(one("SELECT review_reason FROM receipts WHERE charge_id = ?", confirmed));
        assertEquals("REFUND_FAILED", one("SELECT review_reason FROM receipts WHERE charge_id = ?", failed));
    }
}
