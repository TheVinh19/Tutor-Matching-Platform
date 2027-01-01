package vn.giasu.payment.settlement;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.payment.BookingClient;
import vn.giasu.payment.Notifier;
import vn.giasu.payment.fees.Fees;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;
import vn.giasu.payment.refunds.Refunds;

/**
 * Moves the money of a session, or of a penalty, to where booking's last outcome puts it (spec 2026-12-10, mục 4.2). Outcomes are
 * numbered per subject, so an old event that arrives late changes nothing. Times are booking's, not those of the event's arrival.
 */
@Service
public class Settlement {
    private static final Logger log = LoggerFactory.getLogger(Settlement.class);
    /** How many subjects booking answers for in one call. */
    private static final int CHUNK = 2000;

    /** One paid amount of one session. subjectId: whose outcome decides about it. */
    public record Fund(UUID receiptId, UUID sessionId, UUID chargeId, String kind, UUID subjectId, UUID tutorId, long amount, int feePercent, State status,
                       LocalDate serviceDate, OffsetDateTime eligibleAt, OffsetDateTime returnedAt, long shortBack) {
        public long tutorShare() { return Fees.tutorShare(amount, feePercent); }
    }

    public record Less(UUID sessionId, long amount) {}
    /** Sessions that became cheaper in an agreed slot change, and by how much. */
    public record PriceDrop(UUID planId, UUID changeId, List<Less> items) {}
    /** What the tutor owes back after the payout, and how much of it came. */
    private record Taken(long amount, long recovered) {}
    record Paid(UUID penaltyId, UUID sessionId, UUID chargeId, OffsetDateTime paidAt, UUID planId) {}

    public static final String SELECT = """
            SELECT receipt_id, session_id, charge_id, kind, subject_id, tutor_id, amount, fee_percent, status, service_date, eligible_at, returned_at, short_back
            FROM session_funds""";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final BookingClient booking;
    private final Ledger ledger;
    private final Refunds refunds;
    private final Outbox outbox;
    private final Notifier notifier;

