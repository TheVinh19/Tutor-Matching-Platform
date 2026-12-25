package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.control.AiAnswer;
import vn.giasu.ai.control.AiFeature;
import vn.giasu.ai.control.AiSchema;
import vn.giasu.ai.control.AiService;
import vn.giasu.ai.control.AiService.Ask;
import vn.giasu.ai.control.AiService.Work;
import vn.giasu.ai.control.AiStep;
import vn.giasu.ai.questions.QuestionEditor.Shown;
import vn.giasu.ai.questions.QuestionEditor.Target;
import vn.giasu.common.web.ApiException;

/** Explains one question that has been answered, or answers a follow-up about it. Nothing else can be asked here. */
@Component
class QuestionExplainer {
    record Turn(@NotBlank @Size(max = 500) String question, @NotBlank @Size(max = 3000) String answer) {}
    /**
     * learnerId: whose answer it is, when somebody else asks. chosen: the letter chosen, empty when the question was left out.
     * message: a follow-up; without one the answer itself is explained. history: earlier follow-ups, the oldest first.
     */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "LEARNER|TUTOR") String role, UUID learnerId,
                   @NotBlank @Size(max = 32) String subject, @NotBlank @Size(max = 32) String level, Integer grade, @NotNull @Valid Target question,
                   @Pattern(regexp = "[ABCD]") String chosen, @Size(max = 6) List<@NotNull @Valid Turn> history, @Size(max = 500) String message) {}
    record Explained(String text, String provider, String model, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, Shown question, Integer chosen, List<Turn> history) {}
    private record Answer(String refusal, String text) implements AiAnswer {}

    private static final int MAX_TEXT = 3000;
    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - text: tối đa 150 từ, nói với học sinh, công thức viết bằng LaTeX giữa hai dấu $. Gọi phương án bằng nội dung, không bằng chữ cái hay vị trí.
            - refusal: "NONE" khi trả lời được. "OUT_OF_SCOPE" khi câu hỏi không liên quan tới câu này hay kiến thức cần để giải nó, khi đó text để trống.
            """;
    /** The browser waits for this, and nginx gives up after 60 seconds: two calls must fit. */
    private static final Duration ONE_CALL = Duration.ofSeconds(25);

    private final AiService ai;
    private final JsonMapper json;

    QuestionExplainer(AiService ai, JsonMapper json) {
        this.ai = ai;
        this.json = json;
    }

    Explained explain(Request r) {
        boolean asked = r.message() != null && !r.message().isBlank();
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.EXPLAIN, asked ? AiStep.PRACTICE_ASK : AiStep.EXPLAIN, 1, r.learnerId());
        String task = "Bạn giảng một câu trắc nghiệm " + QuestionWriter.course(r.subject(), r.level(), r.grade()) + " mà học sinh đã trả lời. Dữ liệu có đáp án đúng "
                + "(correct), phương án đã chọn (chosen, trống là bỏ qua) và lời giải. " + (asked ? "Trả lời câu hỏi thêm của học sinh về câu này."
                : "Giải thích vì sao phương án đã chọn chưa đúng, chỗ dễ nhầm và cách làm đúng. Nếu chọn đúng thì giảng lại cách làm.")
                + " Nếu lời giải có sẵn sai thì nói rõ chỗ sai, không bịa lý do cho nó.";
        Shown q = r.question().shown();
        Answer a = ai.answer(work, new Ask(task, OUTPUT, new Data(r.subject(), r.level(), r.grade(), q, r.chosen() == null ? null : "ABCD".indexOf(r.chosen()),
                r.history() == null ? List.of() : r.history()), r.message(), AiSchema.answer(Map.of("text", AiSchema.TEXT))), ONE_CALL,
                text -> AiAnswer.read(json, text, Answer.class, x -> QuestionCheck.text(x.text()) != null));
        ai.finish(work, !a.refused());
        if (a.refused()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Mình chỉ trả lời câu hỏi về câu này.");
        return new Explained(QuestionCheck.prose(a.text(), MAX_TEXT), work.provider(), work.model(), work.simulated());
    }
}
