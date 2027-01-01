package vn.giasu.booking.trials;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;

/** Reads of trials and what time does to them; HoldSchedule runs the jobs. */
@Component
public class Trials {
    record Row(UUID id, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String mode, OffsetDateTime startAt, OffsetDateTime endAt,
               String note, String status, UUID placeId, String meetLink, UUID sessionId, OffsetDateTime expiresAt, String learnerName, String learnerKind,
               String studentName, Integer grade, String goal, String reason, UUID cancelledBy, String learnerFeedback, String tutorFeedback, String choice,
               OffsetDateTime createdAt) {}

    static final int PER_MONTH = 3;
    private static final String SELECT = """
            SELECT id, learner_id, tutor_id, subject_code, level_code, mode, start_at, end_at, note, status, place_id, meet_link, session_id, expires_at,
                   learner_name, learner_kind, student_name, grade, goal, reason, cancelled_by, learner_feedback, tutor_feedback, choice, created_at FROM trials""";

    private final JdbcClient jdbc;
    private final Notifier notifier;

    Trials(JdbcClient jdbc, Notifier notifier) {
        this.jdbc = jdbc;
        this.notifier = notifier;
    }

    Optional<Row> find(UUID id, boolean forUpdate) { return jdbc.sql(SELECT + " WHERE id = ?" + (forUpdate ? " FOR UPDATE" : "")).param(id).query(Row.class).optional(); }

    List<Row> of(UUID person, boolean tutor) {
        return jdbc.sql(SELECT + " WHERE " + (tutor ? "tutor_id" : "learner_id") + " = ? ORDER BY start_at DESC LIMIT 200").param(person).query(Row.class).list();
    }

    /** One learner does one thing with trials at a time: the limits are counted under it. Taken before any row. */
    void lockLearner(UUID learner) {
        jdbc.sql("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('trial:' || ?, 0))").param(learner.toString()).query(Integer.class).single();
    }

    boolean open(UUID tutor) { return jdbc.sql("SELECT open FROM trial_settings WHERE tutor_id = ?").param(tutor).query(Boolean.class).optional().orElse(false); }

    /** Why this learner may not ask this tutor for a trial, or null. except: a trial that is counted already. */
    String barredBy(UUID learner, UUID tutor, UUID except) {
        if (count("SELECT count(*) FROM plans WHERE learner_id = ? AND tutor_id = ? AND confirmed_at IS NOT NULL", learner, tutor) > 0) return "ALREADY_LEARNING";
        if (count("SELECT count(*) FROM trials WHERE learner_id = ? AND tutor_id = ? AND counts AND id IS DISTINCT FROM ?::uuid", learner, tutor, except) > 0) return "TRIAL_USED";
        if (count("SELECT count(*) FROM trials WHERE learner_id = ? AND counts AND created_at > app_now() - interval '30 days' AND id IS DISTINCT FROM ?::uuid",
                learner, except) >= PER_MONTH) return "TRIAL_LIMIT";
        return null;
    }

    private long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }

    // ---- jobs

    /** Nobody answered in time: it does not count, the learner may ask somebody else. */
    @Transactional
    public int expire() {
        List<Row> expired = update("status = 'EXPIRED', counts = false", "status = 'REQUESTED' AND expires_at <= app_now()");
        for (Row t : expired) {
            notifier.send(t.learnerId(), "TRIAL_EXPIRED", "Gia sư chưa trả lời buổi học thử",
                    "Yêu cầu học thử lúc " + Schedule.text(t.startAt()) + " đã hết hạn và không tính vào số lần học thử của bạn.", "TRIAL", t.id());
        }
        return expired.size();
    }

    @Transactional
    public int finish() {
        List<Row> done = update("status = 'DONE'", "status = 'ACCEPTED' AND end_at <= app_now()");
        for (Row t : done) {
            notifier.send(t.learnerId(), "TRIAL_DONE", "Buổi học thử đã xong", "Gửi phản hồi riêng cho gia sư và chọn học tiếp hoặc dừng.", "TRIAL", t.id());
            notifier.send(t.tutorId(), "TRIAL_DONE", "Buổi học thử đã xong", "Gửi phản hồi riêng cho học viên về buổi học thử.", "TRIAL", t.id());
        }
        return done.size();
    }

    @Transactional
    public int remind() {
        int sent = 0;
        for (int minutes : new int[] {60, 30}) {
            String column = "reminded_" + minutes + "_at";
            List<Row> due = update(column + " = app_now()", "status = 'ACCEPTED' AND " + column + " IS NULL AND start_at > app_now() + interval '" + (minutes - 30)
                    + " minutes' AND start_at <= app_now() + interval '" + minutes + " minutes'");
            for (Row t : due) {
                for (UUID party : List.of(t.learnerId(), t.tutorId())) {
                    notifier.send(party, "TRIAL_REMINDER", "Còn " + minutes + " phút tới buổi học thử",
                            "Buổi học thử bắt đầu lúc " + Schedule.text(t.startAt()) + ". Mở buổi học thử để xem nơi học hoặc link.", "TRIAL", t.id());
                }
            }
            sent += due.size();
        }
        return sent;
    }

    private List<Row> update(String set, String where) {
        List<UUID> ids = jdbc.sql("UPDATE trials SET " + set + ", updated_at = app_now() WHERE " + where + " RETURNING id").query(UUID.class).list();
        return ids.isEmpty() ? List.of() : jdbc.sql(SELECT + " WHERE id IN (:ids)").param("ids", ids).query(Row.class).list();
    }
}
