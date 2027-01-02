package vn.giasu.assessment.exams;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.exams.ScoreReviews.Asked;
import vn.giasu.assessment.exams.ScoreReviews.Decision;
import vn.giasu.assessment.exams.ScoreReviews.Review;
import vn.giasu.assessment.exams.ScoreReviews.Status;

/** Requests to look at a score again. Those of somebody else look the same as none. */
@RestController
class ScoreReviewController {
    record AskRequest(@NotBlank @Size(max = 1000) String reason) {}
    /** version: gradeVersion of the question the tutor has before them. */
    record DecideRequest(@NotNull Integer version, @NotNull Decision decision, @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal points, @Size(max = 26) Map<String, Double> criteria,
                         @NotBlank @Size(max = 1000) String answer) {}

    private final ScoreReviews reviews;
    private final Attempts attempts;

    ScoreReviewController(ScoreReviews reviews, Attempts attempts) {
        this.reviews = reviews;
        this.attempts = attempts;
    }

    @PostMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/review")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    Review ask(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @PathVariable int position, @Valid @RequestBody AskRequest r) {
        attempts.require(id, attemptId, caller(jwt));
        return reviews.ask(id, attemptId, position, caller(jwt), r.reason());
    }

    @GetMapping("/api/v1/assessments/score-reviews")
    @PreAuthorize("hasRole('TUTOR')")
    List<Asked> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Status status) { return reviews.ofTutor(caller(jwt), status); }

    @PutMapping("/api/v1/assessments/score-reviews/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    Review decide(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DecideRequest r) {
        return reviews.decide(id, caller(jwt), r.version(), r.decision(), r.points() == null ? null : r.points().doubleValue(), r.criteria(), r.answer());
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
