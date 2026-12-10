package vn.giasu.payment.charges;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.BookingClient;
import vn.giasu.payment.partner.PartnerClient;

/**
 * Charge of a study period (spec 2026-12-10, mục 4.1): price per session, one open request per proposal, the partner's reports,
 * hold and refund. Every state change and its Kafka event are written in one transaction.
 */
@Service
public class Charges {
    private static final Logger log = LoggerFactory.getLogger(Charges.class);
    static final Duration PAY_WINDOW = Duration.ofMinutes(10);
    static final String TOPIC = "payment.events";

    public record Item(UUID sessionId, OffsetDateTime startAt, int rank, String mode, long unitPrice, long amount) {}
    /** renewedFrom: a renewal period (P09) is charged the same way, as kind RENEWAL. */
    public record Quote(UUID planId, UUID tutorId, String planVersion, int rank, String mode, long unitPrice, long amount, OffsetDateTime holdExpiresAt,
                        UUID renewedFrom, List<Item> items) {}
    public record Charge(UUID id, UUID planId, String planVersion, UUID learnerId, UUID tutorId, String kind, long amount, String provider,
                         String payUrl, OffsetDateTime expiresAt, String status, String providerRef, Long paidAmount, OffsetDateTime paidAt,
                         UUID holdCommandId, OffsetDateTime holdSentAt, UUID refundCommandId, OffsetDateTime refundSentAt, String refundReason,
                         OffsetDateTime planConfirmedAt, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}

    static final String SELECT = """
            SELECT id, plan_id, plan_version, learner_id, tutor_id, kind, amount, provider, pay_url, expires_at, status, provider_ref,
                   paid_amount, paid_at, hold_command_id, hold_sent_at, refund_command_id, refund_sent_at, refund_reason, plan_confirmed_at,
                   created_at, updated_at
            FROM charges""";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final BookingClient booking;
    private final PartnerClient partner;
    private final Outbox outbox;
    private final ProcessedEvents processed;
    private final String webUrl;

