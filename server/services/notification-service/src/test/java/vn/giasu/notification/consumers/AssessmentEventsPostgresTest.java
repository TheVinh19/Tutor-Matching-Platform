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
        "spring.kafka.listener.auto-startup=false", "events.relay.enabled=false"})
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
        return jdbc.sql("SELECT type || '|' || title || '|' || body || '|' || ref_type || '|' || ref_id FROM notifications WHERE recipient_id = ? ORDER BY created_at")
                .param(recipient).query(String.class).list();
    }

    @Test
    void aRepeatedEventMakesOneNotice() {
        String assigned = event(UUID.randomUUID(), "EXAM_ASSIGNED", ",\"title\":\"Giữa kỳ\"");
        events.on(assigned);
        events.on(assigned);
        assertEquals(List.of("EXAM_ASSIGNED|Có bài kiểm tra mới|Giữa kỳ|EXAM|" + exam), notices(learner));

        events.on(event(UUID.randomUUID(), "EXAM_SUBMITTED", ",\"title\":\"Giữa kỳ\",\"correctCount\":7,\"total\":10"));
        assertEquals(List.of("EXAM_SUBMITTED|Học sinh đã nộp bài|Giữa kỳ|EXAM|" + exam), notices(tutor));
        events.on(event(UUID.randomUUID(), "ADDED_IN_A_LATER_VERSION", ""));
        assertEquals(1, notices(learner).size());
    }

    @Test
    void theNoticeSaysWhenToDoTheExamAndHowItEnded() {
        events.on(event(UUID.randomUUID(), "EXAM_ASSIGNED", ",\"title\":\"Giữa kỳ\",\"openAt\":\"2026-12-26T01:30:00Z\",\"dueAt\":\"2026-12-27T17:00:00Z\""));
        events.on(event(UUID.randomUUID(), "EXAM_CANCELLED", ",\"title\":\"Giữa kỳ\""));
        assertEquals(List.of("EXAM_ASSIGNED|Có bài kiểm tra mới|Giữa kỳ. Mở lúc 08:30 26/12/2026. Hạn nộp 00:00 28/12/2026|EXAM|" + exam,
                "EXAM_CANCELLED|Gia sư đã thu hồi bài kiểm tra|Giữa kỳ|EXAM|" + exam), notices(learner));
        events.on(event(UUID.randomUUID(), "EXAM_SUBMITTED", ",\"title\":\"Giữa kỳ\",\"correctCount\":7,\"total\":10,\"submitKind\":\"AUTO\""));
        assertEquals(List.of("EXAM_SUBMITTED|Bài kiểm tra tự nộp khi hết giờ|Giữa kỳ|EXAM|" + exam), notices(tutor));
    }

    @Test
    void theTutorHearsAboutEssaysToGradeAndTheLearnerThatItIsGraded() {
        events.on(event(UUID.randomUUID(), "EXAM_SUBMITTED", ",\"title\":\"Bài Văn\",\"correctCount\":6,\"total\":8,\"needsGrading\":true"));
        events.on(event(UUID.randomUUID(), "EXAM_SUBMITTED", ",\"title\":\"Viết\",\"correctCount\":0,\"total\":0,\"needsGrading\":true"));
        assertEquals(List.of("EXAM_SUBMITTED|Học sinh đã nộp bài|Bài Văn. Có bài viết chờ bạn chấm|EXAM|" + exam,
                "EXAM_SUBMITTED|Học sinh đã nộp bài|Viết. Có bài viết chờ bạn chấm|EXAM|" + exam), notices(tutor));
        events.on(event(UUID.randomUUID(), "EXAM_GRADED", ",\"title\":\"Bài Văn\",\"score\":7.50"));
        assertEquals(List.of("EXAM_GRADED|Gia sư đã trả bài kiểm tra|Bài Văn|EXAM|" + exam), notices(learner));
    }

    @Test
    void aPublishedReportOpensTheProgressPage() {
        UUID plan = UUID.randomUUID();
        events.on(event(UUID.randomUUID(), "REPORT_PUBLISHED", ",\"title\":\"Giữa kỳ, Cuối kỳ\",\"planId\":\"" + plan + "\""));
        assertEquals(List.of("REPORT_PUBLISHED|Gia sư đã gửi báo cáo học tập|Giữa kỳ, Cuối kỳ|PROGRESS|" + plan), notices(learner));
    }

    @Test
    void questionsToReviewAreOnlyOnTheWebAndSayOnlyHowMany() {
        String due = event(UUID.randomUUID(), "MISTAKES_DUE", ",\"count\":6");
        events.on(due);
        events.on(due);
        assertEquals(1, jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = ? AND title = 'Bạn có 6 câu cần ôn' AND ref_type = 'MISTAKES' AND ref_id IS NULL").param(learner).query(Integer.class).single());
        assertEquals(List.of("WEB"), jdbc.sql("SELECT channel FROM deliveries WHERE recipient_id = ?").param(learner).query(String.class).list());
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
