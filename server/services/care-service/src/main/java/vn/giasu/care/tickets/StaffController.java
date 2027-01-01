package vn.giasu.care.tickets;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.care.Caller;
import vn.giasu.care.Category;
import vn.giasu.care.Clients;
import vn.giasu.care.Clients.Links;
import vn.giasu.care.tickets.TicketDesk.Classify;
import vn.giasu.care.tickets.TicketViews.Line;
import vn.giasu.care.tickets.TicketViews.StaffTicket;
import vn.giasu.care.tickets.Tickets.Row;
import vn.giasu.care.tickets.Tickets.Search;
import vn.giasu.common.security.StaffAccounts;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** P18 support requests as customer care staff (SUPPORT) work on them, and what an admin may do to the same ones. */
@RestController
class StaffController {
    enum View { QUEUE, MINE, OVERDUE, ADMIN, ALL }
    enum Priority { NORMAL, HIGH, URGENT }

    record PresenceRequest(Boolean accepting) {}
    /** mine: requests of the caller that wait for an answer. */
    record Counts(boolean accepting, long queue, long mine, long overdue, long resolvedToday) {}
    record VersionRequest(@NotNull Integer version) {}
    record TransferRequest(@NotNull Integer version, UUID toStaffId, @NotBlank @Size(max = 2000) String note) {}
    record ClassifyRequest(@NotNull Integer version, @Size(max = 200) @Pattern(regexp = "(?s).*\\S.*") String subject, Category category, Priority priority,
                           UUID planId, UUID sessionId) {}
    record NoteRequest(@NotBlank @Size(max = 2000) String note) {}
    record EscalateRequest(@NotNull Integer version, @NotBlank @Size(max = 2000) String summary) {}
    record DraftRequest(@NotNull Integer version, @NotBlank @Size(max = 2000) String reason) {}
    record ResolveRequest(@NotNull Integer version, @NotNull Category category, long lastMessageId) {}
    record AnswerRequest(@NotNull Integer version, @NotBlank @Size(max = 2000) String note) {}
    record StaffRow(UUID accountId, String name, boolean online, OffsetDateTime lastSeenAt) {}
    /** active: the account is not disabled. One that is keeps its place in reports and in the access log. */
    record StaffMember(UUID accountId, String name, boolean online, OffsetDateTime lastSeenAt, boolean active) {}

    private final Tickets tickets;
    private final TicketDesk desk;
    private final Clients clients;
    private final JdbcClient jdbc;
    private final StaffAccounts accounts;

