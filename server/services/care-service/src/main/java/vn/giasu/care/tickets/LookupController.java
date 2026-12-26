package vn.giasu.care.tickets;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import vn.giasu.care.Caller;
import vn.giasu.care.Category;
import vn.giasu.care.Clients;
import vn.giasu.care.tickets.Tickets.Row;
import vn.giasu.common.web.ApiException;

/**
 * Business data of the author of a request (D-09): only for who is in charge, only while it is open, only what its category needs, and
 * always written down, also when refused. The account comes from the request, never from the browser.
 */
@RestController
class LookupController {
    enum Section { ACCOUNT, TUTOR, PLANS, PAYMENTS, PAYOUTS }

    static final Map<Section, Set<Category>> ALLOWED = new EnumMap<>(Map.of(
            Section.ACCOUNT, EnumSet.allOf(Category.class),
            Section.TUTOR, EnumSet.of(Category.TUTOR_APPROVAL, Category.RANK_EXP),
            Section.PLANS, EnumSet.of(Category.TUTOR_BOOKING, Category.STUDY_PLAN, Category.SCHEDULE, Category.CANCEL, Category.ABSENCE, Category.EXAM,
                    Category.PAYMENT, Category.REFUND, Category.DISPUTE, Category.VIOLATION),
            Section.PAYMENTS, EnumSet.of(Category.CANCEL, Category.PAYMENT, Category.REFUND, Category.DISPUTE),
            Section.PAYOUTS, EnumSet.of(Category.PAYOUT, Category.PLATFORM_FEE)));

    private final Tickets tickets;
    private final Clients clients;
    private final JdbcClient jdbc;

    LookupController(Tickets tickets, Clients clients, JdbcClient jdbc) {
        this.tickets = tickets;
        this.clients = clients;
        this.jdbc = jdbc;
    }

    /** code: an invoice or transaction code, for payments only. Not transactional: a refusal is kept in the log too. */
    @GetMapping("/api/v1/care/support/tickets/{id}/context")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    JsonNode context(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam Section section, @RequestParam(required = false) String code) {
        Caller caller = Caller.of(jwt);
        Row t = tickets.get(id);
        ApiException refused = refusal(t, caller, section);
        String target = section == Section.PAYMENTS && code != null && !code.isBlank() ? code.strip() : t.planId() == null ? null : t.planId().toString();
        jdbc.sql("INSERT INTO support_access_log (staff_id, staff_role, ticket_id, resource, target, allowed) VALUES (?, ?, ?, ?, ?, ?)")
                .params(caller.id(), caller.role(), id, section.name(), target == null || target.length() <= 100 ? target : target.substring(0, 100), refused == null).update();
        if (refused != null) throw refused;
        return switch (section) {
            case ACCOUNT -> clients.account(t.authorId());
            case TUTOR -> clients.tutor(t.authorId());
            case PLANS -> clients.plans(t.authorId(), t.planId());
            case PAYMENTS -> clients.charges(t.authorId(), t.planId(), code);
            case PAYOUTS -> clients.payouts(t.authorId());
        };
    }

    private static ApiException refusal(Row t, Caller caller, Section section) {
        if (!caller.admin()) {
            if (!caller.id().equals(t.assigneeId())) return new ApiException(HttpStatus.FORBIDDEN, "NOT_ASSIGNEE", "Bạn không phụ trách yêu cầu này");
            if ("RESOLVED".equals(t.status()) || "CLOSED".equals(t.status())) {
                return new ApiException(HttpStatus.FORBIDDEN, "LOOKUP_CLOSED", "Yêu cầu đã giải quyết nên không tra cứu được nữa");
            }
            // An old request has a code that is no longer a Category: the account only, until staff classify it.
            if (section != Section.ACCOUNT && ALLOWED.get(section).stream().noneMatch(c -> c.name().equals(t.category()))) return sectionNotAllowed();
        }
        boolean tutorsOnly = section == Section.PAYOUTS || section == Section.TUTOR;
        return tutorsOnly && !"TUTOR".equals(t.authorRole()) ? sectionNotAllowed() : null;
    }

    private static ApiException sectionNotAllowed() {
        return new ApiException(HttpStatus.FORBIDDEN, "SECTION_NOT_ALLOWED", "Nhóm vấn đề của yêu cầu không cần mục tra cứu này");
    }
}
