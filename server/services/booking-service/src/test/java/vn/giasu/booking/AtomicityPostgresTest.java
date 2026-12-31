package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.kafka.listener.AcknowledgingConsumerAwareMessageListener;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.events.EventRetry;
import vn.giasu.common.time.DemoJob;

/** A failure half way through leaves nothing behind, on the paths production uses: Kafka listener, scheduler, demo clock. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
class AtomicityPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired JdbcClient jdbc;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @Autowired ScheduledTaskHolder schedule;
    @Autowired DemoJob demoJob;
    /** Real, so a notice is really saved in the transaction; made to fail where a test says so. */
    @MockitoSpyBean Notifier notifier;

    final UUID plan = UUID.randomUUID();
    final UUID session = UUID.randomUUID();
    final OffsetDateTime proposedAt = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);

    @BeforeEach
    void proposal() {
        jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, proposed_at, hold_expires_at)
                VALUES (?, gen_random_uuid(), gen_random_uuid(), 'TOAN', 'THPT', 'ONLINE', 'PROPOSED', ?, now() + interval '20 hours')""")
                .params(plan, proposedAt).update();
        jdbc.sql("""
                INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status)
                SELECT ?, id, tutor_id, learner_id, now() + interval '3 days', now() + interval '3 days 2 hours', now() + interval '3 days 3 hours', 'HELD'
                FROM plans WHERE id = ?""").params(session, plan).update();
    }

    MessageListenerContainer paymentListener() {
        return listeners.getListenerContainers().stream()
                .filter(c -> java.util.List.of(c.getContainerProperties().getTopics()).contains("payment.events")).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    void deliver(String body) {
        ((AcknowledgingConsumerAwareMessageListener<String, String>) paymentListener().getContainerProperties().getMessageListener())
                .onMessage(new ConsumerRecord<>("payment.events", 0, 0, plan.toString(), body), null, null);
    }

    String planStatus() { return jdbc.sql("SELECT status FROM plans WHERE id = ?").param(plan).query(String.class).single(); }

    String sessionStatus() { return jdbc.sql("SELECT status FROM sessions WHERE id = ?").param(session).query(String.class).single(); }

    long count(String sql, Object param) { return jdbc.sql(sql).param(param).query(Long.class).single(); }

    @Test
    void paymentEventThatFailsHalfWayIsAppliedOnceWhenRedelivered() {
        UUID event = UUID.randomUUID();
        String body = """
                {"eventId":"%s","type":"PaymentSucceeded","payload":{"chargeId":"%s","planId":"%s","planVersion":"%s","kind":"PLAN",
                "amount":200000,"sessionIds":["%s"]}}""".formatted(event, UUID.randomUUID(), plan, proposedAt.toInstant(), session);
        // The notice is the last step: processed_events, the schedule and the outbox row are written by then.
        doThrow(new IllegalStateException("database connection lost")).when(notifier).send(any(), any(), any(), any(), any(), any());
        assertThrows(RuntimeException.class, () -> deliver(body));
        assertEquals("PROPOSED", planStatus());
        assertEquals("HELD", sessionStatus());
        assertEquals(0L, count("SELECT count(*) FROM processed_events WHERE event_id = ?", event));
        assertEquals(0L, count("SELECT count(*) FROM outbox WHERE event_key = ?", plan.toString()));

        doCallRealMethod().when(notifier).send(any(), any(), any(), any(), any(), any());
        deliver(body);
        deliver(body);
        assertEquals("CONFIRMED", planStatus());
        assertEquals("SCHEDULED", sessionStatus());
        assertEquals(1L, count("SELECT count(*) FROM outbox WHERE event_key = ?", plan.toString()));
    }

    @Test
    void listenersRetryWithoutSkippingEvents() {
        assertInstanceOf(EventRetry.class, ((AbstractMessageListenerContainer<?, ?>) paymentListener()).getCommonErrorHandler());
    }

    void cancelReportRunsOut() {
        jdbc.sql("UPDATE plans SET status = 'CONFIRMED', confirmed_at = now() WHERE id = ?").param(plan).update();
        jdbc.sql("UPDATE sessions SET status = 'CANCEL_REPORTED', cancel_deadline = now() - interval '1 minute' WHERE id = ?").param(session).update();
    }

    void assertRolledBackThenCancelled(Runnable path) {
        cancelReportRunsOut();
        UUID tutor = jdbc.sql("SELECT tutor_id FROM sessions WHERE id = ?").param(session).query(UUID.class).single();
        // The learner's notice is saved by then: it goes back with the rest.
        doThrow(new IllegalStateException("database connection lost")).when(notifier)
                .send(eq(tutor), eq("SESSION_CANCELLED"), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, path::run);
        assertEquals(0L, notices());
        assertEquals("CANCEL_REPORTED", sessionStatus()); // still due, the next run does all of it
        doCallRealMethod().when(notifier).send(any(), any(), any(), any(), any(), any());
        path.run();
        assertEquals("CANCELLED", sessionStatus());
        assertEquals(2L, notices());
    }

    long notices() {
        return count("SELECT count(*) FROM outbox WHERE topic = 'notification.requests' AND body::jsonb ->> 'type' = 'SESSION_CANCELLED' AND body::jsonb -> 'payload' ->> 'refId' = ?",
                session.toString());
    }

    @Test
    void failedScheduledRunRollsBack() {
        Runnable tick = schedule.getScheduledTasks().stream().map(ScheduledTask::getTask)
                .filter(t -> t.toString().contains("booking.holds")).findFirst().orElseThrow().getRunnable();
        assertRolledBackThenCancelled(tick);
    }

    @Test
    void failedDemoClockStepRollsBack() {
        assertRolledBackThenCancelled(demoJob::runDue);
    }
}
