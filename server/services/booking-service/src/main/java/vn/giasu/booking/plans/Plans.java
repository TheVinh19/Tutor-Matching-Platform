package vn.giasu.booking.plans;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Repository;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.common.web.ApiException;

/** Plan + session reads, ownership checks and plan completion; shared by plan, session and job code. */
@Repository
public class Plans {
    /** reviewsOpen: a closed period takes a review of its tutor, unless a whole lesson was given back (P07) or it was a test (P13). */
    public record Plan(UUID id, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String mode, String note,
                       String status, String paymentStatus, String rejectReason, LocalDate startDate, LocalDate endDate,
                       OffsetDateTime holdExpiresAt, String meetLink, OffsetDateTime createdAt, OffsetDateTime proposedAt,
                       OffsetDateTime confirmedAt, OffsetDateTime closedAt, Integer sessionsPerWeek, Integer weeks,
                       UUID renewedFrom, OffsetDateTime renewalQualifiedAt, UUID placeId, boolean reviewsOpen) {}

    /** One weekly grid cell (weekday + start of a 120-minute session). */
    public record Cell(int dayOfWeek, LocalTime startTime) {}

    /**
     * checking: an admin has to look at it before it is accepted (session_checks). reportedMinutes: by the tutor's last report. reportDue: taught,
     * and the tutor still has to report it. refundMinutes: with PARTIAL_REFUND, what was missing.
     */
    public record Session(UUID id, UUID planId, UUID tutorId, UUID learnerId, OffsetDateTime startAt, OffsetDateTime endAt,
                          String status, String meetLink, String cancelReason, UUID cancelledBy, OffsetDateTime cancelledAt,
                          OffsetDateTime completedAt, OffsetDateTime confirmDeadline, OffsetDateTime confirmedAt,
                          boolean autoConfirmed, String disputeReason, LocalDate offerFrom, LocalDate offerTo,
                          OffsetDateTime startedAt, Integer lateMinutes, String earlyEndBy, String earlyEndNote,
                          String absentNote, OffsetDateTime absentDeadline, OffsetDateTime cancelDeadline, Long price, String mode, UUID placeId, boolean checking,
                          Integer reportedMinutes, boolean reportDue, Integer refundMinutes) {}

    /** One session that was moved to a new time on its own: where it was before. A weekly slot change is not in here. */
    public record Move(UUID sessionId, OffsetDateTime fromStart, OffsetDateTime movedAt) {}

    public static final String PLAN_SELECT = """
            SELECT id, learner_id, tutor_id, subject_code, level_code, mode, note, status, payment_status, reject_reason,
                   start_date, end_date, hold_expires_at, meet_link, created_at, proposed_at, confirmed_at, closed_at,
                   sessions_per_week, weeks, renewed_from, renewal_qualified_at, place_id, NOT (review_closed OR is_test) AS reviews_open FROM plans""";
    public static final String SESSION_SELECT = """
            SELECT id, plan_id, tutor_id, learner_id, start_at, end_at, status, meet_link, cancel_reason, cancelled_by, cancelled_at,
                   completed_at, confirm_deadline, confirmed_at, auto_confirmed, dispute_reason, offer_from, offer_to,
                   started_at, late_minutes, early_end_by, early_end_note, absent_note, absent_deadline, cancel_deadline, price, place_id,
                   EXISTS (SELECT 1 FROM session_checks k WHERE k.session_id = sessions.id AND k.closed_at IS NULL) AS checking,
                   (SELECT r.minutes FROM session_reports r WHERE r.session_id = sessions.id ORDER BY r.version DESC LIMIT 1) AS reported_minutes,
                   status = 'COMPLETED_PENDING_CONFIRM' AND report_required AND NOT EXISTS (SELECT 1 FROM session_reports r WHERE r.session_id = sessions.id) AS report_due,
                   refund_minutes,
                   coalesce(mode, (SELECT p.mode FROM plans p WHERE p.id = plan_id)) AS mode FROM sessions""";

    private final JdbcClient jdbc;
    private final Notifier notifier;

    public Plans(JdbcClient jdbc, Notifier notifier) {
        this.jdbc = jdbc;
        this.notifier = notifier;
    }

