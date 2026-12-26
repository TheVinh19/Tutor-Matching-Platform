package vn.giasu.care.tickets;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.giasu.care.tickets.TicketViews.Words;
import vn.giasu.common.web.ApiException;

/** Rows of a support request. Every write of a message locks the request first, so message ids appear in order and can be used as a cursor. */
@Repository
class Tickets {
    /** Everything about a request, for this service only: never returned as it is (see TicketViews). */
    record Row(UUID id, long no, UUID authorId, String authorRole, String authorName, String category, String subject, String priority, String status,
               String source, UUID planId, UUID sessionId, UUID chargeId, UUID assigneeId, String assigneeName, UUID caseId, String caseDraft,
               OffsetDateTime caseConfirmingAt, String caseStatus, String adminWait, UUID previousId, OffsetDateTime firstDueAt, OffsetDateTime replyDueAt,
               OffsetDateTime waitingSince, OffsetDateTime firstResponseAt, OffsetDateTime resolvedAt, OffsetDateTime closedAt, OffsetDateTime createdAt,
               OffsetDateTime updatedAt, int reopenCount, int version, long authorUnread, long staffUnread, boolean authorOnline, boolean staffOnline,
               boolean canTakeOver) {
        String code() { return codeOf(no); }
        boolean confirming() { return caseConfirmingAt != null; }
        /** A case still waits for the admin. */
        boolean caseOpen() { return caseId != null && !"DECIDED".equals(caseStatus); }
    }

    /** purgedAt: when the content was removed, null while it is there. */
    record FileInfo(UUID id, String name, String mime, int size, OffsetDateTime purgedAt) {}
    record Message(long id, String authorRole, String body, UUID clientId, OffsetDateTime createdAt, FileInfo file) {}
    record Event(long id, UUID actorId, String actorName, String action, String note, OffsetDateTime createdAt) {}
    record Sent(long id, UUID ticketId, UUID authorId) {}

    /** Author and staff connections use real_now(); everything about work uses app_now(). */
    private static final String SELECT = """
            SELECT t.id, t.no, t.author_id, t.author_role, t.author_name, t.category, t.subject, t.priority, t.status, t.source, t.plan_id, t.session_id,
                   t.charge_id, t.assignee_id, s.name AS assignee_name, t.case_id, t.case_draft, t.case_confirming_at, t.case_status, t.admin_wait,
                   t.previous_id, t.first_due_at, t.reply_due_at, t.waiting_since, t.first_response_at, t.resolved_at, t.closed_at, t.created_at,
                   t.updated_at, t.reopen_count, t.version,
                   (SELECT count(*) FROM ticket_messages m WHERE m.ticket_id = t.id AND m.id > t.author_read_id AND m.author_role IN ('SUPPORT', 'SYSTEM')) AS author_unread,
                   (SELECT count(*) FROM ticket_messages m WHERE m.ticket_id = t.id AND m.id > t.staff_read_id AND m.author_role IN ('LEARNER', 'TUTOR')) AS staff_unread,
                   coalesce(t.author_seen_at > real_now() - interval '30 seconds', false) AS author_online,
                   coalesce(s.accepting AND s.last_seen_at > real_now() - interval '90 seconds', false) AS staff_online,
                   (t.assignee_id IS NOT NULL AND t.status IN ('IN_PROGRESS', 'WAITING_USER') AND t.reply_due_at IS NOT NULL
                       AND coalesce(s.last_seen_at < real_now() - interval '10 minutes', true)) AS can_take_over
            FROM tickets t LEFT JOIN support_staff s ON s.account_id = t.assignee_id
            """;
    /** Urgent first, then high, then the one waiting longest. */
    private static final String QUEUE_ORDER = "CASE t.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 ELSE 2 END, t.created_at, t.no";

    private final JdbcClient jdbc;

    Tickets(JdbcClient jdbc) { this.jdbc = jdbc; }

    static String codeOf(long no) { return "HT-%06d".formatted(no); }

    Optional<Row> find(UUID id) { return jdbc.sql(SELECT + "WHERE t.id = ?").param(id).query(Row.class).optional(); }

    Row get(UUID id) { return find(id).orElseThrow(Tickets::notFound); }

