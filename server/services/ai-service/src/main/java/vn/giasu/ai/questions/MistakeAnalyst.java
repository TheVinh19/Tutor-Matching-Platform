package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import vn.giasu.common.web.ApiException;

/** Says what may have gone wrong in one answer. Only the learner's own work shows what they did: without it every cause is a guess and is called one. */
@Component
class MistakeAnalyst {
    /** correct: the right answer in words, options and all; explanation: only while the learner may see it. */
    record Item(@NotBlank @Size(max = 32) String type, @NotBlank @Size(max = 4000) String content, @Size(max = 8000) String passage,
                @NotNull @Size(max = 10) List<@NotNull @Size(max = 1000) String> options, @Size(max = 4000) String correct, @Size(max = 4000) String explanation) {}
    /** answer: in words, never a letter; empty when the question was left out. working: what the learner wrote down on the way. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "LEARNER") String role, @NotBlank @Size(max = 32) String subject,
                   @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade, @NotNull @Valid Item question, @Size(max = 4000) String answer,
                   @Size(max = 4000) String working, @Size(max = 500) String message) {}
    /** observed: seen in the work. possible: guesses. ask: what to ask the learner for. */
    record Analysis(List<String> observed, List<String> possible, String ask, List<String> steps, List<String> review, String provider, String model, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, Item question, String answer, String working) {}
    private record Answer(String refusal, List<String> observed, List<String> possible, String ask, List<String> steps, List<String> review) implements AiAnswer {}

    private static final String OUTPUT = """
            Trả về JSON theo schema, mỗi mục một câu ngắn, công thức viết bằng LaTeX giữa hai dấu $, gọi phương án bằng nội dung, không bằng chữ cái hay vị trí:
            - observed: lỗi nhìn thấy trong phần bài làm "working". Không có "working" thì để trống.
            - possible: nguyên nhân có thể dẫn tới câu trả lời này, tối đa 3.
            - ask: một câu hỏi để học sinh viết thêm bài làm. Để trống khi "working" đã đủ.
            - steps: các bước làm đúng, tối đa 6.
            - review: kiến thức nên ôn, tối đa 3.
            - refusal: "NONE" khi trả lời được. "OUT_OF_SCOPE" khi câu hỏi thêm không liên quan tới câu này, khi đó các mục khác để trống.
            """;
    private static final Duration ONE_CALL = Duration.ofSeconds(60);
    private static final int MOST = 6, LENGTH = 1000;
    private static final String ASK = "Bạn viết lại các bước đã làm để mình tìm đúng chỗ sai nhé.";

    private final AiService ai;
    private final JsonMapper json;

    MistakeAnalyst(AiService ai, JsonMapper json) {
        this.ai = ai;
        this.json = json;
    }

    Analysis analyse(Request r) {
        boolean worked = r.working() != null && !r.working().isBlank();
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.EXPLAIN, AiStep.MISTAKE_ANALYSE, 1);
        String task = "Bạn giúp học sinh tìm lỗi trong một câu " + QuestionWriter.course(r.subject(), r.level(), r.grade()) + " đã trả lời chưa đúng. Dữ liệu có câu hỏi, đáp án đúng "
                + "(correct), câu trả lời của học sinh (answer, trống là bỏ qua) và phần bài làm (working) nếu có. Không khẳng định học sinh đã làm gì khi bài làm không cho thấy điều đó.";
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        for (String list : List.of("observed", "possible")) fields.put(list, AiSchema.listOf(AiSchema.TEXT));
        fields.put("ask", AiSchema.TEXT);
        for (String list : List.of("steps", "review")) fields.put(list, AiSchema.listOf(AiSchema.TEXT));
        Answer a = ai.answer(work, new Ask(task, OUTPUT, new Data(r.subject(), r.level(), r.grade(), r.question(), r.answer(), worked ? r.working() : null), r.message(), AiSchema.answer(fields)),
                ONE_CALL, text -> AiAnswer.read(json, text, Answer.class, x -> !lines(x.steps()).isEmpty() && !(lines(x.observed()).isEmpty() && lines(x.possible()).isEmpty())));
        ai.finish(work, !a.refused());
        if (a.refused()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Mình chỉ trả lời câu hỏi về câu này.");
        List<String> observed = lines(a.observed()), possible = new ArrayList<>(lines(a.possible()));
        if (!worked) possible.addAll(0, observed);
        String ask = QuestionCheck.prose(a.ask(), LENGTH);
        return new Analysis(worked ? observed : List.of(), possible, ask == null && !worked ? ASK : ask, lines(a.steps()), lines(a.review()), work.provider(), work.model(), work.simulated());
    }

    private static List<String> lines(List<String> given) {
        return given == null ? List.of() : given.stream().map(s -> QuestionCheck.prose(s, LENGTH)).filter(Objects::nonNull).limit(MOST).toList();
    }
}
