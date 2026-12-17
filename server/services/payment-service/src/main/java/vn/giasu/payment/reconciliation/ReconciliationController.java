package vn.giasu.payment.reconciliation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** The results of the daily comparison, and what admins did about them. */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class ReconciliationController {
    record RunRequest(@NotNull LocalDate day) {}
    record NoteRequest(@NotBlank @Size(max = 1000) String note) {}
    record DayView(LocalDate day, String source, String status, int checked, OffsetDateTime ranAt) {}
    record IssueView(long id, LocalDate day, String source, String kind, String ref, Long ours, Long theirs, String detail, OffsetDateTime foundAt,
                     OffsetDateTime resolvedAt, UUID resolvedBy, String note) {}
    record View(List<DayView> days, List<IssueView> issues) {}

    private final JdbcClient jdbc;
    private final Reconciliation reconciliation;

    ReconciliationController(JdbcClient jdbc, Reconciliation reconciliation) {
        this.jdbc = jdbc;
        this.reconciliation = reconciliation;
    }

    /** The last 31 days, all open issues and the latest closed ones. */
    @GetMapping("/api/v1/payments/admin/reconciliation")
    View view() {
        return new View(
                jdbc.sql("SELECT day, source, status, checked, ran_at FROM reconciliations WHERE day > (SELECT max(day) FROM reconciliations) - 31 ORDER BY day DESC, source")
                        .query(DayView.class).list(),
                jdbc.sql("""
                        SELECT id, day, source, kind, ref, ours, theirs, detail, found_at, resolved_at, resolved_by, note FROM reconciliation_issues
                        ORDER BY resolved_at IS NOT NULL, coalesce(resolved_at, found_at) DESC, id LIMIT 200""").query(IssueView.class).list());
    }

    @PostMapping("/api/v1/payments/admin/reconciliation/run")
    View run(@Valid @RequestBody RunRequest r) {
        if (!r.day().isBefore(AppTime.today())) throw new ApiException(HttpStatus.BAD_REQUEST, "DAY_NOT_OVER", "Chỉ đối soát được ngày đã kết thúc");
        reconciliation.again(r.day());
        return view();
    }

    /** Looked into by hand, for example money the admin returned outside the system. */
    @PostMapping("/api/v1/payments/admin/reconciliation/issues/{id}/resolve")
    View resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody NoteRequest r) {
        int closed = jdbc.sql("UPDATE reconciliation_issues SET resolved_at = app_now(), resolved_by = ?, note = ? WHERE id = ? AND resolved_at IS NULL")
                .params(UUID.fromString(jwt.getSubject()), r.note().strip(), id).update();
        if (closed == 0) throw new ApiException(HttpStatus.CONFLICT, "ISSUE_CLOSED", "Sai lệch này không còn mở");
        return view();
    }
}
