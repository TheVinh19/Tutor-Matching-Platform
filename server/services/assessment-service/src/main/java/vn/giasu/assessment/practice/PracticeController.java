package vn.giasu.assessment.practice;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.practice.Practice.Again;
import vn.giasu.assessment.practice.Practice.Choice;
import vn.giasu.assessment.practice.Practice.Config;
import vn.giasu.assessment.practice.Practice.Mode;
import vn.giasu.assessment.practice.Practice.Progress;
import vn.giasu.assessment.practice.Practice.Session;
import vn.giasu.assessment.practice.Practice.Turn;
import vn.giasu.assessment.practice.Practice.View;
import vn.giasu.assessment.questions.AnswerCode;

/** Self practice of the signed-in learner, with or without a tutor. */
@RestController
@RequestMapping("/api/v1/assessments/practice")
@PreAuthorize("hasRole('LEARNER')")
class PracticeController {
    /** minutes: of a mock exam, two for each question when left out. */
    record CreateRequest(@NotNull Mode mode, @NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode, @Min(1) @Max(12) Integer grade,
                         @Size(max = 20) List<@NotNull UUID> topicIds, @Min(1) @Max(3) Integer difficulty, @NotNull @Min(3) @Max(Practice.MAX_QUESTIONS) Integer questionCount,
                         @Min(5) @Max(180) Integer minutes) {}
    /** choice: as in {@link AnswerCode}, in the letters shown. */
    record AnswerRequest(@NotBlank @Size(max = AnswerCode.MAX) String choice) {}
    record ChoiceRequest(@NotNull UUID questionId, @Size(max = AnswerCode.MAX) String choice) {}
    record AnswersRequest(@Size(max = Practice.MAX_QUESTIONS) List<@NotNull @Valid ChoiceRequest> answers) {
        List<Choice> choices() { return answers == null ? List.of() : answers.stream().map(a -> new Choice(a.questionId(), a.choice())).toList(); }
    }
    record AskRequest(@NotBlank @Size(max = 500) String message) {}
    record ReportRequest(@NotBlank @Size(max = 500) String reason) {}
    record AgainRequest(@NotNull Again type) {}

    private final Practice practice;

    PracticeController(Practice practice) { this.practice = practice; }

    /** 202: the questions may still be on their way (GENERATING); the page asks again until they are there. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    View create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest r) {
        Integer minutes = r.mode() == Mode.MOCK_EXAM ? Objects.requireNonNullElse(r.minutes(), Math.max(5, 2 * r.questionCount())) : null;
        return practice.view(caller(jwt), practice.create(caller(jwt), r.mode(), r.subjectCode(), r.levelCode(), r.grade(),
                new Config(r.questionCount(), r.topicIds() == null ? List.of() : r.topicIds().stream().distinct().toList(), r.difficulty(), minutes)));
    }

    @GetMapping
    List<Session> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String subject, @RequestParam(required = false) String level,
                       @RequestParam(required = false) Integer grade) {
        return practice.list(caller(jwt), subject, level, grade);
    }

    @GetMapping("/progress")
    Progress progress(@AuthenticationPrincipal Jwt jwt, @RequestParam String subject, @RequestParam String level, @RequestParam(required = false) Integer grade) {
        return practice.progress(caller(jwt), subject, level, grade);
    }

    @GetMapping("/{id}")
    View get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return practice.view(caller(jwt), id); }

    @PostMapping("/{id}/questions/{questionId}/answer")
    View answer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID questionId, @Valid @RequestBody AnswerRequest r) {
        return practice.answer(caller(jwt), id, questionId, r.choice());
    }

    @PutMapping("/{id}/answers")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AnswersRequest r) { practice.save(caller(jwt), id, r.choices()); }

    @PostMapping("/{id}/finish")
    View finish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody(required = false) AnswersRequest r) {
        return practice.finish(caller(jwt), id, r == null ? List.of() : r.choices());
    }

    @PostMapping("/{id}/questions/{questionId}/ask")
    Turn ask(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID questionId, @Valid @RequestBody AskRequest r) {
        return practice.ask(caller(jwt), id, questionId, r.message().strip());
    }

    @PostMapping("/{id}/questions/{questionId}/report")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void report(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID questionId, @Valid @RequestBody ReportRequest r) {
        practice.report(caller(jwt), id, questionId, r.reason().strip());
    }

    @PostMapping("/{id}/again")
    @ResponseStatus(HttpStatus.ACCEPTED)
    View again(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AgainRequest r) {
        return practice.view(caller(jwt), practice.again(caller(jwt), id, r.type()));
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
