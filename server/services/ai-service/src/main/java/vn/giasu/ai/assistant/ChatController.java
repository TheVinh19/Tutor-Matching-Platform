package vn.giasu.ai.assistant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.Clients;
import vn.giasu.ai.Clients.Opened;
import vn.giasu.ai.Clients.SentTurn;
import vn.giasu.ai.assistant.Assistant.Note;
import vn.giasu.ai.assistant.Assistant.Scope;
import vn.giasu.ai.assistant.Assistant.Source;
import vn.giasu.ai.control.AiFeature;
import vn.giasu.ai.control.AiService;
import vn.giasu.ai.control.PiiMasker;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * P17 Q&A assistant, level 2: answers about rules and how to use the platform with its source, says so when it does not know and
 * offers to ask staff. It never looks up the caller's own data and never acts for them.
 */
@RestController
class ChatController {
    record ChatRequest(@NotBlank @Size(max = 1000) String question, UUID conversationId) {}
    record FeedbackRequest(@NotNull Boolean helpful) {}
    /** turnIds: what the person chose to send along; note: their description of the problem. */
    record EscalateRequest(@NotNull @Size(max = 10) List<@NotNull UUID> turnIds, @NotBlank @Size(max = 4000) String note) {}
    /** note: why AI took no part in the answer; the stored text of the source then answers. */
    record Reply(UUID turnId, UUID conversationId, Scope scope, String answer, List<Source> sources, List<String> related, Note note, int remainingToday,
                 OffsetDateTime createdAt) {}
    record Turn(UUID id, UUID conversationId, UUID accountId, String accountRole, String question, String answer, Scope scope, List<Source> sources,
                Boolean helpful, UUID ticketId, OffsetDateTime createdAt) {}
    /** created: false when this question had been sent before; then nothing of this call reached staff. */
    record TicketRef(UUID ticketId, boolean created) {}
    /**
     * answeredPercent: of the questions about the platform. The other two: of those that were answered or had no data. selfResolvedPercent is only an
     * estimate, answered with no complaint and no request to staff, because people may leave without a word.
     */
    record Stats(long turns, long answered, long noData, long outOfScope, long unsure, long helpful, long unhelpful, long escalated, long askers,
                 Double answeredPercent, Double selfResolvedPercent, Double escalatedPercent) {}

