package vn.giasu.booking;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.booking.deadlines.NoticeResults;

/** What notification-service answers about the notice a deadline waits for, as it arrives on notification.events. */
class NoticeEvents {
    static void delivered(JdbcClient jdbc, NoticeResults results, UUID subject, Instant at) { send(jdbc, results, "NoticeDelivered", subject, at); }

    /** type: NoticeDelivered, NoticeFailed or NoticeReturned. subject: the session or the case. */
    static void send(JdbcClient jdbc, NoticeResults results, String type, UUID subject, Instant at) {
        results.on(event(jdbc, type, subject, at));
    }

    static String event(JdbcClient jdbc, String type, UUID subject, Instant at) {
        return jdbc.sql("SELECT notice_id, recipient_id FROM deadline_notices WHERE subject_id = ? ORDER BY created_at DESC, (status = 'CLOSED') LIMIT 1")
                .param(subject).query((rs, n) -> """
                        {"eventId":"%s","type":"%s","payload":{"noticeId":"%s","recipientId":"%s","at":"%s","reason":%s,"actorId":%s}}""".formatted(
                        UUID.randomUUID(), type, rs.getString(1), rs.getString(2), at, "NoticeDelivered".equals(type) ? "null" : "\"Hộp thư không tồn tại\"",
                        "NoticeReturned".equals(type) ? "\"" + UUID.randomUUID() + "\"" : "null")).single();
    }
}
