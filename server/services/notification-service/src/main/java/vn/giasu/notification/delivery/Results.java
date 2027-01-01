package vn.giasu.notification.delivery;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.events.Outbox;

/**
 * notification.events: NoticeDelivered once a notice is on the web and the mail server took its email, with the later of the two times;
 * NoticeFailed when the email is given up; NoticeReturned when it came back. Keyed by notice, so its results stay in order. Booking counts
 * deadlines from them; the other notices are told too, their askers just do not listen.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class Results {
    static final String TOPIC = "notification.events";

    private final JdbcClient jdbc;
    private final Outbox outbox;

    Results(JdbcClient jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    void delivered(UUID notice, UUID recipient) {
        tell(notice, recipient, "NoticeDelivered", jdbc.sql("SELECT max(sent_at) FROM deliveries WHERE notice_id = ?").param(notice)
                .query(OffsetDateTime.class).single(), null, null);
    }

    void failed(UUID notice, UUID recipient, String error, OffsetDateTime at) { tell(notice, recipient, "NoticeFailed", at, error, null); }

    void returned(UUID notice, UUID recipient, String reason, UUID admin, OffsetDateTime at) {
        tell(notice, recipient, "NoticeReturned", at, reason, admin);
    }

    private void tell(UUID notice, UUID recipient, String type, OffsetDateTime at, String reason, UUID actor) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("noticeId", notice);
        event.put("recipientId", recipient);
        event.put("at", at.toInstant().toString());
        event.put("reason", reason);
        event.put("actorId", actor);
        outbox.add(TOPIC, notice.toString(), type, event);
    }
}
