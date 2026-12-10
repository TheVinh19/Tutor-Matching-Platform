package vn.giasu.booking.plans;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.booking.Notifier;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.time.AppTime;

/**
 * A plan is confirmed when payment-service reports the money held by the partner (PaymentSucceeded on payment.events), not by
 * a button (spec 2026-12-10, mục 4.1 step 9). Booking still checks its own hold: a proposal that expired or changed while the
 * partner was confirming is refused, and payment refunds what it received (PlanConfirmFailed).
 */
@Service
public class PlanPayments {
    static final String TOPIC = "booking.events";

    record Paid(UUID chargeId, UUID planId, String planVersion, String kind, Long amount, List<UUID> sessionIds) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Notifier notifier;
    private final Outbox outbox;
    private final ProcessedEvents processed;
    private final JsonMapper json;

    PlanPayments(JdbcClient jdbc, Plans plans, Notifier notifier, Outbox outbox, ProcessedEvents processed, JsonMapper json) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.notifier = notifier;
        this.outbox = outbox;
        this.processed = processed;
        this.json = json;
    }

    /** Version of a proposal: when it was sent. Payment charges one version; a later proposal of the plan is not paid by it. */
    static String version(Plans.Plan p) { return p.proposedAt() == null ? "" : p.proposedAt().toInstant().toString(); }

    @KafkaListener(topics = "payment.events")
    void onPaymentEvent(String body) { handle(processed.parse(body)); }

    /** Applies one payment event once (a redelivery does nothing). Public so tests can feed events without Kafka. */
    @Transactional
    public void handle(ProcessedEvents.Event e) {
        if (!processed.firstTime(e.eventId())) return;
        // PaymentRefunded changes nothing here: a refunded charge never confirmed the plan.
        if ("PaymentSucceeded".equals(e.type())) paid(json.treeToValue(e.payload(), Paid.class));
    }

    private void paid(Paid p) {
        Plans.Plan plan = plans.getForUpdate(p.planId());
        String refused = refusal(plan, p);
        if (refused != null) {
            outbox.add(TOPIC, plan.id().toString(), "PlanConfirmFailed", Map.of("planId", plan.id(), "chargeId", p.chargeId(), "reason", refused));
            notifier.send(plan.learnerId(), "PLAN_CONFIRM_FAILED", "Chưa chốt được lịch học",
                    "Khoản thanh toán không dùng để chốt lịch được; tiền đã thu sẽ được hoàn theo giao dịch gốc.", "PLAN", plan.id());
            return;
        }
        jdbc.sql("UPDATE sessions SET status = 'SCHEDULED', meet_link = ?, updated_at = app_now() WHERE plan_id = ? AND status = 'HELD'")
                .params(plan.meetLink(), plan.id()).update();
        jdbc.sql("UPDATE plans SET status = 'CONFIRMED', payment_status = 'PAID_HELD', confirmed_at = app_now(), updated_at = app_now() WHERE id = ?")
                .param(plan.id()).update();
        outbox.add(TOPIC, plan.id().toString(), "PlanConfirmed", Map.of("planId", plan.id(), "chargeId", p.chargeId()));
        notifier.send(plan.tutorId(), "PLAN_CONFIRMED", "Học sinh đã xác nhận kế hoạch", "Đã nhận tiền, lịch học đã được chốt.", "PLAN", plan.id());
        notifier.send(plan.learnerId(), "PLAN_CONFIRMED", "Đã chốt lịch học", "Tiền học do đối tác giữ, giải ngân theo từng buổi.", "PLAN", plan.id());
        if (plan.renewedFrom() != null) plans.qualifyRenewal(plan.renewedFrom());
    }

    private String refusal(Plans.Plan plan, Paid p) {
        if (plan.confirmedAt() != null) return "ALREADY_CONFIRMED";
        if (!"PROPOSED".equals(plan.status()) || !plan.holdExpiresAt().isAfter(AppTime.now())) return "HOLD_EXPIRED";
        if (!version(plan).equals(p.planVersion())) return "VERSION_CHANGED";
        Set<UUID> held = new HashSet<>(jdbc.sql("SELECT id FROM sessions WHERE plan_id = ? AND status = 'HELD'").param(plan.id()).query(UUID.class).list());
        return held.equals(new HashSet<>(p.sessionIds())) ? null : "SESSIONS_CHANGED";
    }
}
