package vn.giasu.booking.deadlines;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import vn.giasu.booking.deadlines.Checks.Reason;
import vn.giasu.booking.deadlines.Deadlines.Asked;
import vn.giasu.booking.deadlines.Deadlines.Purpose;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.events.ProcessedEvents.Event;

/**
 * notification.events: what became of the notices. Only the notice a deadline waits for, to the person it is about, changes anything; a
 * repeated or late one is ignored.
 */
@Component
public class NoticeResults {
    private final JdbcClient jdbc;
    private final ProcessedEvents processed;
    private final Plans plans;
    private final Deadlines deadlines;
    private final Checks checks;

    NoticeResults(JdbcClient jdbc, ProcessedEvents processed, Plans plans, Deadlines deadlines, Checks checks) {
        this.jdbc = jdbc;
        this.processed = processed;
        this.plans = plans;
        this.deadlines = deadlines;
        this.checks = checks;
    }

    @KafkaListener(topics = "notification.events")
    @Transactional
    public void on(String body) {
        Event event = processed.parse(body);
        UUID notice = UUID.fromString(event.payload().required("noticeId").asString());
        Asked seen = deadlines.asked(notice, false).orElse(null);
        if (seen == null || !processed.firstTime(event.eventId())) return; // most notices carry no deadline
        Session s = plans.session(seen.sessionId(), true); // the session first, like every other path
        Asked n = deadlines.asked(notice, true).orElseThrow();
        JsonNode p = event.payload();
        if ("CLOSED".equals(n.status()) || !n.recipientId().toString().equals(p.path("recipientId").asString(""))) return;
        OffsetDateTime at = OffsetDateTime.parse(p.required("at").asString());
        String reason = p.path("reason").isNull() ? null : p.path("reason").asString(null);
        switch (event.type()) {
            case "NoticeDelivered" -> delivered(n, s, at);
            case "NoticeFailed" -> failed(n, s, reason, at);
            case "NoticeReturned" -> returned(n, s, reason, p.path("actorId").isNull() ? null : UUID.fromString(p.path("actorId").asString()), at);
            default -> { }
        }
    }

    private void delivered(Asked n, Session s, OffsetDateTime at) {
        if ("DELIVERED".equals(n.status())) return; // the first delivery counts
        deadlines.mark(n.noticeId(), "DELIVERED", null, null, at);
        if (n.purpose() == Purpose.EVIDENCE) {
            deadlines.start(n, at);
            return;
        }
        if (!pending(n, s)) return; // accepted meanwhile; if an admin is looking at it, they decide
        checks.settle(s, Reason.NOTICE_FAILED, at);
        checks.settle(s, Reason.EMAIL_RETURNED, at);
        deadlines.start(n, at);
    }

    private void failed(Asked n, Session s, String reason, OffsetDateTime at) {
        if ("DELIVERED".equals(n.status())) return;
        deadlines.mark(n.noticeId(), "FAILED", reason, null, at);
        if (n.purpose() != Purpose.EVIDENCE && pending(n, s)) checks.open(s, Reason.NOTICE_FAILED, at);
    }

    /** Before the deadline it stops until a new delivery (C2). After it, the system accepted something the learner may not know about. */
    private void returned(Asked n, Session s, String reason, UUID admin, OffsetDateTime at) {
        deadlines.mark(n.noticeId(), "RETURNED", reason, admin, at);
        boolean stopped = deadlines.stop(n);
        if (n.purpose() == Purpose.EVIDENCE) {
            // Decided or not, the case shows it: a tutor who never heard of it must not lose for staying silent (P14).
            jdbc.sql("INSERT INTO case_events (case_id, action, actor_id, note) VALUES (?, 'NOTICE_RETURNED', ?, ?)").params(n.subjectId(), admin, reason).update();
        } else if (stopped || CLOSED_ALONE.contains(s.status())) {
            checks.open(s, Reason.EMAIL_RETURNED, at);
        }
    }

    /** What the jobs make of an unanswered session. When the learner answered, their notice is CLOSED and does not come here. */
    private static final java.util.Set<String> CLOSED_ALONE = java.util.Set.of("CONFIRMED", "LOCKED", "FORFEITED", "LEARNER_ABSENT");

    private static boolean pending(Asked n, Session s) {
        return (n.purpose() == Purpose.CONFIRM ? "COMPLETED_PENDING_CONFIRM" : "LEARNER_ABSENT_PENDING").equals(s.status());
    }
}
