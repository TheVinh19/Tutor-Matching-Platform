package vn.giasu.booking.holds;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.cases.Cases;
import vn.giasu.booking.deadlines.Checks.Reason;
import vn.giasu.booking.deadlines.Checks;
import vn.giasu.booking.deadlines.Deadlines;
import vn.giasu.booking.makeup.Incidents.Incident;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.booking.plans.Plans;

/**
 * Time-based transitions: expired holds free their slots; taught sessions not confirmed or disputed in 24h are accepted (P04);
 * absence reports and cancel reports run out; slot change requests expire; reminders before sessions and before a period ends.
 * Each transition records its deadline, not the moment the job ran, so a late run (or the demo clock jumping ahead) keeps the times.
 * HoldSchedule runs them from its own bean, so each call goes through the transaction proxy.
 */
@Component
public class HoldJobs {
    record At(UUID id, UUID planId, OffsetDateTime at) {}
    record Parties(UUID planId, UUID learnerId, UUID tutorId) {}
    record Due(UUID id, UUID tutorId, UUID learnerId, OffsetDateTime startAt, String mode, String ward) {}

    private static final String NO_CASE = " AND NOT EXISTS (SELECT 1 FROM cases c WHERE c.session_id = s.id AND c.status <> 'DECIDED')";

    private static final String NO_CHECK = " AND NOT EXISTS (SELECT 1 FROM session_checks k WHERE k.session_id = s.id AND k.closed_at IS NULL)";

    /** Both said they are present at the time the lesson has now, and the tutor did not press "start". */
    static final String NOT_STARTED = """
            status = 'SCHEDULED' AND (SELECT count(*) FROM session_attendance a
                WHERE a.session_id = sessions.id AND a.kind = 'PRESENT' AND a.slot_start = sessions.start_at) = 2""";

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Notifier notifier;
    private final Incidents incidents;
    private final Cases cases;
    private final MoneyOutcomes money;
    private final Deadlines deadlines;
    private final Checks checks;

    HoldJobs(JdbcClient jdbc, Plans plans, Notifier notifier, Incidents incidents, Cases cases, MoneyOutcomes money, Deadlines deadlines, Checks checks) {
        this.deadlines = deadlines;
        this.checks = checks;
        this.incidents = incidents;
        this.cases = cases;
        this.money = money;
        this.jdbc = jdbc;
        this.plans = plans;
        this.notifier = notifier;
    }

    /** Own transaction so callers can free expired slots before taking new ones. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int releaseExpired() {
        return jdbc.sql("""
                WITH expired AS (
                    UPDATE plans SET status = 'EXPIRED', closed_at = hold_expires_at, updated_at = app_now()
                    WHERE status = 'PROPOSED' AND hold_expires_at + interval '2 minutes' <= app_now() RETURNING id)
                UPDATE sessions SET status = 'RELEASED', updated_at = app_now()
                WHERE status = 'HELD' AND plan_id IN (SELECT id FROM expired)""").update();
    }

    /** P04: only a session the tutor started and reported is accepted by itself; without that an admin looks at it. Nothing moves during a case or a check. */
    @Transactional
    public int autoConfirm() {
        int confirmed = 0;
        for (At d : due("status = 'COMPLETED_PENDING_CONFIRM' AND confirm_deadline <= app_now()" + NO_CHECK, "confirm_deadline")) {
            Session s = plans.session(d.id(), false);
            if (s.startedAt() == null) {
                checks.open(s, Reason.ODD_TIME, d.at());
                continue;
            }
            if (s.reportDue()) {
                checks.open(s, Reason.NO_REPORT, d.at());
                continue;
            }
            jdbc.sql("UPDATE sessions SET status = 'CONFIRMED', confirmed_at = confirm_deadline, auto_confirmed = true, updated_at = app_now() WHERE id = ?")
                    .param(d.id()).update();
            money.session(d.id(), d.at());
            plans.closeIfDone(d.planId());
            confirmed++;
        }
        return confirmed;
    }

    /** P11: no objection within 24h of the tutor's absence report: the learner chooses between the penalty and losing the session. */
    @Transactional
    public int confirmAbsences() {
        int confirmed = 0;
        for (At d : due("status = 'LEARNER_ABSENT_PENDING' AND absent_deadline <= app_now()" + NO_CHECK, "absent_deadline")) {
            Session s = plans.session(d.id(), false);
            if (incidents.open(d.id()).orElseThrow().contactedAt() == null) {
                checks.open(s, Reason.NO_CONTACT_LOG, d.at());
                continue;
            }
            incidents.absenceStands(s, d.at());
            plans.closeIfDone(d.planId());
            confirmed++;
        }
        return confirmed;
    }

