package vn.giasu.notification.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/** What an admin sees of the emails: which wait, which failed and why. The body of a notice stays with its reader. */
@RestController
@RequestMapping("/api/v1/notifications/admin/deliveries")
@PreAuthorize("hasRole('ADMIN')")
class DeliveryAdminController {
    enum Status { PENDING, FAILED, SENT }
    record Delivery(UUID noticeId, UUID recipientId, String type, String title, String status, int attempts, OffsetDateTime nextTryAt,
                    OffsetDateTime sentAt, String error, OffsetDateTime createdAt, OffsetDateTime returnedAt, String returnReason) {}
    record ReturnedRequest(@NotBlank @Size(max = 500) String reason) {}
    /** pending: waiting, of which retrying have failed at least once. */
    record Deliveries(long pending, long retrying, long failed, List<Delivery> items) {}
    private record Counts(long pending, long retrying, long failed) {}

    private static final int PAGE = 50;
    private static final String SELECT = """
            SELECT d.notice_id, d.recipient_id, n.type, n.title, d.status, d.attempts, d.next_try_at, d.sent_at, d.error, d.created_at,
                   d.returned_at, d.return_reason
            FROM deliveries d JOIN notifications n ON n.id = d.notice_id WHERE d.channel = 'EMAIL'""";

    private final JdbcClient jdbc;
    private final Results results;

    DeliveryAdminController(JdbcClient jdbc, Results results) {
        this.jdbc = jdbc;
        this.results = results;
    }

    @GetMapping
    Deliveries list(@RequestParam Status status, @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        Counts c = jdbc.sql("""
                SELECT count(*) FILTER (WHERE status = 'PENDING') AS pending, count(*) FILTER (WHERE status = 'PENDING' AND error IS NOT NULL) AS retrying,
                    count(*) FILTER (WHERE status = 'FAILED') AS failed FROM deliveries WHERE channel = 'EMAIL' AND status <> 'SENT'""")
                .query(Counts.class).single();
        return new Deliveries(c.pending(), c.retrying(), c.failed(),
                jdbc.sql(SELECT + " AND d.status = ? ORDER BY d.created_at DESC, d.notice_id LIMIT " + PAGE + " OFFSET ?")
                        .params(status.name(), page * PAGE).query(Delivery.class).list());
    }

    /** One more try now, for an email given up or waiting for its next try. One already sent stays as it is, and so does one being sent. */
    @PostMapping("/{noticeId}/retry")
    Delivery retry(@PathVariable UUID noticeId) {
        int again = jdbc.sql("UPDATE deliveries SET status = 'PENDING', next_try_at = real_now() WHERE notice_id = ? AND channel = 'EMAIL' AND (status = 'FAILED' OR status = 'PENDING' AND error IS NOT NULL)")
                .param(noticeId).update();
        Delivery d = get(noticeId);
        if (again == 0 && "SENT".equals(d.status())) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_SENT", "Email này đã gửi được rồi");
        return d;
    }

    /** SMTP took it and a "not delivered" email came back later: the admin says so, and whoever counted a deadline from it is told. */
    @PostMapping("/{noticeId}/returned")
    @Transactional
    Delivery returned(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID noticeId, @Valid @RequestBody ReturnedRequest r) {
        UUID admin = UUID.fromString(jwt.getSubject());
        String reason = r.reason().strip();
        int marked = jdbc.sql("""
                UPDATE deliveries SET status = 'FAILED', error = 'RETURNED', sent_at = NULL, returned_at = app_now(), returned_by = ?, return_reason = ?
                WHERE notice_id = ? AND channel = 'EMAIL' AND status = 'SENT'""").params(admin, reason, noticeId).update();
        Delivery d = get(noticeId);
        if (marked == 0) throw new ApiException(HttpStatus.CONFLICT, "NOT_SENT", "Chỉ đánh dấu được email đã gửi");
        results.returned(noticeId, d.recipientId(), reason, admin, d.returnedAt());
        return d;
    }

    private Delivery get(UUID noticeId) {
        return jdbc.sql(SELECT + " AND d.notice_id = ?").param(noticeId).query(Delivery.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND", "Không tìm thấy email này"));
    }
}
