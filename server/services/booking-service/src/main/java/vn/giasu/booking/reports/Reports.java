package vn.giasu.booking.reports;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * What the tutor says about a taught session (P04), and minutes promised for a later one (P08). The server's own start and end times stay
 * beside the reported ones and alone decide about EXP. Callers hold the row lock of the session.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Reports {
    /** What a session is measured against. */
    static final int FULL = (int) Schedule.SESSION_LENGTH.toMinutes();
    /** Up to this far from the server's time the reported time needs no explanation. */
    static final Duration CLOSE = Duration.ofMinutes(10);

    public record Report(int version, String content, OffsetDateTime actualStart, OffsetDateTime actualEnd, int breakMinutes, int minutes, String lengthNote, String timeNote,
                         String editReason, UUID authorId, OffsetDateTime createdAt) {
        /** Only the wording changed: nobody has to look again. */
        boolean sameTimes(Report o) {
            return actualStart.isEqual(o.actualStart) && actualEnd.isEqual(o.actualEnd) && breakMinutes == o.breakMinutes && Objects.equals(lengthNote, o.lengthNote)
                    && Objects.equals(timeNote, o.timeNote);
        }
    }
    /** breakMinutes: lost in between, when the line dropped or they paused; empty for none. */
    public record Draft(@NotBlank @Size(max = 2000) String content, @NotNull OffsetDateTime actualStart, @NotNull OffsetDateTime actualEnd,
                        @Min(0) @Max(240) Integer breakMinutes, @Size(max = 500) String lengthNote, @Size(max = 500) String timeNote, @Size(max = 500) String editReason) {}
    public record Promise(UUID id, UUID fromSession, OffsetDateTime fromStart, UUID toSession, OffsetDateTime toStart, int minutes, String note, String status,
                          OffsetDateTime proposedAt, OffsetDateTime answeredAt, String answerNote, Integer doneMinutes, OffsetDateTime doneAt) {}

    private static final String PROMISE = """
            SELECT p.id, p.from_session, f.start_at AS from_start, p.to_session, t.start_at AS to_start, p.minutes, p.note, p.status, p.proposed_at,
                   p.answered_at, p.answer_note, p.done_minutes, p.done_at
            FROM minute_promises p JOIN sessions f ON f.id = p.from_session JOIN sessions t ON t.id = p.to_session""";

    private final JdbcClient jdbc;

    Reports(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Newest first. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public List<Report> of(UUID session) {
        return jdbc.sql("""
                SELECT version, content, actual_start, actual_end, break_minutes, minutes, length_note, time_note, edit_reason, author_id, created_at
                FROM session_reports WHERE session_id = ? ORDER BY version DESC""").param(session).query(Report.class).list();
    }

    /** s: as it is after the tutor pressed "end". A new version never replaces the old one. */
    public Report write(Session s, Draft d, UUID author) {
        List<Report> before = of(s.id());
        String length = text(d.lengthNote());
        String time = text(d.timeNote());
        String reason = before.isEmpty() ? null : text(d.editReason());
        int pause = d.breakMinutes() == null ? 0 : d.breakMinutes();
        int whole = (int) Duration.between(d.actualStart(), d.actualEnd()).toMinutes();
        if (whole < 1) throw bad("REPORT_TIMES_INVALID", "Giờ kết thúc phải sau giờ bắt đầu");
        int minutes = whole - pause;
        if (minutes < 1) throw bad("REPORT_TIMES_INVALID", "Thời gian gián đoạn phải ngắn hơn buổi học");
        if (d.actualEnd().isAfter(AppTime.now())) throw bad("REPORT_TIMES_INVALID", "Giờ kết thúc chưa tới");
        if (!day(d.actualStart()).equals(day(s.startAt()))) throw bad("REPORT_TIMES_INVALID", "Giờ bắt đầu phải trong ngày của buổi học");
        if (minutes < FULL && length == null && s.earlyEndNote() == null) {
            throw bad("LENGTH_NOTE_REQUIRED", "Buổi ngắn hơn " + FULL + " phút: hãy ghi lý do hoặc thỏa thuận với học viên");
        }
        if ((far(d.actualStart(), s.startedAt()) || far(d.actualEnd(), s.completedAt())) && time == null) {
            throw bad("TIME_NOTE_REQUIRED", "Giờ khai lệch với giờ hệ thống ghi nhận: hãy giải thích");
        }
        if (!before.isEmpty() && reason == null) throw bad("EDIT_REASON_REQUIRED", "Hãy ghi lý do sửa báo cáo");
        if (jdbc.sql("""
                SELECT count(*) FROM session_reports r JOIN sessions o ON o.id = r.session_id
                WHERE o.tutor_id = ? AND o.id <> ? AND r.actual_start < ? AND r.actual_end > ?
                  AND r.version = (SELECT max(version) FROM session_reports WHERE session_id = o.id)""")
                .params(s.tutorId(), s.id(), d.actualEnd(), d.actualStart()).query(Long.class).single() > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "REPORT_OVERLAP", "Giờ này trùng với giờ bạn đã khai cho một buổi khác");
        }
        int got = madeUp("from_session", s.id());
        int gave = madeUp("to_session", s.id());
        if (got > 0 && minutes + got > FULL || gave > 0 && minutes - FULL < gave) {
            throw new ApiException(HttpStatus.CONFLICT, "MINUTES_CONFIRMED", "Học viên đã xác nhận số phút bù theo giờ cũ nên không sửa giờ như vậy được");
        }
        jdbc.sql("""
                INSERT INTO session_reports (session_id, version, content, actual_start, actual_end, break_minutes, length_note, time_note, edit_reason, author_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(s.id(), before.size() + 1, d.content().strip(), d.actualStart(), d.actualEnd(), pause, length, time, reason, author).update();
        // A promise of more minutes than are missing now makes no sense; the tutor makes a new one.
        jdbc.sql("UPDATE minute_promises SET status = 'WITHDRAWN' WHERE from_session = ? AND status IN ('PROPOSED', 'AGREED') AND minutes > ?")
                .params(s.id(), missing(s.id())).update();
        return of(s.id()).getFirst();
    }

    /** Minutes short of 120 by the last report, less what was confirmed as made up. 0 without a report. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public int missing(UUID session) {
        List<Report> reports = of(session);
        return reports.isEmpty() ? 0 : Math.max(0, FULL - reports.getFirst().minutes() - madeUp("from_session", session));
    }

    /**
     * What a decided case may still give back for. Until the learner confirms minutes as made up, an admin may find the report wrong; after
     * that both sides agreed on it, and only what it still misses is left.
     */
    public int refundable(UUID session) { return madeUp("from_session", session) == 0 ? FULL : missing(session); }

    private int madeUp(String side, UUID session) {
        return jdbc.sql("SELECT coalesce(sum(done_minutes), 0)::int FROM minute_promises WHERE " + side + " = ?").param(session).query(Integer.class).single();
    }

    // ---- promises

    /** Of and to this session, newest first. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public List<Promise> promises(UUID session) {
        return jdbc.sql(PROMISE + " WHERE ? IN (p.from_session, p.to_session) ORDER BY p.proposed_at DESC, p.id").param(session).query(Promise.class).list();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    Promise promise(UUID id) {
        return jdbc.sql(PROMISE + " WHERE p.id = ?").param(id).query(Promise.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROMISE_NOT_FOUND", "Không tìm thấy cam kết bù"));
    }

    /** Takes the place of one that is still open. */
    void propose(Session from, Session to, int minutes, String note) {
        if (minutes > missing(from.id())) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_MISSING", "Buổi này không thiếu nhiều phút như vậy", Map.of("missing", missing(from.id())));
        }
        if (!to.tutorId().equals(from.tutorId()) || !to.learnerId().equals(from.learnerId()) || !to.startAt().isAfter(from.startAt())
                || !List.of("SCHEDULED", "IN_PROGRESS").contains(to.status())) {
            throw bad("WRONG_SESSION", "Chỉ bù vào một buổi sau đó, chưa học xong, với cùng học viên");
        }
        jdbc.sql("UPDATE minute_promises SET status = 'WITHDRAWN' WHERE from_session = ? AND status IN ('PROPOSED', 'AGREED')").param(from.id()).update();
        jdbc.sql("INSERT INTO minute_promises (id, from_session, to_session, minutes, note) VALUES (?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), from.id(), to.id(), minutes, note).update();
    }

    void answer(Promise p, boolean accept, String note) {
        int changed = jdbc.sql("UPDATE minute_promises SET status = ?, answered_at = app_now(), answer_note = ? WHERE id = ? AND status = 'PROPOSED'")
                .params(accept ? "AGREED" : "DECLINED", note, p.id()).update();
        if (changed == 0) throw stale();
    }

    /**
     * The learner says the minutes were taught. The later session must have been longer than 120 by that much, and no minute of it counts
     * for two promises. The row lock of both sessions is held, so a case about the first one cannot refund the same minutes meanwhile.
     */
    void done(Promise p, int minutes) {
        List<Report> later = of(p.toSession());
        int extra = later.isEmpty() ? 0 : later.getFirst().minutes() - FULL - madeUp("to_session", p.toSession());
        if (minutes > p.minutes() || minutes > extra) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_TAUGHT", "Buổi sau không dạy thêm đủ số phút này", Map.of("extra", Math.max(0, extra)));
        }
        int changed = jdbc.sql("UPDATE minute_promises SET status = 'DONE', done_minutes = ?, done_at = app_now() WHERE id = ? AND status = 'AGREED'")
                .params(minutes, p.id()).update();
        if (changed == 0) throw stale();
    }

    /** The money for them goes back, so they can no longer be made up. */
    public void refunded(UUID session) {
        jdbc.sql("UPDATE minute_promises SET status = 'REFUNDED' WHERE from_session = ? AND status IN ('PROPOSED', 'AGREED')").param(session).update();
    }

    private static ApiException stale() { return new ApiException(HttpStatus.CONFLICT, "PROMISE_CHANGED", "Cam kết bù này đã thay đổi, hãy tải lại trang"); }

    private static ApiException bad(String code, String message) { return new ApiException(HttpStatus.BAD_REQUEST, code, message); }

    private static LocalDate day(OffsetDateTime t) { return t.atZoneSameInstant(Schedule.ZONE).toLocalDate(); }

    private static boolean far(OffsetDateTime said, OffsetDateTime seen) { return seen == null || Duration.between(said, seen).abs().compareTo(CLOSE) > 0; }

    private static String text(String s) { return s == null || s.isBlank() ? null : s.strip(); }
}
