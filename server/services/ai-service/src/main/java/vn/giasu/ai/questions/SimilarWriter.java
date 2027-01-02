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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
import vn.giasu.ai.questions.MistakeAnalyst.Item;
import vn.giasu.ai.questions.QuestionWriter.Answer;
import vn.giasu.ai.questions.QuestionWriter.Cell;
import vn.giasu.ai.questions.QuestionWriter.Question;
import vn.giasu.ai.questions.QuestionWriter.Spec;
import vn.giasu.ai.questions.QuestionWriter.Topic;

/** Writes questions like one a learner got wrong. Checked as practice questions are: solved again, and only what comes out the same is kept. */
@Component
class SimilarWriter {
    /** topic: its name, empty when nobody has given the question one. difficulty: of each question wanted. avoid: what the learner has practised. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "LEARNER") String role, @NotBlank @Size(max = 32) String subject,
                   @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade, @Size(max = 200) String topic, @NotNull @Valid Item question,
                   @NotEmpty @Size(max = 5) List<@NotNull @Min(1) @Max(3) Integer> difficulty, @Size(max = 30) List<@NotNull @Size(max = 500) String> avoid) {}
    /** missing: how many could not be written. None at all is no error, and takes no use. */
    record Similar(List<Question> items, int missing, String provider, String model, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, Item original, List<Topic> topics, List<Cell> questions, List<String> avoid) {}

    private static final String CODE = "t1";
    private static final Duration LIMIT = Duration.ofSeconds(120);
    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - questions: đúng số câu của từng độ khó ghi trong "questions" của dữ liệu, không thêm, không bớt.
            """ + Field.rules(QuestionWriter.FIELDS) + """
            - Mỗi câu cần cùng kiến thức và cùng chỗ dễ nhầm với "original", nhưng đổi ngữ cảnh hoặc cách hỏi, không chỉ thay số. Câu có ngữ liệu thì viết câu tự đủ dữ kiện.
            - Không lặp lại "original" và các câu trong "avoid", kể cả khi chỉ đổi cách diễn đạt.
            - refusal: luôn là "NONE".
            """;

    private final AiService ai;
    private final JsonMapper json;
    private final Batches batches;
    private final QuestionWriter writer;

    SimilarWriter(AiService ai, JsonMapper json, Batches batches, QuestionWriter writer) {
        this.ai = ai;
        this.json = json;
        this.batches = batches;
        this.writer = writer;
    }

    Similar write(Request r) {
        List<Cell> cells = r.difficulty().stream().collect(Collectors.groupingBy(d -> d, TreeMap::new, Collectors.counting())).entrySet().stream()
                .map(e -> new Cell(CODE, e.getKey(), e.getValue().intValue())).toList();
        List<Topic> topics = List.of(new Topic(CODE, r.topic() == null || r.topic().isBlank() ? "Như câu gốc" : r.topic(), r.grade()));
        List<String> avoid = r.avoid() == null ? List.of() : r.avoid();
        QuestionCheck found = new QuestionCheck(cells, Stream.concat(Stream.of(r.question().content()), avoid.stream()).toList());
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.PRACTICE, AiStep.SIMILAR_WRITE, r.difficulty().size());
        try {
            var run = batches.run(LIMIT, size -> {
                List<Cell> missing = found.missing();
                if (missing.isEmpty()) return List.of();
                List<String> taken = QuestionWriter.shortened(Stream.concat(avoid.stream(), found.items().stream().map(Question::content)));
                Spec spec = new Spec(r.subject(), r.level(), r.grade(), topics, missing, null);
                return List.of(new Call<>(wait -> writer.agreed(work, spec, wait, w -> ask(work, r.question(), spec, taken, w)), a -> a.questions().forEach(found::add)));
            });
            if (found.items().isEmpty() && !run.answered()) throw run.failure("Không viết được câu tương tự.");
            return new Similar(found.items(), r.difficulty().size() - found.items().size(), work.provider(), work.model(), work.simulated());
        } finally {
            ai.finish(work, !found.items().isEmpty());
        }
    }

    private Answer ask(Work work, Item original, Spec spec, List<String> taken, Duration wait) {
        String task = "Bạn soạn câu hỏi trắc nghiệm " + QuestionWriter.course(spec.subject(), spec.level(), spec.grade())
                + " tương tự một câu học sinh đã làm sai (original), để học sinh luyện lại một mình, nên lời giải phải đủ để tự hiểu.";
        Map<String, Object> schema = AiSchema.answer(Map.of("questions", AiSchema.listOf(AiSchema.object(Field.schemas(QuestionWriter.FIELDS, List.of(CODE))))));
        return ai.call(work, new Ask(task, OUTPUT, new Data(spec.subject(), spec.level(), spec.grade(), original, spec.topics(), spec.cells(), taken), null, schema), wait,
                text -> AiAnswer.read(json, text, Answer.class, a -> a.questions() != null));
    }
}
