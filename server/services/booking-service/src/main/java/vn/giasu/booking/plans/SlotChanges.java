package vn.giasu.booking.plans;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.booking.plans.SlotChangeController.SlotChange;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * Carries out an agreed slot change. Same price or lower: the sessions move at once, payment refunds the difference (PriceDropped).
 * Higher: the new times are held beside the old ones until payment reports the top-up (TopUpPaid); nothing paid in time keeps the old ones.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class SlotChanges {
    /** amount: what the session costs more, or less, than was paid for it. */
    record Item(UUID sessionId, OffsetDateTime oldStart, OffsetDateTime newStart, long amount) {}
    record TopUpPaid(UUID chargeId, UUID changeId, UUID planId, long amount) {}
    record Refund(UUID sessionId, long amount) {}

    static final String SELECT = """
            SELECT id, plan_id, requested_by, from_day, from_time, to_day, to_time, to_mode, amount, effective_from, status, decline_reason,
                   expires_at, created_at, decided_at, to_place_id FROM slot_changes""";

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Notifier notifier;
    private final Outbox outbox;

    SlotChanges(JdbcClient jdbc, Plans plans, Notifier notifier, Outbox outbox) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.notifier = notifier;
        this.outbox = outbox;
    }

    SlotChange get(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(SlotChange.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SLOT_CHANGE_NOT_FOUND", "Không tìm thấy đề nghị đổi giờ"));
    }

    /** For whoever decides it, after locking the plan: the job that ends expired changes does not lock the plan. */
    SlotChange lock(UUID id) {
        jdbc.sql("SELECT 1 FROM slot_changes WHERE id = ? FOR UPDATE").param(id).query(Integer.class).optional();
        return get(id);
    }

    List<Item> items(UUID changeId) {
        return jdbc.sql("SELECT session_id, old_start, new_start, amount FROM slot_change_items WHERE change_id = ? ORDER BY old_start")
                .param(changeId).query(Item.class).list();
    }

    /** Locks the sessions: false when one was cancelled, moved or started since the two parties saw it. */
    boolean intact(List<Item> items) {
        for (Item i : items) {
            Plans.Session s = plans.session(i.sessionId(), true);
            if (!"SCHEDULED".equals(s.status()) || !s.startAt().isEqual(i.oldStart())) return false;
        }
        return true;
    }

    /** Both agreed and the learner has to pay more: until then nobody else can take the new times. */
    void hold(SlotChange c, Plan plan, List<Item> items) {
        OffsetDateTime deadline = AppTime.now().plus(Schedule.SLOT_CHANGE_WINDOW);
        for (Item i : items) {
            for (OffsetDateTime start : List.of(i.oldStart(), i.newStart())) deadline = start.isBefore(deadline) ? start : deadline;
            if (i.newStart().isEqual(i.oldStart())) continue;
            OffsetDateTime end = i.newStart().plus(Schedule.SESSION_LENGTH);
            orConflict(() -> jdbc.sql("""
                    INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, moves_session)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'CHANGE_HELD', ?)""")
                    .params(UUID.randomUUID(), plan.id(), plan.tutorId(), plan.learnerId(), i.newStart(), end, end.plus(Schedule.GAP), i.sessionId()).update());
        }
        jdbc.sql("UPDATE slot_changes SET status = 'AWAITING_PAYMENT', expires_at = ? WHERE id = ?").params(deadline, c.id()).update();
        notifier.send(plan.learnerId(), "SLOT_CHANGE_PAYMENT", "Cần đóng thêm để đổi lịch học", "Hai bên đã đồng ý. Đóng phần chênh trước "
                + Schedule.text(deadline) + ", quá hạn thì giữ lịch cũ.", "PLAN", plan.id());
    }

    /** Moves the sessions, all or none; the held times become theirs. */
    void apply(SlotChange c, Plan plan, List<Item> items) {
        for (Item i : items) {
            OffsetDateTime end = i.newStart().plus(Schedule.SESSION_LENGTH);
            orConflict(() -> jdbc.sql("""
                    UPDATE sessions SET reminded_60_at = CASE WHEN start_at = :start THEN reminded_60_at END,
                        reminded_30_at = CASE WHEN start_at = :start THEN reminded_30_at END, start_at = :start, end_at = :end, block_until = :block,
                        mode = coalesce(:mode, mode), price = price + :amount,
                        meet_link = CASE :mode WHEN 'OFFLINE' THEN NULL WHEN 'ONLINE' THEN coalesce(meet_link, :link) ELSE meet_link END,
                        place_id = CASE :mode WHEN 'OFFLINE' THEN coalesce(:place, place_id) WHEN 'ONLINE' THEN NULL ELSE place_id END,
                        updated_at = app_now() WHERE id = :id""")
                    .param("start", i.newStart()).param("end", end).param("block", end.plus(Schedule.GAP)).param("mode", c.toMode(), java.sql.Types.VARCHAR)
                    .param("amount", i.amount()).param("link", plan.meetLink(), java.sql.Types.VARCHAR).param("id", i.sessionId())
                    .param("place", c.toPlaceId(), java.sql.Types.OTHER).update());
        }
        release(c.id()); // after the moves: the times are never free in between
        LocalDate last = items.get(items.size() - 1).newStart().atZoneSameInstant(Schedule.ZONE).toLocalDate();
        jdbc.sql("UPDATE plans SET end_date = greatest(end_date, ?), place_id = coalesce(place_id, ?), updated_at = app_now() WHERE id = ?").params(last, c.toPlaceId(), plan.id()).update();
        jdbc.sql("UPDATE slot_changes SET status = 'ACCEPTED', decided_at = app_now() WHERE id = ?").param(c.id()).update();
        List<Refund> refunds = items.stream().filter(i -> i.amount() < 0).map(i -> new Refund(i.sessionId(), -i.amount())).toList();
        if (!refunds.isEmpty()) {
            outbox.add(PlanPayments.TOPIC, plan.id().toString(), "PriceDropped", Map.of("planId", plan.id(), "changeId", c.id(), "items", refunds));
        }
    }

    /** The held new times are free again. */
    void release(UUID changeId) {
        jdbc.sql("DELETE FROM sessions WHERE status = 'CHANGE_HELD' AND moves_session IN (SELECT session_id FROM slot_change_items WHERE change_id = ?)")
                .param(changeId).update();
    }

    /** Payment-service holds the top-up. Answers with the same events as for a period: PlanConfirmed, or PlanConfirmFailed and it goes back. */
    void paid(TopUpPaid p) {
        Plan plan = plans.getForUpdate(p.planId());
        SlotChange c = lock(p.changeId());
        boolean again = jdbc.sql("SELECT count(*) FROM slot_changes WHERE id = ? AND charge_id = ?").params(c.id(), p.chargeId()).query(Long.class).single() > 0;
        List<Item> items = items(c.id());
        boolean open = "AWAITING_PAYMENT".equals(c.status());
        String refused = again ? null
                : "ACCEPTED".equals(c.status()) ? "ALREADY_CONFIRMED"
                : !open || !c.expiresAt().isAfter(AppTime.now()) ? "HOLD_EXPIRED"
                : p.amount() != c.amount() || !intact(items) ? "SESSIONS_CHANGED" : null;
        if (refused != null) {
            outbox.add(PlanPayments.TOPIC, plan.id().toString(), "PlanConfirmFailed", Map.of("planId", plan.id(), "chargeId", p.chargeId(), "reason", refused));
            if (open) {
                release(c.id());
                jdbc.sql("UPDATE slot_changes SET status = 'EXPIRED', decided_at = app_now() WHERE id = ?").param(c.id()).update();
            }
            notifier.send(plan.learnerId(), "SLOT_CHANGE_FAILED", "Chưa đổi được lịch học", "Lịch cũ giữ nguyên; tiền đã đóng thêm sẽ được hoàn.", "PLAN", plan.id());
            return;
        }
        if (!again) {
            apply(c, plan, items);
            jdbc.sql("UPDATE slot_changes SET charge_id = ? WHERE id = ?").params(p.chargeId(), c.id()).update();
            for (UUID party : List.of(plan.learnerId(), plan.tutorId())) {
                notifier.send(party, "SLOT_CHANGE_ACCEPTED", "Đã đổi lịch học", items.size() + " buổi đã chuyển sang lịch mới.", "PLAN", plan.id());
            }
        }
        outbox.add(PlanPayments.TOPIC, plan.id().toString(), "PlanConfirmed", Map.of("planId", plan.id(), "chargeId", p.chargeId()));
    }

    /** Concurrent inserts into the EXCLUDE constraints can also end in a deadlock; either way this request lost. */
    private static void orConflict(Runnable write) {
        try {
            write.run();
        } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT", "Ca mới trùng lịch hoặc không đủ 60 phút với buổi khác");
        }
    }
}
