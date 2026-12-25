package vn.giasu.notification.consumers;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.events.ProcessedEvents.Event;

/** assessment.events: tells the learner about a new exam and the tutor about a submitted one. */
@Component
class AssessmentEvents {
    private final JdbcClient jdbc;
    private final ProcessedEvents processed;

    AssessmentEvents(JdbcClient jdbc, ProcessedEvents processed) {
        this.jdbc = jdbc;
        this.processed = processed;
    }

    @KafkaListener(topics = "assessment.events")
    @Transactional
    void on(String body) {
        Event event = processed.parse(body);
        if (!processed.firstTime(event.eventId())) return;
        JsonNode p = event.payload();
        switch (event.type()) {
            case "EXAM_ASSIGNED" -> notify(p, "learnerId", event.type(), "Có bài kiểm tra mới", p.required("title").asString());
            case "EXAM_SUBMITTED" -> notify(p, "tutorId", event.type(), "Học sinh đã nộp bài",
                    p.required("title").asString() + ": " + p.required("correctCount").asInt() + "/" + p.required("total").asInt());
            default -> {} // a type added by a later version of assessment-service
        }
    }

    private void notify(JsonNode payload, String recipient, String type, String title, String body) {
        jdbc.sql("INSERT INTO notifications (id, recipient_id, type, title, body, ref_type, ref_id) VALUES (?, ?, ?, ?, ?, 'EXAM', ?)")
                .params(UUID.randomUUID(), UUID.fromString(payload.required(recipient).asString()), type, title, body,
                        UUID.fromString(payload.required("examId").asString())).update();
    }
}