    Settlement(JdbcClient jdbc, TransactionTemplate tx, BookingClient booking, Ledger ledger, Refunds refunds, Outbox outbox,
               Notifier notifier) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.booking = booking;
        this.ledger = ledger;
        this.refunds = refunds;
        this.outbox = outbox;
        this.notifier = notifier;
    }

    /** True when this outcome is newer than the one known. */
    public boolean apply(BookingClient.Outcome o) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            boolean penalty = "PENALTY".equals(o.subject());
            // Same order of locks as a payment: first the invoices, then the outcome.
            if (penalty) lockInvoices(o);
            int newer = jdbc.sql("""
                    INSERT INTO outcomes (subject_id, version, subject, session_id, plan_id, learner_id, tutor_id, outcome, at, service_date, deadline, case_id, minutes, price)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (subject_id) DO UPDATE SET version = excluded.version, outcome = excluded.outcome, at = excluded.at,
                        service_date = excluded.service_date, deadline = excluded.deadline, case_id = excluded.case_id, minutes = excluded.minutes, price = excluded.price
                    WHERE outcomes.version < excluded.version""")
                    .params(o.subjectId(), o.version(), o.subject(), o.sessionId(), o.planId(), o.learnerId(), o.tutorId(), o.outcome(), o.at(),
                            o.serviceDate(), o.deadline(), o.caseId(), o.minutes(), o.price()).update();
            if (newer == 0) return false;
            if (penalty && !"DUE".equals(o.outcome())) closeInvoices(o);
            settleAll(o);
            if (penalty && "DUE".equals(o.outcome())) reportPaid(o.subjectId()); // paid during a case, when booking could not take it
            return true;
        }));
    }

    public Optional<BookingClient.Outcome> outcome(UUID subject, boolean lock) {
        return jdbc.sql("""
                SELECT subject_id, version, subject, session_id, plan_id, learner_id, tutor_id, outcome, at, service_date, deadline, case_id, minutes, price
                FROM outcomes WHERE subject_id = ?""" + (lock ? " FOR UPDATE" : "")).param(subject).query(BookingClient.Outcome.class).optional();
    }

    /** Asks booking for what is missing about these subjects, instead of waiting for its events. Throws when booking does not answer. */
    public void pull(List<UUID> subjects) {
        for (int from = 0; from < subjects.size(); from += CHUNK) {
            List<UUID> chunk = subjects.subList(from, Math.min(from + CHUNK, subjects.size()));
            Map<UUID, Integer> known = jdbc.sql("SELECT subject_id AS id, version FROM outcomes WHERE subject_id IN (:ids)").param("ids", chunk)
                    .query(BookingClient.Known.class).list().stream().collect(Collectors.toMap(BookingClient.Known::id, BookingClient.Known::version));
            booking.outcomes(chunk.stream().map(id -> new BookingClient.Known(id, known.getOrDefault(id, 0))).toList()).forEach(this::apply);
        }
    }

    /** The same for all money whose place can still change by itself. */
    public void pullOpen() {
        pull(jdbc.sql("SELECT DISTINCT subject_id FROM session_funds WHERE status IN ('HELD', 'LOCKED', 'ELIGIBLE', 'PAYING')").query(UUID.class).list());
    }

    public List<Fund> ofPayout(UUID payout) {
        return jdbc.sql(SELECT + " WHERE payout_id = ? ORDER BY receipt_id, session_id FOR UPDATE").param(payout).query(Fund.class).list();
    }

    /** A payout order got its answer: what booking decided meanwhile counts now. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reapply(UUID receipt, UUID session) {
        Fund f = jdbc.sql(SELECT + " WHERE receipt_id = ? AND session_id = ? FOR UPDATE").params(receipt, session).query(Fund.class).single();
        outcome(f.subjectId(), false).ifPresent(o -> { if ("PARTIAL".equals(o.outcome())) settleAll(o); else settle(f, o); });
    }

    /** A penalty just came in, in time: its money goes where the known outcome puts it, and booking unlocks the session, even one already given up. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void penaltyPaid(UUID penalty) {
        BookingClient.Outcome o = outcome(penalty, true).orElseThrow();
        funds(penalty).forEach(f -> settle(f, o));
        reportPaid(penalty);
    }

    private void reportPaid(UUID penalty) {
        jdbc.sql("""
                SELECT f.subject_id AS penalty_id, f.session_id, f.charge_id, r.paid_at, c.plan_id
                FROM session_funds f JOIN receipts r ON r.id = f.receipt_id JOIN charges c ON c.id = f.charge_id
                WHERE f.subject_id = ? AND f.status IN ('HELD', 'LOCKED', 'ELIGIBLE')""").param(penalty).query(Paid.class).optional()
                .ifPresent(p -> outbox.add(Refunds.TOPIC, p.planId().toString(), "PenaltyPaid", Map.of("penaltyId", p.penaltyId(),
                        "sessionId", p.sessionId(), "paidAt", p.paidAt().toInstant().toString(), "chargeId", p.chargeId())));
    }

    /** A top-up booking has not answered for stays held: it belongs to the session only once the change is confirmed. Newest top-up first. */
    private List<Fund> funds(UUID subject) {
        return jdbc.sql(SELECT + """
                 WHERE subject_id = ? AND (kind <> 'TOP_UP' OR (SELECT c.plan_confirmed_at FROM charges c WHERE c.id = charge_id) IS NOT NULL)
                ORDER BY kind = 'TOP_UP' DESC, (SELECT r.paid_at FROM receipts r WHERE r.id = receipt_id) DESC, receipt_id FOR UPDATE""").param(subject).query(Fund.class).list();
    }

    /** The sessions have moved: from now on what is decided about them counts for the top-up too. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void topUpConfirmed(UUID charge) {
        jdbc.sql(SELECT + " WHERE charge_id = ? AND kind = 'TOP_UP' ORDER BY session_id FOR UPDATE").param(charge).query(Fund.class).list()
                .forEach(f -> outcome(f.subjectId(), false).ifPresent(o -> { if ("PARTIAL".equals(o.outcome())) settleAll(o); else settle(f, o); }));
    }

    /** The difference goes back by the transaction it came with, an earlier top-up first; the rest stays held for the session. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void priceDropped(PriceDrop p) {
        for (Less less : p.items()) {
            long left = less.amount();
            for (Fund f : funds(less.sessionId())) {
                if (left == 0 || !List.of(State.HELD, State.LOCKED, State.ELIGIBLE).contains(f.status())) continue;
                long back = Math.min(left, f.amount());
                boolean part = back < f.amount();
                if (part) {
                    jdbc.sql("UPDATE session_funds SET amount = amount - ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                            .params(back, f.receiptId(), f.sessionId()).update();
                } else {
                    // A whole top-up goes back: what becomes of the session no longer says anything about it.
                    jdbc.sql("""
                            UPDATE session_funds SET status = 'REFUNDING', subject_id = ?, service_date = NULL, eligible_at = NULL, updated_at = app_now()
                            WHERE receipt_id = ? AND session_id = ?""").params(p.changeId(), f.receiptId(), f.sessionId()).update();
                }
                UUID order = refunds.order(f.receiptId(), f.sessionId(), back, "PRICE_DROP", null, "", part);
                ledger.moveFund(f.status(), State.REFUNDING, back, f.receiptId(), f.sessionId(), order, "PRICE_DROP", AppTime.now());
                left -= back;
            }
            // Refunded as a whole meanwhile: the difference went back with it.
            if (left > 0) log.warn("Session {} of change {}: {} VND of the price drop found no held money", less.sessionId(), p.changeId(), left);
        }
    }

    private void settleAll(BookingClient.Outcome o) {
        List<Fund> funds = funds(o.subjectId());
        if (!"PARTIAL".equals(o.outcome())) funds.forEach(f -> settle(f, o));
        // Never a refund and a payout at once: reapply() once the partner has answered.
        else if (funds.stream().noneMatch(f -> f.status() == State.PAYING)) shorten(funds, o);
    }

    /**
     * P08: missing minutes / 120 of what the session cost, rounded once for the session and taken from its newest payment first. The rest is
     * the tutor's. Counts what went back before, from whichever payment: a second decision, or a top-up confirmed late, only moves the difference.
     */
    private void shorten(List<Fund> funds, BookingClient.Outcome o) {
        long cost = funds.stream().mapToLong(f -> f.amount() + f.shortBack()).sum();
        if (o.price() != null) cost = Math.min(cost, o.price()); // cheaper since: that difference is still on its way back by itself
        long left = (cost * o.minutes() + 60) / 120;
        long need = Math.max(0, left - funds.stream().mapToLong(Settlement::wentBack).sum());
        for (Fund f : funds) {
            long whole = f.amount() + f.shortBack();
            boolean gone = gone(f);
            long back = Math.min(need, whole - wentBack(f));
            need -= back;
            long wanted = Math.min(left, wentBack(f) + back);
            left -= wanted;
            if (f.status() == State.REVIEW) continue; // refused once: the admin has it
            // More went back before than this decision says: the learner keeps it, square() counts it for the tutor.
            if (gone) { square(f, whole - wanted, false); continue; }
            boolean paid = f.status() == State.PAID_OUT;
            if (back > 0 && back == f.amount()) {
                if (paid) takeBack(f, back, "SHORT", o);
                else refund(f, o, "SHORT");
                square(f, 0, false);
                continue;
            }
            Fund rest = f;
            if (back > 0) {
                jdbc.sql("UPDATE session_funds SET amount = amount - ?, short_back = short_back + ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                        .params(back, back, f.receiptId(), f.sessionId()).update();
                if (paid) {
                    takeBack(f, back, "SHORT", o);
                } else {
                    UUID order = refunds.order(f.receiptId(), f.sessionId(), back, "SHORT", null, "", true);
                    ledger.moveFund(f.status(), State.REFUNDING, back, f.receiptId(), f.sessionId(), order, "SHORT", o.at());
                }
                rest = new Fund(f.receiptId(), f.sessionId(), f.chargeId(), f.kind(), f.subjectId(), f.tutorId(), f.amount() - back, f.feePercent(), f.status(),
                        f.serviceDate(), f.eligibleAt(), null, f.shortBack() + back);
            }
            if (!paid) earned(rest, o);
            square(f, whole - wanted, false);
        }
    }

    private static boolean gone(Fund f) {
        return f.returnedAt() != null || List.of(State.REFUNDING, State.REFUNDED, State.REVIEW).contains(f.status());
    }

    private static long wentBack(Fund f) { return f.shortBack() + (gone(f) ? f.amount() : 0); }

    private void earned(Fund f, BookingClient.Outcome o) {
        if (f.status() != State.ELIGIBLE) {
            move(f, State.ELIGIBLE, o);
        } else if (!o.at().isEqual(f.eligibleAt())) {
            // Earned again without seeing what came between: the 72 hours start over.
            move(f, State.HELD, o);
            move(new Fund(f.receiptId(), f.sessionId(), f.chargeId(), f.kind(), f.subjectId(), f.tutorId(), f.amount(), f.feePercent(),
                    State.HELD, null, null, null, f.shortBack()), State.ELIGIBLE, o);
        }
    }

    private static long share(Fund f, long amount) { return Fees.tutorShare(amount, f.feePercent()); }

    private void settle(Fund f, BookingClient.Outcome o) {
        boolean penalty = "PENALTY".equals(f.kind());
        State target = switch (o.outcome()) {
            case "ACCEPTED", "ABSENCE_CONFIRMED", "FORFEITED", "DUE", "KEEP", "CLOSED" -> State.ELIGIBLE;
            case "LOCKED" -> State.LOCKED;
            case "REOPENED" -> State.HELD;
            case "REFUND" -> State.REFUNDING;
            default -> throw new IllegalArgumentException("Unknown outcome " + o.outcome() + " of " + o.subjectId());
        };
        switch (f.status()) {
            case HELD, LOCKED, ELIGIBLE, REVIEW -> {
                if (target == State.REFUNDING) {
                    if (f.status() != State.REVIEW) refund(f, o, penalty ? "PENALTY" : "SESSION"); // already refused once: the admin has it
                } else if (target == State.ELIGIBLE && !penalty) {
                    earned(f, o);
                } else if (f.status() != target) {
                    move(f, target, o);
                }
            }
            case REFUNDING, REFUNDED -> { }
            case PAYING -> { } // never a refund and a payout at once: reapply() once the partner has answered
            case PAID_OUT -> {
                if (target == State.REFUNDING && f.returnedAt() == null) takeBack(f, f.amount(), penalty ? "PENALTY" : "SESSION", o);
            }
            default -> throw new IllegalStateException("Fund of session " + f.sessionId() + " is " + f.status());
        }
        if (target == State.ELIGIBLE) square(f, f.amount() + f.shortBack(), true);
        else if (target == State.REFUNDING) square(f, 0, false);
    }

    /** A penalty belongs to the month it was paid in; a session to the month it was held in. */
    private void move(Fund f, State to, BookingClient.Outcome o) {
        boolean earned = to == State.ELIGIBLE;
        OffsetDateTime paidAt = !earned || !"PENALTY".equals(f.kind()) ? null
                : jdbc.sql("SELECT paid_at FROM receipts WHERE id = ?").param(f.receiptId()).query(OffsetDateTime.class).single();
        OffsetDateTime at = paidAt != null && paidAt.isAfter(o.at()) ? paidAt : o.at();
        jdbc.sql("UPDATE session_funds SET status = ?, service_date = ?, eligible_at = ?, updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                .params(to.name(), !earned ? null : paidAt != null ? paidAt.atZoneSameInstant(AppTime.VN).toLocalDate() : o.serviceDate(),
                        earned ? at : null, f.receiptId(), f.sessionId()).update();
        ledger.moveFund(f.status(), to, f.amount(), f.receiptId(), f.sessionId(), null, o.outcome(), at);
    }

    private void refund(Fund f, BookingClient.Outcome o, String reason) {
        jdbc.sql("""
                UPDATE session_funds SET status = 'REFUNDING', service_date = NULL, eligible_at = NULL, updated_at = app_now()
                WHERE receipt_id = ? AND session_id = ?""").params(f.receiptId(), f.sessionId()).update();
        UUID order = refunds.order(f.receiptId(), f.sessionId(), f.amount(), reason, null, "");
        ledger.moveFund(f.status(), State.REFUNDING, f.amount(), f.receiptId(), f.sessionId(), order, reason, o.at());
    }

    /** The tutor already has the money: the learner is refunded, in full or a part, Lumi gives its fee of it back, and the tutor owes theirs (P11). */
    private void takeBack(Fund f, long back, String reason, BookingClient.Outcome o) {
        boolean part = back < f.amount();
        if (!part) {
            jdbc.sql("UPDATE session_funds SET returned_at = app_now(), updated_at = app_now() WHERE receipt_id = ? AND session_id = ?")
                    .params(f.receiptId(), f.sessionId()).update();
        }
        UUID order = refunds.order(f.receiptId(), f.sessionId(), back, reason, null, "", part);
        long share = f.tutorShare() - share(f, f.amount() - back);
        // Owed for a part already and given up: Lumi bears this too.
        boolean givenUp = jdbc.sql("SELECT count(*) FROM recoveries WHERE receipt_id = ? AND session_id = ? AND direction = 'FROM_TUTOR' AND status = 'HARD_TO_RECOVER'")
                .params(f.receiptId(), f.sessionId()).query(Long.class).single() > 0;
        ledger.moveFund(givenUp ? State.LOSS : State.RECEIVABLE, State.REFUNDING, share, f.receiptId(), f.sessionId(), order, reason, o.at());
        ledger.moveFund(State.FEE, State.REFUNDING, back - share, f.receiptId(), f.sessionId(), order, reason, o.at());
        if (share == 0) return;
        jdbc.sql("""
                INSERT INTO recoveries (receipt_id, session_id, tutor_id, direction, amount) VALUES (?, ?, ?, 'FROM_TUTOR', ?)
                ON CONFLICT (receipt_id, session_id, direction) DO UPDATE SET amount = recoveries.amount + excluded.amount, appeal_won = false,
                    status = CASE recoveries.status WHEN 'RECOVERED' THEN 'DUE' ELSE recoveries.status END, updated_at = app_now()""")
                .params(f.receiptId(), f.sessionId(), f.tutorId(), share).update();
        if (givenUp) return;
        notifier.send(f.tutorId(), "PAYOUT_RECOVERY", "Cần hoàn lại " + Refunds.money(share),
                "Một khoản đã chi cho bạn phải hoàn cho học viên theo kết luận vụ việc. Quản trị viên sẽ liên hệ.", "INCOME", null);
    }

    /**
     * After a decision: earned is the part of the session's price that is the tutor's, against what they have, or will get by the next payout.
     * The learner never gives money back, so what is missing Lumi owes the tutor, and an admin pays it by hand. Counted anew every time:
     * appeals back and forth neither add up nor leave an old amount standing. won: the tutor owes nothing more of what was refunded after the payout.
     */
    private void square(Fund before, long earned, boolean won) {
        Fund f = jdbc.sql(SELECT + " WHERE receipt_id = ? AND session_id = ?").params(before.receiptId(), before.sessionId()).query(Fund.class).single();
        if (f.status() == State.PAYING) return; // reapply() once the partner has answered
        long has = switch (f.status()) {
            case REFUNDING, REFUNDED, REVIEW -> 0;
            case PAID_OUT -> {
                Taken t = jdbc.sql("""
                        UPDATE recoveries SET appeal_won = ?, updated_at = app_now()
                        WHERE receipt_id = ? AND session_id = ? AND direction = 'FROM_TUTOR' RETURNING amount, recovered""")
                        .params(won, f.receiptId(), f.sessionId()).query(Taken.class).optional().orElse(new Taken(0, 0));
                yield (f.returnedAt() == null ? f.tutorShare() : 0) + t.amount() - (won ? t.recovered() : t.amount());
            }
            default -> f.tutorShare();
        };
        long owed = Math.max(0, share(f, earned) - has);
        if (owed > 0) log.warn("Session {} was refunded but is the tutor's: {} VND left to an admin", f.sessionId(), owed);
        ByHand h = jdbc.sql("SELECT id, amount, recovered, status FROM recoveries WHERE receipt_id = ? AND session_id = ? AND direction = 'TO_TUTOR' FOR UPDATE")
                .params(f.receiptId(), f.sessionId()).query(ByHand.class).optional().orElse(null);
        if (h == null) {
            if (owed > 0) jdbc.sql("INSERT INTO recoveries (receipt_id, session_id, tutor_id, direction, amount) VALUES (?, ?, ?, 'TO_TUTOR', ?)")
                    .params(f.receiptId(), f.sessionId(), f.tutorId(), owed).update();
            return;
        }
        // Paid by hand more than is owed now: the tutor gives the difference back, unless an admin has given up that much already.
        boolean givenUp = "HARD_TO_RECOVER".equals(h.status()) && owed >= h.amount();
        String status = owed == h.recovered() ? "SETTLED" : owed < h.recovered() && givenUp ? "HARD_TO_RECOVER" : "DUE";
        jdbc.sql("UPDATE recoveries SET amount = ?, status = ?, updated_at = app_now() WHERE id = ?").params(owed, status, h.id()).update();
        if (owed < h.recovered() && owed < h.amount()) {
            notifier.send(f.tutorId(), "PAYOUT_RECOVERY", "Cần hoàn lại " + Refunds.money(h.recovered() - owed),
                    "Kết luận mới của vụ việc đổi khoản Lumi đã trả bù cho bạn. Quản trị viên sẽ liên hệ.", "INCOME", null);
        }
    }

    /** What Lumi owes a tutor for one session by the last decision, and what they have got of it by hand; recovered above amount is theirs to give back. */
    record ByHand(UUID id, long amount, long recovered, String status) {}

    private void lockInvoices(BookingClient.Outcome o) {
        jdbc.sql("SELECT id FROM charges WHERE plan_id = ? AND plan_version = ? FOR UPDATE").params(o.planId(), o.subjectId().toString())
                .query(UUID.class).list();
    }

    /** The penalty can no longer be paid from that moment; a payment made before it still counts. */
    private void closeInvoices(BookingClient.Outcome o) {
        jdbc.sql("""
                UPDATE charges SET status = CASE status WHEN 'PENDING' THEN 'EXPIRED' ELSE status END, expires_at = least(expires_at, ?), updated_at = app_now()
                WHERE plan_id = ? AND plan_version = ? AND status IN ('PENDING', 'EXPIRED', 'FAILED')""")
                .params(o.at(), o.planId(), o.subjectId().toString()).update();
    }
}
