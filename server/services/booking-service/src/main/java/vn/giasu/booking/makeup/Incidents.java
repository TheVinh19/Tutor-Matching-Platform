package vn.giasu.booking.makeup;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.money.MoneyOutcomes.Penalty;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * Sessions called off or missed (TASK 6.6.1): one incident per occurrence, with its penalty, its deadlines and its reminders.
 * The learner's early cancel waits for a makeup (MAKEUP_PENDING); a late one, the third one or an absence locks the session until
 * the learner pays the penalty or gives the session up (FORFEITED, paid to the tutor). Callers hold the session row lock.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Incidents {
    public record Incident(UUID id, UUID sessionId, UUID planId, UUID learnerId, UUID tutorId, String kind, String reason, OffsetDateTime slotStart,
                           OffsetDateTime createdAt, String penalty, OffsetDateTime penaltyDeadline, OffsetDateTime pickDeadline,
                           LocalDate makeupUntil, OffsetDateTime offeredAt, OffsetDateTime declinedAt, OffsetDateTime pausedAt, String result,
                           OffsetDateTime closedAt) {}
    /** What calling the session off now would mean. */
    public record CancelPreview(String kind, long freeCancelsLeft, OffsetDateTime pickDeadline, LocalDate makeupUntil) {}
    /** PenaltyPaid from payment-service, only for money that arrived in time. */
    public record PenaltyPaid(UUID penaltyId, UUID sessionId, OffsetDateTime paidAt, UUID chargeId) {}
    private record Limits(OffsetDateTime pickDeadline, LocalDate makeupUntil) {}
    private record Reminder(UUID incidentId, String kind) {}

    private static final String SELECT = """
            SELECT id, session_id, plan_id, learner_id, tutor_id, kind, reason, slot_start, created_at, penalty, penalty_deadline, pick_deadline,
                   makeup_until, offered_at, declined_at, paused_at, result, closed_at FROM session_incidents""";
    private static final LocalTime LAST_START = Schedule.DAY_END.minus(Schedule.SESSION_LENGTH);

    private final JdbcClient jdbc;
    private final Plans plans;
    private final MoneyOutcomes money;
    private final Notifier notifier;

    Incidents(JdbcClient jdbc, Plans plans, MoneyOutcomes money, Notifier notifier) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.money = money;
        this.notifier = notifier;
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public Optional<Incident> open(UUID sessionId) {
        return jdbc.sql(SELECT + " WHERE session_id = ? AND result IS NULL").param(sessionId).query(Incident.class).optional();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public Optional<Incident> latest(UUID sessionId) {
        return jdbc.sql(SELECT + " WHERE session_id = ? ORDER BY created_at DESC LIMIT 1").param(sessionId).query(Incident.class).optional();
    }

    /** Half the session price, rounded to the dong. */
    public static Long penaltyOf(Session s) { return s.price() == null ? null : (s.price() + 1) / 2; }

    @Transactional(propagation = Propagation.SUPPORTS)
    public CancelPreview preview(Session s) {
        OffsetDateTime now = AppTime.now();
        Limits limits = limits(s.planId(), now);
        return new CancelPreview(cancelKind(s, now), Math.max(0, Schedule.FREE_CANCELS - learnerCancels(s.id())), limits.pickDeadline(),
                limits.makeupUntil());
    }

    /** Nothing about a session moves while a case about it is undecided. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public void requireNoCase(UUID sessionId) {
        if (plans.underReview(sessionId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CASE_OPEN", "Buổi đang có vụ việc chờ kết luận");
        }
    }

    // ---- what happened

    /** expected: the kind the page showed; if 12 hours passed meanwhile the learner is asked again. */
    public void learnerCancels(Session s, String reason, String expected) {
        requireNoCase(s.id());
        OffsetDateTime now = AppTime.now();
        if (!now.isBefore(s.startAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_STARTED", "Đã tới giờ học nên không hủy được buổi này");
        }
        String kind = cancelKind(s, now);
        if (expected != null && !expected.equals(kind)) {
            throw new ApiException(HttpStatus.CONFLICT, "CANCEL_KIND_CHANGED", "Điều kiện hủy buổi đã thay đổi, hãy xem lại trước khi xác nhận");
        }
        jdbc.sql("UPDATE sessions SET cancel_reason = ?, cancelled_by = ?, cancelled_at = app_now(), cancel_deadline = NULL WHERE id = ?")
                .params(reason, s.learnerId(), s.id()).update();
        Incident i = create(s, kind, reason, now);
        if ("LEARNER_EARLY".equals(kind)) {
            status(s.id(), "MAKEUP_PENDING");
            remindToPick(i.id(), now, i.pickDeadline());
            notifier.send(s.learnerId(), "MAKEUP_NEEDED", "Chọn lịch học bù", "Buổi " + local(s.startAt())
                    + " sẽ được xếp bù, không hoàn tiền. Hãy chọn lịch trước " + local(i.pickDeadline()) + ".", "SESSION", s.id());
            notifier.send(s.tutorId(), "SESSION_CANCEL_REPORTED", "Học viên báo hủy buổi học",
                    "Buổi " + local(s.startAt()) + " cần xếp bù: " + reason, "SESSION", s.id());
        } else {
            lock(s, i, now, now.plusDays(Schedule.PENALTY_DAYS));
        }
    }

    /** The tutor's report keeps the slot until the deadline; with no new time the session is cancelled and refunded (P06, P12). */
    public void tutorCancels(Session s, String reason) {
        requireNoCase(s.id());
        OffsetDateTime now = AppTime.now();
        OffsetDateTime deadline = now.plus(Schedule.CANCEL_REPORT_WINDOW);
        if (s.startAt().isAfter(now) && s.startAt().isBefore(deadline)) deadline = s.startAt();
        Incident i = create(s, "TUTOR_CANCEL", reason, now);
        jdbc.sql("UPDATE session_incidents SET pick_deadline = ? WHERE id = ?").params(deadline, i.id()).update();
        jdbc.sql("""
                UPDATE sessions SET status = 'CANCEL_REPORTED', cancel_reason = ?, cancelled_by = ?, cancelled_at = app_now(), cancel_deadline = ?,
                    updated_at = app_now() WHERE id = ?""").params(reason, s.tutorId(), deadline, s.id()).update();
        notifier.send(s.learnerId(), "SESSION_CANCEL_REPORTED", "Báo bận/hủy buổi học", "Buổi " + local(s.startAt()) + ": " + reason, "SESSION", s.id());
    }

    /** The tutor reported an absence: the seven days start now, the choice comes once the learner agrees or does not object. */
    public void absenceReported(Session s, String reason) {
        OffsetDateTime now = AppTime.now();
        Incident i = create(s, "LEARNER_ABSENT", reason, now);
        jdbc.sql("UPDATE session_incidents SET penalty_deadline = ? WHERE id = ?").params(now.plusDays(Schedule.PENALTY_DAYS), i.id()).update();
        money.session(s.id(), now);
    }

    /** Agreed, not objected to within 24 hours, or confirmed by a case: now the learner chooses between the penalty and the session. */
    public void absenceStands(Session s, OffsetDateTime at) {
        Incident i = afterPause(open(s.id()).orElseThrow(), at);
        lock(s, i, at, i.penaltyDeadline());
        // P18: the system only proposes the no-show, an admin decides; paying the penalty does not remove it.
        jdbc.sql("""
                INSERT INTO strike_proposals (learner_id, kind, session_id, incident_id, reason)
                SELECT ?, 'NO_SHOW', ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM strike_proposals WHERE incident_id = ?)""")
                .params(s.learnerId(), s.id(), i.id(), "Vắng buổi " + local(i.slotStart()) + ", gia sư báo: " + i.reason(), i.id()).update();
    }

    private void lock(Session s, Incident i, OffsetDateTime at, OffsetDateTime deadline) {
        jdbc.sql("UPDATE session_incidents SET penalty = 'DUE', penalty_deadline = ?, pick_deadline = ?, makeup_until = ?, paused_at = NULL WHERE id = ?")
                .params(deadline, i.pickDeadline(), i.makeupUntil(), i.id()).update();
        status(s.id(), "LOCKED");
        money.session(s.id(), at);
        money.penalty(i.id(), s.id(), Penalty.DUE, at, deadline);
        remindToPay(i.id(), at, deadline);
        notifier.send(s.learnerId(), "SESSION_LOCKED", "Buổi học tạm khóa", "Buổi " + local(s.startAt()) + ": đóng phạt " + vnd(penaltyOf(s), "50% giá buổi")
                + " trước " + local(deadline) + " để xếp lịch khác, hoặc bỏ buổi (không hoàn tiền).", "SESSION", s.id());
        notifier.send(s.tutorId(), "SESSION_LOCKED", "Buổi học tạm khóa",
                "Buổi " + local(s.startAt()) + " chờ học viên đóng phạt để xếp bù hoặc bỏ buổi.", "SESSION", s.id());
    }

    // ---- how it ends

    /** Back on the calendar; the reschedule itself already moved the session. */
    public void rescheduled(UUID sessionId, OffsetDateTime at) {
        open(sessionId).ifPresent(i -> close(i, "RESCHEDULED", at));
        money.session(sessionId, at);
    }

    /** The learner loses the session; the tutor is paid for it like for an absence. */
    public void forfeit(Session s, String why, OffsetDateTime at) {
        status(s.id(), "FORFEITED");
        clearOffer(s.id());
        open(s.id()).ifPresent(i -> {
            if ("DUE".equals(i.penalty())) {
                jdbc.sql("UPDATE session_incidents SET penalty = 'FORFEITED' WHERE id = ?").param(i.id()).update();
                money.penalty(i.id(), s.id(), Penalty.CLOSED, at, null);
            }
            close(i, "FORFEITED", at);
        });
        money.session(s.id(), at);
        notifier.send(s.learnerId(), "SESSION_FORFEITED", "Đã mất buổi học",
                "Buổi " + local(s.startAt()) + ": " + why + " Không hoàn lại " + vnd(s.price(), "tiền buổi học") + ".", "SESSION", s.id());
        notifier.send(s.tutorId(), "SESSION_FORFEITED", "Học viên mất buổi học",
                "Buổi " + local(s.startAt()) + " không học bù; bạn được trả như buổi học viên vắng.", "SESSION", s.id());
        plans.closeIfDone(s.planId());
    }

    /** Cancelled without the learner's fault: the session money goes back, and every penalty paid for it. by: tutor, admin, or nobody. */
    public void cancel(Session s, UUID by, String why, OffsetDateTime at) {
        jdbc.sql("UPDATE sessions SET status = 'CANCELLED', cancelled_by = ?, cancel_deadline = NULL, updated_at = app_now() WHERE id = ?")
                .params(by, s.id()).update();
        clearOffer(s.id());
        open(s.id()).ifPresent(i -> close(i, "CANCELLED", at));
        waive(s.id(), null, at);
        money.session(s.id(), at);
        String body = "Buổi " + local(s.startAt()) + " đã hủy: " + why;
        notifier.send(s.learnerId(), "SESSION_CANCELLED", "Buổi học đã hủy", body + " Tiền buổi học được hoàn lại.", "SESSION", s.id());
        notifier.send(s.tutorId(), "SESSION_CANCELLED", "Buổi học đã hủy", body, "SESSION", s.id());
        plans.closeIfDone(s.planId());
    }

    /** Paid in time, whenever the bank's message came: even a session already given up comes back. */
    public void paid(PenaltyPaid p) {
        Session s = plans.session(p.sessionId(), true);
        Incident i = jdbc.sql(SELECT + " WHERE id = ? AND session_id = ? FOR UPDATE").params(p.penaltyId(), s.id()).query(Incident.class).single();
        if (!List.of("DUE", "FORFEITED").contains(i.penalty()) || !List.of("LOCKED", "FORFEITED").contains(s.status())) return;
        OffsetDateTime now = AppTime.now();
        boolean paused = plans.underReview(s.id());
        Limits limits = atLeast(i.pickDeadline(), now.plus(Schedule.LAST_CHANCE), i.makeupUntil());
        jdbc.sql("""
                UPDATE session_incidents SET penalty = 'PAID', pick_deadline = ?, makeup_until = ?, result = NULL, closed_at = NULL, paused_at = ?
                WHERE id = ?""").params(limits.pickDeadline(), limits.makeupUntil(), paused ? now : null, i.id()).update();
        dropReminders(i.id());
        status(s.id(), "MAKEUP_PENDING");
        money.session(s.id(), now);
        plans.closeIfDone(s.planId());
        if (paused) return;
        money.penalty(i.id(), s.id(), Penalty.KEEP, now, null);
        remindToPick(i.id(), now, limits.pickDeadline());
        notifier.send(s.learnerId(), "PENALTY_PAID", "Đã đóng phạt, chọn lịch học bù", "Buổi " + local(s.startAt())
                + " đã mở khóa. Hãy chọn lịch trước " + local(limits.pickDeadline()) + ".", "SESSION", s.id());
        notifier.send(s.tutorId(), "MAKEUP_NEEDED", "Buổi học chờ xếp bù",
                "Học viên đã đóng phạt buổi " + local(s.startAt()) + " và sẽ chọn lịch khác.", "SESSION", s.id());
    }

    // ---- cases

    /** A case stops the clocks and locks the penalties of the session, paid or not. */
    public void pause(UUID sessionId, OffsetDateTime at) {
        open(sessionId).ifPresent(i -> {
            jdbc.sql("UPDATE session_incidents SET paused_at = coalesce(paused_at, ?) WHERE id = ?").params(at, i.id()).update();
            dropReminders(i.id());
        });
        for (Incident i : withPenalty(sessionId)) {
            if (!"FORFEITED".equals(i.penalty())) money.penalty(i.id(), sessionId, Penalty.LOCKED, at, null);
        }
    }

    /** The case changed nothing for the learner: the clocks go on, with at least 24 hours left. */
    public void resume(Session s, OffsetDateTime at) {
        Optional<Incident> open = open(s.id());
        if (open.isEmpty() || open.get().pausedAt() == null) return;
        Incident i = afterPause(open.get(), at);
        jdbc.sql("UPDATE session_incidents SET penalty_deadline = ?, pick_deadline = ?, makeup_until = ?, paused_at = NULL WHERE id = ?")
                .params(i.penaltyDeadline(), i.pickDeadline(), i.makeupUntil(), i.id()).update();
        if ("DUE".equals(i.penalty())) {
            money.penalty(i.id(), s.id(), Penalty.DUE, at, i.penaltyDeadline());
            remindToPay(i.id(), at, i.penaltyDeadline());
        } else if ("MAKEUP_PENDING".equals(s.status())) {
            remindToPick(i.id(), at, i.pickDeadline());
        } else if ("CANCEL_REPORTED".equals(s.status())) {
            jdbc.sql("UPDATE sessions SET cancel_deadline = ? WHERE id = ?").params(i.pickDeadline(), s.id()).update();
        }
    }

    /** The case ended the session: penalties go back (all of them, or only the one in question) and the open incident is over. */
    public void settledByCase(UUID sessionId, boolean allPenalties, UUID incidentId, OffsetDateTime at) {
        Incident about = incidentId == null ? null : jdbc.sql(SELECT + " WHERE id = ?").param(incidentId).query(Incident.class).single();
        open(sessionId).ifPresent(i -> close(i, "CANCELLED", at));
        if (about != null && "LEARNER_ABSENT".equals(about.kind())) {
            // The absence did not happen: it counts neither for care nor as a strike.
            jdbc.sql("UPDATE session_incidents SET result = 'WITHDRAWN' WHERE id = ?").param(incidentId).update();
            jdbc.sql("""
                    UPDATE strike_proposals SET status = 'REJECTED', decision_note = 'Vụ việc kết luận không vắng', decided_at = app_now()
                    WHERE kind = 'NO_SHOW' AND proposed_by IS NULL AND status = 'PENDING' AND (incident_id = ? OR incident_id IS NULL AND session_id = ?)""")
                    .params(incidentId, sessionId).update();
            jdbc.sql("""
                    UPDATE learner_strikes SET revoked_at = app_now()
                    WHERE kind = 'NO_SHOW' AND revoked_at IS NULL AND (incident_id = ? OR incident_id IS NULL AND session_id = ?)""")
                    .params(incidentId, sessionId).update();
            waive(sessionId, incidentId, at);
        }
        if (allPenalties) waive(sessionId, null, at);
        keepPenalties(sessionId, at);
    }

    // ---- jobs

    /** Seven days without the penalty: the session is lost at the deadline. */
    @Transactional(propagation = Propagation.REQUIRED)
    public int expirePenalties() {
        List<UUID> due = jdbc.sql("""
                SELECT s.id FROM sessions s JOIN session_incidents i ON i.session_id = s.id AND i.result IS NULL
                WHERE s.status = 'LOCKED' AND i.penalty = 'DUE' AND i.paused_at IS NULL AND i.penalty_deadline <= app_now()
                ORDER BY i.penalty_deadline, s.id FOR UPDATE OF s""").query(UUID.class).list();
        for (UUID id : due) forfeit(plans.session(id, false), "quá hạn đóng phạt.", open(id).orElseThrow().penaltyDeadline());
        return due.size();
    }

    /** Makeups nobody arranged by the deadline; the caller settles them by fault. */
    public List<Incident> unpicked() {
        return jdbc.sql(SELECT + """
                 i WHERE result IS NULL AND paused_at IS NULL AND pick_deadline <= app_now()
                  AND EXISTS (SELECT 1 FROM sessions s WHERE s.id = i.session_id AND s.status = 'MAKEUP_PENDING')
                ORDER BY pick_deadline, id""").query(Incident.class).list();
    }

    /** Each reminder once; after a long jump only the newest phase of an incident is worth a message. */
    @Transactional(propagation = Propagation.REQUIRED)
    public int remind() {
        List<Reminder> due = jdbc.sql("""
                UPDATE incident_reminders SET sent_at = app_now() WHERE sent_at IS NULL AND due_at <= app_now() RETURNING incident_id, kind""")
                .query(Reminder.class).list().stream().distinct().toList();
        for (Reminder r : due) {
            Incident i = jdbc.sql(SELECT + " WHERE id = ?").param(r.incidentId()).query(Incident.class).single();
            Session s = plans.session(i.sessionId(), false);
            // Not delivered: due again, so the next run tries once more.
            Runnable again = () -> jdbc.sql("UPDATE incident_reminders SET sent_at = NULL WHERE incident_id = ? AND kind = ? AND due_at <= app_now()")
                    .params(r.incidentId(), r.kind()).update();
            if ("PENALTY".equals(r.kind())) {
                notifier.send(i.learnerId(), "PENALTY_REMINDER", "Sắp hết hạn đóng phạt", "Buổi " + local(i.slotStart()) + ": đóng "
                        + vnd(penaltyOf(s), "tiền phạt") + " trước " + local(i.penaltyDeadline()) + ", quá hạn sẽ mất buổi.", "SESSION", i.sessionId(), again);
            } else {
                notifier.send(i.learnerId(), "MAKEUP_REMINDER", "Chưa chọn lịch học bù", "Buổi " + local(i.slotStart()) + ": chọn lịch trước "
                        + local(i.pickDeadline()) + ", quá hạn sẽ mất buổi.", "SESSION", i.sessionId(), again);
            }
        }
        return due.size();
    }

    // ---- helpers

    private Incident create(Session s, String kind, String reason, OffsetDateTime at) {
        UUID id = UUID.randomUUID();
        Limits limits = limits(s.planId(), at);
        jdbc.sql("""
                INSERT INTO session_incidents (id, session_id, plan_id, learner_id, tutor_id, kind, reason, slot_start, created_at, pick_deadline, makeup_until)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, s.id(), s.planId(), s.learnerId(), s.tutorId(), kind, reason, s.startAt(), at, limits.pickDeadline(), limits.makeupUntil())
                .update();
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(Incident.class).single();
    }

    private String cancelKind(Session s, OffsetDateTime now) {
        if (learnerCancels(s.id()) >= Schedule.FREE_CANCELS) return "LEARNER_REPEAT";
        return now.isAfter(s.startAt().minus(Schedule.EARLY_CANCEL)) ? "LEARNER_LATE" : "LEARNER_EARLY";
    }

    private long learnerCancels(UUID sessionId) {
        return jdbc.sql("SELECT count(*) FROM session_incidents WHERE session_id = ? AND kind IN ('LEARNER_EARLY', 'LEARNER_LATE', 'LEARNER_REPEAT')")
                .param(sessionId).query(Long.class).single();
    }

    /** Until the last session start of the period; within its last seven days, seven days to choose and seven more to study. */
    private Limits limits(UUID planId, OffsetDateTime at) {
        LocalDate end = plans.get(planId).endDate();
        if (end == null) end = at.atZoneSameInstant(Schedule.ZONE).toLocalDate();
        return atLeast(lastStart(end), at.plusDays(Schedule.PENALTY_DAYS), end);
    }

    /** Moves the pick deadline to at least min; when that leaves no day to study, the makeup may run seven days longer than it. */
    private static Limits atLeast(OffsetDateTime pick, OffsetDateTime min, LocalDate until) {
        if (pick.isBefore(min)) pick = min;
        if (pick.isAfter(lastStart(until))) until = pick.atZoneSameInstant(Schedule.ZONE).toLocalDate().plusDays(Schedule.PENALTY_DAYS);
        return new Limits(pick, until);
    }

    private static OffsetDateTime lastStart(LocalDate date) { return date.atTime(LAST_START).atZone(Schedule.ZONE).toOffsetDateTime(); }

    private static Incident afterPause(Incident i, OffsetDateTime at) {
        if (i.pausedAt() == null) return i;
        OffsetDateTime min = at.plus(Schedule.LAST_CHANCE);
        OffsetDateTime penalty = i.penaltyDeadline() == null ? null : i.penaltyDeadline().plus(Duration.between(i.pausedAt(), at));
        if (penalty != null && penalty.isBefore(min)) penalty = min;
        boolean stillToPay = penalty != null && !"PAID".equals(i.penalty());
        Limits limits = atLeast(i.pickDeadline(), stillToPay ? penalty : min, i.makeupUntil());
        return new Incident(i.id(), i.sessionId(), i.planId(), i.learnerId(), i.tutorId(), i.kind(), i.reason(), i.slotStart(), i.createdAt(),
                i.penalty(), penalty, limits.pickDeadline(), limits.makeupUntil(), i.offeredAt(), i.declinedAt(), null, i.result(), i.closedAt());
    }

    private List<Incident> withPenalty(UUID sessionId) {
        return jdbc.sql(SELECT + " WHERE session_id = ? AND penalty IN ('DUE', 'PAID', 'FORFEITED') ORDER BY created_at").param(sessionId)
                .query(Incident.class).list();
    }

    private void waive(UUID sessionId, UUID only, OffsetDateTime at) {
        for (Incident i : withPenalty(sessionId)) {
            if (only != null && !only.equals(i.id())) continue;
            jdbc.sql("UPDATE session_incidents SET penalty = 'WAIVED' WHERE id = ?").param(i.id()).update();
            money.penalty(i.id(), sessionId, Penalty.REFUND, at, null);
        }
    }

    /** Penalties a case had locked stand again. */
    public void keepPenalties(UUID sessionId, OffsetDateTime at) {
        for (Incident i : withPenalty(sessionId)) {
            if ("PAID".equals(i.penalty())) money.penalty(i.id(), sessionId, Penalty.KEEP, at, null);
        }
    }

    private void close(Incident i, String result, OffsetDateTime at) {
        jdbc.sql("UPDATE session_incidents SET result = ?, closed_at = ?, paused_at = NULL WHERE id = ?").params(result, at, i.id()).update();
        dropReminders(i.id());
    }

    private void remindToPay(UUID incidentId, OffsetDateTime from, OffsetDateTime deadline) {
        remindAt(incidentId, "PENALTY", from, List.of(deadline.minusDays(3), deadline.minusDays(1), deadline.minusHours(3)));
    }

    private void remindToPick(UUID incidentId, OffsetDateTime from, OffsetDateTime deadline) {
        List<OffsetDateTime> times = new ArrayList<>(List.of(deadline.minusDays(3), deadline.minusDays(1)));
        for (OffsetDateTime t = from.plusDays(7); t.isBefore(deadline); t = t.plusDays(7)) times.add(t);
        remindAt(incidentId, "PICK", from, times);
    }

    /** Times already past are skipped, the message sent now covers them. */
    private void remindAt(UUID incidentId, String kind, OffsetDateTime from, List<OffsetDateTime> times) {
        dropReminders(incidentId);
        for (OffsetDateTime t : times) {
            if (!t.isAfter(from)) continue;
            jdbc.sql("INSERT INTO incident_reminders (incident_id, kind, due_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").params(incidentId, kind, t).update();
        }
    }

    private void dropReminders(UUID incidentId) {
        jdbc.sql("DELETE FROM incident_reminders WHERE incident_id = ? AND sent_at IS NULL").param(incidentId).update();
    }

    private void clearOffer(UUID sessionId) {
        jdbc.sql("DELETE FROM session_offer_windows WHERE session_id = ?").param(sessionId).update();
        jdbc.sql("UPDATE sessions SET offer_from = NULL, offer_to = NULL WHERE id = ?").param(sessionId).update();
    }

    private void status(UUID sessionId, String status) {
        jdbc.sql("UPDATE sessions SET status = ?, updated_at = app_now() WHERE id = ?").params(status, sessionId).update();
    }

    private static String vnd(Long amount, String unknown) {
        return amount == null ? unknown : String.format(Locale.US, "%,d", amount).replace(',', '.') + "đ";
    }

    private static String local(OffsetDateTime t) {
        return t.atZoneSameInstant(Schedule.ZONE).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES).toString().replace('T', ' ');
    }
}
