package vn.giasu.care.tickets;

import static vn.giasu.care.tickets.TicketFlow.Status.CLOSED;
import static vn.giasu.care.tickets.TicketFlow.Status.IN_PROGRESS;
import static vn.giasu.care.tickets.TicketFlow.Status.NEW;
import static vn.giasu.care.tickets.TicketFlow.Status.RESOLVED;
import static vn.giasu.care.tickets.TicketFlow.Status.WAITING_ADMIN;
import static vn.giasu.care.tickets.TicketFlow.Status.WAITING_USER;

import java.util.Map;
import org.springframework.http.HttpStatus;
import vn.giasu.common.web.ApiException;

/** Which step is allowed in which status of a support request, and where it leads (P18). Who may do it is checked by TicketDesk. */
final class TicketFlow {
    enum Status { NEW, IN_PROGRESS, WAITING_USER, WAITING_ADMIN, RESOLVED, CLOSED }

    enum Step {
        CLAIM(Map.of(NEW, IN_PROGRESS)),
        TAKE_OVER(Map.of(IN_PROGRESS, IN_PROGRESS, WAITING_USER, IN_PROGRESS)),
        TRANSFER(Map.of(NEW, IN_PROGRESS, IN_PROGRESS, IN_PROGRESS, WAITING_USER, WAITING_USER, WAITING_ADMIN, WAITING_ADMIN)),
        RELEASE(Map.of(IN_PROGRESS, NEW)),
        CLASSIFY(Map.of(NEW, NEW, IN_PROGRESS, IN_PROGRESS, WAITING_USER, WAITING_USER, WAITING_ADMIN, WAITING_ADMIN)),
        REPLY(Map.of(IN_PROGRESS, IN_PROGRESS, WAITING_USER, WAITING_USER, WAITING_ADMIN, WAITING_ADMIN)),
        ASK(Map.of(IN_PROGRESS, WAITING_USER, WAITING_USER, WAITING_USER)),
        USER_MESSAGE(Map.of(NEW, NEW, IN_PROGRESS, IN_PROGRESS, WAITING_USER, IN_PROGRESS, WAITING_ADMIN, WAITING_ADMIN)),
        DRAFT_CASE(Map.of(IN_PROGRESS, WAITING_USER)),
        DECLINE_CASE(Map.of(IN_PROGRESS, IN_PROGRESS, WAITING_USER, IN_PROGRESS)),
        CONFIRM_CASE(Map.of(IN_PROGRESS, WAITING_ADMIN, WAITING_USER, WAITING_ADMIN)),
        ESCALATE(Map.of(IN_PROGRESS, WAITING_ADMIN)),
        ADMIN_ANSWER(Map.of(WAITING_ADMIN, IN_PROGRESS)),
        CASE_DECIDED(Map.of(WAITING_ADMIN, IN_PROGRESS)),
        CASE_APPEALED(Map.of(IN_PROGRESS, WAITING_ADMIN, WAITING_USER, WAITING_ADMIN)),
        RESOLVE(Map.of(IN_PROGRESS, RESOLVED)),
        EXPIRE(Map.of(WAITING_USER, RESOLVED)),
        REOPEN(Map.of(RESOLVED, IN_PROGRESS)),
        CLOSE(Map.of(RESOLVED, CLOSED));

        private final Map<Status, Status> moves;

        Step(Map<Status, Status> moves) { this.moves = moves; }

        boolean allowedFrom(String status) { return moves.containsKey(Status.valueOf(status)); }
    }

    private TicketFlow() {}

    /** The status after the step; 409 INVALID_STATUS when the step does not exist from here. */
    static String next(String status, Step step) {
        Status to = step.moves.get(Status.valueOf(status));
        if (to == null) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Yêu cầu không còn ở trạng thái cho phép thao tác này", Map.of("status", status));
        return to.name();
    }
}
