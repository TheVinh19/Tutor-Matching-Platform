package vn.giasu.care.tickets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import vn.giasu.care.tickets.TicketFlow.Status;
import vn.giasu.care.tickets.TicketFlow.Step;
import vn.giasu.common.web.ApiException;

/** The table of the plan, section 7.1, line by line; everything not in it is refused. */
class TicketFlowTest {
    private static final Set<String> TABLE = Set.of(
            "NEW CLAIM IN_PROGRESS", "IN_PROGRESS TAKE_OVER IN_PROGRESS", "WAITING_USER TAKE_OVER IN_PROGRESS",
            "NEW TRANSFER IN_PROGRESS", "IN_PROGRESS TRANSFER IN_PROGRESS", "WAITING_USER TRANSFER WAITING_USER", "WAITING_ADMIN TRANSFER WAITING_ADMIN",
            "IN_PROGRESS RELEASE NEW",
            "NEW CLASSIFY NEW", "IN_PROGRESS CLASSIFY IN_PROGRESS", "WAITING_USER CLASSIFY WAITING_USER", "WAITING_ADMIN CLASSIFY WAITING_ADMIN",
            "IN_PROGRESS REPLY IN_PROGRESS", "WAITING_USER REPLY WAITING_USER", "WAITING_ADMIN REPLY WAITING_ADMIN",
            "IN_PROGRESS ASK WAITING_USER", "WAITING_USER ASK WAITING_USER",
            "NEW USER_MESSAGE NEW", "IN_PROGRESS USER_MESSAGE IN_PROGRESS", "WAITING_USER USER_MESSAGE IN_PROGRESS", "WAITING_ADMIN USER_MESSAGE WAITING_ADMIN",
            "IN_PROGRESS DRAFT_CASE WAITING_USER", "IN_PROGRESS DECLINE_CASE IN_PROGRESS", "WAITING_USER DECLINE_CASE IN_PROGRESS",
            "IN_PROGRESS CONFIRM_CASE WAITING_ADMIN", "WAITING_USER CONFIRM_CASE WAITING_ADMIN",
            "IN_PROGRESS ESCALATE WAITING_ADMIN", "WAITING_ADMIN ADMIN_ANSWER IN_PROGRESS", "WAITING_ADMIN CASE_DECIDED IN_PROGRESS",
            "IN_PROGRESS CASE_APPEALED WAITING_ADMIN", "WAITING_USER CASE_APPEALED WAITING_ADMIN",
            "IN_PROGRESS RESOLVE RESOLVED", "WAITING_USER EXPIRE RESOLVED", "RESOLVED REOPEN IN_PROGRESS", "RESOLVED CLOSE CLOSED");

    @Test
    void onlyTheStepsOfThePlan() {
        Set<String> allowed = new TreeSet<>();
        for (Status from : Status.values()) {
            for (Step step : Step.values()) {
                if (step.allowedFrom(from.name())) allowed.add(from + " " + step + " " + TicketFlow.next(from.name(), step));
                else assertEquals("INVALID_STATUS", assertThrows(ApiException.class, () -> TicketFlow.next(from.name(), step)).code());
            }
        }
        assertEquals(new TreeSet<>(TABLE), allowed);
    }
}
