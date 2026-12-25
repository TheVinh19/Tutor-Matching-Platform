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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
import vn.giasu.ai.questions.Batches.Call;
import vn.giasu.ai.questions.QuestionCheck.Raw;
import vn.giasu.common.web.ApiException;

/** Writes the questions of an exam. What is still missing after the second round is reported. */
@Component
public class QuestionWriter {
    /** code: made for one request; our ids never go out. */
    record Topic(@NotBlank @Size(max = 10) String code, @NotBlank @Size(max = 200) String name, Integer grade) {}
    record Cell(@NotBlank String topic, @Min(1) @Max(3) int difficulty, @Min(1) @Max(50) int count) {}
    /** cells: how many questions of each topic and difficulty; the caller has worked it out. message: the tutor's own words. */
    record Spec(@NotBlank @Size(max = 32) String subject, @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade,
                @NotEmpty @Size(max = 20) List<@NotNull @Valid Topic> topics, @NotEmpty @Size(max = 60) List<@NotNull @Valid Cell> cells,
                @Size(max = 1000) String message) {}
    /** avoid: questions that must not come again. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "TUTOR") String role, @NotNull @Valid Spec spec,
                   @Size(max = 200) List<@NotNull String> avoid) {}
    record Question(String content, List<String> options, String correct, String explanation, String topic, int difficulty) {}
    /** simulated: written by the mock provider. */
    record Written(List<Question> items, List<Cell> missing, String provider, String model, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, List<Topic> topics, List<Cell> questions, List<String> avoid) {}
    private record Answer(String refusal, List<Raw> questions) implements AiAnswer {}

    private static final int AVOID_LENGTH = 200;

    private static final Map<String, String> SUBJECTS = Map.of("TOAN", "Toán", "VAN", "Ngữ văn", "ANH", "Tiếng Anh", "LY", "Vật lí", "HOA", "Hóa học",
            "SINH", "Sinh học", "SU", "Lịch sử", "DIA", "Địa lí");
    private static final Map<String, String> LEVELS = Map.of("TIEU_HOC", "tiểu học", "THCS", "trung học cơ sở", "THPT", "trung học phổ thông",
            "LUYEN_THI", "ôn thi tốt nghiệp trung học phổ thông");

    private static final List<Field> FIELDS = List.of(Field.values());
    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - questions: đúng số câu của từng cặp chủ đề và độ khó ghi trong "questions" của dữ liệu, không thêm, không bớt.
            """ + Field.rules(FIELDS) + """
            - Không lặp lại câu trong "avoid", kể cả khi chỉ đổi cách diễn đạt.
            - refusal: "NONE" khi soạn được. "OUT_OF_SCOPE" khi yêu cầu không phải là soạn câu hỏi của môn học này, khi đó questions để trống.
            """;

    private final AiService ai;
    private final JsonMapper json;
    private final Batches batches;

    QuestionWriter(AiService ai, JsonMapper json, Batches batches) {
        this.ai = ai;
        this.json = json;
        this.batches = batches;
    }

    Written write(Request r) {
        Spec spec = r.spec();
        Set<String> codes = spec.topics().stream().map(Topic::code).collect(Collectors.toSet());
        for (Cell c : spec.cells()) {
            if (!codes.contains(c.topic())) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TOPIC", "Không có chủ đề " + c.topic());
        }
        List<String> avoid = r.avoid() == null ? List.of() : r.avoid();
        QuestionCheck found = new QuestionCheck(spec.cells(), avoid);
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.GENERATE, AiStep.QUESTION_GENERATE, spec.cells().stream().mapToInt(Cell::count).sum());
        try {
            var run = batches.run(size -> {
                List<String> taken = shortened(Stream.concat(avoid.stream(), found.items().stream().map(Question::content)));
                return split(found.missing(), size).stream()
                        .map(cells -> new Call<>(wait -> ask(work, spec, cells, taken, wait), a -> a.questions().forEach(found::add))).toList();
            });
            if (found.items().isEmpty()) throw run.failure("Yêu cầu không phải là soạn câu hỏi cho môn học này.");
            return new Written(found.items(), found.missing(), work.provider(), work.model(), work.simulated());
        } finally {
            ai.finish(work, !found.items().isEmpty());
        }
    }

    private Answer ask(Work work, Spec spec, List<Cell> cells, List<String> taken, Duration wait) {
        Set<String> used = cells.stream().map(Cell::topic).collect(Collectors.toSet());
        List<Topic> topics = spec.topics().stream().filter(t -> used.contains(t.code())).toList();
        String task = "Bạn soạn câu hỏi trắc nghiệm " + course(spec.subject(), spec.level(), spec.grade())
                + ", theo chương trình giáo dục phổ thông 2018 của Việt Nam. Người dùng là gia sư đang soạn đề cho học sinh.";
        Map<String, Object> schema = AiSchema.answer(Map.of("questions", AiSchema.listOf(AiSchema.object(Field.schemas(FIELDS, topics.stream().map(Topic::code).toList())))));
        return ai.call(work, new Ask(task, OUTPUT, new Data(spec.subject(), spec.level(), spec.grade(), topics, cells, taken), spec.message(), schema), wait,
                text -> AiAnswer.read(json, text, Answer.class, a -> a.questions() != null));
    }

    /** For a prompt: "môn Toán, cấp trung học cơ sở, lớp 9". */
    public static String course(String subject, String level, Integer grade) {
        return "môn " + SUBJECTS.getOrDefault(subject, subject) + ", cấp " + LEVELS.getOrDefault(level, level) + (grade == null ? "" : ", lớp " + grade);
    }

    /** Questions that must not come again, just long enough to be recognised. */
    static List<String> shortened(Stream<String> contents) { return contents.map(s -> s.length() > AVOID_LENGTH ? s.substring(0, AVOID_LENGTH) + "…" : s).toList(); }

    /** Fills batches cell by cell, so questions of one topic stay together where they can. */
    static List<List<Cell>> split(List<Cell> cells, int size) {
        List<List<Cell>> batches = new ArrayList<>();
        int room = 0;
        for (Cell c : cells) {
            for (int rest = c.count(); rest > 0; ) {
                if (room == 0) {
                    batches.add(new ArrayList<>());
                    room = size;
                }
                int n = Math.min(rest, room);
                batches.getLast().add(new Cell(c.topic(), c.difficulty(), n));
                rest -= n;
                room -= n;
            }
        }
        return batches;
    }
}
