package vn.giasu.assessment.homework;

import static vn.giasu.assessment.homework.HomeworkController.caller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.homework.Grades.Filter;
import vn.giasu.assessment.homework.Grades.Queue;
import vn.giasu.assessment.homework.Grades.Wanted;
import vn.giasu.assessment.homework.Views.TutorSubmission;

/** Marking, for the tutor. */
@RestController
@PreAuthorize("hasRole('TUTOR')")
class GradeController {
    private static final String ONE = "/api/v1/coursework/homework/{id}/submissions/{no}";

    record GradeRequest(@NotNull Integer revision, @NotNull @Valid Marks marks, @NotNull @Size(max = 10) List<@Valid @NotNull FileRef> files) {}
    record ReturnRequest(@NotNull Integer revision) {}
    record RedoRequest(OffsetDateTime dueAt, @Size(max = 50) List<@NotNull UUID> questionIds, @Size(max = 50) Map<@NotNull UUID, @NotNull @Size(max = 2000) String> notes, @Size(max = 5000) String comment) {}
    record RedoPatch(OffsetDateTime dueAt) {}
    /** resultNo: the result the page shows. */
    record RegradeRequest(@NotNull Integer resultNo, @NotNull @Valid Marks marks, @NotNull @Size(max = 10) List<@Valid @NotNull FileRef> files, @NotNull @Size(min = 5, max = 500) String reason) {}

    private final Grades grades;
    private final Views views;

    GradeController(Grades grades, Views views) {
        this.grades = grades;
        this.views = views;
    }

    @GetMapping("/api/v1/coursework/grading")
    Queue queue(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID courseId, @RequestParam(required = false) UUID learnerId, @RequestParam(required = false) String subject,
                @RequestParam(required = false) UUID homeworkId, @RequestParam(required = false) LocalDate submittedFrom, @RequestParam(required = false) LocalDate submittedTo,
                @RequestParam(required = false) Integer attempt, @RequestParam(required = false) Wanted state, @RequestParam(defaultValue = "0") @Min(0) int page) {
        return grades.queue(caller(jwt), new Filter(courseId, learnerId, subject, homeworkId, submittedFrom, submittedTo, attempt, state, page));
    }

    @PostMapping(ONE + "/grading")
    TutorSubmission take(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no) {
        grades.take(id, caller(jwt), no);
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @DeleteMapping(ONE + "/grading")
    TutorSubmission leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no) {
        grades.leave(id, caller(jwt), no);
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @PutMapping(ONE + "/grade")
    TutorSubmission save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody GradeRequest r) {
        grades.save(id, caller(jwt), no, r.revision(), r.marks(), r.files());
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @PostMapping(ONE + "/return")
    TutorSubmission giveBack(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody ReturnRequest r) {
        grades.giveBack(id, caller(jwt), no, r.revision());
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @PostMapping(ONE + "/redo")
    TutorSubmission redo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RedoRequest r) {
        grades.redo(id, caller(jwt), no, r.dueAt(), r.questionIds() == null ? List.of() : r.questionIds(), r.notes() == null ? Map.of() : r.notes(), r.comment() == null ? "" : r.comment());
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @PatchMapping(ONE + "/redo")
    TutorSubmission moveRedo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RedoPatch r) {
        grades.moveRedo(id, caller(jwt), no, r.dueAt());
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @DeleteMapping(ONE + "/redo")
    TutorSubmission withdrawRedo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no) {
        grades.withdrawRedo(id, caller(jwt), no);
        return views.submissionForTutor(id, caller(jwt), no);
    }

    @PostMapping(ONE + "/regrade")
    TutorSubmission regrade(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RegradeRequest r) {
        grades.regrade(id, caller(jwt), no, r.resultNo(), r.marks(), r.files(), r.reason());
        return views.submissionForTutor(id, caller(jwt), no);
    }
}
