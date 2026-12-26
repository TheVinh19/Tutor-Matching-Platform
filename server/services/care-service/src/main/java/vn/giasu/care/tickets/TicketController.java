package vn.giasu.care.tickets;

import static java.lang.Boolean.TRUE;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.care.Caller;
import vn.giasu.care.Category;
import vn.giasu.care.Clients;
import vn.giasu.care.Clients.Links;
import vn.giasu.care.tickets.TicketDesk.NewTicket;
import vn.giasu.care.tickets.TicketDesk.Opened;
import vn.giasu.care.tickets.TicketViews.AuthorThread;
import vn.giasu.care.tickets.TicketViews.AuthorTicket;
import vn.giasu.care.tickets.TicketViews.Rating;
import vn.giasu.care.tickets.TicketViews.StaffThread;
import vn.giasu.care.tickets.TicketViews.StaffTicket;
import vn.giasu.care.tickets.TicketViews.Transcript;
import vn.giasu.care.tickets.Tickets.Message;
import vn.giasu.care.tickets.Tickets.Row;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** P18 support requests as learners and tutors use them, and the conversation both sides read and write. */
@RestController
class TicketController {
    /** CHATBOT is not here: only ai-service opens those, through the internal API. */
    enum Source { WEB, CHAT }
    enum AuthorRole { LEARNER, TUTOR }

    record CreateRequest(@NotNull UUID clientId, @NotNull Source source, Category category, @Size(max = 200) String subject,
                         @NotBlank @Size(max = 4000) String body, UUID planId, UUID sessionId, UUID chargeId, UUID previousId, Boolean force) {}
    record MessageRequest(@NotNull UUID clientId, @NotBlank @Size(max = 4000) String body, Boolean waitForUser) {}
    record ReadRequest(long lastId) {}
    record VersionRequest(@NotNull Integer version) {}
    record ReopenRequest(@NotBlank @Size(max = 2000) String reason) {}
    record RatingRequest(@Min(1) @Max(5) int stars, @Size(max = 1000) String comment, Boolean badAttitude, Boolean unresolved) {}
    /** body: the author's own description; turns: what they asked the assistant before and chose to send along, oldest first. */
    record InternalTicketRequest(@NotNull UUID authorId, @NotNull AuthorRole authorRole, @NotBlank @Size(max = 4000) String body, UUID sourceRef,
                                 @Size(max = 10) List<@NotNull @Valid SentTurn> turns) {}
    record SentTurn(@NotBlank @Size(max = 4000) String question, @NotBlank @Size(max = 4000) String answer) {}
    /** replyBy: when a request sent now is answered at the latest. */
    record SupportStatus(boolean online, boolean inHours, OffsetDateTime nextOpenAt, OffsetDateTime replyBy) {}

    private final Tickets tickets;
    private final TicketDesk desk;
    private final CaseSync cases;
    private final Clients clients;
    private final JdbcClient jdbc;

