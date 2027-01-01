package vn.giasu.assessment.homework;

import static vn.giasu.assessment.homework.HomeworkController.caller;
import static vn.giasu.assessment.homework.HomeworkController.tutor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.homework.Discussion.Comment;
import vn.giasu.assessment.homework.Submissions.Draft;
import vn.giasu.assessment.homework.Views.LearnerSubmission;

/** The learner's work on a homework, and what both sides write about it. */
@RestController
class SubmissionController {
    record DraftRequest(@NotNull Integer revision, @NotNull @Size(max = 50) Map<@NotNull UUID, @NotNull String> answers, @NotNull String text, @NotNull @Size(max = 20) List<@Valid @NotNull FileRef> files) {}
    /** clientId: made by the browser once, and sent again when no answer came. homeworkVersion: the one the learner has read. */
    record SubmitRequest(@NotNull UUID clientId, @NotNull Integer draftRevision, @NotNull Integer homeworkVersion) {}
    record CommentRequest(@NotNull UUID clientId, Integer submissionNo, @NotBlank @Size(max = 2000) String body) {}

    private final Submissions submissions;
    private final Views views;
    private final Discussion discussion;

    SubmissionController(Submissions submissions, Views views, Discussion discussion) {
        this.submissions = submissions;
        this.views = views;
        this.discussion = discussion;
    }

    @GetMapping("/api/v1/coursework/homework/{id}/draft")
    @PreAuthorize("hasRole('LEARNER')")
    Draft draft(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return submissions.draft(id, caller(jwt)); }

    @PutMapping("/api/v1/coursework/homework/{id}/draft")
    @PreAuthorize("hasRole('LEARNER')")
    Draft save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DraftRequest r) {
        return submissions.save(id, caller(jwt), r.revision(), r.answers(), r.text(), r.files());
    }

    @PostMapping("/api/v1/coursework/homework/{id}/submissions")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    LearnerSubmission submit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SubmitRequest r) {
        return views.submissionForLearner(id, caller(jwt), submissions.submit(id, caller(jwt), r.clientId(), r.draftRevision(), r.homeworkVersion()));
    }

    @GetMapping("/api/v1/coursework/homework/{id}/submissions/{no}")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    Object submission(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no) {
        return tutor(jwt) ? views.submissionForTutor(id, caller(jwt), no) : views.submissionForLearner(id, caller(jwt), no);
    }

    @GetMapping("/api/v1/coursework/homework/{id}/comments")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    List<Comment> comments(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return discussion.list(id, caller(jwt), tutor(jwt)); }

    @PostMapping("/api/v1/coursework/homework/{id}/comments")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void comment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody CommentRequest r) {
        discussion.add(id, caller(jwt), tutor(jwt), r.clientId(), r.submissionNo(), r.body());
    }

    @PostMapping("/api/v1/coursework/homework/{id}/comments/read")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { discussion.read(id, caller(jwt), tutor(jwt)); }
}