    public Plan get(UUID id) {
        return jdbc.sql(PLAN_SELECT + " WHERE id = ?").param(id).query(Plan.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy kế hoạch"));
    }

    /** Locks the row so concurrent confirm/cancel/propose on one plan serialize. */
    public Plan getForUpdate(UUID id) {
        return jdbc.sql(PLAN_SELECT + " WHERE id = ? FOR UPDATE").param(id).query(Plan.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy kế hoạch"));
    }

    /** The period with every period before and after it by renewal, oldest first. A renewal that was refused is in the list too. */
    List<Plan> chain(UUID id) {
        return jdbc.sql(PLAN_SELECT + """
                 WHERE id IN (
                    WITH RECURSIVE chain AS (
                        SELECT id, renewed_from FROM plans WHERE id = ?
                        UNION
                        SELECT p.id, p.renewed_from FROM plans p JOIN chain c ON p.id = c.renewed_from OR p.renewed_from = c.id)
                    SELECT id FROM chain)
                ORDER BY renewed_from IS NOT NULL, created_at, id""").param(id).query(Plan.class).list();
    }

    /** The picture of the learner when the request was sent; null when there was none or it is not known. */
    UUID learnerAvatarId(UUID planId) {
        return jdbc.sql("SELECT learner_avatar_id FROM plans WHERE id = ?").param(planId).query((rs, n) -> Optional.ofNullable(rs.getObject(1, UUID.class))).single().orElse(null);
    }

    public List<Cell> preferredSlots(UUID planId) {
        return jdbc.sql("SELECT day_of_week, start_time FROM plan_preferred_slots WHERE plan_id = ? ORDER BY day_of_week, start_time")
                .param(planId).query(Cell.class).list();
    }

    public List<Session> sessionsOf(UUID planId) {
        return jdbc.sql(SESSION_SELECT + " WHERE plan_id = ? AND status NOT IN ('RELEASED', 'CHANGE_HELD') ORDER BY start_at").param(planId).query(Session.class).list();
    }

    /** Oldest first; a session moved twice is in here twice. */
    public List<Move> movesOf(UUID planId) { return moves("plan_id", planId); }

    /** The same over every plan of one person, for the calendar. */
    public List<Move> movesOf(UUID person, boolean tutor) { return moves(tutor ? "tutor_id" : "learner_id", person); }

    private List<Move> moves(String column, UUID id) {
        return jdbc.sql("SELECT session_id, slot_start AS from_start, closed_at AS moved_at FROM session_incidents WHERE " + column
                + " = ? AND result = 'RESCHEDULED' ORDER BY closed_at, created_at").param(id).query(Move.class).list();
    }

    /** A lesson of a period; the hour of a trial is not one. */
    public Session session(UUID id, boolean forUpdate) {
        return jdbc.sql(SESSION_SELECT + " WHERE id = ? AND plan_id IS NOT NULL" + (forUpdate ? " FOR UPDATE" : "")).param(id).query(Session.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Không tìm thấy buổi học"));
    }

    public static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    public static boolean isAdmin(Jwt jwt) { return "ADMIN".equals(jwt.getClaimAsString("role")); }

    /** Read access: the two parties, or an admin (support scope). */
    public static void requireParticipantOrAdmin(Jwt jwt, UUID learnerId, UUID tutorId) {
        UUID me = caller(jwt);
        if (!isAdmin(jwt) && !me.equals(learnerId) && !me.equals(tutorId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền với kế hoạch/buổi học này");
        }
    }

    public static void require(boolean condition, String code, String message) {
        if (!condition) throw new ApiException(HttpStatus.FORBIDDEN, code, message);
    }

    public static void requireStatus(boolean condition, String message) {
        if (!condition) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", message);
    }

    /** Sessions that are settled for closing the period: taught and accepted, learner absent, cancelled, or never booked. */
    static final Set<String> DONE = Set.of("CONFIRMED", "LEARNER_ABSENT", "FORFEITED", "FAILED_TUTOR", "CANCELLED", "RELEASED", "PARTIAL_REFUND");
    /** Open obligations: wait for the case module (P07); the period cannot close normally while one is open. */
    static final Set<String> OPEN = Set.of("DISPUTED", "TUTOR_ABSENT_REPORTED");
    /** Waiting for a makeup or for the penalty: an obligation only once the period's last day is over. */
    static final Set<String> MAKEUP = Set.of("MAKEUP_PENDING", "LOCKED");
    static final Set<String> CLOSED = Set.of("HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN");
    /** Paid for, now or before: a period of a course, and the two parties may reach each other (KN01). */
    static final Set<String> AGREED = Set.of("CONFIRMED", "HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN", "HET_KY_CON_NGHIA_VU");

    /** A case about the session is undecided (opened, or appealed): its money and its clocks wait. */
    public boolean underReview(UUID sessionId) {
        return jdbc.sql("SELECT count(*) FROM cases WHERE session_id = ? AND status <> 'DECIDED'").param(sessionId).query(Long.class).single() > 0;
    }

    /** Something other than a makeup is still open; a makeup alone does not stop a renewal. */
    boolean disputed(UUID planId, List<Session> sessions) {
        return sessions.stream().anyMatch(s -> OPEN.contains(s.status()) || s.checking() && DONE.contains(s.status()))
                || jdbc.sql("SELECT count(*) FROM cases WHERE plan_id = ? AND status <> 'DECIDED'").param(planId).query(Long.class).single() > 0;
    }

    /**
     * Closes the period once no session is still to happen (P07): HOAN_TAT_NGHIA_VU, or KET_THUC_CO_HOAN_MOT_PHAN when a session
     * was refunded (cancelled by anyone but the learner, or failed by the tutor), or HET_KY_CON_NGHIA_VU while a dispute is open or,
     * after the last day, a makeup. A period already closed is judged again when a decision about one of its sessions changes.
     * Locks the plan row so two session updates committing together cannot both miss the last step.
     */
    public void closeIfDone(UUID planId) {
        Plan plan = getForUpdate(planId);
        boolean wasClosed = CLOSED.contains(plan.status());
        if (!wasClosed && !"CONFIRMED".equals(plan.status()) && !"HET_KY_CON_NGHIA_VU".equals(plan.status())) return;
        List<Session> sessions = sessionsOf(planId);
        boolean disputed = disputed(planId, sessions);
        boolean makeup = sessions.stream().anyMatch(s -> MAKEUP.contains(s.status()));
        boolean running = sessions.stream().anyMatch(s -> !DONE.contains(s.status()) && !OPEN.contains(s.status()) && !MAKEUP.contains(s.status()));
        if (sessions.isEmpty() || running && !wasClosed || disputed && wasClosed) return;
        if (makeup && !disputed && !wasClosed && plan.endDate() != null && !Schedule.today().isAfter(plan.endDate())) return;
        boolean givenBack = sessions.stream().anyMatch(s -> "FAILED_TUTOR".equals(s.status()) || "CANCELLED".equals(s.status()) && !plan.learnerId().equals(s.cancelledBy()));
        String next;
        if (disputed || makeup || running) {
            next = "HET_KY_CON_NGHIA_VU";
        } else if (givenBack || sessions.stream().anyMatch(s -> "PARTIAL_REFUND".equals(s.status()))) {
            next = "KET_THUC_CO_HOAN_MOT_PHAN";
        } else {
            next = "HOAN_TAT_NGHIA_VU";
        }
        if (plan.renewedFrom() != null) qualifyRenewal(plan.renewedFrom());
        jdbc.sql("UPDATE plans SET review_closed = :closed WHERE id = :id AND review_closed <> :closed").param("closed", givenBack).param("id", planId).update();
        if (next.equals(plan.status())) return;
        boolean closed = CLOSED.contains(next);
        jdbc.sql("UPDATE plans SET status = ?, closed_at = CASE WHEN ? THEN coalesce(closed_at, app_now()) ELSE closed_at END, updated_at = app_now() WHERE id = ?")
                .params(next, closed, planId).update();
        if ("HOAN_TAT_NGHIA_VU".equals(next)) {
            qualifyRenewal(planId);
        } else {
            jdbc.sql("UPDATE plans SET renewal_qualified_at = NULL, updated_at = app_now() WHERE renewed_from = ? AND renewal_qualified_at IS NOT NULL").param(planId).update();
        }
        if (plan.closedAt() != null) return; // told once
        if (closed) {
            notifier.send(plan.learnerId(), "PLAN_COMPLETED", "Kỳ học đã kết thúc",
                    givenBack ? "Kỳ học có buổi đã hoàn tiền toàn bộ." : "Bạn có 14 ngày để gửi nhận xét về gia sư.", "PLAN", planId);
            notifier.send(plan.tutorId(), "PLAN_COMPLETED", "Kỳ học đã kết thúc",
                    "HOAN_TAT_NGHIA_VU".equals(next) ? "Kỳ học đã hoàn tất nghĩa vụ." : "Kỳ học kết thúc, có phần hoàn tiền buổi đã hủy.", "PLAN", planId);
        } else {
            notifier.send(plan.learnerId(), "PLAN_OPEN_OBLIGATION", "Kỳ học còn nghĩa vụ chưa xử lý",
                    disputed ? "Hết lịch học nhưng còn buổi đang phản đối/báo vắng." : "Hết kỳ nhưng còn buổi chưa xếp bù.", "PLAN", planId);
        }
    }

    /** Of plan n: a lesson that was not refunded in full. */
    private static final String SOMETHING_KEPT = """
            EXISTS (SELECT 1 FROM sessions s WHERE s.plan_id = n.id AND s.status <> 'FAILED_TUTOR'
                    AND NOT (s.status = 'CANCELLED' AND s.cancelled_by IS DISTINCT FROM n.learner_id))""";

    /**
     * Renewal counts (+50 EXP input) once the old period is HOAN_TAT_NGHIA_VU and the new one is paid; idempotent.
     * It no longer does when every lesson of the new one was given back to the learner (K27); a part of them changes nothing.
     */
    public void qualifyRenewal(UUID oldPlanId) {
        jdbc.sql("UPDATE plans n SET renewal_qualified_at = NULL, updated_at = app_now() WHERE n.renewed_from = ? AND n.renewal_qualified_at IS NOT NULL AND NOT " + SOMETHING_KEPT)
                .param(oldPlanId).update();
        jdbc.sql("""
                UPDATE plans n SET renewal_qualified_at = app_now(), updated_at = app_now() FROM plans o
                WHERE n.renewed_from = o.id AND o.id = ? AND o.status = 'HOAN_TAT_NGHIA_VU' AND n.renewal_qualified_at IS NULL
                  AND n.status IN ('CONFIRMED', 'HOAN_TAT_NGHIA_VU', 'KET_THUC_CO_HOAN_MOT_PHAN', 'HET_KY_CON_NGHIA_VU')""" + " AND " + SOMETHING_KEPT)
                .param(oldPlanId).update();
    }
}