    TicketController(Tickets tickets, TicketDesk desk, CaseSync cases, Clients clients, JdbcClient jdbc) {
        this.tickets = tickets;
        this.desk = desk;
        this.cases = cases;
        this.clients = clients;
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/care/support-status")
    SupportStatus status() {
        OffsetDateTime now = AppTime.now();
        return new SupportStatus(staffReady(), SupportHours.isOpen(now), SupportHours.nextOpen(now), SupportHours.deadline(now));
    }

    /** The author's name and what the request is about come from other services before the transaction starts. */
    @PostMapping("/api/v1/care/tickets")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    AuthorTicket create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest r) {
        Caller author = Caller.of(jwt);
        Optional<UUID> made = desk.created(author.id(), r.clientId());
        if (made.isPresent()) return AuthorTicket.of(tickets.get(made.get()));
        Category category = r.category() == null ? Category.OTHER : r.category();
        if (category.tutorOnly() && !"TUTOR".equals(author.role())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "Không tìm thấy nhóm vấn đề này");
        }
        Links links = links(author.id(), r.planId(), r.sessionId(), r.chargeId());
        String body = r.body().strip();
        String subject = r.subject() == null || r.subject().isBlank() ? firstLine(body) : r.subject().strip();
        Opened opened = desk.create(author.id(), author.role(), clients.accountName(author.id(), author.role()),
                new NewTicket(r.clientId(), r.source().name(), category, subject, body, links, r.previousId(), null, TRUE.equals(r.force()), List.of()));
        return AuthorTicket.of(tickets.get(opened.id()));
    }

    /** 20 a page, newest first; before: the number of the last one shown. */
    @GetMapping("/api/v1/care/tickets/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<AuthorTicket> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Long before) {
        return tickets.ofAuthor(Caller.of(jwt).id(), before).stream().map(AuthorTicket::of).toList();
    }

    @GetMapping("/api/v1/care/tickets/{id}")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    AuthorTicket one(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return AuthorTicket.of(TicketDesk.own(tickets.get(id), Caller.of(jwt))); }

    /** The conversation and its state, asked for every few seconds. The answer has another type for staff, with notes and events. */
    @GetMapping("/api/v1/care/tickets/{id}/messages")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR', 'SUPPORT', 'ADMIN')")
    Object thread(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(required = false) Long after, @RequestParam(required = false) Long before) {
        Caller caller = Caller.of(jwt);
        Row t = tickets.get(id);
        if (caller.admin() || caller.support()) {
            TicketDesk.readable(t, caller);
            return new StaffThread(StaffTicket.of(t), tickets.messages(id, after, before), tickets.events(id));
        }
        TicketDesk.own(t, caller);
        // Every 15 seconds at most, so that asking for messages does not queue behind sending them.
        jdbc.sql("UPDATE tickets SET author_seen_at = real_now() WHERE id = ? AND (author_seen_at IS NULL OR author_seen_at < real_now() - interval '15 seconds')").param(id).update();
        boolean waiting = "NEW".equals(t.status());
        return new AuthorThread(AuthorTicket.of(t), tickets.messages(id, after, before), waiting ? staffReady() : t.staffOnline(), waiting ? tickets.ahead(t) : null,
                t.caseDraft(), t.confirming(), rating(id));
    }

    @PostMapping("/api/v1/care/tickets/{id}/messages")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR', 'SUPPORT')")
    Message send(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody MessageRequest r) {
        Caller caller = Caller.of(jwt);
        String body = r.body().strip();
        return tickets.message(caller.support() ? desk.answer(id, caller, r.clientId(), body, TRUE.equals(r.waitForUser()), m -> {}) : desk.say(id, caller, r.clientId(), body, m -> {}));
    }

    /** Only forward, and never past the last message there is. */
    @PostMapping("/api/v1/care/tickets/{id}/read")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR', 'SUPPORT')")
    void read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody ReadRequest r) {
        Caller caller = Caller.of(jwt);
        Row t = tickets.get(id);
        if (caller.support()) TicketDesk.inCharge(t, caller);
        else TicketDesk.own(t, caller);
        String column = caller.support() ? "staff_read_id" : "author_read_id";
        jdbc.sql("UPDATE tickets SET " + column + " = greatest(" + column + ", least(?, (SELECT coalesce(max(id), 0) FROM ticket_messages WHERE ticket_id = ?))) WHERE id = ?")
                .params(r.lastId(), id, id).update();
    }

    /** The case is opened while the caller waits; if booking does not answer, the request stays confirming and CaseSync tries again. */
    @PostMapping("/api/v1/care/tickets/{id}/case/confirm")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    AuthorTicket confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        desk.startConfirm(id, Caller.of(jwt), r.version());
        cases.open(id);
        return AuthorTicket.of(tickets.get(id));
    }

    @PostMapping("/api/v1/care/tickets/{id}/case/decline")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    AuthorTicket decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        desk.declineCase(id, Caller.of(jwt), r.version());
        return AuthorTicket.of(tickets.get(id));
    }

    @PostMapping("/api/v1/care/tickets/{id}/close")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    AuthorTicket close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        desk.close(id, Caller.of(jwt));
        return AuthorTicket.of(tickets.get(id));
    }

    @PostMapping("/api/v1/care/tickets/{id}/reopen")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    AuthorTicket reopen(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReopenRequest r) {
        desk.reopen(id, Caller.of(jwt), r.reason().strip());
        return AuthorTicket.of(tickets.get(id));
    }

    @PutMapping("/api/v1/care/tickets/{id}/rating")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    Rating rate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody RatingRequest r) {
        desk.rate(id, Caller.of(jwt), new Rating(r.stars(), r.comment(), TRUE.equals(r.badAttitude()), TRUE.equals(r.unresolved())));
        return rating(id);
    }

    /** From the AI assistant: the author asked for staff there (P17). The same sourceRef gives the same request. */
    @PostMapping("/api/v1/care/internal/tickets")
    Opened fromAssistant(@Valid @RequestBody InternalTicketRequest r) {
        String body = r.body().strip();
        return desk.create(r.authorId(), r.authorRole().name(), clients.accountName(r.authorId(), r.authorRole().name()),
                new NewTicket(null, "CHATBOT", Category.OTHER, firstLine(body), body, new Links(null, null, null), null, r.sourceRef(), true,
                        r.turns() == null ? List.of() : r.turns()));
    }

    /** For the AI of staff, on behalf of this staff member: 403 unless they are in charge. */
    @GetMapping("/api/v1/care/internal/tickets/{id}/transcript")
    Transcript transcript(@PathVariable UUID id, @RequestParam UUID staffId) {
        Caller staff = new Caller(staffId, "SUPPORT", null);
        Row t = TicketDesk.inCharge(tickets.get(id), staff);
        List<String> categories = Arrays.stream(Category.values()).filter(c -> !c.tutorOnly() || "TUTOR".equals(t.authorRole())).map(Enum::name).toList();
        String name = t.authorName() != null ? t.authorName() : clients.accountName(t.authorId(), t.authorRole()); // may have been given since
        return new Transcript(t.category(), t.status(), t.authorRole(), name, categories, desk.words(id, staff));
    }

    private Links links(UUID author, UUID plan, UUID session, UUID charge) {
        return plan == null && session == null && charge == null ? new Links(null, null, null) : clients.links(author, plan, session, charge);
    }

    private boolean staffReady() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM support_staff WHERE accepting AND last_seen_at > real_now() - interval '90 seconds')").query(Boolean.class).single();
    }

    private Rating rating(UUID id) {
        return jdbc.sql("SELECT stars, comment, bad_attitude, unresolved FROM ticket_ratings WHERE ticket_id = ?").param(id).query(Rating.class).optional().orElse(null);
    }

    static String firstLine(String body) {
        String line = body.lines().findFirst().orElse(body).strip();
        return line.codePointCount(0, line.length()) <= 80 ? line : line.substring(0, line.offsetByCodePoints(0, 80));
    }
}