    /** Deadlines nobody was told about, from before they waited for a notice: asked for once, and they start over. */
    @Transactional
    public int askAgain() {
        List<Deadlines.Waiting> waiting = deadlines.neverAsked();
        for (Deadlines.Waiting w : waiting) {
            Session s = plans.session(w.sessionId(), true);
            if (w.caseId() != null) {
                deadlines.evidence(w.caseId(), s.id(), s.tutorId(), jdbc.sql("SELECT kind FROM cases WHERE id = ?").param(w.caseId()).query(String.class).single());
            } else if ("LEARNER_ABSENT_PENDING".equals(s.status())) {
                deadlines.absent(s, s.absentNote());
            } else if ("COMPLETED_PENDING_CONFIRM".equals(s.status())) {
                deadlines.confirm(s);
            }
        }
        return waiting.size();
    }

    /** The tutor's cancel report with no new time by its deadline cancels the session, refunded in full. */
    @Transactional
    public int cancelExpiredReports() {
        List<At> due = due("status = 'CANCEL_REPORTED' AND cancel_deadline <= app_now()", "cancel_deadline");
        for (At d : due) {
            Session s = plans.session(d.id(), false);
            incidents.cancel(s, s.cancelledBy(), "không xếp được lịch mới.", d.at());
        }
        return due.size();
    }

    /**
     * No makeup by the pick deadline. The learner never offered a time: the learner's loss. The tutor left an offer unanswered for a
     * day: the tutor's, refunded. Anything else is for an admin to judge.
     */
    @Transactional
    public int expirePicks() {
        List<Incident> due = incidents.unpicked();
        for (Incident i : due) {
            Session s = plans.session(i.sessionId(), true);
            if (!"MAKEUP_PENDING".equals(s.status()) || plans.underReview(s.id())) continue; // picked while we waited for the row
            boolean unanswered = s.offerFrom() != null && i.offeredAt() != null
                    && !i.offeredAt().isAfter(i.pickDeadline().minus(Schedule.LAST_CHANCE));
            if (i.offeredAt() == null) {
                incidents.forfeit(s, "quá hạn chọn lịch học bù.", i.pickDeadline());
            } else if (unanswered) {
                incidents.cancel(s, s.tutorId(), "gia sư không trả lời lịch học bù.", i.pickDeadline());
            } else {
                cases.open(s, "MAKEUP", "Hết hạn mà chưa xếp được lịch học bù, chưa rõ do bên nào.", s.learnerId());
                jdbc.sql("UPDATE sessions SET status = 'DISPUTED', updated_at = app_now() WHERE id = ?").param(s.id()).update();
                plans.closeIfDone(s.planId());
            }
        }
        return due.size();
    }

    /** Periods whose last day passed with a makeup still to arrange (P07). */
    @Transactional
    public int endPeriods() {
        List<UUID> ended = jdbc.sql("""
                SELECT id FROM plans p WHERE status = 'CONFIRMED' AND end_date < :today
                  AND EXISTS (SELECT 1 FROM sessions s WHERE s.plan_id = p.id AND s.status IN ('MAKEUP_PENDING', 'LOCKED'))""")
                .param("today", Schedule.today()).query(UUID.class).list();
        ended.forEach(plans::closeIfDone);
        return ended.size();
    }

    @Transactional
    public int publishMoneyOutcomes() { return money.publishMissing(); }

    private List<At> due(String where, String at) {
        return jdbc.sql("SELECT id, plan_id, " + at + " AS at FROM sessions s WHERE " + where + NO_CASE + " ORDER BY " + at + ", id FOR UPDATE")
                .query(At.class).list();
    }

    /** Weekly slot changes nobody answered, or nobody paid the difference of, expire; the old schedule stays (P12). Own transaction, see releaseExpired. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int expireSlotChanges() {
        List<Parties> unpaid = jdbc.sql("""
                UPDATE slot_changes c SET status = 'EXPIRED', decided_at = expires_at FROM plans p
                WHERE p.id = c.plan_id AND c.status = 'AWAITING_PAYMENT' AND c.expires_at <= app_now() RETURNING p.id AS plan_id, p.learner_id, p.tutor_id""")
                .query(Parties.class).list();
        // A period has one open change, so times still held in it belong to the one that ended. After the update: that one waits for a payment being applied.
        for (Parties u : unpaid) {
            jdbc.sql("DELETE FROM sessions WHERE status = 'CHANGE_HELD' AND plan_id = ?").param(u.planId()).update();
            for (UUID party : List.of(u.learnerId(), u.tutorId())) {
                notifier.send(party, "SLOT_CHANGE_EXPIRED", "Không đổi lịch học", "Quá hạn đóng phần chênh, lịch cũ giữ nguyên.", "PLAN", u.planId());
            }
        }
        return unpaid.size()
                + jdbc.sql("UPDATE slot_changes SET status = 'EXPIRED', decided_at = expires_at WHERE status = 'PENDING' AND expires_at <= app_now()").update();
    }

    /** The tutor did not answer: the old place stays. Own transaction, see releaseExpired. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int expirePlaceChanges() {
        List<Parties> expired = jdbc.sql("""
                UPDATE place_changes c SET status = 'EXPIRED', decided_at = expires_at FROM plans p
                WHERE p.id = c.plan_id AND c.status = 'PENDING' AND c.expires_at <= app_now() RETURNING p.id AS plan_id, p.learner_id, p.tutor_id""")
                .query(Parties.class).list();
        for (Parties u : expired) {
            notifier.send(u.learnerId(), "PLACE_CHANGE_EXPIRED", "Chưa đổi địa điểm học", "Gia sư chưa trả lời kịp nên các buổi vẫn học ở nơi cũ.", "PLAN", u.planId());
        }
        return expired.size();
    }

    /** Reminders 60 and 30 minutes before a scheduled session, to both parties, once each. */
    @Transactional
    public int remindSessions() {
        return remind("reminded_60_at", "30 minutes", "60 minutes", "60") + remind("reminded_30_at", "0 minutes", "30 minutes", "30");
    }

