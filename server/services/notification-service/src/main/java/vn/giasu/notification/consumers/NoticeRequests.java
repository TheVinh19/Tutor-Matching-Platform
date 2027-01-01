package vn.giasu.notification.consumers;

import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.events.ProcessedEvents.Event;
import vn.giasu.notification.delivery.Notices;

/** Notices that booking, payment and care ask for (Outbox.notice), saved there with the change they are about. */
@Component
class NoticeRequests {
    private final Notices notices;
    private final ProcessedEvents processed;

    NoticeRequests(Notices notices, ProcessedEvents processed) {
        this.notices = notices;
        this.processed = processed;
    }

    @KafkaListener(topics = Outbox.NOTICES)
    @Transactional
    void on(String body) {
        Event event = processed.parse(body);
        if (!processed.firstTime(event.eventId())) return;
        JsonNode p = event.payload();
        String refType = p.path("refType").asString("");
        String refId = p.path("refId").asString("");
        notices.add(UUID.fromString(p.required("noticeId").asString()), UUID.fromString(p.required("recipientId").asString()), event.type(),
                p.required("title").asString(), p.path("body").asString(""), refType.isEmpty() ? null : refType, refId.isEmpty() ? null : UUID.fromString(refId));
    }
}
