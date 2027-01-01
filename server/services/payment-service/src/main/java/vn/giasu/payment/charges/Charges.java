package vn.giasu.payment.charges;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.BookingClient;
import vn.giasu.payment.fees.Fees;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.SepayClient;
import vn.giasu.payment.partner.VnpayClient;

/**
 * Invoices of a study period (spec 2026-12-10, mục 4.1): price per session, and one open request per proposal. What was paid on them
 * is in Receipts.
 */
@Service
public class Charges {
    static final Duration PAY_WINDOW = Duration.ofMinutes(10);
    static final String PARTNER_MOCK = "PARTNER_MOCK";
    static final String SEPAY_SANDBOX = "SEPAY_SANDBOX";
    static final String VNPAY_SANDBOX = "VNPAY_SANDBOX";
    static final String PENALTY = "PENALTY";
    static final String TOP_UP = "TOP_UP";

    public record Item(UUID sessionId, OffsetDateTime startAt, int rank, String mode, long unitPrice, long amount) {}
    /** OFF: no settings. CLOCK_AHEAD: the demo clock has left real time, or is about to. */
    public enum Sepay { READY, CLOCK_AHEAD, OFF }
    /** renewedFrom: a renewal period (P09) is charged the same way, as kind RENEWAL. sepay: whether that channel can be chosen now. */
    public record Quote(UUID planId, UUID tutorId, String planVersion, int rank, String mode, long unitPrice, long amount, OffsetDateTime holdExpiresAt,
                        UUID renewedFrom, List<Item> items, Sepay sepay) {}
    /** code: names the invoice to people and in a bank transfer. planVersion: what is paid for, the proposal or the id of the penalty or slot change. */
    public record Charge(UUID id, String code, UUID planId, String planVersion, UUID learnerId, UUID tutorId, String kind, long amount, String provider,
                         String payUrl, OffsetDateTime expiresAt, String status, OffsetDateTime planConfirmedAt, OffsetDateTime createdAt) {}

    static final String SELECT = """
            SELECT id, code, plan_id, plan_version, learner_id, tutor_id, kind, amount, provider, pay_url, expires_at, status, plan_confirmed_at, created_at
            FROM charges""";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final BookingClient booking;
    private final PartnerClient partner;
    private final SepayClient sepay;
    private final VnpayClient vnpay;
    private final Fees fees;
    private final String webUrl;