    private int remind(String column, String after, String upTo, String label) {
        List<Due> due = jdbc.sql("UPDATE sessions SET " + column + " = app_now() WHERE status = 'SCHEDULED' AND " + column + " IS NULL"
                        + " AND start_at > app_now() + interval '" + after + "' AND start_at <= app_now() + interval '" + upTo + "'"
                        + " RETURNING id, tutor_id, learner_id, start_at, coalesce(mode, (SELECT p.mode FROM plans p WHERE p.id = plan_id)) AS mode, (SELECT ward FROM study_places p WHERE p.id = sessions.place_id) AS ward")
                .query(Due.class).list();
        for (Due d : due) {
            // Only the ward: the whole address is on the lesson's page, which checks who is reading.
            String body = "Buổi học bắt đầu lúc " + Schedule.text(d.startAt())
                    + ("ONLINE".equals(d.mode()) ? ", học trực tuyến. Mở buổi học để vào lớp."
                    : ", học trực tiếp" + (d.ward() == null ? "" : " tại " + d.ward()) + ". Mở buổi học để xem địa chỉ.");
            notifier.send(d.learnerId(), "SESSION_REMINDER", "Còn " + label + " phút tới buổi học", body, "SESSION", d.id());
            notifier.send(d.tutorId(), "SESSION_REMINDER", "Còn " + label + " phút tới buổi học", body, "SESSION", d.id());
        }
        return due.size();
    }

    /**
     * The tutor forgot a button, once for each time of a lesson: "start" when both are present 10 minutes into it, "end" 15 minutes after
     * it was over. Only a reminder, the tutor still presses it.
     */
    @Transactional
    public int nudgeTutors() {
        List<Due> start = nudge("start_nudged_for", NOT_STARTED + " AND start_at + interval '10 minutes' <= app_now()");
        for (Due d : start) {
            notifier.send(d.tutorId(), "SESSION_NOT_STARTED", "Bạn chưa bấm bắt đầu buổi học",
                    "Cả hai bên đã báo có mặt cho buổi " + Schedule.text(d.startAt()) + ". Mở buổi học để bấm bắt đầu, hoặc nộp báo cáo muộn khi đã hết giờ.", "SESSION", d.id());
        }
        List<Due> end = nudge("end_nudged_for", "status = 'IN_PROGRESS' AND end_at + interval '15 minutes' <= app_now()");
        for (Due d : end) {
            notifier.send(d.tutorId(), "SESSION_NOT_ENDED", "Bạn chưa kết thúc buổi học",
                    "Buổi " + Schedule.text(d.startAt()) + " đã hết giờ. Hãy bấm kết thúc và nộp báo cáo để học viên xác nhận.", "SESSION", d.id());
        }
        return start.size() + end.size();
    }

    private List<Due> nudge(String column, String where) {
        return jdbc.sql("UPDATE sessions SET " + column + " = start_at WHERE " + where + " AND " + column + " IS DISTINCT FROM start_at"
                + " RETURNING id, tutor_id, learner_id, start_at, mode, CAST(NULL AS varchar) AS ward").query(Due.class).list();
    }

    /** P12: remind the learner 14 days before a confirmed period ends, unless a renewal is already on its way. */
    @Transactional
    public int remindRenewals() {
        List<UUID[]> due = jdbc.sql("""
                UPDATE plans p SET renewal_reminded_at = app_now()
                WHERE p.status = 'CONFIRMED' AND p.renewal_reminded_at IS NULL AND p.end_date <= :limit
                  AND NOT EXISTS (SELECT 1 FROM plans r WHERE r.renewed_from = p.id AND r.status IN ('REQUESTED', 'PROPOSED', 'CONFIRMED'))
                RETURNING p.id, p.learner_id""")
                .param("limit", Schedule.today().plusDays(Schedule.RENEWAL_REMINDER_DAYS))
                .query((rs, n) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)}).list();
        for (UUID[] d : due) {
            notifier.send(d[1], "PLAN_RENEWAL_REMINDER", "Kỳ học sắp kết thúc", "Gia hạn để giữ việc học với gia sư.", "PLAN", d[0]);
        }
        return due.size();
    }
}
