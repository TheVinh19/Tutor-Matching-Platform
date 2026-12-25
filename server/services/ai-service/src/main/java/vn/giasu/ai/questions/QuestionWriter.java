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
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.control.AiFailure;
import vn.giasu.ai.control.AiFailure.Kind;
import vn.giasu.ai.control.AiFeature;
import vn.giasu.ai.control.AiService;
import vn.giasu.ai.control.AiService.Ask;
import vn.giasu.ai.control.AiService.Work;
import vn.giasu.ai.control.AiStep;
import vn.giasu.ai.questions.QuestionCheck.Raw;
import vn.giasu.common.web.ApiException;

/**
 * Writes the questions of an exam in small batches side by side, so one long or broken answer does not lose the rest. What is missing after
 * the first round, for whatever reason, is asked for once more in smaller batches; what is still missing then is reported.
 */
@Component
class QuestionWriter {
    record Topic(@NotBlank @Size(max = 10) String code, @NotBlank @Size(max = 200) String name) {}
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
    private record Answer(String refusal, List<Raw> questions) {}

    private static final int BATCH = 10;
    private static final int SMALLER_BATCH = 5;
    private static final int SIDE_BY_SIDE = 3;
    private static final Duration ONE_CALL = Duration.ofSeconds(100);
    private static final int AVOID_LENGTH = 200;

