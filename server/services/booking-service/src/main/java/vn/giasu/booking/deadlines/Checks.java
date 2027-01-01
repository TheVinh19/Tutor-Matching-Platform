package vn.giasu.booking.deadlines;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.plans.Plans.Session;

/**
 * The queue of sessions an admin must look at before they are accepted, or after one was accepted without the learner knowing. An open
 * check locks the money of the session, not yet paid or already paid (MoneyOutcomes), and stops the clock of a penalty.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Checks {
    public enum Reason { NO_REPORT, ODD_TIME, NO_CONTACT_LOG, NOTICE_FAILED, EMAIL_RETURNED }
    public enum Result { ACCEPTED, CASE, LEARNER, SETTLED }

    private final JdbcClient jdbc;
    private final Notifier notifier;
    private final Incidents incidents;
    private final MoneyOutcomes money;

    Checks(JdbcClient jdbc, Notifier notifier, Incidents incidents, MoneyOutcomes money) {
        this.jdbc = jdbc;
        this.notifier = notifier;
        this.incidents = incidents;
        this.money = money;
    }

    /** Once per reason; the tutor is told, because it is their money that waits. */
    public void open(Session s, Reason reason, OffsetDateTime at) {
        int opened = jdbc.sql("INSERT INTO session_checks (session_id, reason, opened_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                .params(s.id(), reason.name(), at).update();
        if (opened == 0) return;
        incidents.pause(s.id(), at);
        money.session(s.id(), at);
        String why = switch (reason) {
            case NO_REPORT -> "buổi chưa có báo cáo.";
            case ODD_TIME -> "giờ dạy ghi nhận bất thường và chưa được giải thích.";
            case NO_CONTACT_LOG -> "báo vắng chưa ghi cách liên hệ học viên.";
            case NOTICE_FAILED -> "chưa gửi được thông báo cho học viên.";
            case EMAIL_RETURNED -> "email gửi học viên bị trả lại.";
        };
        notifier.send(s.tutorId(), "SESSION_CHECK", "Buổi học cần xác minh",
                "Buổi " + Schedule.text(s.startAt()) + ": " + why + " Tiền buổi học được giữ tới khi quản trị viên xem xong.", "SESSION", s.id());
    }

    /** Every open check of the session; the caller then says what the session and its money become. True when there was one. */
    public boolean close(UUID sessionId, Result result, UUID by, String note) {
        return jdbc.sql("UPDATE session_checks SET closed_at = app_now(), result = ?, closed_by = ?, note = ? WHERE session_id = ? AND closed_at IS NULL")
                .params(result.name(), by, note, sessionId).update() > 0;
    }

    /** What was missing arrived: that check only, and with the last one the session goes on from where it was. */
    public void settle(Session s, Reason reason, OffsetDateTime at) {
        int closed = jdbc.sql("UPDATE session_checks SET closed_at = app_now(), result = 'SETTLED' WHERE session_id = ? AND reason = ? AND closed_at IS NULL")
                .params(s.id(), reason.name()).update();
        if (closed == 0 || open(s.id())) return;
        incidents.keepPenalties(s.id(), at);
        incidents.resume(s, at);
        money.session(s.id(), at);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public boolean open(UUID sessionId) {
        return jdbc.sql("SELECT count(*) FROM session_checks WHERE session_id = ? AND closed_at IS NULL").param(sessionId).query(Long.class).single() > 0;
    }
}
