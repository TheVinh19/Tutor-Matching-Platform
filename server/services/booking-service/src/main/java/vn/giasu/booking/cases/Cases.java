package vn.giasu.booking.cases;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Opens cases from session code and applies learner sanctions (P07/P14). */
@Repository
public class Cases {
    /** P14: the tutor has 3 days (72h) from notification to submit evidence. */
    public static final Duration EVIDENCE_WINDOW = Duration.ofHours(72);
    static final Duration STRIKE_WINDOW = Duration.ofDays(90);
    static final Duration RESTRICTION = Duration.ofDays(30);

    private final JdbcClient jdbc;
    private final Notifier notifier;
    private final Incidents incidents;
    private final MoneyOutcomes money;
    private final Outbox outbox;

    Cases(JdbcClient jdbc, Notifier notifier, Incidents incidents, MoneyOutcomes money, Outbox outbox) {
        this.outbox = outbox;
        this.incidents = incidents;
        this.money = money;
        this.jdbc = jdbc;
        this.notifier = notifier;
    }

    /**
     * Opens a case about the session as it was before the complaint (s). One undecided case per session: a later report joins it.
     * The money and the clocks of the session stop here, whatever the session's own status says.
     */
    public UUID open(Session s, String kind, String reason, UUID by) {
        OffsetDateTime now = AppTime.now();
        // The absence or the makeup in question; a taught session has no open incident.
        UUID incident = incidents.open(s.id()).map(Incidents.Incident::id).orElse(null);
        Optional<UUID> running = undecided(s.id());
        if (running.isPresent()) {
            jdbc.sql("UPDATE cases SET before_status = ?, kind = ?, incident_id = ?, updated_at = app_now() WHERE id = ?")
                    .params(s.status(), kind, incident, running.get()).update();
            event(running.get(), "OPENED", by, reason);
            return running.get();
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO cases (id, session_id, plan_id, learner_id, tutor_id, kind, status, reason, evidence_deadline, opened_by, before_status, incident_id)
                VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?, ?, ?, ?, ?)""")
                .params(id, s.id(), s.planId(), s.learnerId(), s.tutorId(), kind, reason, now.plus(EVIDENCE_WINDOW), by, s.status(), incident).update();
        event(id, "OPENED", by, reason);
        stop(s.id(), now);
        if ("PLACE".equals(kind)) {
            notifier.send(s.tutorId(), "CASE_OPENED", "Đã nhận báo cáo về địa điểm học", "Hãy nộp bằng chứng trong 72 giờ. Chưa ai bị phạt khi chưa có kết luận.", "CASE", id);
            notifier.send(s.learnerId(), "CASE_OPENED", "Gia sư báo có vấn đề về địa điểm học",
                    "Buổi " + Schedule.text(s.startAt()) + ". Bạn có thể giải thích và nộp bằng chứng trong vụ việc.", "CASE", id);
            return id;
        }
        notifier.send(s.tutorId(), "CASE_OPENED", "MAKEUP".equals(kind) ? "Admin xem lại buổi chưa xếp được lịch bù" : "Có khiếu nại về buổi học",
                "Bạn có 72 giờ để nộp bằng chứng giải trình.", "CASE", id);
        if ("MAKEUP".equals(kind)) {
            notifier.send(s.learnerId(), "CASE_OPENED", "Admin xem lại buổi chưa xếp được lịch bù", "Bạn có thể nộp bằng chứng trong vụ việc.", "CASE", id);
        }
        return id;
    }

    /** A decided case goes back to the admin when a party appeals. */
    void appeal(UUID id, UUID sessionId, UUID actor, String note) {
        jdbc.sql("UPDATE cases SET status = 'APPEALED', updated_at = app_now() WHERE id = ?").param(id).update();
        event(id, "APPEALED", actor, note);
        stop(sessionId, AppTime.now());
        changed(id, "CaseAppealed");
    }

    /** Tells care-service that the case changed; it reads the current status itself, so a late or repeated event does no harm. */
    void changed(UUID id, String type) {
        outbox.add(MoneyOutcomes.TOPIC, id.toString(), type, Map.of("caseId", id));
    }

    /**
     * P18: a ticket becomes the session's case or joins the undecided one; once per ticket. A decided case stays decided: only a party's
     * own appeal takes it back to the admin.
     */
    public UUID fromTicket(UUID ticketId, UUID author, Session s, String reason) {
        Optional<UUID> known = jdbc.sql("SELECT case_id FROM case_tickets WHERE ticket_id = ?").param(ticketId).query(UUID.class).optional();
        if (known.isPresent()) return known.get();
        Optional<UUID> id = undecided(s.id());
        if (id.isPresent()) {
            event(id.get(), "TICKET", author, reason);
        } else {
            jdbc.sql("SELECT id FROM cases WHERE session_id = ? ORDER BY created_at DESC LIMIT 1").param(s.id()).query(UUID.class).optional()
                    .ifPresent(decided -> {
                        throw new ApiException(HttpStatus.CONFLICT, "CASE_DECIDED", "Buổi học đã có vụ việc được kết luận; hãy kháng nghị trong vụ việc đó",
                                Map.of("caseId", decided));
                    });
            id = Optional.of(open(s, "DISPUTE", reason, author));
        }
        jdbc.sql("INSERT INTO case_tickets (ticket_id, case_id) VALUES (?, ?)").params(ticketId, id.get()).update();
        return id.get();
    }

    public String status(UUID id) {
        return jdbc.sql("SELECT status FROM cases WHERE id = ?").param(id).query(String.class).single();
    }

    private Optional<UUID> undecided(UUID sessionId) {
        return jdbc.sql("SELECT id FROM cases WHERE session_id = ? AND status <> 'DECIDED'").param(sessionId).query(UUID.class).optional();
    }

    private void event(UUID id, String action, UUID actor, String note) {
        jdbc.sql("INSERT INTO case_events (case_id, action, actor_id, note) VALUES (?, ?, ?, ?)").params(id, action, actor, note).update();
    }

    private void stop(UUID sessionId, OffsetDateTime at) {
        incidents.pause(sessionId, at);
        money.session(sessionId, at);
    }

    /**
     * Records a verified strike; the 3rd active one within 90 days blocks new plans for 30 days. Returns the restriction end, if any.
     */
    public OffsetDateTime strike(UUID learnerId, String kind, UUID caseId, UUID sessionId, String reason, UUID actorId) {
        return strike(learnerId, kind, caseId, sessionId, null, reason, actorId);
    }

    /** incidentId: the absence report a no-show comes from, so that withdrawing it takes back this strike only. */
    public OffsetDateTime strike(UUID learnerId, String kind, UUID caseId, UUID sessionId, UUID incidentId, String reason, UUID actorId) {
        OffsetDateTime now = AppTime.now();
        long active = jdbc.sql("SELECT count(*) FROM learner_strikes WHERE learner_id = ? AND revoked_at IS NULL AND created_at >= ?")
                .params(learnerId, now.minus(STRIKE_WINDOW)).query(Long.class).single();
        OffsetDateTime until = active + 1 >= 3 ? now.plus(RESTRICTION) : null;
        jdbc.sql("""
                INSERT INTO learner_strikes (learner_id, kind, case_id, session_id, incident_id, reason, actor_id, restricted_until)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(learnerId, kind, caseId, sessionId, incidentId, reason, actorId, until).update();
        notifier.send(learnerId, "LEARNER_STRIKE", until == null ? "Cảnh báo vi phạm" : "Tạm khóa đặt đơn mới 30 ngày",
                until == null ? "Lần " + (active + 1) + "/3 trong 90 ngày: " + reason : "Vi phạm lần thứ 3 trong 90 ngày. Các kỳ đã trả vẫn học bình thường.",
                "LEARNER", learnerId);
        return until;
    }

    /** Appeal changed the outcome: the strike of that case no longer counts and its block (if any) is lifted. */
    public void revokeStrikesOf(UUID caseId) {
        jdbc.sql("UPDATE learner_strikes SET revoked_at = app_now() WHERE case_id = ? AND revoked_at IS NULL").param(caseId).update();
    }

    public OffsetDateTime restrictedUntil(UUID learnerId) {
        return jdbc.sql("""
                SELECT max(restricted_until) FROM learner_strikes WHERE learner_id = ? AND revoked_at IS NULL AND restricted_until > app_now()""")
                .param(learnerId).query(OffsetDateTime.class).optional().orElse(null);
    }
}
