package vn.giasu.notification.consumers;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.events.ProcessedEvents.Event;
import vn.giasu.notification.delivery.Notices;
import vn.giasu.common.time.AppTime;

/** assessment.events: tells the learner about a new, withdrawn or graded exam, an answered question about a score and a published report and questions to review, and the tutor about a submitted exam and such a question. */
@Component
class AssessmentEvents {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(AppTime.VN);

    private final Notices notices;
    private final ProcessedEvents processed;

    AssessmentEvents(Notices notices, ProcessedEvents processed) {
        this.notices = notices;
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
            // No score in a notice, also not from an older event: the exam page shows it once it may be seen.
            case "EXAM_SUBMITTED" -> notify(p, "tutorId", event.type(),
                    "AUTO".equals(p.path("submitKind").asString("")) ? "Bài kiểm tra tự nộp khi hết giờ" : "Học sinh đã nộp bài",
                    title(p) + (p.path("needsGrading").asBoolean(false) ? ". Có bài viết chờ bạn chấm" : ""));
            case "EXAM_GRADED" -> notify(p, "learnerId", event.type(), "Gia sư đã trả bài kiểm tra", title(p));
            case "EXAM_SCORE_CHANGED" -> notify(p, "learnerId", event.type(), "Gia sư đã sửa điểm bài kiểm tra", title(p));
            case "EXAM_REVIEW_KEPT" -> notify(p, "learnerId", event.type(), "Gia sư đã trả lời yêu cầu xem lại điểm", title(p));
            case "EXAM_REVIEW_ASKED" -> notify(p, "tutorId", event.type(), "Học sinh xin xem lại điểm", title(p));
            case "REPORT_PUBLISHED" -> notify(p, "learnerId", event.type(), "Gia sư đã gửi báo cáo học tập", title(p), "PROGRESS", "planId");
            case "MISTAKES_DUE" -> notices.add(UUID.randomUUID(), UUID.fromString(p.required("learnerId").asString()), event.type(),
                    "Bạn có " + p.required("count").asInt() + " câu cần ôn", "Luyện lại trong sổ tay lỗi sai.", "MISTAKES", null);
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
        notices.add(UUID.randomUUID(), UUID.fromString(payload.required(recipient).asString()), type, title, body, refType,
                        UUID.fromString(payload.required(refField).asString()));
    }
}
