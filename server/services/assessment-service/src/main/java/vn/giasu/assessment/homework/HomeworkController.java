package vn.giasu.assessment.homework;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.homework.Homework.DueMode;
import vn.giasu.assessment.homework.Homework.LatePolicy;
import vn.giasu.assessment.homework.Homework.SolutionPolicy;
import vn.giasu.assessment.homework.Homeworks.Deadline;
import vn.giasu.assessment.homework.Homeworks.NewHomework;
import vn.giasu.assessment.homework.Homeworks.Result;
import vn.giasu.assessment.homework.Homeworks.Settings;
import vn.giasu.assessment.homework.Homeworks.Start;
import vn.giasu.assessment.homework.Homeworks.Target;
import vn.giasu.assessment.homework.Views.TutorDetail;
import vn.giasu.assessment.library.Library.Item;

/** Homework for the tutor: giving it and everything that changes it. Both sides read through here too. */
@RestController
class HomeworkController {
    /** sessionId: for NEXT_SESSION, another lesson than the next one. */
    record DueRequest(@NotNull DueMode mode, OffsetDateTime at, UUID sessionId, LatePolicy late, OffsetDateTime lateUntil) {
        Deadline deadline() { return new Deadline(mode, at, sessionId, late == null ? LatePolicy.REFUSE : late, lateUntil); }
    }
    record SettingsRequest(@NotNull @Valid DueRequest due, @NotNull @Min(1) @Max(20) Integer maxSubmissions, Boolean remind, @NotNull SolutionPolicy solution) {
        Settings settings() { return new Settings(due.deadline(), maxSubmissions, !Boolean.FALSE.equals(remind), solution); }
    }
    record TargetRequest(@NotNull UUID planId, UUID sessionId, @NotBlank @Size(max = 160) String title, @NotNull @Valid HomeworkContent content, @NotNull @Valid SettingsRequest settings) {}
    /** batchId: made by the browser once for the dialog, so a retry gives nothing twice. */
    record GiveRequest(@NotNull UUID batchId, UUID sourceItemId, @NotNull Start start, OffsetDateTime openAt, @NotEmpty @Size(max = 30) List<@Valid @NotNull TargetRequest> targets) {
        NewHomework homework() {
            return new NewHomework(batchId, sourceItemId, start, openAt, targets.stream().map(t -> new Target(t.planId(), t.sessionId(), t.title(), t.content(), t.settings().settings())).toList());
        }
    }
    record EditRequest(@NotNull Integer version, @NotBlank @Size(max = 160) String title, @NotNull @Valid HomeworkContent content, @NotNull @Valid SettingsRequest settings) {}
    /** at empty: now. */
    record OpenRequest(OffsetDateTime at) {}
    record ReopenRequest(@Valid DueRequest due) {}
    record NoteRequest(@NotBlank @Size(max = 1000) String note) {}
    record TemplateRequest(@NotNull UUID id, @NotBlank @Size(max = 160) String title) {}

    private final Homeworks homeworks;
    private final Views views;

    HomeworkController(Homeworks homeworks, Views views) {
        this.homeworks = homeworks;
        this.views = views;
    }

    @PostMapping("/api/v1/coursework/homework/batches")
    @PreAuthorize("hasRole('TUTOR')")
    List<Result> give(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody GiveRequest r) { return homeworks.create(caller(jwt), r.homework()); }

    @GetMapping("/api/v1/coursework/homework")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    List<?> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID courseId, @RequestParam(required = false) UUID sessionId) {
        return tutor(jwt) ? views.ofTutor(caller(jwt), courseId, sessionId) : views.ofLearner(caller(jwt), courseId, sessionId);
    }

    @GetMapping("/api/v1/coursework/homework/{id}")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    Object get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return tutor(jwt) ? views.forTutor(id, caller(jwt)) : views.forLearner(id, caller(jwt)); }

    @PatchMapping("/api/v1/coursework/homework/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail edit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody EditRequest r) {
        homeworks.edit(id, caller(jwt), r.version(), r.title(), r.content(), r.settings().settings());
        return views.forTutor(id, caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/open")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail open(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody OpenRequest r) {
        homeworks.open(id, caller(jwt), r.at());
        return views.forTutor(id, caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/close")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        homeworks.close(id, caller(jwt));
        return views.forTutor(id, caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/reopen")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail reopen(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReopenRequest r) {
        homeworks.reopen(id, caller(jwt), r.due() == null ? null : r.due().deadline());
        return views.forTutor(id, caller(jwt));
    }

    /** One that was never given is gone afterwards. */
    @PostMapping("/api/v1/coursework/homework/{id}/cancel")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { homeworks.cancel(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/homework/{id}/archive")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail archive(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        homeworks.archive(id, caller(jwt));
        return views.forTutor(id, caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/extend")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail extend(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DueRequest r) {
        homeworks.extend(id, caller(jwt), r.deadline());
        return views.forTutor(id, caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/correct")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail correct(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody NoteRequest r) {
        homeworks.correct(id, caller(jwt), r.note());
        return views.forTutor(id, caller(jwt));
    }

    /** targets: exactly one, the same period. Returns the new homework. */
    @PostMapping("/api/v1/coursework/homework/{id}/replace")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail replace(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody GiveRequest r) {
        return views.forTutor(homeworks.replace(id, caller(jwt), r.homework()), caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/solution")
    @PreAuthorize("hasRole('TUTOR')")
    TutorDetail solution(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        homeworks.release(id, caller(jwt));
        return views.forTutor(id, caller(jwt));
    }

    @PostMapping("/api/v1/coursework/homework/{id}/template")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    Item template(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody TemplateRequest r) { return homeworks.asTemplate(id, caller(jwt), r.id(), r.title()); }

    static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    static boolean tutor(Jwt jwt) { return "TUTOR".equals(jwt.getClaimAsString("role")); }
}
