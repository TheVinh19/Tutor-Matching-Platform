package vn.giasu.care.tickets;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongConsumer;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.care.Caller;
import vn.giasu.care.Category;
import vn.giasu.care.Clients.Links;
import vn.giasu.care.Notifier;
import vn.giasu.care.RateLimits;
import vn.giasu.care.tickets.TicketController.SentTurn;
import vn.giasu.care.tickets.TicketFlow.Step;
import vn.giasu.care.tickets.TicketViews.Words;
import vn.giasu.care.tickets.Tickets.Row;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * Every step of a support request (P18): who may take it, what it changes, what the author is told. Each one is a short transaction that
 * locks the request; calls to other services happen outside.
 */
@Service
class TicketDesk {
    static final int MAX_OPEN = 5;
    /** To reopen after it was resolved, and to answer staff before it is resolved by itself. */
    static final Duration WAIT = Duration.ofDays(7);

    record NewTicket(UUID clientId, String source, Category category, String subject, String body, Links links, UUID previousId, UUID sourceRef, boolean force,
                     List<SentTurn> turns) {}
    record Similar(UUID id, String code) {}
    /** created: false when the request was there already; then nothing of what was sent this time went into it. */
    record Opened(UUID id, boolean created) {}

    private final Tickets tickets;
    private final JdbcClient jdbc;
    private final RateLimits limits;
    private final Notifier notifier;

    TicketDesk(Tickets tickets, JdbcClient jdbc, RateLimits limits, Notifier notifier) {
        this.tickets = tickets;
        this.jdbc = jdbc;
        this.limits = limits;
        this.notifier = notifier;
    }

    // ---- Author