    private static final TypeReference<List<Source>> SOURCES = new TypeReference<>() {};
    private static final String SELECT = """
            SELECT id, conversation_id, account_id, account_role, question, answer, scope, sources, helpful, ticket_id, created_at FROM chat_turns""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Assistant assistant;
    private final Clients clients;
    private final AiService ai;

    ChatController(JdbcClient jdbc, JsonMapper json, Assistant assistant, Clients clients, AiService ai) {
        this.jdbc = jdbc;
        this.json = json;
        this.assistant = assistant;
        this.clients = clients;
        this.ai = ai;
    }

    @PostMapping("/api/v1/ai/chat")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    Reply ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChatRequest r) {
        UUID caller = caller(jwt);
        // Personal details never need to be kept to answer a rules question.
        String question = PiiMasker.mask(r.question().strip());
        UUID id = UUID.randomUUID();
        UUID conversation = r.conversationId() == null ? UUID.randomUUID() : r.conversationId();
        Assistant.Reply a = assistant.answer(id, caller, role(jwt), question);
        OffsetDateTime at = jdbc.sql("""
                INSERT INTO chat_turns (id, conversation_id, account_id, account_role, question, answer, scope, sources)
                VALUES (?, ?, ?, ?, ?, ?, ?, cast(? AS jsonb)) RETURNING created_at""")
                .params(id, conversation, caller, role(jwt), question, a.answer(), a.scope().name(), json.writeValueAsString(a.sources())).query(OffsetDateTime.class).single();
        if (a.scope() == Scope.NO_DATA) clients.reportGap(question, "NO_ANSWER", caller);
        return new Reply(id, conversation, a.scope(), a.answer(), a.sources(), a.related(), a.note(), ai.left(caller, role(jwt), AiFeature.CHAT), at);
    }

    @PostMapping("/api/v1/ai/chat/turns/{id}/feedback")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    Turn feedback(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody FeedbackRequest r) {
        Turn t = own(jwt, id);
        jdbc.sql("UPDATE chat_turns SET helpful = ? WHERE id = ?").params(r.helpful(), id).update();
        if (!r.helpful() && t.scope() == Scope.ANSWERED && !Boolean.FALSE.equals(t.helpful())) clients.reportGap(t.question(), "UNHELPFUL", t.accountId());
        return get(id);
    }

    /** What the person chose goes to customer care as a ticket (source CHATBOT); care makes one ticket for the turn it was asked at, however often. */
    @PostMapping("/api/v1/ai/chat/turns/{id}/escalate")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    TicketRef escalate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody EscalateRequest r) {
        Turn at = own(jwt, id);
        List<Turn> sent = r.turnIds().stream().distinct().map(turn -> own(jwt, turn)).sorted(Comparator.comparing(Turn::createdAt)).toList();
        if (Stream.concat(Stream.of(at), sent.stream()).anyMatch(t -> t.scope() == Scope.OUT_OF_SCOPE)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Câu không phải về Lumi thì không gửi cho nhân viên được");
        }
        if (at.ticketId() != null) return new TicketRef(at.ticketId(), false);
        Opened ticket = clients.openTicket(at.accountId(), at.accountRole(), r.note().strip(), id, sent.stream().map(t -> new SentTurn(t.question(), t.answer())).toList());
        // Sent from another device at the same time, with another choice: only what staff received is marked as sent.
        Stream<UUID> received = ticket.created() ? Stream.concat(Stream.of(id), sent.stream().map(Turn::id)) : Stream.of(id);
        jdbc.sql("UPDATE chat_turns SET ticket_id = :ticket WHERE id IN (:ids) AND ticket_id IS NULL").param("ticket", ticket.id()).param("ids", received.toList()).update();
        return new TicketRef(ticket.id(), ticket.created());
    }

    @GetMapping("/api/v1/ai/chat/history")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<Turn> history(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID conversationId) {
        return jdbc.sql(SELECT + " WHERE account_id = :me AND (cast(:conv AS uuid) IS NULL OR conversation_id = cast(:conv AS uuid))"
                        + " ORDER BY created_at DESC LIMIT 50")
                .param("me", caller(jwt)).param("conv", conversationId == null ? null : conversationId.toString()).query(this::turn).list();
    }

    /** P17 metrics: answered share, feedback and requests to staff. Vietnam days, both included; the last 30 when left out. */
    @GetMapping("/api/v1/ai/admin/stats")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
    Stats stats(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate last = to == null ? LocalDate.now(AppTime.VN) : to;
        LocalDate first = from == null ? last.minusDays(29) : from;
        return jdbc.sql("""
                SELECT count(*) AS turns, count(*) FILTER (WHERE scope = 'ANSWERED') AS answered, count(*) FILTER (WHERE scope = 'NO_DATA') AS no_data,
                       count(*) FILTER (WHERE scope = 'OUT_OF_SCOPE') AS out_of_scope, count(*) FILTER (WHERE scope = 'UNSURE') AS unsure,
                       count(*) FILTER (WHERE helpful) AS helpful, count(*) FILTER (WHERE helpful = false) AS unhelpful, count(ticket_id) AS escalated,
                       count(DISTINCT account_id) AS askers,
                       (count(*) FILTER (WHERE scope = 'ANSWERED') * 100.0 / nullif(count(*) FILTER (WHERE scope <> 'OUT_OF_SCOPE'), 0))::float8 AS answered_percent,
                       (count(*) FILTER (WHERE scope = 'ANSWERED' AND helpful IS DISTINCT FROM false AND ticket_id IS NULL) * 100.0
                           / nullif(count(*) FILTER (WHERE scope IN ('ANSWERED', 'NO_DATA')), 0))::float8 AS self_resolved_percent,
                       (count(ticket_id) FILTER (WHERE scope IN ('ANSWERED', 'NO_DATA')) * 100.0
                           / nullif(count(*) FILTER (WHERE scope IN ('ANSWERED', 'NO_DATA')), 0))::float8 AS escalated_percent
                FROM chat_turns WHERE created_at >= ? AND created_at < ?""")
                .params(first.atStartOfDay(AppTime.VN).toOffsetDateTime(), last.plusDays(1).atStartOfDay(AppTime.VN).toOffsetDateTime()).query(Stats.class).single();
    }

    private Turn turn(ResultSet rs, int row) throws SQLException {
        return new Turn(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class), rs.getObject("account_id", UUID.class), rs.getString("account_role"),
                rs.getString("question"), rs.getString("answer"), Scope.valueOf(rs.getString("scope")), json.readValue(rs.getString("sources"), SOURCES),
                rs.getObject("helpful", Boolean.class), rs.getObject("ticket_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class));
    }

    private Turn own(Jwt jwt, UUID id) {
        Turn t = get(id);
        if (!t.accountId().equals(caller(jwt))) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không phải câu hỏi của bạn");
        return t;
    }

    private Turn get(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(this::turn).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TURN_NOT_FOUND", "Không tìm thấy câu hỏi"));
    }

    private static String role(Jwt jwt) { return jwt.getClaimAsString("role"); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
