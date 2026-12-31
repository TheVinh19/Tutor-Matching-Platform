package vn.giasu.booking.deadlines;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.plans.Plans.Session;

/**
 * The deadlines that count from a notice (P04, P11, P14). Asking for one sends the notice and leaves the deadline empty; NoticeResults fills
 * it in when notification-service says the notice arrived. Callers hold the session row lock.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Deadlines {
    /** CONFIRM: accept or dispute a taught session. ABSENT: object to an absence report. EVIDENCE: the tutor answers a case. */
    public enum Purpose { CONFIRM, ABSENT, EVIDENCE }

    record Asked(UUID noticeId, Purpose purpose, UUID subjectId, UUID sessionId, UUID recipientId, String status) {}
    public record Waiting(UUID sessionId, UUID caseId) {}

    private final JdbcClient jdbc;
    private final Notifier notifier;

    Deadlines(JdbcClient jdbc, Notifier notifier) {
        this.jdbc = jdbc;
        this.notifier = notifier;
    }

    public void confirm(Session s) {
        jdbc.sql("UPDATE sessions SET confirm_deadline = NULL WHERE id = ?").param(s.id()).update();
        String length = jdbc.sql("SELECT minutes FROM session_reports WHERE session_id = ? ORDER BY version DESC LIMIT 1").param(s.id())
                .query(Integer.class).optional().map(m -> ", thời lượng thực tế " + m + " phút").orElse("");
        ask(Purpose.CONFIRM, s.id(), s.id(), s.learnerId(), "SESSION_COMPLETED", "Xác nhận buổi học",
                "Gia sư báo đã dạy buổi " + Schedule.text(s.startAt()) + length + ". Bạn có 24 giờ để xác nhận hoặc phản đối.", "SESSION");
    }

    public void absent(Session s, String reason) {
        jdbc.sql("UPDATE sessions SET absent_deadline = NULL WHERE id = ?").param(s.id()).update();
        ask(Purpose.ABSENT, s.id(), s.id(), s.learnerId(), "SESSION_LEARNER_ABSENT", "Gia sư báo bạn vắng buổi học",
                "Buổi " + Schedule.text(s.startAt()) + ": " + reason + ". Bạn có 24 giờ để phản đối.", "SESSION");
    }

    public void evidence(UUID caseId, UUID sessionId, UUID tutorId, String kind) {
        String title = switch (kind) {
            case "PLACE" -> "Đã nhận báo cáo về địa điểm học";
            case "MAKEUP" -> "Admin xem lại buổi chưa xếp được lịch bù";
            case "SHORT" -> "Học viên yêu cầu học đủ giờ";
            default -> "Có khiếu nại về buổi học";
        };
        ask(Purpose.EVIDENCE, caseId, sessionId, tutorId, "CASE_OPENED", title, "PLACE".equals(kind)
                ? "Hãy nộp bằng chứng trong 72 giờ. Chưa ai bị phạt khi chưa có kết luận." : "Bạn có 72 giờ để nộp bằng chứng giải trình.", "CASE");
    }

    private void ask(Purpose purpose, UUID subject, UUID session, UUID recipient, String type, String title, String body, String refType) {
        close(purpose, subject);
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO deadline_notices (notice_id, purpose, subject_id, session_id, recipient_id) VALUES (?, ?, ?, ?, ?)")
                .params(id, purpose.name(), subject, session, recipient).update();
        notifier.send(id, recipient, type, title, body, refType, subject);
    }

    /** The person acted, or it is asked for again: what happens to the old email no longer matters. */
    public void close(Purpose purpose, UUID subject) {
        jdbc.sql("UPDATE deadline_notices SET status = 'CLOSED', status_at = app_now() WHERE subject_id = ? AND purpose = ? AND status <> 'CLOSED'")
                .params(subject, purpose.name()).update();
    }

    /** Whether the tutor was told of the case, so that saying nothing means something. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public boolean tutorTold(UUID caseId, OffsetDateTime evidenceDeadline) {
        return status(Purpose.EVIDENCE, caseId).map("DELIVERED"::equals).orElse(evidenceDeadline != null);
    }

    /** WAITING, DELIVERED, FAILED or RETURNED; empty for a deadline from before notices were followed. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public Optional<String> status(Purpose purpose, UUID subject) {
        return jdbc.sql("SELECT status FROM deadline_notices WHERE subject_id = ? AND purpose = ? AND status <> 'CLOSED'")
                .params(subject, purpose.name()).query(String.class).optional();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    Optional<Asked> asked(UUID noticeId, boolean lock) {
        return jdbc.sql("SELECT notice_id, purpose, subject_id, session_id, recipient_id, status FROM deadline_notices WHERE notice_id = ?" + (lock ? " FOR UPDATE" : ""))
                .param(noticeId).query(Asked.class).optional();
    }

    void mark(UUID noticeId, String status, String reason, UUID actor, OffsetDateTime at) {
        jdbc.sql("UPDATE deadline_notices SET status = ?, status_at = ?, reason = ?, actor_id = ? WHERE notice_id = ?")
                .params(status, at, reason, actor, noticeId).update();
    }

    /** The day or three days start at the delivery, unless what was asked is answered already. True when it still mattered. */
    boolean start(Asked n, OffsetDateTime at) {
        return switch (n.purpose()) {
            case CONFIRM -> jdbc.sql("UPDATE sessions SET confirm_deadline = ? WHERE id = ? AND status = 'COMPLETED_PENDING_CONFIRM'")
                    .params(at.plus(Schedule.CONFIRM_WINDOW), n.subjectId()).update() == 1;
            case ABSENT -> {
                boolean open = jdbc.sql("UPDATE sessions SET absent_deadline = ? WHERE id = ? AND status = 'LEARNER_ABSENT_PENDING'")
                        .params(at.plus(Schedule.CONFIRM_WINDOW), n.subjectId()).update() == 1;
                // The seven days to pay count from the same moment: the learner did not know before.
                if (open) {
                    jdbc.sql("UPDATE session_incidents SET penalty_deadline = ? WHERE session_id = ? AND result IS NULL AND kind = 'LEARNER_ABSENT'")
                            .params(at.plusDays(Schedule.PENALTY_DAYS), n.subjectId()).update();
                }
                yield open;
            }
            case EVIDENCE -> jdbc.sql("UPDATE cases SET evidence_deadline = ? WHERE id = ?")
                    .params(at.plus(Schedule.EVIDENCE_WINDOW), n.subjectId()).update() == 1;
        };
    }

    /** The notice did not arrive after all: the deadline waits again (C2). True when it had not been settled yet. */
    boolean stop(Asked n) {
        return switch (n.purpose()) {
            case CONFIRM -> jdbc.sql("UPDATE sessions SET confirm_deadline = NULL WHERE id = ? AND status = 'COMPLETED_PENDING_CONFIRM'")
                    .param(n.subjectId()).update() == 1;
            case ABSENT -> jdbc.sql("UPDATE sessions SET absent_deadline = NULL WHERE id = ? AND status = 'LEARNER_ABSENT_PENDING'")
                    .param(n.subjectId()).update() == 1;
            case EVIDENCE -> jdbc.sql("UPDATE cases SET evidence_deadline = NULL WHERE id = ? AND status <> 'DECIDED'").param(n.subjectId()).update() == 1;
        };
    }

    /** Sessions and cases with an empty deadline and no notice on its way: from before this was followed. */
    public List<Waiting> neverAsked() {
        return jdbc.sql("""
                SELECT s.id AS session_id, cast(NULL AS uuid) AS case_id FROM sessions s
                WHERE (s.status = 'COMPLETED_PENDING_CONFIRM' AND s.confirm_deadline IS NULL OR s.status = 'LEARNER_ABSENT_PENDING' AND s.absent_deadline IS NULL)
                  AND NOT EXISTS (SELECT 1 FROM deadline_notices n WHERE n.subject_id = s.id AND n.status <> 'CLOSED')
                UNION ALL
                SELECT c.session_id, c.id FROM cases c WHERE c.status = 'OPEN' AND c.evidence_deadline IS NULL
                  AND NOT EXISTS (SELECT 1 FROM deadline_notices n WHERE n.subject_id = c.id AND n.status <> 'CLOSED')
                LIMIT 100""").query(Waiting.class).list();
    }
}
