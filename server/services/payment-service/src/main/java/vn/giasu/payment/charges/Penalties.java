package vn.giasu.payment.charges;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.BookingClient;
import vn.giasu.payment.settlement.Settlement;

/**
 * Penalty of one late cancellation or absence (TASK 6.6.1): half the price of the session, paid with an invoice of its own while
 * booking says it is due. Each QR lasts 10 minutes, a new one can be made until the penalty's deadline.
 */
@Service
public class Penalties {
    /** amount 0: nothing was ever paid for the session, so there is nothing to base a penalty on. */
    public record Penalty(UUID id, UUID sessionId, UUID planId, UUID learnerId, long amount, String outcome, OffsetDateTime deadline, boolean payable) {}

    private final JdbcClient jdbc;
    private final Charges charges;
    private final Settlement settlement;

    Penalties(JdbcClient jdbc, Charges charges, Settlement settlement) {
        this.jdbc = jdbc;
        this.charges = charges;
        this.settlement = settlement;
    }

    /** Booking is asked each time: the page opens right after a cancellation, often before the event arrives. */
    public Penalty get(UUID learnerId, UUID id) {
        settlement.pull(List.of(id));
        BookingClient.Outcome o = settlement.outcome(id, false).filter(found -> "PENALTY".equals(found.subject()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PENALTY_NOT_FOUND", "Không tìm thấy khoản phạt"));
        if (!o.learnerId().equals(learnerId)) throw new ApiException(HttpStatus.FORBIDDEN, "NOT_PENALTY_OWNER", "Không phải khoản phạt của tài khoản này");
        long price = item(o.sessionId()).map(Charges.Item::amount).orElse(0L);
        boolean paid = charges.latest(o.planId(), id).filter(c -> "PAID".equals(c.status())).isPresent();
        return new Penalty(id, o.sessionId(), o.planId(), learnerId, (price + 1) / 2, o.outcome(), o.deadline(),
                !paid && price > 0 && "DUE".equals(o.outcome()) && o.deadline().isAfter(AppTime.now()));
    }

    public Charges.Charge start(UUID learnerId, UUID id, String provider) {
        Penalty p = get(learnerId, id);
        if (!p.payable()) throw notDue();
        BookingClient.Outcome o = settlement.outcome(id, false).orElseThrow();
        Charges.Item paid = item(p.sessionId()).orElseThrow();
        Charges.Item half = new Charges.Item(p.sessionId(), paid.startAt(), paid.rank(), paid.mode(), p.amount(), p.amount());
        Charges.Quote q = new Charges.Quote(p.planId(), o.tutorId(), id.toString(), paid.rank(), paid.mode(), p.amount(), p.amount(), p.deadline(), null,
                List.of(half), null);
        return charges.start(learnerId, "PENALTY", q, provider, "/learner/plans/" + p.planId() + "/penalties/" + id);
    }

    static ApiException notDue() { return new ApiException(HttpStatus.CONFLICT, "PENALTY_NOT_DUE", "Khoản phạt này không còn cần đóng"); }

    /** The tuition line of the session in the paid invoice of its period; amount: its price now, after a change of mode. */
    private Optional<Charges.Item> item(UUID sessionId) {
        return jdbc.sql("""
                SELECT i.session_id, i.start_at, i.rank, i.mode, i.unit_price,
                       (SELECT sum(f.amount) FROM session_funds f JOIN charges t ON t.id = f.charge_id WHERE f.session_id = i.session_id AND (f.charge_id = c.id
                            OR t.kind = 'TOP_UP' AND t.plan_confirmed_at IS NOT NULL AND f.status NOT IN ('REFUNDING', 'REFUNDED', 'REVIEW'))) AS amount
                FROM charge_items i JOIN charges c ON c.id = i.charge_id
                WHERE i.session_id = ? AND c.status = 'PAID' AND c.kind IN ('PLAN', 'RENEWAL')""").param(sessionId).query(Charges.Item.class).optional();
    }
}