    StaffController(Tickets tickets, TicketDesk desk, Clients clients, JdbcClient jdbc, StaffAccounts accounts) {
        this.tickets = tickets;
        this.desk = desk;
        this.clients = clients;
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    /** Sent about once a minute while a staff page is open. accepting left out keeps the switch as it is. Real time, not the demo clock. */
    @PostMapping("/api/v1/care/support/presence")
    @PreAuthorize("hasRole('SUPPORT')")
    Counts presence(@AuthenticationPrincipal Jwt jwt, @RequestBody PresenceRequest r) {
        Caller staff = Caller.of(jwt);
        jdbc.sql("""
                INSERT INTO support_staff (account_id, name, accepting) VALUES (:id, :name, coalesce(:accepting, false))
                ON CONFLICT (account_id) DO UPDATE SET name = excluded.name, last_seen_at = real_now(), accepting = coalesce(:accepting, support_staff.accepting)""")
                .param("id", staff.id()).param("name", staff.login()).param("accepting", r.accepting(), java.sql.Types.BOOLEAN).update();
        return counts(staff);
    }

    @GetMapping("/api/v1/care/support/stats/me")
    @PreAuthorize("hasRole('SUPPORT')")
    Counts mine(@AuthenticationPrincipal Jwt jwt) { return counts(Caller.of(jwt)); }

    @GetMapping("/api/v1/care/support/staff")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    List<StaffMember> staff() {
        List<StaffRow> rows = jdbc.sql("""
                SELECT account_id, name, accepting AND last_seen_at > real_now() - interval '90 seconds' AS online, last_seen_at FROM support_staff
                ORDER BY online DESC, name""").query(StaffRow.class).list();
        // shortcut: asks identity one by one, fine for a handful of staff; ask for all at once when there are dozens.
        return rows.stream().map(s -> new StaffMember(s.accountId(), s.name(), s.online(), s.lastSeenAt(), accounts.active(s.accountId()))).toList();
    }

    /** Codes, subjects and states of every request; the conversation itself follows TicketDesk.readable. */
    @GetMapping("/api/v1/care/support/tickets")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    List<Line> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "ALL") View view, @RequestParam(required = false) TicketFlow.Status status,
                    @RequestParam(required = false) String category, @RequestParam(required = false) Priority priority, @RequestParam(required = false) UUID authorId,
                    @RequestParam(required = false) Long before) {
        return find(jwt, view, status, category, priority, authorId, null, before);
    }

    /** The same by a form, with q: what staff type is often a name or a phone, which must not be in a URL and so in a log. */
    @PostMapping("/api/v1/care/support/tickets/search")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    List<Line> search(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "ALL") View view, @RequestParam(required = false) TicketFlow.Status status,
                      @RequestParam(required = false) String category, @RequestParam(required = false) Priority priority, @RequestParam(required = false) UUID authorId,
                      @RequestParam(required = false) String q, @RequestParam(required = false) Long before, HttpServletRequest request) {
        if (request.getQueryString() != null) throw new ApiException(HttpStatus.BAD_REQUEST, "SEARCH_IN_URL", "Gửi nội dung tìm kiếm trong form (POST), không đặt trên URL");
        return find(jwt, view, status, category, priority, authorId, q, before);
    }

    private List<Line> find(Jwt jwt, View view, TicketFlow.Status status, String category, Priority priority, UUID authorId, String q, Long before) {
        return tickets.search(new Search(view.name(), Caller.of(jwt).id(), status == null ? null : status.name(), category, priority == null ? null : priority.name(),
                authorId, q, before)).stream().map(Line::of).toList();
    }

    @PostMapping("/api/v1/care/support/tickets/{id}/claim")
    @PreAuthorize("hasRole('SUPPORT')")
    StaffTicket claim(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        seen(jwt);
        desk.claim(id, Caller.of(jwt));
        return ticket(id);
    }

    @PostMapping("/api/v1/care/support/tickets/{id}/takeover")
    @PreAuthorize("hasRole('SUPPORT')")
    StaffTicket takeOver(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        seen(jwt);
        desk.takeOver(id, Caller.of(jwt), r.version());
        return ticket(id);
    }

    @PostMapping("/api/v1/care/support/tickets/{id}/transfer")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    StaffTicket transfer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody TransferRequest r) {
        if (r.toStaffId() != null && !accounts.active(r.toStaffId())) throw new ApiException(HttpStatus.CONFLICT, "STAFF_DISABLED", "Tài khoản nhân viên này đã bị khóa, bạn chọn người khác");
        desk.transfer(id, Caller.of(jwt), r.version(), r.toStaffId(), r.note().strip());
        return ticket(id);
    }

    /** planId and sessionId are checked against the author of the request, who is read from the request, not from the caller. */
    @PatchMapping("/api/v1/care/support/tickets/{id}")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    StaffTicket classify(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ClassifyRequest r) {
        Caller caller = Caller.of(jwt);
        Links links = null;
        if (r.planId() != null || r.sessionId() != null) {
            Row t = TicketDesk.inCharge(tickets.get(id), caller);
            links = clients.links(t.authorId(), r.planId(), r.sessionId(), null);
        }
        desk.classify(id, caller, r.version(), new Classify(r.subject() == null ? null : r.subject().strip(), r.category(),
                r.priority() == null ? null : r.priority().name(), links));
        return ticket(id);
    }

    @PostMapping("/api/v1/care/support/tickets/{id}/notes")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    void note(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody NoteRequest r) { desk.note(id, Caller.of(jwt), r.note().strip()); }

    @PostMapping("/api/v1/care/support/tickets/{id}/escalate")
    @PreAuthorize("hasRole('SUPPORT')")
    StaffTicket escalate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody EscalateRequest r) {
        desk.escalate(id, Caller.of(jwt), r.version(), r.summary().strip());
        return ticket(id);
    }

    /** The text the other party of the lesson will read, for the author to agree to first. */
    @PostMapping("/api/v1/care/support/tickets/{id}/case-draft")
    @PreAuthorize("hasRole('SUPPORT')")
    StaffTicket draftCase(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DraftRequest r) {
        desk.draftCase(id, Caller.of(jwt), r.version(), r.reason().strip());
        return ticket(id);
    }

    @PostMapping("/api/v1/care/support/tickets/{id}/resolve")
    @PreAuthorize("hasRole('SUPPORT')")
    StaffTicket resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ResolveRequest r) {
        desk.resolve(id, Caller.of(jwt), r.version(), r.category(), r.lastMessageId());
        return ticket(id);
    }

    /** The admin's answer to an escalated request, read by staff only. */
    @PostMapping("/api/v1/care/admin/tickets/{id}/answer")
    @PreAuthorize("hasRole('ADMIN')")
    StaffTicket answer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AnswerRequest r) {
        desk.adminAnswer(id, Caller.of(jwt), r.version(), r.note().strip());
        return ticket(id);
    }

    private StaffTicket ticket(UUID id) { return StaffTicket.of(tickets.get(id)); }

    /** Taking work is a sign of life too, so nobody can take the request away in the next moment. */
    private void seen(Jwt jwt) {
        Caller staff = Caller.of(jwt);
        jdbc.sql("""
                INSERT INTO support_staff (account_id, name) VALUES (?, ?)
                ON CONFLICT (account_id) DO UPDATE SET name = excluded.name, last_seen_at = real_now()""").params(staff.id(), staff.login()).update();
    }

    private Counts counts(Caller staff) {
        return jdbc.sql("""
                SELECT coalesce((SELECT accepting FROM support_staff WHERE account_id = :me), false) AS accepting,
                       count(*) FILTER (WHERE status = 'NEW') AS queue,
                       count(*) FILTER (WHERE assignee_id = :me AND reply_due_at IS NOT NULL AND status NOT IN ('RESOLVED', 'CLOSED')) AS mine,
                       count(*) FILTER (WHERE reply_due_at < app_now() AND status NOT IN ('RESOLVED', 'CLOSED')) AS overdue,
                       count(*) FILTER (WHERE resolved_by = :me AND resolved_at >= :today) AS resolved_today
                FROM tickets""").param("me", staff.id()).param("today", AppTime.today().atStartOfDay(AppTime.VN).toOffsetDateTime()).query(Counts.class).single();
    }
}
