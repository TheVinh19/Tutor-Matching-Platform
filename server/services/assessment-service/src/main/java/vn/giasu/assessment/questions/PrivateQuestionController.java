package vn.giasu.assessment.questions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.library.Shelf;
import vn.giasu.assessment.library.Shelf.Filter;
import vn.giasu.assessment.library.Shelf.Place;
import vn.giasu.assessment.questions.PrivateQuestions.Decision;
import vn.giasu.assessment.questions.PrivateQuestions.Given;
import vn.giasu.assessment.questions.PrivateQuestions.Kept;
import vn.giasu.assessment.questions.PrivateQuestions.Mine;
import vn.giasu.assessment.questions.PrivateQuestions.MinePage;
import vn.giasu.assessment.questions.PrivateQuestions.Text;
import vn.giasu.assessment.questions.PrivateQuestions.Version;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.common.web.ApiException;

/** A tutor's own questions: usable right away, but only in that tutor's exams. They never enter the shared bank from here, and a shared one is not found here. */
@RestController
@RequestMapping("/api/v1/assessments/questions")
@PreAuthorize("hasRole('TUTOR')")
class PrivateQuestionController {
    private static final String CODE = "[A-Z0-9_]{2,32}";

    /** options, correct: the short form of body for a question with four plain options. */
    record NewQuestion(@NotBlank @Pattern(regexp = CODE) String subjectCode, @NotBlank @Pattern(regexp = CODE) String levelCode, @NotNull UUID topicId, @NotNull @Min(1) @Max(3) Integer difficulty,
                       QuestionType type, @NotBlank @Size(max = 4000) String content, QuestionBody body, @Size(min = 4, max = 4) List<@NotBlank @Size(max = 1000) String> options,
                       @Pattern(regexp = "[ABCD]") String correct, @Size(max = 4000) String explanation, @Size(max = 300) String source, @Size(max = 20_000) String passage, Format passageFormat,
                       @Pattern(regexp = Shelf.PLACE) String folderId, @Size(max = 10) List<@NotNull @Size(max = 30) String> tags) {}
    /** What is left out stays. version: the one the tutor changed; not needed to put the question somewhere else. type only together with body. */
    record QuestionPatch(Integer version, UUID topicId, @Min(1) @Max(3) Integer difficulty, QuestionType type, @Size(max = 4000) String content, QuestionBody body, @Size(max = 4000) String explanation,
                         @Size(max = 300) String source, @Size(max = 20_000) String passage, Format passageFormat, @Pattern(regexp = Shelf.PLACE) String folderId,
                         @Size(max = 10) List<@NotNull @Size(max = 30) String> tags, Boolean starred) {
        boolean changesText() { return Stream.of(topicId, difficulty, content, body, explanation, source, passage).anyMatch(Objects::nonNull); }
    }
    record FromDraft(@NotNull UUID draftId, @NotNull @Size(min = 1, max = 50) List<@NotNull UUID> questionIds, Map<UUID, Decision> decisions, @Pattern(regexp = Shelf.PLACE) String folderId,
                     @Size(max = 10) List<@NotNull @Size(max = 30) String> tags) {}
    record RestoreRequest(@NotNull Integer version) {}

    private final PrivateQuestions questions;
    private final Topics topics;

    PrivateQuestionController(PrivateQuestions questions, Topics topics) {
        this.questions = questions;
        this.topics = topics;
    }

    @GetMapping("/mine")
    MinePage list(@AuthenticationPrincipal Jwt jwt, @Valid Filter filter, @RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return questions.list(caller(jwt), filter, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Mine create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody NewQuestion r) {
        topics.require(r.topicId(), r.subjectCode(), r.levelCode());
        QuestionType type = r.type() == null ? QuestionType.MULTIPLE_CHOICE : r.type();
        QuestionBody body = r.body() != null ? r.body() : r.options() == null ? QuestionBody.EMPTY : QuestionBody.plain(r.options().stream().map(String::strip).toList(), r.correct());
        return questions.create(caller(jwt), r.subjectCode(), r.levelCode(), new Text(type, r.topicId(), r.difficulty(), r.content().strip(), body.at(null).checked(type), or(r.explanation(), "").strip(),
                or(r.source(), "").strip(), or(r.passage(), "").strip(), or(r.passageFormat(), Format.PLAIN)), new Place(r.folderId(), r.tags(), null));
    }

    @PatchMapping("/{id}")
    Mine update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody QuestionPatch r) {
        UUID tutor = caller(jwt);
        if (!r.changesText()) return questions.place(id, tutor, new Place(r.folderId(), r.tags(), r.starred()));
        if (r.version() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Cần số bản của câu đang sửa");
        Mine now = questions.get(id, tutor);
        if (r.topicId() != null && !r.topicId().equals(now.topicId())) topics.require(r.topicId(), now.subjectCode(), now.levelCode()); // the present one may be hidden by now, and may stay
        QuestionType type = r.type() == null || r.body() == null ? now.type() : r.type();
        questions.edit(id, tutor, r.version(), new Text(type, or(r.topicId(), now.topicId()), or(r.difficulty(), now.difficulty()), or(r.content(), now.content()),
                r.body() == null ? now.body() : r.body().at(now.body().paper()).checked(type), or(r.explanation(), now.explanation()), or(r.source(), now.source()), or(r.passage(), now.passage()),
                or(r.passageFormat(), now.passageFormat())));
        return questions.place(id, tutor, new Place(r.folderId(), r.tags(), r.starred()));
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    Mine copy(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return questions.copy(id, caller(jwt)); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void trash(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { questions.trash(id, caller(jwt)); }

    @PostMapping("/{id}/restore")
    Mine restore(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return questions.takeBack(id, caller(jwt)); }

    @PostMapping("/{id}/purge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void purge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { questions.purge(id, caller(jwt)); }

    @GetMapping("/{id}/versions")
    List<Version> versions(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return questions.versions(id, caller(jwt)); }

    @PostMapping("/{id}/versions/{no}/restore")
    Mine restoreVersion(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RestoreRequest r) { return questions.restore(id, caller(jwt), r.version(), no); }

    @GetMapping("/{id}/uses")
    List<Given> uses(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return questions.uses(id, caller(jwt)); }

    @PostMapping("/from-draft")
    Kept fromDraft(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FromDraft r) {
        return questions.fromDraft(caller(jwt), r.draftId(), r.questionIds(), new Place(r.folderId(), r.tags(), null), or(r.decisions(), Map.of()));
    }

    private static <T> T or(T given, T other) { return given == null ? other : given; }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
