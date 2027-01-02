package vn.giasu.assessment.mistakes;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.mistakes.Answers.Ref;
import vn.giasu.assessment.mistakes.Answers.Source;
import vn.giasu.assessment.mistakes.Mastery.Status;
import vn.giasu.assessment.mistakes.MistakeAi.AnalyseOrder;
import vn.giasu.assessment.mistakes.MistakeAi.From;
import vn.giasu.assessment.mistakes.MistakeAi.SimilarOrder;
import vn.giasu.assessment.mistakes.Mistakes.Detail;
import vn.giasu.assessment.mistakes.Mistakes.Filter;
import vn.giasu.assessment.mistakes.Mistakes.Page;
import vn.giasu.assessment.mistakes.Mistakes.SimilarFor;
import vn.giasu.assessment.mistakes.Mistakes.Started;
import vn.giasu.assessment.mistakes.Mistakes.TopicMistakes;
import vn.giasu.assessment.mistakes.ReviewJob.Reminders;
import vn.giasu.assessment.practice.Practice;

/** The notebook of mistakes of the signed-in learner. Nobody else reads it. */
@RestController
@RequestMapping("/api/v1/assessments/mistakes")
@PreAuthorize("hasRole('LEARNER')")
class MistakeController {
    record NoteRequest(@NotNull @Size(max = 2000) String note) {}
    record PracticeRequest(@NotEmpty @Size(max = Practice.MAX_QUESTIONS) List<@NotNull @Size(max = 64) String> keys) {}
    record RemindRequest(@NotNull Boolean enabled) {}

    /** working: what the learner wrote on the way to the answer. */
    record AnalyseRequest(@NotNull UUID clientRequestId, @NotNull @Valid Ref occurrence, @Size(max = 4000) String working, @Size(max = 500) String message) {}
    record SimilarRequest(@NotNull UUID clientRequestId, @NotNull @Valid Ref occurrence, @NotNull From from) {}

    private final Mistakes mistakes;
    private final MistakeAi ai;
    private final ReviewJob review;

    MistakeController(Mistakes mistakes, MistakeAi ai, ReviewJob review) {
        this.ai = ai;
        this.mistakes = mistakes;
        this.review = review;
    }

    @GetMapping
    Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String subject, @RequestParam(required = false) UUID topicId, @RequestParam(required = false) Source source,
              @RequestParam(required = false) Status status, @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
              @RequestParam(defaultValue = "false") boolean due, @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return mistakes.list(caller(jwt), new Filter(subject, topicId, source, status, from, to, due), page);
    }

    @GetMapping("/summary")
    List<TopicMistakes> summary(@AuthenticationPrincipal Jwt jwt) { return mistakes.summary(caller(jwt)); }

    @GetMapping("/reminders")
    Reminders reminders(@AuthenticationPrincipal Jwt jwt) { return review.reminders(caller(jwt)); }

    @PutMapping("/reminders")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remind(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RemindRequest r) { review.remind(caller(jwt), r.enabled()); }

    @GetMapping("/{key}")
    Detail detail(@AuthenticationPrincipal Jwt jwt, @PathVariable String key) { return mistakes.detail(caller(jwt), key); }

    @PutMapping("/{key}/note")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void note(@AuthenticationPrincipal Jwt jwt, @PathVariable String key, @Valid @RequestBody NoteRequest r) { mistakes.note(caller(jwt), key, r.note().strip()); }

    /** The learner has written an essay again and thinks it went well. */
    @PostMapping("/{key}/self-check")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void selfCheck(@AuthenticationPrincipal Jwt jwt, @PathVariable String key) { mistakes.selfCheck(caller(jwt), key); }

    @PostMapping("/practice")
    Started practise(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PracticeRequest r) { return mistakes.practise(caller(jwt), r.keys().stream().distinct().toList()); }

    /** AI works on it after this; the page reads the mistake again until the analysis is there. */
    @PostMapping("/{key}/analyse")
    MistakeAi.Started analyse(@AuthenticationPrincipal Jwt jwt, @PathVariable String key, @Valid @RequestBody AnalyseRequest r) {
        return ai.analyse(caller(jwt), new AnalyseOrder(key, r.occurrence(), written(r.working()), written(r.message())), r.clientRequestId());
    }

    /** A practice session, which is made while the learner waits on its page. */
    @PostMapping("/{key}/similar")
    Started similar(@AuthenticationPrincipal Jwt jwt, @PathVariable String key, @Valid @RequestBody SimilarRequest r) {
        return ai.similar(caller(jwt), new SimilarOrder(key, r.occurrence(), r.from()), r.clientRequestId());
    }

    @GetMapping("/similar/{sessionId}")
    SimilarFor similarFor(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) { return mistakes.similarFor(caller(jwt), sessionId); }

    private static String written(String text) { return text == null || text.isBlank() ? null : text.strip(); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
