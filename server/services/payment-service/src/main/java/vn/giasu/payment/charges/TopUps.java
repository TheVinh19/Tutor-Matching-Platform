package vn.giasu.payment.charges;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.BookingClient;

/**
 * Price of a session in the other study mode, and the invoice for an agreed slot change that costs more (TASK 6.5). Booking holds the
 * new times and says until when the difference can be paid; each QR lasts 10 minutes. Rank and fee stay those of the period (G06).
 */
@Service
public class TopUps {
    record ModePrice(UUID sessionId, long paid, long price) {}
    /** payable: booking still waits for the money and no invoice of the change is paid. */
    public record Change(UUID id, UUID planId, long amount, int sessions, String mode, String status, OffsetDateTime deadline, boolean payable) {}

    private final JdbcClient jdbc;
    private final Charges charges;
    private final BookingClient booking;

    TopUps(JdbcClient jdbc, Charges charges, BookingClient booking) {
        this.jdbc = jdbc;
        this.charges = charges;
        this.booking = booking;
    }

    List<ModePrice> modePrices(UUID planId, String mode) {
        return jdbc.sql("""
                SELECT f.session_id, sum(f.amount) AS paid, min(p.per_session) AS price
                FROM session_funds f JOIN charges c ON c.id = f.charge_id
                JOIN charge_items i ON i.charge_id = f.charge_id AND i.session_id = f.session_id JOIN rank_prices p ON p.rank = i.rank AND p.mode = ?
                WHERE c.plan_id = ? AND f.kind IN ('SESSION', 'TOP_UP') AND f.status IN ('HELD', 'LOCKED', 'ELIGIBLE') AND c.status = 'PAID'
                GROUP BY f.session_id""").params(mode, planId).query(ModePrice.class).list();
    }

    Change get(UUID learnerId, UUID id) {
        BookingClient.TopUp t = owned(learnerId, id);
        boolean paid = charges.latest(t.planId(), id).filter(c -> "PAID".equals(c.status())).isPresent();
        return new Change(id, t.planId(), t.amount(), t.sessions().size(), t.mode(), t.status(), t.expiresAt(), !paid && open(t));
    }

    Charges.Charge start(UUID learnerId, UUID id, String provider) {
        BookingClient.TopUp t = owned(learnerId, id);
        if (!open(t)) throw new ApiException(HttpStatus.CONFLICT, "TOP_UP_NOT_DUE", "Đề nghị đổi lịch này không còn chờ đóng thêm");
        int rank = jdbc.sql("SELECT i.rank FROM charge_items i JOIN charges c ON c.id = i.charge_id WHERE c.plan_id = ? AND c.status = 'PAID' AND c.kind IN ('PLAN', 'RENEWAL') LIMIT 1")
                .param(t.planId()).query(Integer.class).single();
        List<Charges.Item> items = t.sessions().stream().filter(s -> s.amount() > 0)
                .map(s -> new Charges.Item(s.id(), s.startAt(), rank, t.mode(), s.amount(), s.amount())).toList();
        Charges.Quote q = new Charges.Quote(t.planId(), t.tutorId(), id.toString(), rank, t.mode(), items.get(0).unitPrice(), t.amount(), t.expiresAt(), null, items, null);
        return charges.start(learnerId, Charges.TOP_UP, q, provider, "/learner/plans/" + t.planId() + "/slot-changes/" + id);
    }

    private BookingClient.TopUp owned(UUID learnerId, UUID id) {
        BookingClient.TopUp t = booking.topUp(id);
        if (!t.learnerId().equals(learnerId)) throw new ApiException(HttpStatus.FORBIDDEN, "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được thanh toán");
        return t;
    }

    private static boolean open(BookingClient.TopUp t) {
        return "AWAITING_PAYMENT".equals(t.status()) && t.amount() > 0 && t.expiresAt().isAfter(AppTime.now());
    }
}