    Charges(JdbcClient jdbc, TransactionTemplate tx, BookingClient booking, PartnerClient partner, SepayClient sepay, VnpayClient vnpay,
            Fees fees, @Value("${payment.web-url}") String webUrl) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.booking = booking;
        this.partner = partner;
        this.sepay = sepay;
        this.vnpay = vnpay;
        this.fees = fees;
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
        return new Quote(planId, q.tutorId(), q.version(), q.rank(), q.mode(), unit, amount, q.holdExpiresAt(), q.renewedFrom(), items, sepayState());
    }

    /** Inside a transaction the clock row stays locked: a jump announced meanwhile waits and then sees the new invoice. */
    Sepay sepayState() { return state(sepay.configured()); }

    /** SePay and VNPAY both run on real time, so the demo clock rules both out alike. */
    private Sepay state(boolean configured) {
        if (!configured) return Sepay.OFF;
        boolean realTime = jdbc.sql("SELECT shift = interval '0' AND coalesce(sepay_blocked_until <= app_now(), true) FROM demo_clock FOR SHARE")
                .query(Boolean.class).single();
        return realTime ? Sepay.READY : Sepay.CLOCK_AHEAD;
    }

    /**
     * "Xác nhận và thanh toán": the open request of this proposal if there is one (same page, same deadline), otherwise a new one.
     * Choosing the other channel closes the open request. Never a second request once the proposal is paid.
     */
    public Charge start(UUID learnerId, UUID planId, String provider) {
        Quote q = quote(learnerId, planId);
        return start(learnerId, q.renewedFrom() == null ? "PLAN" : "RENEWAL", q, provider, "/learner/plans/" + planId + "/payment");
    }

    /** returnPath: the page of the web app the partner sends the learner back to. */
    Charge start(UUID learnerId, String kind, Quote q, String provider, String returnPath) {
        Charge c = tx.execute(s -> open(learnerId, kind, q, provider));
        if (PARTNER_MOCK.equals(c.provider()) && c.payUrl() == null) {
            String url = partner.createCharge(c.id(), c.amount(), c.expiresAt(), webUrl + returnPath, c.code());
            jdbc.sql("UPDATE charges SET pay_url = ? WHERE id = ?").params(url, c.id()).update();
            c = get(c.id());
        }
        if (VNPAY_SANDBOX.equals(c.provider()) && c.payUrl() == null) {
            String url = vnpay.payUrl(c.code(), c.amount(), c.createdAt(), c.expiresAt(), webUrl + returnPath);
            jdbc.sql("UPDATE charges SET pay_url = ? WHERE id = ?").params(url, c.id()).update();
            c = get(c.id());
        }
        return c;
    }

    private Charge open(UUID learnerId, String kind, Quote q, String provider) {
        // One at a time per plan, also while it has no invoice to lock: a double click gets the same one, and an answer to it is not missed.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").param(q.planId().toString()).query((rs, i) -> 0).single();
        // Same row locks as Receipts.record: a report landing between the checks below would otherwise let a paid request look absent.
        jdbc.sql("SELECT id FROM charges WHERE plan_id = ? AND plan_version = ? FOR UPDATE").params(q.planId(), q.planVersion())
                .query(UUID.class).list();
        boolean paid = jdbc.sql("""
                SELECT count(*) FROM charges WHERE plan_id = ? AND plan_version = ? AND status = 'PAID'""")
                .params(q.planId(), q.planVersion()).query(Long.class).single() > 0;
        if (paid) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PAID", PENALTY.equals(kind) ? "Khoản phạt này đã được đóng"
                    : TOP_UP.equals(kind) ? "Phần chênh này đã được đóng, đang đổi lịch học" : "Kế hoạch này đã được thanh toán, đang xác nhận lịch học");
        }
        // The invoice the learner is shown (latest) is being looked into: that money may have been taken already.
        boolean unverified = latest(q.planId(), List.of("PLAN", "RENEWAL").contains(kind) ? null : UUID.fromString(q.planVersion()))
                .filter(c -> jdbc.sql("SELECT status = 'FAILED' AND fail_reason IS NOT DISTINCT FROM ? FROM charges WHERE id = ?")
                        .params(VnpayPayments.SUSPICIOUS, c.id()).query(Boolean.class).single()).isPresent();
        if (unverified) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_UNVERIFIED",
                    "VNPAY đang xác minh giao dịch trước, tiền có thể đã bị trừ. Vui lòng không trả lại lần nữa, hãy liên hệ Lumi để được kiểm tra");
        }
        // Booking may have closed the penalty since the caller looked; locked, so that closing it now also closes the invoice made here.
        if (PENALTY.equals(kind) && !jdbc.sql("SELECT outcome = 'DUE' AND deadline > app_now() FROM outcomes WHERE subject_id = ?::uuid FOR SHARE")
                .param(q.planVersion()).query(Boolean.class).single()) throw Penalties.notDue();
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', updated_at = app_now() WHERE plan_id = ? AND plan_version = ? AND status = 'PENDING' AND expires_at <= app_now()")
                .params(q.planId(), q.planVersion()).update();
        Optional<Charge> open = pending(q.planId(), q.planVersion());
        if (open.isPresent() && open.get().provider().equals(provider)) return open.get();
        if (SEPAY_SANDBOX.equals(provider)) {
            switch (sepayState()) {
                case OFF -> throw new ApiException(HttpStatus.CONFLICT, "SEPAY_UNAVAILABLE", "Chưa cấu hình SePay Sandbox, chọn đối tác giả lập");
                case CLOCK_AHEAD -> throw new ApiException(HttpStatus.CONFLICT, "SEPAY_UNAVAILABLE",
                        "Đồng hồ demo đang đi trước, SePay dùng giờ thật. Chọn đối tác giả lập");
                case READY -> { }
            }
        }
        if (VNPAY_SANDBOX.equals(provider)) {
            switch (state(vnpay.configured())) {
                case OFF -> throw new ApiException(HttpStatus.CONFLICT, "VNPAY_UNAVAILABLE", "Chưa cấu hình VNPAY Sandbox nên chưa thanh toán được");
                case CLOCK_AHEAD -> throw new ApiException(HttpStatus.CONFLICT, "VNPAY_UNAVAILABLE",
                        "Đồng hồ demo đang đi trước, VNPAY dùng giờ thật nên chưa thanh toán được. Đặt lại demo rồi thử lại");
                case READY -> { }
            }
        }
        // Closed as of now: a transfer already made still counts, one made later goes back.
        open.ifPresent(o -> jdbc.sql("UPDATE charges SET status = 'EXPIRED', expires_at = app_now(), updated_at = app_now() WHERE id = ?").param(o.id()).update());

        UUID id = UUID.randomUUID();
        OffsetDateTime now = AppTime.now();
        OffsetDateTime expires = now.plus(PAY_WINDOW).isBefore(q.holdExpiresAt()) ? now.plus(PAY_WINDOW) : q.holdExpiresAt();
        jdbc.sql("""
                INSERT INTO charges (id, code, plan_id, plan_version, learner_id, tutor_id, kind, amount, fee_percent, provider, expires_at, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')""")
                .params(id, code(id), q.planId(), q.planVersion(), learnerId, q.tutorId(), kind, q.amount(),
                        fee(kind, q.planId()), provider, expires).update();
        for (Item i : q.items()) {
            jdbc.sql("INSERT INTO charge_items (charge_id, session_id, start_at, rank, mode, unit_price, amount) VALUES (?, ?, ?, ?, ?, ?, ?)")
                    .params(id, i.sessionId(), i.startAt(), i.rank(), i.mode(), i.unitPrice(), i.amount()).update();
        }
        long sum = jdbc.sql("SELECT coalesce(sum(amount), 0) FROM charge_items WHERE charge_id = ?").param(id).query(Long.class).single();
        if (sum != q.amount() || sum <= 0) throw new IllegalStateException("Charge items " + sum + " do not add up to " + q.amount());
        return get(id);
    }

    /** Platform fee: none on a penalty, that of the period on what is paid on top of it, today's otherwise. */
    private int fee(String kind, UUID planId) {
        return switch (kind) {
            case PENALTY -> 0;
            case TOP_UP -> jdbc.sql("SELECT fee_percent FROM charges WHERE plan_id = ? AND status = 'PAID' AND kind IN ('PLAN', 'RENEWAL')")
                    .param(planId).query(Integer.class).single();
            default -> fees.current();
        };
    }

    /** Letters and digits only: banks drop anything else from a transfer's content. */
    static String code(UUID id) { return "LUMI" + id.toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT); }

    public Optional<Charge> pending(UUID planId, String version) {
        return jdbc.sql(SELECT + " WHERE plan_id = ? AND plan_version = ? AND status = 'PENDING'").params(planId, version).query(Charge.class).optional();
    }

    public Charge get(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(Charge.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CHARGE_NOT_FOUND", "Không tìm thấy giao dịch"));
    }

    /** The invoice that matters now, of the period itself or of one of its penalties or slot changes (version): the paid one,
     * otherwise one VNPAY is looking into, also when a newer one was made before VNPAY said so, otherwise the latest. */
    public Optional<Charge> latest(UUID planId, UUID version) {
        return jdbc.sql(SELECT + """
                 WHERE plan_id = :plan AND CASE WHEN :version::text IS NULL THEN kind IN ('PLAN', 'RENEWAL') ELSE plan_version = :version END
                ORDER BY (status = 'PAID') DESC, (status = 'FAILED' AND fail_reason IS NOT DISTINCT FROM :suspicious) DESC, created_at DESC, id LIMIT 1""")
                .param("plan", planId).param("suspicious", VnpayPayments.SUSPICIOUS).param("version", version == null ? null : version.toString()).query(Charge.class).optional();
    }

    public List<Item> items(UUID chargeId) {
        return jdbc.sql("SELECT session_id, start_at, rank, mode, unit_price, amount FROM charge_items WHERE charge_id = ? ORDER BY start_at")
                .param(chargeId).query(Item.class).list();
    }

    /** reason: what the checkout page reported, or null. Returns false when the invoice was no longer open. */
    boolean fail(UUID id, String reason) {
        return jdbc.sql("UPDATE charges SET status = 'FAILED', fail_reason = ?, updated_at = app_now() WHERE id = ? AND status = 'PENDING'").params(reason, id).update() > 0;
    }

    /**
     * VNPAY may have taken the money and is looking into it. It can say so after a lookup or the deadline closed the invoice, so a closed
     * one takes it too, unless money was already recorded for it. Returns false when nothing changed.
     */
    boolean suspect(UUID id) {
        return jdbc.sql("""
                UPDATE charges SET status = 'FAILED', fail_reason = :reason, updated_at = app_now()
                WHERE id = :id AND status IN ('PENDING', 'EXPIRED', 'FAILED') AND (status <> 'FAILED' OR fail_reason IS DISTINCT FROM :reason)
                  AND NOT EXISTS (SELECT 1 FROM receipts WHERE charge_id = :id)""").param("id", id).param("reason", VnpayPayments.SUSPICIOUS).update() > 0;
    }

    Optional<Charge> forUpdate(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ? FOR UPDATE").param(id).query(Charge.class).optional();
    }
}
