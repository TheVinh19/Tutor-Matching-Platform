package vn.giasu.booking.plans;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.time.AppTime;

/**
 * A plan is confirmed when payment-service reports the money received and held (PaymentSucceeded on payment.events), not by
 * a button (spec 2026-12-10, mục 4.1 step 9). Booking still checks its own hold: a proposal that expired or changed
 * meanwhile is refused, and payment refunds what it received (PlanConfirmFailed).
 */
@Service
public class PlanPayments {
    static final String TOPIC = "booking.events";

    /** paidAt: when the learner paid; missing in events sent before it was added. */
    record Paid(UUID chargeId, UUID planId, String planVersion, String kind, Long amount, List<UUID> sessionIds, OffsetDateTime paidAt) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Notifier notifier;
    private final Outbox outbox;
    private final ProcessedEvents processed;
    private final JsonMapper json;
    private final Incidents incidents;
    private final SlotChanges changes;

    PlanPayments(JdbcClient jdbc, Plans plans, Notifier notifier, Outbox outbox, ProcessedEvents processed, JsonMapper json, Incidents incidents,
                 SlotChanges changes) {
        this.incidents = incidents;
        this.changes = changes;
        this.jdbc = jdbc;
        this.plans = plans;
        this.notifier = notifier;
        this.outbox = outbox;
        this.processed = processed;
        this.json = json;
    }

    /** Version of a proposal: when it was sent. Payment charges one version; a later proposal of the plan is not paid by it. */
    static String version(Plans.Plan p) { return p.proposedAt() == null ? "" : p.proposedAt().toInstant().toString(); }

    /** Applies one payment event once (a redelivery does nothing), all of it or nothing. Called by PaymentEvents. */
    @Transactional
    public void handle(ProcessedEvents.Event e) {
        if (!processed.firstTime(e.eventId())) return;
        // PaymentRefunded changes nothing here: a refunded charge never confirmed the plan.
        switch (e.type()) {
            case "PaymentSucceeded" -> paid(json.treeToValue(e.payload(), Paid.class));
            case "PenaltyPaid" -> incidents.paid(json.treeToValue(e.payload(), Incidents.PenaltyPaid.class));
            case "TopUpPaid" -> changes.paid(json.treeToValue(e.payload(), SlotChanges.TopUpPaid.class));
            default -> { }
        }
    }

    private void paid(Paid p) {
        Plans.Plan plan = plans.getForUpdate(p.planId());
        String refused = refusal(plan, p);
        if (refused != null) {
            outbox.add(TOPIC, plan.id().toString(), "PlanConfirmFailed", Map.of("planId", plan.id(), "chargeId", p.chargeId(), "reason", refused));
            notifier.send(plan.learnerId(), "PLAN_CONFIRM_FAILED", "Chưa chốt được lịch học",
                    "Khoản thanh toán không dùng để chốt lịch được; tiền đã thu sẽ được hoàn lại cho bạn.", "PLAN", plan.id());
            return;
        }
        // coalesce: the tutor can already have given one session its own link while the time was held.
        jdbc.sql("UPDATE sessions SET status = 'SCHEDULED', meet_link = coalesce(meet_link, ?), price = ?, updated_at = app_now() WHERE plan_id = ? AND status = 'HELD'")
                .params(plan.meetLink(), p.amount() / p.sessionIds().size(), plan.id()).update(); // every session of a period has the same price
        jdbc.sql("UPDATE plans SET status = 'CONFIRMED', payment_status = 'PAID_HELD', confirmed_at = app_now(), updated_at = app_now() WHERE id = ?")
                .param(plan.id()).update();
        outbox.add(TOPIC, plan.id().toString(), "PlanConfirmed", Map.of("planId", plan.id(), "chargeId", p.chargeId()));
        notifier.send(plan.tutorId(), "PLAN_CONFIRMED", "Học sinh đã xác nhận kế hoạch", "Đã nhận tiền, lịch học đã được chốt.", "PLAN", plan.id());
        notifier.send(plan.learnerId(), "PLAN_CONFIRMED", "Đã chốt lịch học", "Lumi giữ tiền học và trả gia sư theo từng buổi.", "PLAN", plan.id());
        if (plan.renewedFrom() != null) plans.qualifyRenewal(plan.renewedFrom());
    }

    private String refusal(Plans.Plan plan, Paid p) {
        if (plan.confirmedAt() != null) return "ALREADY_CONFIRMED";
        // Judged by when the learner paid, not when the report arrived: HoldJobs keeps an expired hold a little longer for that.
        OffsetDateTime paidAt = p.paidAt() == null ? AppTime.now() : p.paidAt();
        if (!"PROPOSED".equals(plan.status()) || !plan.holdExpiresAt().isAfter(paidAt)) return "HOLD_EXPIRED";
        if (!version(plan).equals(p.planVersion())) return "VERSION_CHANGED";
        Set<UUID> held = new HashSet<>(jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? AND status = 'HELD'").param(plan.id()).query(UUID.class).list());
        return held.equals(new HashSet<>(p.sessionIds())) ? null : "SESSIONS_CHANGED";
    }
}
