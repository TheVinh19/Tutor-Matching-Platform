package vn.giasu.ai.support;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.support.SupportWriter.Draft;
import vn.giasu.ai.support.SupportWriter.FaqDraft;
import vn.giasu.ai.support.SupportWriter.Purpose;
import vn.giasu.ai.support.SupportWriter.Summary;
import vn.giasu.ai.support.SupportWriter.Triage;

/**
 * AI for the staff member in charge of a request (P18, CS-14 and CS-17), called when they press a button. Every answer is only a proposal: nothing
 * is stored in the request, and there is no call from here that could write to it.
 */
@RestController
@RequestMapping("/api/v1/ai/support")
@PreAuthorize("hasRole('SUPPORT')")
class SupportController {
    /** draft: a text to rewrite; without one a new answer is written. */
    record ReplyRequest(@NotNull UUID ticketId, @NotBlank @Size(max = 500) String instruction, @Size(max = 4000) String draft) {}
    record SummaryRequest(@NotNull UUID ticketId, @NotNull Purpose purpose) {}
    record TicketRequest(@NotNull UUID ticketId) {}

    private final SupportWriter writer;

    SupportController(SupportWriter writer) { this.writer = writer; }

    @PostMapping("/reply")
    Draft reply(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ReplyRequest r) { return writer.reply(caller(jwt), r.ticketId(), r.instruction(), r.draft()); }

    @PostMapping("/summary")
    Summary summary(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SummaryRequest r) { return writer.summary(caller(jwt), r.ticketId(), r.purpose()); }

    @PostMapping("/triage")
    Triage triage(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TicketRequest r) { return writer.triage(caller(jwt), r.ticketId()); }

    @PostMapping("/faq")
    FaqDraft faq(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TicketRequest r) { return writer.faq(caller(jwt), r.ticketId()); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
