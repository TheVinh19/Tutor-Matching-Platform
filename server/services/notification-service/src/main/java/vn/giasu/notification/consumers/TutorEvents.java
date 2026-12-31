package vn.giasu.notification.consumers;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.events.ProcessedEvents.Event;

/** tutor.events: tells the tutor what an admin decided about the profile, an edit of it, a subject, a piece of evidence or a video. */
@Component
class TutorEvents {
    private final JdbcClient jdbc;
    private final ProcessedEvents processed;

    TutorEvents(JdbcClient jdbc, ProcessedEvents processed) {
        this.jdbc = jdbc;
        this.processed = processed;
    }

    @KafkaListener(topics = "tutor.events")
    @Transactional
    void on(String body) {
        Event event = processed.parse(body);
        if (!processed.firstTime(event.eventId()) || !"REVIEW_DECIDED".equals(event.type())) return;
        JsonNode p = event.payload();
        String item = p.required("item").asString();
        String what = switch (item) {
            case "PROFILE" -> "Hồ sơ";
            case "REVISION" -> "Bản sửa hồ sơ";
            case "SUBJECT" -> "Môn dạy";
            case "EVIDENCE" -> "Minh chứng";
            case "VIDEO" -> "Video";
            default -> null; // added by a later version of tutor-service
        };
        if (what == null) return;
        boolean approved = "APPROVED".equals(p.required("status").asString());
        String title = p.path("title").asString("");
        String reason = p.path("reason").asString("");
        jdbc.sql("INSERT INTO notifications (id, recipient_id, type, title, body, ref_type) VALUES (?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), UUID.fromString(p.required("tutorId").asString()), item + (approved ? "_APPROVED" : "_REJECTED"),
                        what + (approved ? " đã được duyệt" : " chưa được duyệt"),
                        title + (reason.isEmpty() ? "" : (title.isEmpty() ? "" : ". ") + "Lý do: " + reason),
                        item.equals("REVISION") ? "TUTOR_PROFILE" : "TEACHING_PROFILE").update();
    }
}
