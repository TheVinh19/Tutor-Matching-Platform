package vn.giasu.assessment.exams;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.exams.Reports.Section;
import vn.giasu.assessment.exams.Reports.View;

/** Learning reports. Somebody else's report, and a draft for anybody but its tutor, look the same as none. */
@RestController
@RequestMapping("/api/v1/assessments")
class ReportController {
    /** One exam: its analysis. Two or more: a comparison. */
    record CreateRequest(@NotNull @Size(min = 1, max = Exams.MAX_COMPARED) List<@NotNull UUID> examIds, boolean useAi) {}
    record EditRequest(Map<Section, @Size(max = 4000) String> tutorContent, Set<@NotNull Section> sections) {}
    /** clientRequestId: made for one click, so a request sent twice is one task. */
    record RewriteRequest(UUID clientRequestId, @Size(max = 500) String instruction) {}
    record PublishRequest(boolean acceptMock) {}
    record Started(UUID taskId) {}

    private final Reports reports;
    private final BookingClient booking;

    ReportController(Reports reports, BookingClient booking) {
        this.reports = reports;
        this.booking = booking;
    }

    /** With too little data the report comes without a task: the tutor can still write it. */
    @PostMapping("/plans/{planId}/reports")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    View create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId, @Valid @RequestBody CreateRequest r) {
        PlanSummary plan = booking.plan(planId);
        if (!caller(jwt).equals(plan.tutorId())) throw BookingClient.notFound();
        UUID id = reports.create(plan, chain(planId), r.examIds(), r.useAi()).id();
        return reports.get(id, caller(jwt), false); // with the task that has just started
    }

    @GetMapping("/plans/{planId}/reports")
    List<View> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        PlanSummary plan = booking.plan(planId);
        if (!ExamController.mayRead(jwt, plan)) throw BookingClient.notFound();
        return reports.ofPlans(chain(planId), caller(jwt).equals(plan.tutorId()), caller(jwt).equals(plan.learnerId()));
    }

    @GetMapping("/reports/{id}")
    View get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return reports.get(id, caller(jwt), "ADMIN".equals(jwt.getClaimAsString("role"))); }

    @PatchMapping("/reports/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    View edit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody EditRequest r) {
        return reports.edit(id, caller(jwt), r.tutorContent(), r.sections());
    }

    @PostMapping("/reports/{id}/ai-rewrite")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Started rewrite(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody RewriteRequest r) {
        return new Started(reports.rewrite(id, caller(jwt), Objects.requireNonNullElseGet(r.clientRequestId(), UUID::randomUUID),
                r.instruction() == null || r.instruction().isBlank() ? null : r.instruction().strip()));
    }

    @PostMapping("/reports/{id}/publish")
    @PreAuthorize("hasRole('TUTOR')")
    View publish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody(required = false) PublishRequest r) {
        return reports.publish(id, caller(jwt), r != null && r.acceptMock());
    }

    @PostMapping("/reports/{id}/unpublish")
    @PreAuthorize("hasRole('TUTOR')")
    View unpublish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return reports.unpublish(id, caller(jwt)); }

    /** After a score has changed. */
    @PostMapping("/reports/{id}/refresh")
    @PreAuthorize("hasRole('TUTOR')")
    View refresh(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return reports.refresh(id, caller(jwt), chain(reports.get(id, caller(jwt), false).planId())); }

    private List<UUID> chain(UUID planId) { return booking.chain(planId).stream().map(PlanSummary::id).toList(); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
