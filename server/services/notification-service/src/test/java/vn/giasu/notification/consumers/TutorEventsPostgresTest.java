package vn.giasu.notification.consumers;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

/** tutor.events become notices of the tutor, one for each event however often Kafka delivers it. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = NotificationApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "spring.kafka.listener.auto-startup=false", "events.relay.enabled=false"})
class TutorEventsPostgresTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired TutorEvents events;
    @Autowired JdbcClient jdbc;
    final UUID tutor = UUID.randomUUID();

    String decided(String item, String status, String fields) {
        return """
                {"eventId":"%s","type":"REVIEW_DECIDED","occurredAt":"2026-12-31T01:00:00Z","payload":{"tutorId":"%s","item":"%s","status":"%s"%s}}"""
                .formatted(UUID.randomUUID(), tutor, item, status, fields);
    }

    List<String> notices() {
        return jdbc.sql("SELECT type || '|' || title || '|' || body || '|' || ref_type FROM notifications WHERE recipient_id = ? ORDER BY created_at")
                .param(tutor).query(String.class).list();
    }

    @Test
    void aRepeatedDecisionMakesOneNotice() {
        String approved = decided("REVISION", "APPROVED", "");
        events.on(approved);
        events.on(approved);
        assertEquals(List.of("REVISION_APPROVED|Bản sửa hồ sơ đã được duyệt||TUTOR_PROFILE"), notices());
    }

    @Test
    void theNoticeNamesTheItemAndTheReason() {
        events.on(decided("SUBJECT", "REJECTED", ",\"title\":\"Toán THPT\",\"reason\":\"Thiếu bằng\""));
        events.on(decided("PROFILE", "REJECTED", ",\"reason\":\"Thiếu ảnh\""));
        events.on(decided("VIDEO", "APPROVED", ",\"title\":\"Bài mẫu\""));
        events.on(decided("ADDED_IN_A_LATER_VERSION", "APPROVED", ""));
        assertEquals(List.of("SUBJECT_REJECTED|Môn dạy chưa được duyệt|Toán THPT. Lý do: Thiếu bằng|TEACHING_PROFILE",
                "PROFILE_REJECTED|Hồ sơ chưa được duyệt|Lý do: Thiếu ảnh|TEACHING_PROFILE",
                "VIDEO_APPROVED|Video đã được duyệt|Bài mẫu|TEACHING_PROFILE"), notices());
    }
}
