package vn.giasu.assessment.lessons;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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
import vn.giasu.assessment.lessons.SessionLessons.Shown;
import vn.giasu.assessment.lessons.SessionLessons.View;
import vn.giasu.assessment.library.Library.Item;

@RestController
class LessonController {
    /** revision: 0 for a lesson without a plan. */
    record SaveRequest(@NotNull Integer revision, @NotNull @Valid LessonPlan content) {}
    /** revision: with overwrite, the plan the tutor agreed to lose. */
    record ApplyRequest(@NotNull UUID itemId, Boolean overwrite, Integer revision) {}
    record PublishRequest(@NotNull Integer revision, Boolean goals, @NotNull @Size(max = 30) List<@NotNull UUID> activityIds, Boolean withMaterials) {}
    record TaughtRequest(@NotNull @Size(max = 30) List<@NotNull UUID> activityIds) {}
    record CarryRequest(@NotNull UUID toSessionId, @NotEmpty @Size(max = 30) List<@NotNull UUID> activityIds) {}
    record TemplateRequest(@NotNull UUID id, @NotBlank @Size(max = 160) String title) {}

    private final SessionLessons lessons;

    LessonController(SessionLessons lessons) { this.lessons = lessons; }

    @GetMapping("/api/v1/coursework/sessions/{id}/lesson")
    @PreAuthorize("hasRole('TUTOR')")
    View get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(required = false) UUID planId) { return lessons.get(id, caller(jwt), planId); }

    @PutMapping("/api/v1/coursework/sessions/{id}/lesson")
    @PreAuthorize("hasRole('TUTOR')")
    View save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SaveRequest r) { return lessons.save(id, caller(jwt), r.revision(), r.content()); }

    @PostMapping("/api/v1/coursework/sessions/{id}/lesson/apply")
    @PreAuthorize("hasRole('TUTOR')")
    View apply(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ApplyRequest r) { return lessons.apply(id, caller(jwt), r.itemId(), Boolean.TRUE.equals(r.overwrite()), r.revision()); }

    @GetMapping("/api/v1/coursework/sessions/{id}/lesson/preview")
    @PreAuthorize("hasRole('TUTOR')")
    LearnerLesson preview(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(defaultValue = "false") boolean goals, @RequestParam(defaultValue = "") List<UUID> activityIds) {
        return lessons.preview(id, caller(jwt), goals, activityIds);
    }

    @PostMapping("/api/v1/coursework/sessions/{id}/lesson/publish")
    @PreAuthorize("hasRole('TUTOR')")
    View publish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody PublishRequest r) {
        return lessons.publish(id, caller(jwt), r.revision(), Boolean.TRUE.equals(r.goals()), r.activityIds(), Boolean.TRUE.equals(r.withMaterials()));
    }

    @PostMapping("/api/v1/coursework/sessions/{id}/lesson/unpublish")
    @PreAuthorize("hasRole('TUTOR')")
    View unpublish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return lessons.unpublish(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/sessions/{id}/lesson/taught")
    @PreAuthorize("hasRole('TUTOR')")
    View taught(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody TaughtRequest r) { return lessons.taught(id, caller(jwt), r.activityIds()); }

    /** Returns the plan of the lesson it went to. */
    @PostMapping("/api/v1/coursework/sessions/{id}/lesson/carry")
    @PreAuthorize("hasRole('TUTOR')")
    View carry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody CarryRequest r) { return lessons.carry(id, caller(jwt), r.toSessionId(), r.activityIds()); }

    @PostMapping("/api/v1/coursework/sessions/{id}/lesson/template")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    Item template(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody TemplateRequest r) { return lessons.asTemplate(id, caller(jwt), r.id(), r.title()); }

    @GetMapping("/api/v1/coursework/sessions/{id}/lesson/shown")
    @PreAuthorize("hasRole('LEARNER')")
    Shown shown(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return lessons.shown(id, caller(jwt)); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
