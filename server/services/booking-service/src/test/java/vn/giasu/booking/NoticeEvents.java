package vn.giasu.booking;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.booking.deadlines.NoticeResults;

/** Answers of the outside that many tests need: what notification-service says about the notice a deadline waits for, as it arrives on notification.events. */
class NoticeEvents {
    /** The tutor's report of a lesson taught as planned; pressed "end" later, so it says why. */
    static String report(JdbcClient jdbc, UUID session) {
        return jdbc.sql("SELECT start_at, end_at FROM sessions WHERE id = ?").param(session).query((rs, n) -> """
                {"report":{"content":"Ôn chương 1","actualStart":"%s","actualEnd":"%s","timeNote":"Bấm kết thúc muộn"}}""".formatted(
                rs.getObject(1, java.time.OffsetDateTime.class).toInstant(), rs.getObject(2, java.time.OffsetDateTime.class).toInstant())).single();
    }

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
