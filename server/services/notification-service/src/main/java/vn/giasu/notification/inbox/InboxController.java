package vn.giasu.notification.inbox;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

@RestController
class InboxController {
    record NoticeRequest(@NotNull UUID recipientId, @NotBlank @Size(max = 64) String type, @NotBlank @Size(max = 200) String title,
                         @Size(max = 2000) String body, @Size(max = 32) String refType, UUID refId) {}
    record Notice(UUID id, String type, String title, String body, String refType, UUID refId, OffsetDateTime createdAt, OffsetDateTime readAt) {}

    record ReadRequest(@Size(min = 1, max = 200) List<@NotNull UUID> ids, UUID upTo) {}

    private static final String SELECT = "SELECT id, type, title, body, ref_type, ref_id, created_at, read_at FROM notifications";

    private final JdbcClient jdbc;

    InboxController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Called by business services (role SERVICE, path blocked at the gateway). */
    @PostMapping("/api/v1/notifications/internal")
    @ResponseStatus(HttpStatus.CREATED)
    void create(@Valid @RequestBody NoticeRequest r) {
        jdbc.sql("INSERT INTO notifications (id, recipient_id, type, title, body, ref_type, ref_id) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), r.recipientId(), r.type(), r.title(), r.body() == null ? "" : r.body(), r.refType(), r.refId())
                .update();
    }

    /** Newest first, 50 at a time. before: the last notice the caller has; the page goes on after it. */
    @GetMapping("/api/v1/notifications/me")
    List<Notice> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "false") boolean unreadOnly, @RequestParam(required = false) UUID before) {
        return jdbc.sql(SELECT + " " + """
                WHERE recipient_id = :me AND (NOT :unread OR read_at IS NULL) AND (cast(:before AS uuid) IS NULL
                    OR (created_at, id) < (SELECT b.created_at, b.id FROM notifications b WHERE b.id = :before AND b.recipient_id = :me))
                ORDER BY created_at DESC, id DESC LIMIT 50""")
                .param("me", me(jwt)).param("unread", unreadOnly).param("before", before, Types.OTHER).query(Notice.class).list();
    }

    @GetMapping("/api/v1/notifications/me/unread-count")
    long unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = ? AND read_at IS NULL")
                .param(me(jwt)).query(Long.class).single();
    }

    /**
     * Marks the named notices of the caller, or the notice upTo and every older one: a notice that arrived after the page was loaded
     * stays unread. Returns how many are still unread.
     */
    @PostMapping("/api/v1/notifications/me/read")
    @Transactional
    long markRead(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ReadRequest r) {
        if ((r.ids() == null) == (r.upTo() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_READ_SCOPE", "Cần đúng một trong hai: ids hoặc upTo");
        }
        var update = r.ids() != null
                ? jdbc.sql("UPDATE notifications SET read_at = app_now() WHERE recipient_id = :me AND read_at IS NULL AND id IN (:ids)").param("ids", r.ids())
                : jdbc.sql("""
                        UPDATE notifications SET read_at = app_now() WHERE recipient_id = :me AND read_at IS NULL
                          AND (created_at, id) <= (SELECT b.created_at, b.id FROM notifications b WHERE b.id = :upTo AND b.recipient_id = :me)""").param("upTo", r.upTo());
        update.param("me", me(jwt)).update();
        return unreadCount(jwt);
    }

    @PatchMapping("/api/v1/notifications/{id}/read")
    Notice markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        UUID me = me(jwt);
        int updated = jdbc.sql("UPDATE notifications SET read_at = coalesce(read_at, app_now()) WHERE id = ? AND recipient_id = ?").params(id, me).update();
        if (updated == 0) throw new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo");
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(Notice.class).single();
    }

    private static UUID me(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
