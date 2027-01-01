package vn.giasu.payment.recoveries;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.ledger.Ledger.State;

/**
 * Money settled with a tutor outside the payouts (spec 2026-12-10, mục 4.2): to get back after a refund of a paid session, or to give
 * after a won appeal. The money itself moves by hand; here an admin records it, and the ledger follows.
 */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class RecoveryController {
    /** RECOVERED: the tutor gave this much back. HARD_TO_RECOVER: given up, Lumi bears the rest. SETTLED: Lumi paid the tutor what it owed. */
    enum Kind { RECOVERED, HARD_TO_RECOVER, SETTLED }
    /** amount only for RECOVERED, which may come in parts; the other two always close the whole rest. */
    record EntryRequest(@NotNull Kind kind, @Positive Long amount, @NotBlank @Size(max = 1000) String note) {}
    record Recovery(UUID id, UUID receiptId, UUID sessionId, UUID planId, UUID tutorId, String direction, long amount, long recovered, String status,
                    boolean appealWon, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
    record Entry(UUID recoveryId, String kind, long amount, String note, UUID adminId, OffsetDateTime at) {}
    record RecoveryView(Recovery recovery, List<Entry> entries) {}
    /** amount: what the tutor got. at: when booking locked it again. caseId: null while an admin only checks the session. */
    record AtRisk(UUID receiptId, UUID sessionId, UUID planId, UUID tutorId, String kind, long amount, OffsetDateTime at, UUID caseId) {}

    private static final String SELECT = """
            SELECT r.id, r.receipt_id, r.session_id, c.plan_id, r.tutor_id, r.direction, r.amount, r.recovered, r.status, r.appeal_won, r.created_at, r.updated_at
            FROM recoveries r JOIN receipts p ON p.id = r.receipt_id JOIN charges c ON c.id = p.charge_id""";

    private final JdbcClient jdbc;
    private final Ledger ledger;

    RecoveryController(JdbcClient jdbc, Ledger ledger) {
        this.jdbc = jdbc;
        this.ledger = ledger;
    }

    /** Open ones first. */
    @GetMapping("/api/v1/payments/admin/recoveries")
    List<RecoveryView> list() {
        List<Entry> entries = jdbc.sql("SELECT recovery_id, kind, amount, note, admin_id, at FROM recovery_entries ORDER BY id").query(Entry.class).list();
        return jdbc.sql(SELECT + " ORDER BY r.status <> 'DUE', r.created_at DESC, r.id").query(Recovery.class).list().stream()
                .map(r -> new RecoveryView(r, entries.stream().filter(e -> e.recoveryId().equals(r.id())).toList())).toList();
    }

    /** Money the tutor already has while the session is under review again (P11, P14): nothing moves before the decision, but it may have to come back. */
    @GetMapping("/api/v1/payments/admin/at-risk")
    List<AtRisk> atRisk() {
        return jdbc.sql("""
                SELECT f.receipt_id, f.session_id, o.plan_id, f.tutor_id, f.kind, (f.amount * (100 - f.fee_percent) + 50) / 100 AS amount, o.at, o.case_id
                FROM session_funds f JOIN outcomes o ON o.subject_id = f.subject_id
                WHERE f.status = 'PAID_OUT' AND f.returned_at IS NULL AND o.outcome = 'LOCKED' ORDER BY o.at, f.session_id""").query(AtRisk.class).list();
    }

    @PostMapping("/api/v1/payments/admin/recoveries/{id}/entries")
    @Transactional
    List<RecoveryView> add(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody EntryRequest e) {
        UUID admin = UUID.fromString(jwt.getSubject());
        Recovery r = jdbc.sql(SELECT + " WHERE r.id = ? FOR UPDATE OF r").param(id).query(Recovery.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RECOVERY_NOT_FOUND", "Không tìm thấy khoản thu hồi"));
        if (!"DUE".equals(r.status())) throw new ApiException(HttpStatus.CONFLICT, "RECOVERY_CLOSED", "Khoản này đã xử lý xong");
        if (r.appealWon() && e.kind() == Kind.RECOVERED) {
            // What the tutor gave back before was already owed back to them; more would be owed too, and nothing would record it.
            throw new ApiException(HttpStatus.CONFLICT, "APPEAL_WON", "Gia sư đã thắng kháng nghị, không thu thêm. Ghi khó thu hồi để kết thúc");
        }
        boolean toTutor = "TO_TUTOR".equals(r.direction());
        boolean overpaid = toTutor && r.recovered() > r.amount(); // paid by hand, then a new decision left the tutor less
        if ((toTutor && !overpaid) != (e.kind() == Kind.SETTLED)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WRONG_KIND", "Cách xử lý không hợp với khoản này");
        }
        long rest = Math.abs(r.amount() - r.recovered());
        long amount = e.kind() == Kind.RECOVERED && e.amount() != null ? e.amount() : rest;
        if (amount > rest) throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MUCH", "Số tiền vượt quá phần còn phải thu");
        if (!overpaid) {
            State from = e.kind() == Kind.RECOVERED ? State.EXTERNAL : State.LOSS;
            ledger.byAdmin(from, e.kind() == Kind.SETTLED ? State.PAID_OUT : State.RECEIVABLE, amount, r.receiptId(), r.sessionId(), null, admin, e.kind().name());
        } else if (e.kind() == Kind.RECOVERED) { // the payment by hand undone; given up, it stays the loss it was booked as
            ledger.byAdmin(State.PAID_OUT, State.LOSS, amount, r.receiptId(), r.sessionId(), null, admin, e.kind().name());
        }
        jdbc.sql("INSERT INTO recovery_entries (recovery_id, kind, amount, note, admin_id) VALUES (?, ?, ?, ?, ?)")
                .params(id, e.kind().name(), amount, e.note().strip(), admin).update();
        jdbc.sql("UPDATE recoveries SET recovered = recovered + ?, status = ?, updated_at = app_now() WHERE id = ?")
                .params(e.kind() == Kind.HARD_TO_RECOVER ? 0 : overpaid ? -amount : amount, amount < rest ? "DUE" : e.kind().name(), id).update();
        return list();
    }
}