    private static final Map<String, String> SUBJECTS = Map.of("TOAN", "Toán", "VAN", "Ngữ văn", "ANH", "Tiếng Anh", "LY", "Vật lí", "HOA", "Hóa học",
            "SINH", "Sinh học", "SU", "Lịch sử", "DIA", "Địa lí");
    private static final Map<String, String> LEVELS = Map.of("TIEU_HOC", "tiểu học", "THCS", "trung học cơ sở", "THPT", "trung học phổ thông",
            "LUYEN_THI", "ôn thi tốt nghiệp trung học phổ thông");

    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - questions: đúng số câu của từng cặp chủ đề và độ khó ghi trong "questions" của dữ liệu, không thêm, không bớt.
            - content: nội dung câu hỏi. Công thức viết bằng LaTeX, đặt giữa hai dấu $.
            - options: đúng 4 phương án khác nhau, không ghi chữ cái ở đầu, không dùng kiểu "Tất cả đáp án trên".
            - correct: vị trí của phương án đúng, từ 0 đến 3. Chỉ có một phương án đúng, vị trí thay đổi giữa các câu.
            - explanation: lời giải ngắn, nêu cách làm và kết quả, không nhắc chữ cái hay vị trí của phương án.
            - topic: mã chủ đề trong dữ liệu. difficulty: 1 là dễ, 2 là trung bình, 3 là khó.
            - Không lặp lại câu trong "avoid", kể cả khi chỉ đổi cách diễn đạt.
            - refusal: "NONE" khi soạn được. "OUT_OF_SCOPE" khi yêu cầu không phải là soạn câu hỏi của môn học này, khi đó questions để trống.
            """;

    private final AiService ai;
    private final JsonMapper json;
    private final Duration limit;
    private final Duration minRound;

    /** limit: the caller gives up after 180 seconds, so what is done must be on its way before that. minRound: less is not worth another round. */
    QuestionWriter(AiService ai, JsonMapper json, @Value("${ai.generate.limit:150s}") Duration limit, @Value("${ai.generate.min-round:20s}") Duration minRound) {
        this.ai = ai;
        this.json = json;
        this.limit = limit;
        this.minRound = minRound;
    }

    Written write(Request r) {
        Spec spec = r.spec();
        Set<String> codes = spec.topics().stream().map(Topic::code).collect(Collectors.toSet());
        for (Cell c : spec.cells()) {
            if (!codes.contains(c.topic())) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TOPIC", "Không có chủ đề " + c.topic());
        }
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.GENERATE, AiStep.QUESTION_GENERATE, spec.cells().stream().mapToInt(Cell::count).sum());
        Job job = new Job(work, spec, r.avoid() == null ? List.of() : r.avoid());
        try {
            job.round(BATCH);
            // Asking again helps after a broken or short answer, not when nobody answered.
            if (job.answered && !job.refused && job.left().compareTo(minRound) >= 0) job.round(SMALLER_BATCH);
            if (job.found.items().isEmpty()) throw job.failure();
            return new Written(job.found.items(), job.found.missing(), work.provider(), work.model(), work.simulated());
        } finally {
            ai.finish(work, !job.found.items().isEmpty());
        }
    }

    private final class Job {
        final Work work;
        final Spec spec;
        final List<String> avoid;
        final QuestionCheck found;
        final long end = System.nanoTime() + limit.toNanos();
        boolean answered;
        boolean refused;
        /** What to tell the person when AI was stopped half way. */
        String off;

        Job(Work work, Spec spec, List<String> avoid) {
            this.work = work;
            this.spec = spec;
            this.avoid = avoid;
            this.found = new QuestionCheck(spec.cells(), avoid);
        }

        Duration left() { return Duration.ofNanos(end - System.nanoTime()); }

        /** Asks for everything still missing; batches not back when the time is up are given up, the others are kept. */
        void round(int size) {
            List<String> taken = Stream.concat(avoid.stream(), found.items().stream().map(Question::content))
                    .map(s -> s.length() > AVOID_LENGTH ? s.substring(0, AVOID_LENGTH) + "…" : s).toList();
            List<Callable<Answer>> calls = split(found.missing(), size).stream().map(cells -> (Callable<Answer>) () -> ask(cells, taken)).toList();
            if (calls.isEmpty()) return;
            try (var pool = Executors.newFixedThreadPool(SIDE_BY_SIDE)) {
                for (Future<Answer> f : pool.invokeAll(calls, left().toMillis(), TimeUnit.MILLISECONDS)) take(f);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void take(Future<Answer> f) throws InterruptedException {
            try {
                Answer a = f.get();
                answered = true;
                if ("OUT_OF_SCOPE".equals(a.refusal())) refused = true;
                else a.questions().forEach(found::add);
            } catch (CancellationException e) {
                // out of time: the batch stays missing
            } catch (ExecutionException e) {
                if (!(e.getCause() instanceof AiFailure failure)) throw new IllegalStateException(e.getCause());
                if (failure.kind() == Kind.OFF) off = failure.getMessage();
                answered |= failure.kind() == Kind.UNFINISHED || failure.kind() == Kind.BAD_FORMAT;
            }
        }

        private Answer ask(List<Cell> cells, List<String> taken) {
            Set<String> used = cells.stream().map(Cell::topic).collect(Collectors.toSet());
            List<Topic> topics = spec.topics().stream().filter(t -> used.contains(t.code())).toList();
            String task = "Bạn soạn câu hỏi trắc nghiệm môn " + SUBJECTS.getOrDefault(spec.subject(), spec.subject()) + ", cấp "
                    + LEVELS.getOrDefault(spec.level(), spec.level()) + (spec.grade() == null ? "" : ", lớp " + spec.grade())
                    + ", theo chương trình giáo dục phổ thông 2018 của Việt Nam. Người dùng là gia sư đang soạn đề cho học sinh.";
            Duration wait = left().compareTo(ONE_CALL) < 0 ? left() : ONE_CALL;
            return ai.call(work, new Ask(task, OUTPUT, new Data(spec.subject(), spec.level(), spec.grade(), topics, cells, taken), spec.message(),
                    schema(topics.stream().map(Topic::code).toList())), wait, this::read);
        }

        private Answer read(String text) {
            try {
                Answer a = json.readValue(text, Answer.class);
                if (a != null && ("OUT_OF_SCOPE".equals(a.refusal()) || a.questions() != null)) return a;
            } catch (JacksonException e) {
                throw new AiFailure(Kind.BAD_FORMAT, "Câu trả lời không đúng định dạng: " + e.getOriginalMessage());
            }
            throw new AiFailure(Kind.BAD_FORMAT, "Câu trả lời thiếu danh sách câu hỏi");
        }

        ApiException failure() {
            if (refused) return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Yêu cầu không phải là soạn câu hỏi cho môn học này.");
            if (off != null) return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_DISABLED", off);
            return answered ? new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_BAD_FORMAT", "AI trả về kết quả không dùng được, bạn thử lại nhé.")
                    : new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI không phản hồi, vui lòng thử lại sau.");
        }
    }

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

    /** Only what all three providers understand; lengths and the number of options are checked afterwards. */
    private static Map<String, Object> schema(List<String> topics) {
        Map<String, Object> text = Map.of("type", "string");
        Map<String, Object> question = object(Map.of("content", text, "options", Map.of("type", "array", "items", text),
                "correct", Map.of("type", "integer", "enum", List.of(0, 1, 2, 3)), "explanation", text, "topic", Map.of("type", "string", "enum", topics),
                "difficulty", Map.of("type", "integer", "enum", List.of(1, 2, 3))));
        return object(Map.of("refusal", Map.of("type", "string", "enum", List.of("NONE", "OUT_OF_SCOPE")), "questions", Map.of("type", "array", "items", question)));
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "additionalProperties", false, "properties", properties, "required", List.copyOf(properties.keySet()));
    }
}
