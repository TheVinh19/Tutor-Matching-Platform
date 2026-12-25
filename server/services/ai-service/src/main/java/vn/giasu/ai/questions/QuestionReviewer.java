package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.control.AiAnswer;
import vn.giasu.ai.control.AiFeature;
import vn.giasu.ai.control.AiSchema;
import vn.giasu.ai.control.AiService;
import vn.giasu.ai.control.AiService.Ask;
import vn.giasu.ai.control.AiService.Work;
import vn.giasu.ai.control.AiStep;
import vn.giasu.ai.questions.Batches.Call;
import vn.giasu.ai.questions.QuestionEditor.Shown;
import vn.giasu.ai.questions.QuestionEditor.Target;
import vn.giasu.ai.questions.QuestionWriter.Topic;

/** Looks for mistakes in the questions of an exam. It only remarks on them; a change is a request of its own. */
@Component
class QuestionReviewer {
    /** instruction: what to look at in particular. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "TUTOR") String role, @NotBlank @Size(max = 32) String subject,
                   @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade, @NotNull @Size(max = 120) List<@NotNull @Valid Topic> topics,
                   @Size(max = 1000) String instruction, @NotEmpty @Size(max = 50) List<@NotNull @Valid Target> questions) {}
    record Remark(String ref, String text) {}
    /** remarks: in the order of the questions. untouched: the questions nobody has looked at. */
    record Reviewed(List<Remark> remarks, List<String> untouched, String provider, String model, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, List<Topic> topics, List<Shown> questions) {}
    private record Answer(String refusal, List<Remark> remarks) implements AiAnswer {}

    private static final int MAX_REMARK = 500;
    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - remarks: mỗi lỗi một mục. ref là mã của câu; text nêu lỗi và cách sửa trong một hoặc hai câu, công thức viết bằng LaTeX giữa hai dấu $. \
            Câu không có lỗi thì không nhắc tới; không có lỗi nào thì để trống.
            - refusal: "NONE" khi rà soát được. "OUT_OF_SCOPE" khi yêu cầu không phải là rà soát câu hỏi của môn học này, khi đó remarks để trống.
            """;

    private final AiService ai;
    private final JsonMapper json;
    private final Batches batches;

    QuestionReviewer(AiService ai, JsonMapper json, Batches batches) {
        this.ai = ai;
        this.json = json;
        this.batches = batches;
    }

    Reviewed review(Request r) {
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.REVIEW, AiStep.QUESTION_REVIEW, r.questions().size());
        Map<String, List<Remark>> found = new HashMap<>(); // by question; an empty list: looked at, nothing to say
        try {
            var run = batches.run(size -> Batches.split(r.questions().stream().filter(q -> !found.containsKey(q.ref())).toList(), size).stream()
                    .map(batch -> new Call<>(wait -> ask(work, r, batch, wait), a -> batch.forEach(q -> found.put(q.ref(), about(q, a.remarks()))))).toList());
            if (found.isEmpty()) throw run.failure("Yêu cầu không phải là rà soát câu hỏi của môn học này.");
            return new Reviewed(r.questions().stream().flatMap(q -> found.getOrDefault(q.ref(), List.of()).stream()).toList(),
                    r.questions().stream().map(Target::ref).filter(ref -> !found.containsKey(ref)).toList(), work.provider(), work.model(), work.simulated());
        } finally {
            ai.finish(work, !found.isEmpty());
        }
    }

    private Answer ask(Work work, Request r, List<Target> batch, Duration wait) {
        String task = "Bạn rà soát câu hỏi trắc nghiệm " + QuestionWriter.course(r.subject(), r.level(), r.grade())
                + ", theo chương trình giáo dục phổ thông 2018 của Việt Nam, cho gia sư đang soạn đề. Tự giải từng câu trong dữ liệu rồi so với đáp án đang chọn. "
                + "Tìm: đáp án sai, nhiều hơn một phương án đúng, lời giải sai hoặc không khớp đáp án, đề thiếu dữ kiện hay khó hiểu, chủ đề hoặc độ khó gắn không đúng. "
                + "Bạn chỉ nhận xét, không viết lại câu.";
        Map<String, Map<String, Object>> remark = AiSchema.fields();
        remark.put("ref", AiSchema.oneOf(batch.stream().map(Target::ref).toList()));
        remark.put("text", AiSchema.TEXT);
        return ai.call(work, new Ask(task, OUTPUT, new Data(r.subject(), r.level(), r.grade(), r.topics(), batch.stream().map(Target::shown).toList()), r.instruction(),
                AiSchema.answer(Map.of("remarks", AiSchema.listOf(AiSchema.object(remark))))), wait,
                text -> AiAnswer.read(json, text, Answer.class, a -> a.remarks() != null));
    }

    private static List<Remark> about(Target q, List<Remark> remarks) {
        return remarks.stream().filter(m -> m != null && q.ref().equals(m.ref()) && QuestionCheck.text(m.text()) != null).map(m -> QuestionCheck.text(m.text()))
                .map(text -> new Remark(q.ref(), text.length() > MAX_REMARK ? text.substring(0, MAX_REMARK) : text)).toList();
    }
}
