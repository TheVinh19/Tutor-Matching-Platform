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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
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
import vn.giasu.ai.questions.QuestionWriter.Topic;
import vn.giasu.common.web.ApiException;

/** Turns a tutor's sentence, or what a learner's results call for, into the settings of an exam. They fill a form, which the tutor corrects before any question is written. */
@Component
class ExamPlanner {
    /** How the learner last did in a topic, in percent, and the caller's judgement of the change. */
    record Past(@NotBlank @Size(max = 10) String code, double percent, @NotBlank @Size(max = 20) String trend) {}
    /** results and learnerId, whose they are: for the next exam after earlier ones, then the message may be left out. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "TUTOR") String role, @NotBlank @Size(max = 32) String subject,
                   @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade, @NotEmpty @Size(max = 100) List<@NotNull @Valid Topic> topics,
                   @Size(max = 1000) String message, @Size(max = 100) List<@NotNull @Valid Past> results, UUID learnerId) {}
    record Weight(String code, Integer weight) {}
    /** Null: the sentence does not say. easy, medium and hard are percentages, all three or none. */
    record Plan(Integer questionCount, Integer durationMinutes, Integer easy, Integer medium, Integer hard, List<Weight> topics, String note, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, List<Topic> topics, List<Past> results) {}
    private record Answer(String refusal, Integer questionCount, Integer durationMinutes, Integer easy, Integer medium, Integer hard, List<Weight> topics, String note)
            implements AiAnswer {}

    /** The tutor's browser waits for this, and nginx gives up after 60 seconds: two calls must fit. */
    private static final Duration ONE_CALL = Duration.ofSeconds(25);
    // The limits of a draft and its settings.
    private static final int MAX_QUESTIONS = 50;
    private static final int MIN_MINUTES = 5;
    private static final int MAX_MINUTES = 180;
    private static final int MAX_TOPICS = 20;
    private static final int MAX_NOTE = 1000;

    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - questionCount: số câu. durationMinutes: thời gian làm bài, tính bằng phút. Lời mô tả không nói tới thì ghi 0, không tự đoán.
            - easy, medium, hard: phần trăm câu dễ, trung bình, khó, cộng lại bằng 100. Lời mô tả chỉ nói chung như "đề khó" thì chọn tỷ lệ hợp lý. \
            Không nói gì về độ khó thì cả ba ghi 0.
            - topics: các chủ đề của đề, chỉ dùng mã trong dữ liệu. weight từ 1 đến 100, cho biết chủ đề này nhiều câu hơn chủ đề khác bao nhiêu lần; \
            ngang nhau thì cùng ghi 1. Không nói tới chủ đề nào thì để trống.
            - note: yêu cầu về câu hỏi mà các mục trên chưa nói hết, ví dụ "dùng bài toán thực tế". Không có thì để chuỗi rỗng.
            - refusal: "NONE" khi lời mô tả nói về một đề của môn học này. "OUT_OF_SCOPE" khi không phải, khi đó các số ghi 0 và topics để trống.
            """;

    private static final String FROM_RESULTS = " Đây là đề tiếp theo của một học sinh; results là kết quả gần nhất theo chủ đề (percent là phần trăm đúng, trend là thay đổi). "
            + "Chọn topics từ results: chủ đề yếu có weight lớn nhất, chủ đề đã cải thiện (IMPROVED) có vài câu để củng cố, chủ đề vững thì ít hoặc bỏ. "
            + "Chọn tỷ lệ độ khó hợp với kết quả đó. Lời của gia sư, nếu có, được ưu tiên.";

    private final AiService ai;
    private final JsonMapper json;

    ExamPlanner(AiService ai, JsonMapper json) {
        this.ai = ai;
        this.json = json;
    }

    Plan plan(Request r) {
        boolean next = r.results() != null && !r.results().isEmpty();
        if (!next && (r.message() == null || r.message().isBlank())) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Cần lời mô tả hoặc kết quả trước đó");
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.GENERATE, AiStep.EXAM_PLAN, 0, next ? r.learnerId() : null);
        String task = "Gia sư mô tả bằng lời một đề trắc nghiệm " + QuestionWriter.course(r.subject(), r.level(), r.grade())
                + ". Bạn đổi lời mô tả đó thành cấu hình đề, không soạn câu hỏi." + (next ? FROM_RESULTS : "");
        List<String> codes = r.topics().stream().map(Topic::code).toList();
        Answer a = ai.answer(work, new Ask(task, OUTPUT, new Data(r.subject(), r.level(), r.grade(), r.topics(), next ? r.results() : null), r.message(), schema(codes)), ONE_CALL,
                text -> AiAnswer.read(json, text, Answer.class, x -> x.questionCount() != null && !(next && topics(x.topics(), Set.copyOf(codes)).isEmpty())));
        if (a.refused()) {
            ai.finish(work, false);
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Yêu cầu không phải là soạn đề cho môn học này.");
        }
        int[] mix = percentages(a.easy(), a.medium(), a.hard());
        return new Plan(within(a.questionCount(), 1, MAX_QUESTIONS), within(a.durationMinutes(), MIN_MINUTES, MAX_MINUTES), mix == null ? null : mix[0],
                mix == null ? null : mix[1], mix == null ? null : mix[2], topics(a.topics(), Set.copyOf(codes)), note(a.note()), work.simulated());
    }

    private static Integer within(Integer n, int min, int max) { return n == null || n <= 0 ? null : Math.clamp(n, min, max); }

    /** Brought to a sum of 100; what is left over by rounding goes to the first ones. Null when nothing was said. */
    private static int[] percentages(Integer... parts) {
        long[] given = Arrays.stream(parts).mapToLong(p -> p == null ? 0 : Math.max(0, p)).toArray();
        long sum = Arrays.stream(given).sum();
        if (sum == 0) return null;
        int[] result = new int[given.length];
        int left = 100;
        for (int i = 0; i < given.length; i++) left -= result[i] = (int) (100 * given[i] / sum);
        for (int i = 0; left > 0; i++) {
            if (given[i] == 0) continue;
            result[i]++;
            left--;
        }
        return result;
    }

    private static List<Weight> topics(List<Weight> given, Set<String> codes) {
        if (given == null) return List.of();
        return given.stream().filter(w -> w != null && w.code() != null && codes.contains(w.code()))
                .collect(Collectors.toMap(Weight::code, w -> w.weight() == null ? 1 : Math.clamp(w.weight(), 1, 100), (first, again) -> first, LinkedHashMap::new))
                .entrySet().stream().limit(MAX_TOPICS).map(e -> new Weight(e.getKey(), e.getValue())).toList();
    }

    private static String note(String s) {
        if (s == null || s.isBlank()) return null;
        String text = s.strip();
        return text.length() > MAX_NOTE ? text.substring(0, MAX_NOTE) : text;
    }

    private static Map<String, Object> schema(List<String> codes) {
        Map<String, Map<String, Object>> topic = AiSchema.fields(), plan = AiSchema.fields();
        topic.put("code", AiSchema.oneOf(codes));
        topic.put("weight", AiSchema.NUMBER);
        for (String number : List.of("questionCount", "durationMinutes", "easy", "medium", "hard")) plan.put(number, AiSchema.NUMBER);
        plan.put("topics", AiSchema.listOf(AiSchema.object(topic)));
        plan.put("note", AiSchema.TEXT);
        return AiSchema.answer(plan);
    }
}