    Charges(JdbcClient jdbc, TransactionTemplate tx, BookingClient booking, PartnerClient partner, Outbox outbox, ProcessedEvents processed,
            @Value("${payment.web-url}") String webUrl) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.booking = booking;
        this.partner = partner;
        this.outbox = outbox;
        this.processed = processed;
        this.webUrl = webUrl;
    }

    /** The amount of the proposal now held, fixed per session: P15 price per 120-minute session for the rank at proposal time. */
    public Quote quote(UUID learnerId, UUID planId) {
        BookingClient.Quote q = booking.quote(planId);
        if (!q.learnerId().equals(learnerId)) throw new ApiException(HttpStatus.FORBIDDEN, "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được thanh toán");
        if (!"PROPOSED".equals(q.status())) throw new ApiException(HttpStatus.CONFLICT, "PLAN_NOT_PROPOSED", "Kế hoạch không ở trạng thái chờ xác nhận");
        if (!q.holdExpiresAt().isAfter(AppTime.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "HOLD_EXPIRED", "Đã hết thời gian giữ lịch, cần gia sư lập lại kế hoạch");
        }
        if (q.sessions().isEmpty() || q.rank() == null) throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PAY", "Kế hoạch chưa có buổi để thanh toán");
        long unit = jdbc.sql("SELECT per_session FROM rank_prices WHERE rank = ? AND mode = ?").params(q.rank(), q.mode())
                .query(Long.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_PRICE", "Chưa có bảng giá cho Hạng/hình thức này"));
        List<Item> items = q.sessions().stream().map(s -> new Item(s.id(), s.startAt(), q.rank(), q.mode(), unit, unit)).toList();
        long amount = items.stream().mapToLong(Item::amount).sum();
        return new Quote(planId, q.tutorId(), q.version(), q.rank(), q.mode(), unit, amount, q.holdExpiresAt(), q.renewedFrom(), items);
    }

    /**
     * "Xác nhận và thanh toán": the open request of this proposal if there is one (same page, same deadline), otherwise a new one.
     * Never a second request once the proposal is paid.
     */
    public Charge start(UUID learnerId, UUID planId) {
        Quote q = quote(learnerId, planId);
        Charge c;
        try {
            c = tx.execute(s -> open(learnerId, q));
        } catch (DuplicateKeyException e) {
            c = pending(planId, q.planVersion()).orElseThrow(() -> e); // concurrent double click: the other request won
        }
        if (c.payUrl() == null) {
            String url = partner.createCharge(c.id(), c.amount(), c.expiresAt(), webUrl + "/learner/plans/" + planId + "/payment");
            jdbc.sql("UPDATE charges SET pay_url = ? WHERE id = ?").params(url, c.id()).update();
            c = get(c.id());
        }
        return c;
    }

    private Charge open(UUID learnerId, Quote q) {
        // Same row locks as onPayment: a report landing between the checks below would otherwise let a paid request look absent.
        jdbc.sql("SELECT id FROM charges WHERE plan_id = ? AND plan_version = ? FOR UPDATE").params(q.planId(), q.planVersion())
                .query(UUID.class).list();
        boolean paid = jdbc.sql("""
                SELECT count(*) FROM charges WHERE plan_id = ? AND plan_version = ? AND status IN ('PAID_AWAITING_HOLD', 'HOLD_UNKNOWN', 'HELD')""")
                .params(q.planId(), q.planVersion()).query(Long.class).single() > 0;
        if (paid) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PAID", "Kế hoạch này đã được thanh toán, đang xác nhận lịch học");
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', updated_at = app_now() WHERE plan_id = ? AND plan_version = ? AND status = 'PENDING' AND expires_at <= app_now()")
                .params(q.planId(), q.planVersion()).update();
        Optional<Charge> open = pending(q.planId(), q.planVersion());
        if (open.isPresent()) return open.get();

        UUID id = UUID.randomUUID();
        OffsetDateTime now = AppTime.now();
        OffsetDateTime expires = now.plus(PAY_WINDOW).isBefore(q.holdExpiresAt()) ? now.plus(PAY_WINDOW) : q.holdExpiresAt();
        jdbc.sql("""
                INSERT INTO charges (id, plan_id, plan_version, learner_id, tutor_id, kind, amount, provider, expires_at, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PARTNER_MOCK', ?, 'PENDING')""")
                .params(id, q.planId(), q.planVersion(), learnerId, q.tutorId(), q.renewedFrom() == null ? "PLAN" : "RENEWAL", q.amount(), expires)
                .update();
        for (Item i : q.items()) {
            jdbc.sql("INSERT INTO charge_items (charge_id, session_id, start_at, rank, mode, unit_price, amount) VALUES (?, ?, ?, ?, ?, ?, ?)")
                    .params(id, i.sessionId(), i.startAt(), i.rank(), i.mode(), i.unitPrice(), i.amount()).update();
        }
        long sum = jdbc.sql("SELECT coalesce(sum(amount), 0) FROM charge_items WHERE charge_id = ?").param(id).query(Long.class).single();
        if (sum != q.amount() || sum <= 0) throw new IllegalStateException("Charge items " + sum + " do not add up to " + q.amount());
        return get(id);
    }

    public Optional<Charge> pending(UUID planId, String version) {
        return jdbc.sql(SELECT + " WHERE plan_id = ? AND plan_version = ? AND status = 'PENDING'").params(planId, version).query(Charge.class).optional();
    }

    public Charge get(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(Charge.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CHARGE_NOT_FOUND", "Không tìm thấy giao dịch"));
    }

    public Optional<Charge> latest(UUID planId) {
        return jdbc.sql(SELECT + " WHERE plan_id = ? ORDER BY created_at DESC, id LIMIT 1").param(planId).query(Charge.class).optional();
    }

    public List<Item> items(UUID chargeId) {
        return jdbc.sql("SELECT session_id, start_at, rank, mode, unit_price, amount FROM charge_items WHERE charge_id = ? ORDER BY start_at")
                .param(chargeId).query(Item.class).list();
    }

    /**
     * The partner reports a payment (webhook, or lookup by "Kiểm tra trạng thái"). The same providerRef twice changes nothing.
     * The deadline is judged by when the learner paid (signed paidAt), not by when the report arrived.
     */
    @Transactional
    public void onPayment(PartnerClient.PaymentReport r, String payload) {
        if (r.providerRef() == null || !firstTime("PAYMENT:" + r.providerRef(), payload)) return;
        Charge c = forUpdate("id = ?", r.chargeId()).orElse(null);
        if (c == null) {
            log.warn("Payment report for unknown charge {}", r.chargeId());
            return;
        }
        if (!List.of("PENDING", "EXPIRED").contains(c.status())) return; // an earlier report already decided this charge
        if ("FAILED".equals(r.status())) {
            jdbc.sql("UPDATE charges SET status = 'FAILED', provider_ref = ?, updated_at = app_now() WHERE id = ? AND status = 'PENDING'")
                    .params(r.providerRef(), c.id()).update();
            return;
        }
        if (!"PAID".equals(r.status()) || r.paidAmount() == null) return;
        OffsetDateTime paidAt = r.paidAt() != null ? r.paidAt() : AppTime.now();
        String reason = paidAt.isAfter(c.expiresAt()) ? "LATE" : r.paidAmount() != c.amount() ? "MISMATCH" : null;
        jdbc.sql("UPDATE charges SET provider_ref = ?, paid_amount = ?, paid_at = ?, updated_at = app_now() WHERE id = ?")
                .params(r.providerRef(), r.paidAmount(), paidAt, c.id()).update();
        if (reason == null) {
            jdbc.sql("UPDATE charges SET status = 'PAID_AWAITING_HOLD', hold_command_id = ? WHERE id = ?").params(UUID.randomUUID(), c.id()).update();
        } else {
            refund(c.id(), reason);
        }
    }

    /** The partner's answer to a hold or refund order. OK/REJECTED only; the same command twice changes nothing. */
    @Transactional
    public void onCommand(UUID commandId, String result, String payload) {
        if (!List.of("OK", "REJECTED").contains(result) || !firstTime("COMMAND:" + commandId, payload)) return;
        Charge c = forUpdate("hold_command_id = ? OR refund_command_id = ?", commandId, commandId).orElse(null);
        if (c == null) {
            log.warn("Command result for unknown command {}", commandId);
            return;
        }
        if (commandId.equals(c.holdCommandId()) && List.of("PAID_AWAITING_HOLD", "HOLD_UNKNOWN").contains(c.status())) {
            if (!"OK".equals(result)) {
                refund(c.id(), "HOLD_FAILED");
                return;
            }
            jdbc.sql("UPDATE charges SET status = 'HELD', updated_at = app_now() WHERE id = ?").param(c.id()).update();
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("chargeId", c.id());
            event.put("planId", c.planId());
            event.put("planVersion", c.planVersion());
            event.put("kind", c.kind());
            event.put("amount", c.paidAmount());
            event.put("sessionIds", items(c.id()).stream().map(Item::sessionId).toList());
            outbox.add(TOPIC, c.planId().toString(), "PaymentSucceeded", event);
        } else if (commandId.equals(c.refundCommandId()) && "REFUNDING".equals(c.status()) && !"OK".equals(result)) {
            // Partner refused the refund: stop the lookups and leave it to the admin's reconciliation, not a silent retry.
            jdbc.sql("UPDATE charges SET status = 'REFUND_FAILED', updated_at = app_now() WHERE id = ?").param(c.id()).update();
        } else if (commandId.equals(c.refundCommandId()) && "REFUNDING".equals(c.status())) {
            jdbc.sql("UPDATE charges SET status = 'REFUNDED', updated_at = app_now() WHERE id = ?").param(c.id()).update();
            outbox.add(TOPIC, c.planId().toString(), "PaymentRefunded",
                    Map.of("chargeId", c.id(), "planId", c.planId(), "amount", c.paidAmount(), "reason", c.refundReason()));
        }
    }

    /** booking.events: PlanConfirmed stamps the charge; PlanConfirmFailed refunds what was received. Repeats are ignored. */
    @Transactional
    public void onBookingEvent(ProcessedEvents.Event e) {
        if (!processed.firstTime(e.eventId())) return;
        if (!List.of("PlanConfirmed", "PlanConfirmFailed").contains(e.type()) || e.payload().get("chargeId") == null) return;
        UUID chargeId = UUID.fromString(e.payload().get("chargeId").asString());
        if ("PlanConfirmed".equals(e.type())) {
            jdbc.sql("UPDATE charges SET plan_confirmed_at = coalesce(plan_confirmed_at, app_now()), updated_at = app_now() WHERE id = ?")
                    .param(chargeId).update();
            return;
        }
        Charge c = forUpdate("id = ?", chargeId).orElse(null);
        if (c == null || !"HELD".equals(c.status())) return;
        String reason = e.payload().get("reason") == null ? "" : e.payload().get("reason").asString();
        refund(c.id(), "ALREADY_CONFIRMED".equals(reason) ? "DUPLICATE" : "PLAN_EXPIRED");
    }

    /** Refund what the partner actually received. One fixed command id per charge, so however often it is sent, it refunds once. */
    private void refund(UUID chargeId, String reason) {
        jdbc.sql("""
                UPDATE charges SET status = 'REFUNDING', refund_reason = ?, refund_command_id = coalesce(refund_command_id, ?),
                    updated_at = app_now() WHERE id = ?""").params(reason, UUID.randomUUID(), chargeId).update();
    }

    private boolean firstTime(String key, String payload) {
        return jdbc.sql("INSERT INTO webhook_events (event_key, payload) VALUES (?, ?) ON CONFLICT DO NOTHING").params(key, payload).update() == 1;
    }

    private Optional<Charge> forUpdate(String where, Object... params) {
        return jdbc.sql(SELECT + " WHERE " + where + " FOR UPDATE").params(params).query(Charge.class).optional();
    }
}