    @Transactional
    Opened create(UUID author, String role, String authorName, NewTicket n) {
        oneAtATime(author); // so a double click finds the request of the first one
        Optional<UUID> made = n.sourceRef() != null ? jdbc.sql("SELECT id FROM tickets WHERE source_ref = ?").param(n.sourceRef()).query(UUID.class).optional() : created(author, n.clientId());
        if (made.isPresent()) return new Opened(made.get(), false);
        if (n.previousId() != null && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM tickets WHERE id = ? AND author_id = ? AND status = 'CLOSED')")
                .params(n.previousId(), author).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "Không tìm thấy yêu cầu cũ đã đóng");
        }
        Links l = n.links();
        if (!n.force()) {
            jdbc.sql("""
                    SELECT id, no FROM tickets WHERE author_id = ? AND category = ? AND status NOT IN ('RESOLVED', 'CLOSED') AND plan_id IS NOT DISTINCT FROM ?
                    AND session_id IS NOT DISTINCT FROM ? AND charge_id IS NOT DISTINCT FROM ? ORDER BY no DESC LIMIT 1""")
                    .params(author, n.category().name(), l.planId(), l.sessionId(), l.chargeId())
                    .query((rs, i) -> new Similar(rs.getObject("id", UUID.class), Tickets.codeOf(rs.getLong("no")))).optional().ifPresent(open -> {
                        throw new ApiException(HttpStatus.CONFLICT, "SIMILAR_OPEN", "Bạn đang có yêu cầu " + open.code() + " về cùng vấn đề", open);
                    });
        }
        requireRoom(author);
        limits.hit(RateLimits.Kind.REQUEST, author);
        UUID id = UUID.randomUUID();
        OffsetDateTime due = SupportHours.deadline(AppTime.now());
        jdbc.sql("""
                INSERT INTO tickets (id, author_id, author_role, author_name, category, priority, subject, plan_id, session_id, charge_id, source, previous_id,
                    source_ref, client_id, first_due_at, reply_due_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, author, role, authorName, n.category().name(), n.category().priority(), n.subject(), l.planId(), l.sessionId(), l.chargeId(),
                        n.source(), n.previousId(), n.sourceRef(), n.clientId(), due, due).update();
        long last = 0;
        for (SentTurn turn : n.turns()) {
            tickets.message(id, author, role, turn.question(), null);
            last = tickets.message(id, null, "BOT", turn.answer(), null);
        }
        // Left as it was offered, the description is one of the questions sent along: not said twice.
        if (n.turns().stream().noneMatch(turn -> turn.question().equals(n.body()))) last = tickets.message(id, author, role, n.body(), null);
        tickets.touch(id, "author_read_id = :last", Map.of("last", last));
        return new Opened(id, true);
    }

    /** The request an earlier try with this clientId made. */
    Optional<UUID> created(UUID author, UUID clientId) {
        record Made(UUID id, UUID authorId) {}
        return jdbc.sql("SELECT id, author_id FROM tickets WHERE client_id = ?").param(clientId).query(Made.class).optional().map(made -> {
            if (!made.authorId().equals(author)) throw clientIdUsed();
            return made.id();
        });
    }

    /** then: writes what comes with the message (its file) in the same transaction. */
    @Transactional
    long say(UUID id, Caller author, UUID clientId, String body, LongConsumer then) {
        Row t = own(tickets.lock(id), author);
        var before = tickets.sent(clientId);
        if (before.isPresent()) return repeated(before.get(), id, author);
        String status = TicketFlow.next(t.status(), Step.USER_MESSAGE);
        limits.hit(RateLimits.Kind.MESSAGE, author.id());
        long message = tickets.message(id, author.id(), author.role(), body, clientId);
        then.accept(message);
        // Writing again and again does not push the deadline back.
        String due = "reply_due_at = coalesce(reply_due_at, :due)";
        Map<String, Object> values = Map.of("due", SupportHours.deadline(AppTime.now()));
        if (status.equals(t.status())) tickets.touch(id, due, values);
        else tickets.change(id, due + ", status = '" + status + "', waiting_since = NULL", values);
        return message;
    }

    @Transactional
    void close(UUID id, Caller author) {
        Row t = own(tickets.lock(id), author);
        String status = TicketFlow.next(t.status(), Step.CLOSE);
        tickets.change(id, "status = '" + status + "', closed_at = app_now()", Map.of());
        tickets.event(id, author.id(), "CLOSED", null);
    }

    @Transactional
    void reopen(UUID id, Caller author, String reason) {
        oneAtATime(author.id());
        Row t = own(tickets.lock(id), author);
        String status = TicketFlow.next(t.status(), Step.REOPEN);
        if (t.resolvedAt() != null && t.resolvedAt().plus(WAIT).isBefore(AppTime.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "REOPEN_EXPIRED", "Yêu cầu chỉ mở lại được trong 7 ngày; hãy gửi yêu cầu tiếp nối");
        }
        requireRoom(author.id());
        limits.hit(RateLimits.Kind.MESSAGE, author.id());
        String set = "reopen_count = reopen_count + 1, resolved_at = NULL, resolved_by = NULL, ";
        // The case may have been appealed after the request was resolved: then it waits for the admin again.
        if (t.caseOpen()) tickets.change(id, set + "status = 'WAITING_ADMIN', admin_wait = 'CASE', reply_due_at = NULL", Map.of());
        else tickets.change(id, set + "status = '" + status + "', reply_due_at = :due", Map.of("due", SupportHours.deadline(AppTime.now())));
        tickets.system(id, "Yêu cầu được mở lại");
        tickets.message(id, author.id(), author.role(), reason, null);
        tickets.event(id, author.id(), "REOPENED", null);
    }

    /** Only the author's opinion of the support; one per request, open to change for 7 days after it was resolved. */
    @Transactional
    void rate(UUID id, Caller author, TicketViews.Rating r) {
        Row t = own(tickets.lock(id), author);
        if (t.resolvedAt() == null || t.resolvedAt().plus(WAIT).isBefore(AppTime.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Chỉ đánh giá được trong 7 ngày sau khi yêu cầu được giải quyết");
        }
        jdbc.sql("""
                INSERT INTO ticket_ratings (ticket_id, stars, comment, bad_attitude, unresolved) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (ticket_id) DO UPDATE SET stars = excluded.stars, comment = excluded.comment, bad_attitude = excluded.bad_attitude,
                    unresolved = excluded.unresolved, updated_at = app_now()""")
                .params(id, r.stars(), r.comment() == null ? "" : r.comment().strip(), r.badAttitude(), r.unresolved()).update();
    }

    // ---- Case: the author agrees to the exact text the other party will read (D-03)

    @Transactional
    void draftCase(UUID id, Caller staff, int version, String reason) {
        Row t = settled(fresh(inCharge(tickets.lock(id), staff), version));
        String status = TicketFlow.next(t.status(), Step.DRAFT_CASE);
        if (t.caseId() != null) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_CASE", "Yêu cầu này đã có vụ việc");
        if (t.sessionId() == null) throw new ApiException(HttpStatus.CONFLICT, "NO_SESSION", "Yêu cầu chưa gắn buổi học nên không mở được vụ việc");
        tickets.change(id, "status = '" + status + "', case_draft = :reason, waiting_since = app_now(), reply_due_at = NULL, "
                + "first_response_at = coalesce(first_response_at, app_now())", Map.of("reason", reason));
        tickets.system(id, "Nhân viên đề nghị mở vụ việc về buổi học. Bạn xem nội dung và chọn đồng ý hoặc không.");
        tickets.event(id, staff.id(), "CASE_DRAFTED", reason);
        tell(t, "TICKET_REPLIED", "CSKH đề nghị mở vụ việc, cần bạn xác nhận");
    }

    @Transactional
    void declineCase(UUID id, Caller author, int version) {
        Row t = settled(fresh(own(tickets.lock(id), author), version));
        String status = TicketFlow.next(t.status(), Step.DECLINE_CASE);
        requireDraft(t);
        tickets.change(id, "status = '" + status + "', case_draft = NULL, waiting_since = NULL, reply_due_at = coalesce(reply_due_at, :due)",
                Map.of("due", SupportHours.deadline(AppTime.now())));
        tickets.system(id, "Bạn đã chọn không mở vụ việc");
        tickets.event(id, author.id(), "CASE_DECLINED", null);
    }

    /** Step 1 of 3: fixes the text. From here on nobody can change, decline or drop it until booking has answered (CaseSync). */
    @Transactional
    void startConfirm(UUID id, Caller author, int version) {
        Row t = own(tickets.lock(id), author);
        if (t.confirming() || t.caseId() != null) return; // pressed twice: CaseSync goes on from where it is
        fresh(t, version);
        TicketFlow.next(t.status(), Step.CONFIRM_CASE);
        requireDraft(t);
        tickets.change(id, "case_confirming_at = real_now()", Map.of()); // real time: how long booking has not answered
    }

    /** Step 3 of 3. */
    @Transactional
    void caseOpened(UUID id, UUID caseId, String caseStatus) {
        Row t = tickets.lock(id);
        if (!t.confirming()) return;
        String status = TicketFlow.next(t.status(), Step.CONFIRM_CASE);
        Row now = tickets.change(id, "status = '" + status + "', admin_wait = 'CASE', case_id = :case, case_status = :now, case_draft = NULL, case_confirming_at = NULL, "
                + "waiting_since = NULL, reply_due_at = NULL", Map.of("case", caseId, "now", "DECIDED".equals(caseStatus) ? "OPEN" : caseStatus));
        tickets.system(id, "Vụ việc đã được mở. Tiền của buổi học tạm dừng đến khi Admin kết luận.");
        tickets.event(id, t.authorId(), "CASE_CONFIRMED", null);
        if ("DECIDED".equals(caseStatus)) caseChanged(id, now.version(), caseStatus);
    }

    /** Booking said no: nothing was opened, so the conversation goes on with the reason. */
    @Transactional
    void caseRefused(UUID id, String code, String message) {
        Row t = tickets.lock(id);
        if (!t.confirming()) return;
        tickets.change(id, "status = 'IN_PROGRESS', case_draft = NULL, case_confirming_at = NULL, waiting_since = NULL, reply_due_at = coalesce(reply_due_at, :due)",
                Map.of("due", SupportHours.deadline(AppTime.now())));
        tickets.system(id, "Chưa mở được vụ việc. " + message);
        tickets.event(id, null, "CASE_REFUSED", code);
    }

    /**
     * The case as booking had it. The same status again changes nothing, so events may repeat or come late. version: of the request before
     * booking was asked. False when it has changed since: a newer answer may be in already, so the caller has to ask again.
     */
    @Transactional
    boolean caseChanged(UUID id, int version, String caseStatus) {
        Row t = tickets.lock(id);
        if (caseStatus.equals(t.caseStatus())) return true;
        if (t.version() != version) return false;
        boolean first = t.caseStatus() == null; // a request from before case_status was kept
        Map<String, Object> values = new HashMap<>(Map.of("case", caseStatus));
        String set = "case_status = :case";
        if ("DECIDED".equals(caseStatus)) {
            boolean waited = "CASE".equals(t.adminWait()) && Step.CASE_DECIDED.allowedFrom(t.status());
            if (waited) set += ", status = 'IN_PROGRESS', admin_wait = NULL";
            boolean owed = waited || !first && "IN_PROGRESS".equals(t.status());
            if (owed) { // staff explain the outcome
                set += ", reply_due_at = coalesce(reply_due_at, :due)";
                values.put("due", SupportHours.deadline(AppTime.now()));
            }
            tickets.change(id, set, values);
            if (!first) {
                tickets.event(id, null, "CASE_DECIDED", null);
                if (!closed(t)) tickets.system(id, "Vụ việc đã có kết luận");
            }
        } else {
            if (Step.CASE_APPEALED.allowedFrom(t.status()) && !t.confirming()) {
                set += ", status = 'WAITING_ADMIN', admin_wait = 'CASE', waiting_since = NULL, reply_due_at = NULL, case_draft = NULL";
            }
            tickets.change(id, set, values);
            if ("APPEALED".equals(caseStatus)) {
                tickets.event(id, null, "CASE_APPEALED", null);
                if (!closed(t)) tickets.system(id, "Vụ việc có kháng nghị, đang chờ Admin xem lại");
            }
        }
        return true;
    }

    // ---- Staff

    /** What was said, for the AI of whoever is in charge. Locked, so that nothing written after a transfer goes to the one who had it before. */
    @Transactional
    List<Words> words(UUID id, Caller staff) {
        inCharge(tickets.lock(id), staff);
        return tickets.words(id);
    }

    @Transactional
    void claim(UUID id, Caller staff) {
        int rows = jdbc.sql("""
                UPDATE tickets SET assignee_id = ?, status = 'IN_PROGRESS', version = version + 1, updated_at = app_now()
                WHERE id = ? AND assignee_id IS NULL AND status = 'NEW'""").params(staff.id(), id).update();
        if (rows == 0) {
            tickets.get(id);
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_CLAIMED", "Yêu cầu đã có người nhận");
        }
        tickets.system(id, "Nhân viên đã tiếp nhận");
        tickets.event(id, staff.id(), "CLAIMED", null);
    }

    /** From somebody who has been gone for 10 minutes and still owes the author an answer. Checked in the update itself. */
    @Transactional
    void takeOver(UUID id, Caller staff, int version) {
        Row t = tickets.get(id);
        if (staff.id().equals(t.assigneeId())) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_CLAIMED", "Bạn đang phụ trách yêu cầu này");
        TicketFlow.next(t.status(), Step.TAKE_OVER);
        int rows = jdbc.sql("""
                UPDATE tickets t SET assignee_id = :me, status = 'IN_PROGRESS', waiting_since = NULL, version = version + 1, updated_at = app_now()
                WHERE t.id = :id AND t.assignee_id = :old AND t.version = :version AND t.status IN ('IN_PROGRESS', 'WAITING_USER') AND t.reply_due_at IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM support_staff s WHERE s.account_id = t.assignee_id AND s.last_seen_at >= real_now() - interval '10 minutes')""")
                .param("me", staff.id()).param("id", id).param("old", t.assigneeId()).param("version", version).update();
        if (rows == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CANNOT_TAKE_OVER", "Chỉ nhận thay được khi người phụ trách mất kết nối quá 10 phút và còn nợ câu trả lời");
        }
        tickets.system(id, "Yêu cầu được chuyển cho nhân viên khác");
        tickets.event(id, staff.id(), "TAKEN_OVER", t.assigneeName());
    }

    /** to empty: back to the queue. An admin may also hand out a request nobody took. */
    @Transactional
    void transfer(UUID id, Caller by, int version, UUID to, String note) {
        Row t = tickets.lock(id);
        if (!by.admin()) inCharge(t, by);
        fresh(t, version);
        if (to == null) {
            settled(t);
            String status = TicketFlow.next(t.status(), Step.RELEASE);
            if (t.caseOpen()) throw new ApiException(HttpStatus.CONFLICT, "CASE_OPEN", "Vụ việc chưa có kết luận nên không trả yêu cầu về hàng chờ được");
            tickets.change(id, "status = '" + status + "', assignee_id = NULL, case_draft = NULL, reply_due_at = coalesce(reply_due_at, :due)",
                    Map.of("due", SupportHours.deadline(AppTime.now())));
            tickets.event(id, by.id(), "RELEASED", note);
            tickets.system(id, "Yêu cầu đang chờ nhân viên khác tiếp nhận");
            return;
        }
        String status = TicketFlow.next(t.status(), Step.TRANSFER);
        if (to.equals(t.assigneeId())) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_CLAIMED", "Người này đang phụ trách yêu cầu");
        String name = jdbc.sql("SELECT name FROM support_staff WHERE account_id = ?").param(to).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STAFF_NOT_FOUND", "Không tìm thấy nhân viên"));
        tickets.change(id, "status = '" + status + "', assignee_id = :to", Map.of("to", to));
        tickets.event(id, by.id(), "TRANSFERRED", "Cho " + name + ": " + note);
        tickets.system(id, "Yêu cầu được chuyển cho nhân viên khác");
    }

    /** ask: the next step is the author's, who has 7 days before the request is resolved by itself. */
    @Transactional
    long answer(UUID id, Caller staff, UUID clientId, String body, boolean ask, LongConsumer then) {
        Row t = tickets.lock(id);
        var before = tickets.sent(clientId);
        if (before.isPresent()) return repeated(before.get(), id, staff);
        inCharge(t, staff);
        String status = TicketFlow.next(t.status(), ask ? Step.ASK : Step.REPLY);
        boolean unread = tickets.unreadFromStaff(id);
        long message = tickets.message(id, staff.id(), staff.role(), body, clientId);
        then.accept(message);
        String set = "first_response_at = coalesce(first_response_at, app_now()), reply_due_at = NULL, waiting_since = "
                + ("WAITING_USER".equals(status) ? "app_now()" : "NULL");
        if (status.equals(t.status())) tickets.touch(id, set, Map.of());
        else tickets.change(id, set + ", status = '" + status + "'", Map.of());
        // Not one notice per line of chat: none while the author is reading, one until they have read.
        if (!unread) tell(t, "TICKET_REPLIED", "CSKH đã trả lời yêu cầu " + t.code());
        return message;
    }

    record Classify(String subject, Category category, String priority, Links links) {}

    /** The admin only sets the priority. links: already checked against the author, null to leave them. */
    @Transactional
    void classify(UUID id, Caller by, int version, Classify c) {
        Row t = tickets.lock(id);
        if (!by.admin()) inCharge(t, by);
        else if (c.subject() != null || c.category() != null || c.links() != null) throw notInCharge();
        fresh(t, version);
        TicketFlow.next(t.status(), Step.CLASSIFY);
        requireFits(c.category(), t);
        String priority = c.priority();
        if (priority == null && c.category() != null && "NORMAL".equals(t.priority()) && !c.category().name().equals(t.category())) priority = c.category().priority();
        if (c.links() != null && !Objects.equals(c.links().sessionId(), t.sessionId())) { // the draft and the case are about that lesson
            settled(t);
            if (t.caseDraft() != null || t.caseId() != null) throw new ApiException(HttpStatus.CONFLICT, "CASE_OPEN", "Yêu cầu đã có đề nghị hoặc vụ việc về buổi học đang gắn");
        }
        Map<String, Object> values = new HashMap<>();
        values.put("subject", c.subject());
        values.put("category", c.category() == null ? null : c.category().name());
        values.put("priority", priority);
        String set = "subject = coalesce(:subject, subject), category = coalesce(:category, category), priority = coalesce(:priority, priority)";
        if (c.links() != null) {
            set += ", plan_id = :plan, session_id = :session";
            values.put("plan", c.links().planId());
            values.put("session", c.links().sessionId());
        }
        Row now = tickets.change(id, set, values);
        if (!now.category().equals(t.category()) || !now.subject().equals(t.subject()) || c.links() != null) {
            tickets.event(id, by.id(), "CLASSIFIED", now.category().equals(t.category()) ? now.subject() : t.category() + " → " + now.category());
        }
        if (!now.priority().equals(t.priority())) tickets.event(id, by.id(), "PRIORITY", t.priority() + " → " + now.priority());
    }

    @Transactional
    void note(UUID id, Caller by, String note) {
        Row t = tickets.lock(id);
        if (!by.admin()) inCharge(t, by);
        tickets.event(id, by.id(), "NOTE", note);
    }

    @Transactional
    void escalate(UUID id, Caller staff, int version, String summary) {
        Row t = settled(fresh(inCharge(tickets.lock(id), staff), version));
        String status = TicketFlow.next(t.status(), Step.ESCALATE);
        tickets.change(id, "status = '" + status + "', admin_wait = 'ANSWER', reply_due_at = NULL, case_draft = NULL", Map.of());
        tickets.event(id, staff.id(), "ESCALATED", summary);
        tickets.system(id, "Yêu cầu cần Admin xử lý. Nhân viên sẽ báo lại bạn tại đây.");
    }

    /** For the staff member in charge, who then answers the author: the admin never writes to the author. */
    @Transactional
    void adminAnswer(UUID id, Caller admin, int version, String note) {
        Row t = fresh(tickets.lock(id), version);
        String status = TicketFlow.next(t.status(), Step.ADMIN_ANSWER);
        if (!"ANSWER".equals(t.adminWait())) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Yêu cầu đang chờ kết luận vụ việc, không chờ câu trả lời");
        tickets.change(id, "status = '" + status + "', admin_wait = NULL, reply_due_at = coalesce(reply_due_at, :due)",
                Map.of("due", SupportHours.deadline(AppTime.now())));
        tickets.event(id, admin.id(), "ADMIN_ANSWERED", note);
    }

    @Transactional
    void resolve(UUID id, Caller staff, int version, Category category, long lastMessageId) {
        Row t = inCharge(tickets.lock(id), staff);
        if (tickets.lastFromAuthor(id) > lastMessageId) throw new ApiException(HttpStatus.CONFLICT, "NEW_MESSAGE", "Người dùng vừa nhắn thêm, bạn đọc trước khi kết thúc");
        settled(fresh(t, version));
        String status = TicketFlow.next(t.status(), Step.RESOLVE);
        requireFits(category, t);
        if (t.caseOpen()) throw new ApiException(HttpStatus.CONFLICT, "CASE_OPEN", "Vụ việc chưa có kết luận nên chưa kết thúc yêu cầu được");
        tickets.change(id, "status = '" + status + "', category = :category, resolved_at = app_now(), resolved_by = :staff, reply_due_at = NULL, case_draft = NULL",
                Map.of("category", category.name(), "staff", staff.id()));
        tickets.system(id, "Nhân viên đánh dấu đã giải quyết");
        tickets.event(id, staff.id(), "RESOLVED", null);
        tell(t, "TICKET_RESOLVED", "Yêu cầu " + t.code() + " đã giải quyết");
    }

    // ---- Time (TicketJob). Each looks again after locking: the author may have written meanwhile.

    @Transactional
    void expire(UUID id) {
        Row t = tickets.lock(id);
        if (!Step.EXPIRE.allowedFrom(t.status()) || t.confirming() || t.caseOpen() || t.waitingSince() == null || t.waitingSince().plus(WAIT).isAfter(AppTime.now())) return;
        tickets.change(id, "status = 'RESOLVED', resolved_at = app_now(), resolved_by = assignee_id, waiting_since = NULL, reply_due_at = NULL, case_draft = NULL", Map.of());
        tickets.system(id, "Yêu cầu được đánh dấu đã giải quyết vì chưa có phản hồi trong 7 ngày");
        tickets.event(id, null, "RESOLVED", "Quá 7 ngày không có phản hồi");
        tell(t, "TICKET_RESOLVED", "Yêu cầu " + t.code() + " đã giải quyết");
    }

    @Transactional
    void closeOld(UUID id) {
        Row t = tickets.lock(id);
        if (!Step.CLOSE.allowedFrom(t.status()) || t.resolvedAt() == null || t.resolvedAt().plus(WAIT).isAfter(AppTime.now())) return;
        tickets.change(id, "status = 'CLOSED', closed_at = app_now()", Map.of());
        tickets.event(id, null, "CLOSED", "Quá 7 ngày sau khi giải quyết");
    }

    // ---- Rules shared by the steps

    /** Until the end of the transaction. Taken before the lock on a request. */
    private void oneAtATime(UUID author) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").param(author.toString()).query((rs, i) -> 0).single();
    }

    private void requireRoom(UUID author) {
        if (jdbc.sql("SELECT count(*) FROM tickets WHERE author_id = ? AND status NOT IN ('RESOLVED', 'CLOSED')").param(author).query(Long.class).single() >= MAX_OPEN) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_OPEN", "Bạn đang có " + MAX_OPEN + " yêu cầu chưa xong, vui lòng nhắn tiếp trong các yêu cầu đó");
        }
    }

    /** Somebody else's request does not exist for the caller. */
    static Row own(Row t, Caller author) {
        if (!t.authorId().equals(author.id())) throw new ApiException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "Không tìm thấy yêu cầu hỗ trợ");
        return t;
    }

    static Row inCharge(Row t, Caller staff) {
        if (!staff.id().equals(t.assigneeId())) throw notInCharge();
        return t;
    }

    /** Staff read what nobody took yet, what they are in charge of and what they could take over; an admin reads everything. */
    static Row readable(Row t, Caller staff) {
        if (!staff.admin() && !(t.assigneeId() == null || staff.id().equals(t.assigneeId()) || t.canTakeOver())) throw notInCharge();
        return t;
    }

    private static Row fresh(Row t, int version) {
        if (t.version() != version) throw new ApiException(HttpStatus.CONFLICT, "STALE", "Yêu cầu vừa thay đổi, đã tải lại nội dung mới");
        return t;
    }

    private static Row settled(Row t) {
        if (t.confirming()) throw new ApiException(HttpStatus.CONFLICT, "CASE_CONFIRMING", "Đang mở vụ việc theo xác nhận của người dùng, vui lòng chờ");
        return t;
    }

    private static void requireDraft(Row t) {
        if (t.caseDraft() == null) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Không còn đề nghị mở vụ việc nào đang chờ");
    }

    static void requireFits(Category category, Row t) {
        if (category != null && category.tutorOnly() && !"TUTOR".equals(t.authorRole())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Nhóm vấn đề này chỉ dành cho gia sư");
        }
    }

    private static boolean closed(Row t) { return "RESOLVED".equals(t.status()) || "CLOSED".equals(t.status()); }

    private static ApiException notInCharge() { return new ApiException(HttpStatus.FORBIDDEN, "NOT_ASSIGNEE", "Bạn không phụ trách yêu cầu này"); }

    private static ApiException clientIdUsed() { return new ApiException(HttpStatus.CONFLICT, "CLIENT_ID_USED", "Mã lần gửi đã được dùng, vui lòng gửi lại"); }

    private static long repeated(Tickets.Sent sent, UUID ticket, Caller by) {
        if (!sent.ticketId().equals(ticket) || !by.id().equals(sent.authorId())) {
            throw clientIdUsed();
        }
        return sent.id();
    }

    /** Nothing to announce to somebody who has the conversation open. */
    private void tell(Row t, String type, String title) {
        if (!t.authorOnline()) notifier.send(t.authorId(), type, title, t.subject(), "TICKET", t.id());
    }
}
