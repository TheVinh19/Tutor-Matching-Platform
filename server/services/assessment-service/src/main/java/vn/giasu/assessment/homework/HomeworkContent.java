package vn.giasu.assessment.homework;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.library.Library;

/** Homework as the tutor writes it, in the library or for one class. solution, solutionFiles, correct and explanation are kept from the learner until they are released. */
public record HomeworkContent(@Size(max = 8000) String instructions, @NotNull AnswerMode mode, @NotNull Grading grading,
                              @DecimalMin("1") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal maxPoints, @Size(max = 50) List<@Valid @NotNull Question> questions,
                              @Size(max = 20) List<@Valid @NotNull FileRef> files, @Size(max = 20) List<@Valid @NotNull Reference> references, @Size(max = 8000) String solution,
                              @Size(max = 10) List<@Valid @NotNull FileRef> solutionFiles) {
    public enum AnswerMode { TEXT, FILE, BOTH, CONFIRM }

    /** COMMENT: no points anywhere. */
    public enum Grading { OVERALL, PER_QUESTION, COMMENT }

    /** Either a file or a link. */
    public record Reference(@NotBlank @Size(max = 160) String title, UUID fileId, @Size(max = 2000) @Pattern(regexp = Library.LINK) String url) {}

    /** correct: the letter of the right option. bankId: the text comes from that question of the bank, whatever the browser sent. */
    public record Question(@NotNull UUID id, @NotNull @Pattern(regexp = "OPEN|MULTIPLE_CHOICE") String type, @Size(max = 4000) String content,
                           @Size(max = 6) List<@NotBlank @Size(max = 2000) String> options, @Pattern(regexp = "[A-F]") String correct, @Size(max = 4000) String explanation,
                           @DecimalMin("0.01") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal points, UUID bankId) {
        public Question {
            content = content == null ? "" : content.strip();
            options = options == null ? List.of() : options;
            explanation = explanation == null ? "" : explanation.strip();
        }

        boolean choice() { return "MULTIPLE_CHOICE".equals(type); }

        /** What the learner may choose. */
        boolean offers(String letter) { return letter != null && letter.length() == 1 && letter.charAt(0) >= 'A' && letter.charAt(0) < 'A' + options.size(); }
    }

    public HomeworkContent {
        instructions = instructions == null ? "" : instructions.strip();
        questions = questions == null ? List.of() : questions;
        files = files == null ? List.of() : files;
        references = references == null ? List.of() : references;
        solution = solution == null ? "" : solution.strip();
        solutionFiles = solutionFiles == null ? List.of() : solutionFiles;
    }

    List<FileRef> referenceFiles() { return references.stream().filter(r -> r.fileId() != null).map(r -> new FileRef(r.fileId(), null)).toList(); }

    /** Each once. */
    List<FileRef> allFiles() {
        return Stream.of(files, referenceFiles(), solutionFiles).flatMap(List::stream).map(FileRef::fileId).distinct().map(f -> new FileRef(f, null)).toList();
    }

    /** The server can mark all of it. */
    boolean marksItself() { return grading == Grading.PER_QUESTION && questions.stream().allMatch(Question::choice); }

    Question question(UUID id) { return questions.stream().filter(q -> q.id().equals(id)).findFirst().orElse(null); }

    HomeworkContent with(List<Question> others, BigDecimal max) { return new HomeworkContent(instructions, mode, grading, max, others, files, references, solution, solutionFiles); }
}
