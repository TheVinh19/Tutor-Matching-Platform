package vn.giasu.care.tickets;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import vn.giasu.care.tickets.Tickets.Event;
import vn.giasu.care.tickets.Tickets.Message;
import vn.giasu.care.tickets.Tickets.Row;

/** What each side receives. The author's types have no staff id, note, event or priority; add a field there only if the author may read it. */
final class TicketViews {
    record AuthorTicket(UUID id, String code, String category, String subject, String status, String source, UUID planId, UUID sessionId, UUID chargeId,
                        UUID caseId, UUID previousId, OffsetDateTime createdAt, OffsetDateTime updatedAt, OffsetDateTime replyDueAt, OffsetDateTime resolvedAt,
                        long unread, int version) {
        static AuthorTicket of(Row t) {
            return new AuthorTicket(t.id(), t.code(), t.category(), t.subject(), t.status(), t.source(), t.planId(), t.sessionId(), t.chargeId(), t.caseId(),
                    t.previousId(), t.createdAt(), t.updatedAt(), t.replyDueAt(), t.resolvedAt(), t.authorUnread(), t.version());
        }
    }
    record Rating(int stars, String comment, boolean badAttitude, boolean unresolved) {}
    /** staffOnline: the person in charge, or anybody ready while nobody is in charge. */
    record AuthorThread(AuthorTicket ticket, List<Message> messages, boolean staffOnline, Long waitingAhead, String caseDraft, boolean caseConfirming, Rating rating) {}

    /** One line of a staff list: every staff member sees these, whoever is in charge. */
    record Line(UUID id, long no, String code, String subject, String category, String priority, String status, String source, String authorRole, String authorName,
                UUID assigneeId, String assigneeName, String adminWait, OffsetDateTime createdAt, OffsetDateTime replyDueAt, OffsetDateTime resolvedAt,
                long unread, boolean authorOnline, boolean canTakeOver, int version) {
        static Line of(Row t) {
            return new Line(t.id(), t.no(), t.code(), t.subject(), t.category(), t.priority(), t.status(), t.source(), t.authorRole(), t.authorName(), t.assigneeId(),
                    t.assigneeName(), t.adminWait(), t.createdAt(), t.replyDueAt(), t.resolvedAt(), t.staffUnread(), t.authorOnline(), t.canTakeOver(), t.version());
        }
    }
    record StaffTicket(Line summary, UUID authorId, UUID planId, UUID sessionId, UUID chargeId, UUID caseId, String caseStatus, String caseDraft,
                       boolean caseConfirming, UUID previousId, OffsetDateTime firstDueAt, OffsetDateTime firstResponseAt, int reopenCount) {
        static StaffTicket of(Row t) {
            return new StaffTicket(Line.of(t), t.authorId(), t.planId(), t.sessionId(), t.chargeId(), t.caseId(), t.caseStatus(), t.caseDraft(), t.confirming(),
                    t.previousId(), t.firstDueAt(), t.firstResponseAt(), t.reopenCount());
        }
    }
    record StaffThread(StaffTicket ticket, List<Message> messages, List<Event> events) {}

    /**
     * What AI may read of a request: the words, and what they are about. No file, note, look-up or id; add a field here only if the AI of staff may have it.
     * authorName: to be found in the words and hidden, not to be passed on. categories: those a request of this author may have.
     */
    record Transcript(String category, String status, String authorRole, String authorName, List<String> categories, List<Words> messages) {}
    record Words(String role, String text) {}

    private TicketViews() {}
}