    /** Locks the request, then reads it: a read in the same statement as the lock could still show the row from before the wait. */
    Row lock(UUID id) {
        jdbc.sql("SELECT id FROM tickets WHERE id = ? FOR UPDATE").param(id).query(UUID.class).optional().orElseThrow(Tickets::notFound);
        return get(id);
    }

    /** Applies a change of state. set names the columns; the version tells other tabs that what they show is old. */
    Row change(UUID id, String set, Map<String, ?> values) {
        jdbc.sql("UPDATE tickets SET " + set + ", version = version + 1, updated_at = app_now() WHERE id = :id").params(values).param("id", id).update();
        return get(id);
    }

    /** Like change, but for what does not make an open screen stale. */
    void touch(UUID id, String set, Map<String, ?> values) {
        jdbc.sql("UPDATE tickets SET " + set + ", updated_at = app_now() WHERE id = :id").params(values).param("id", id).update();
    }

    long message(UUID ticketId, UUID authorId, String authorRole, String body, UUID clientId) {
        return jdbc.sql("INSERT INTO ticket_messages (ticket_id, author_id, author_role, body, client_id) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(ticketId, authorId, authorRole, body, clientId).query(Long.class).single();
    }

    /** Fixed wording shown to both sides; never a note written by staff. */
    void system(UUID ticketId, String body) { message(ticketId, null, "SYSTEM", body, null); }

    void event(UUID ticketId, UUID actorId, String action, String note) {
        jdbc.sql("INSERT INTO ticket_events (ticket_id, actor_id, action, note) VALUES (?, ?, ?, ?)").params(ticketId, actorId, action, note).update();
    }

    Optional<Sent> sent(UUID clientId) {
        return jdbc.sql("SELECT id, ticket_id, author_id FROM ticket_messages WHERE client_id = ?").param(clientId).query(Sent.class).optional();
    }

    Message message(long id) { return messages("m.id = :id", Map.of("id", id), false).getFirst(); }

    /** 50 messages after one id, before one id, or the latest; always oldest first. */
    List<Message> messages(UUID ticketId, Long after, Long before) {
        if (after != null) return messages("m.ticket_id = :ticket AND m.id > :id", Map.of("ticket", ticketId, "id", after), false);
        List<Message> latest = before != null ? messages("m.ticket_id = :ticket AND m.id < :id", Map.of("ticket", ticketId, "id", before), true)
                : messages("m.ticket_id = :ticket", Map.of("ticket", ticketId), true);
        return latest.reversed();
    }

    private List<Message> messages(String where, Map<String, ?> values, boolean newestFirst) {
        return jdbc.sql("""
                SELECT m.id, m.author_role, m.body, m.client_id, m.created_at, f.id AS file_id, f.name, f.mime, f.size, f.purged_at
                FROM ticket_messages m LEFT JOIN ticket_files f ON f.message_id = m.id WHERE """ + " " + where + " ORDER BY m.id " + (newestFirst ? "DESC" : "ASC") + " LIMIT 50")
                .params(values).query((rs, n) -> {
                    UUID file = rs.getObject("file_id", UUID.class);
                    return new Message(rs.getLong("id"), rs.getString("author_role"), rs.getString("body"), rs.getObject("client_id", UUID.class),
                            rs.getObject("created_at", OffsetDateTime.class),
                            file == null ? null : new FileInfo(file, rs.getString("name"), rs.getString("mime"), rs.getInt("size"), rs.getObject("purged_at", OffsetDateTime.class)));
                }).list();
    }

    /** What people and the assistant wrote, without files and the fixed lines: the latest 200, oldest first. */
    List<Words> words(UUID ticketId) {
        return jdbc.sql("""
                SELECT m.author_role AS role, m.body AS text FROM ticket_messages m WHERE m.ticket_id = ? AND m.author_role <> 'SYSTEM'
                AND NOT EXISTS (SELECT 1 FROM ticket_files f WHERE f.message_id = m.id) ORDER BY m.id DESC LIMIT 200""").param(ticketId).query(Words.class).list().reversed();
    }

    long lastFromAuthor(UUID ticketId) {
        return jdbc.sql("SELECT coalesce(max(id), 0) FROM ticket_messages WHERE ticket_id = ? AND author_role IN ('LEARNER', 'TUTOR')")
                .param(ticketId).query(Long.class).single();
    }

    boolean unreadFromStaff(UUID ticketId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM ticket_messages m JOIN tickets t ON t.id = m.ticket_id
                WHERE t.id = ? AND m.id > t.author_read_id AND m.author_role = 'SUPPORT')""").param(ticketId).query(Boolean.class).single();
    }

    List<Event> events(UUID ticketId) {
        return jdbc.sql("""
                SELECT e.id, e.actor_id, s.name AS actor_name, e.action, e.note, e.created_at FROM ticket_events e
                LEFT JOIN support_staff s ON s.account_id = e.actor_id WHERE e.ticket_id = ? ORDER BY e.id DESC LIMIT 200""")
                .param(ticketId).query(Event.class).list().reversed();
    }

    /** Requests in front of this one in the queue. */
    long ahead(Row t) {
        return jdbc.sql("""
                SELECT count(*) FROM tickets t JOIN tickets me ON me.id = :id WHERE t.status = 'NEW'
                AND (CASE t.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 ELSE 2 END, t.created_at, t.no)
                  < (CASE me.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 ELSE 2 END, me.created_at, me.no)""")
                .param("id", t.id()).query(Long.class).single();
    }

    List<Row> ofAuthor(UUID authorId, Long before) {
        return jdbc.sql(SELECT + "WHERE t.author_id = :author AND t.no < :before ORDER BY t.no DESC LIMIT 20")
                .param("author", authorId).param("before", before == null ? Long.MAX_VALUE : before).query(Row.class).list();
    }

    record Search(String view, UUID staffId, String status, String category, String priority, UUID authorId, String q, Long before) {}

    /**
     * QUEUE, MINE, OVERDUE and ADMIN are lists of work in the order to do it.
     * shortcut: their first 100 rows, enough for 1-3 staff; page them when a queue grows past that. ALL is paged by before.
     */
    List<Row> search(Search s) {
        String where = switch (s.view()) {
            case "QUEUE" -> "t.status = 'NEW'";
            case "MINE" -> "t.assignee_id = :staff AND t.status NOT IN ('RESOLVED', 'CLOSED')";
            case "OVERDUE" -> "t.reply_due_at < app_now() AND t.status NOT IN ('RESOLVED', 'CLOSED')";
            case "ADMIN" -> "t.status = 'WAITING_ADMIN' AND t.admin_wait = 'ANSWER'";
            default -> "true";
        };
        String order = switch (s.view()) {
            case "QUEUE" -> QUEUE_ORDER + " LIMIT 100";
            case "MINE", "OVERDUE" -> "t.reply_due_at NULLS LAST, t.no LIMIT 100";
            case "ADMIN" -> "t.updated_at, t.no LIMIT 100";
            default -> "t.no DESC LIMIT 50";
        };
        String q = s.q() == null || s.q().isBlank() ? null : s.q().strip();
        String digits = q == null ? "" : q.replaceFirst("(?i)^HT-?", "");
        Long no = digits.matches("\\d{1,18}") ? Long.valueOf(digits) : null;
        return jdbc.sql(SELECT + "WHERE " + where + """

                  AND (cast(:status AS varchar) IS NULL OR t.status = :status) AND (cast(:category AS varchar) IS NULL OR t.category = :category)
                  AND (cast(:priority AS varchar) IS NULL OR t.priority = :priority) AND (cast(:author AS uuid) IS NULL OR t.author_id = :author)
                  AND (cast(:q AS varchar) IS NULL OR t.no = :no OR position(lower(:q) IN lower(t.subject)) > 0 OR position(lower(:q) IN lower(coalesce(t.author_name, ''))) > 0)
                  AND t.no < :before ORDER BY """ + " " + order)
                .param("staff", s.staffId()).param("status", s.status()).param("category", s.category()).param("priority", s.priority())
                .param("author", s.authorId()).param("q", q).param("no", no, java.sql.Types.BIGINT).param("before", s.before() == null ? Long.MAX_VALUE : s.before())
                .query(Row.class).list();
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "Không tìm thấy yêu cầu hỗ trợ"); }
}
