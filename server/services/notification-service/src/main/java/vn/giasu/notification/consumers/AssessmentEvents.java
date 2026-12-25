package vn.giasu.notification.consumers;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.events.ProcessedEvents.Event;
import vn.giasu.common.time.AppTime;

/** assessment.events: tells the learner about a new, withdrawn or graded exam and a published report, and the tutor about a submitted exam. */
@Component
class AssessmentEvents {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(AppTime.VN);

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
            case "EXAM_ASSIGNED" -> notify(p, "learnerId", event.type(), "Có bài kiểm tra mới",
                    title(p) + time(p, "openAt", ". Mở lúc ") + time(p, "dueAt", ". Hạn nộp "));
            case "EXAM_CANCELLED" -> notify(p, "learnerId", event.type(), "Gia sư đã thu hồi bài kiểm tra", title(p));
            case "EXAM_SUBMITTED" -> notify(p, "tutorId", event.type(),
                    "AUTO".equals(p.path("submitKind").asString("")) ? "Bài kiểm tra tự nộp khi hết giờ" : "Học sinh đã nộp bài",
                    title(p) + (p.required("total").asInt() == 0 ? "" : ": " + p.required("correctCount").asInt() + "/" + p.required("total").asInt())
                            + (p.path("needsGrading").asBoolean(false) ? ". Có bài viết chờ bạn chấm" : ""));
            case "EXAM_GRADED" -> notify(p, "learnerId", event.type(), "Gia sư đã chấm bài viết", title(p) + ": "
                    + p.required("score").decimalValue().stripTrailingZeros().toPlainString().replace('.', ',') + "/10 điểm");
            case "REPORT_PUBLISHED" -> notify(p, "learnerId", event.type(), "Gia sư đã gửi báo cáo học tập", title(p), "PROGRESS", "planId");
            default -> {} // a type added by a later version of assessment-service
        }
    }

    private static String title(JsonNode payload) {
        return payload.required("title").asString();
    }

    private static String time(JsonNode payload, String field, String label) {
        String value = payload.path(field).asString("");
        return value.isEmpty() ? "" : label + TIME.format(OffsetDateTime.parse(value));
    }

    private void notify(JsonNode payload, String recipient, String type, String title, String body) {
        notify(payload, recipient, type, title, body, "EXAM", "examId");
    }

    /** refType: the page the notice opens; refField: the field with its id. */
    private void notify(JsonNode payload, String recipient, String type, String title, String body, String refType, String refField) {
        jdbc.sql("INSERT INTO notifications (id, recipient_id, type, title, body, ref_type, ref_id) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), UUID.fromString(payload.required(recipient).asString()), type, title, body, refType,
                        UUID.fromString(payload.required(refField).asString())).update();
    }
}
