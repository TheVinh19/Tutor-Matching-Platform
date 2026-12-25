package vn.giasu.notification.consumers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.notification.NotificationApplication;

/** assessment.events become notices, and Kafka may deliver an event more than once. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = NotificationApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "spring.kafka.listener.auto-startup=false"})
class AssessmentEventsPostgresTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired AssessmentEvents events;
    @Autowired JdbcClient jdbc;
    final UUID learner = UUID.randomUUID();
    final UUID tutor = UUID.randomUUID();
    final UUID exam = UUID.randomUUID();

    String event(UUID id, String type, String fields) {
        return """
                {"eventId":"%s","type":"%s","occurredAt":"2026-12-25T01:00:00Z","payload":{"examId":"%s","learnerId":"%s","tutorId":"%s","kind":"MIDTERM"%s}}"""
                .formatted(id, type, exam, learner, tutor, fields);
    }

    List<String> notices(UUID recipient) {
        return jdbc.sql("SELECT type || '|' || title || '|' || body || '|' || ref_type || '|' || ref_id FROM notifications WHERE recipient_id = ?")
                .param(recipient).query(String.class).list();
    }

    @Test
    void aRepeatedEventMakesOneNotice() {
        String assigned = event(UUID.randomUUID(), "EXAM_ASSIGNED", ",\"title\":\"Giữa kỳ\"");
        events.on(assigned);
        events.on(assigned);
        assertEquals(List.of("EXAM_ASSIGNED|Có bài kiểm tra mới|Giữa kỳ|EXAM|" + exam), notices(learner));

        events.on(event(UUID.randomUUID(), "EXAM_SUBMITTED", ",\"title\":\"Giữa kỳ\",\"correctCount\":7,\"total\":10"));
        assertEquals(List.of("EXAM_SUBMITTED|Học sinh đã nộp bài|Giữa kỳ: 7/10|EXAM|" + exam), notices(tutor));
        events.on(event(UUID.randomUUID(), "ADDED_IN_A_LATER_VERSION", ""));
        assertEquals(1, notices(learner).size());
    }

    @Test
    void anEventThatFailedIsNotCountedAsDone() {
        UUID id = UUID.randomUUID();
        assertThrows(RuntimeException.class, () -> events.on(event(id, "EXAM_ASSIGNED", ""))); // no title
        assertEquals(0, jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = ?").param(id).query(Integer.class).single());
        events.on(event(id, "EXAM_ASSIGNED", ",\"title\":\"Cuối kỳ\""));
        assertEquals(1, notices(learner).size());
    }
}
