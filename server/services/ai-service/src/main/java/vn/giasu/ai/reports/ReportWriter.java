package vn.giasu.ai.reports;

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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.control.AiAnswer;
import vn.giasu.ai.control.AiFailure;
import vn.giasu.ai.control.AiFailure.Kind;
import vn.giasu.ai.control.AiFeature;
import vn.giasu.ai.control.AiSchema;
import vn.giasu.ai.control.AiService;
import vn.giasu.ai.control.AiService.Ask;
import vn.giasu.ai.control.AiService.Work;
import vn.giasu.ai.control.AiStep;
import vn.giasu.ai.questions.QuestionCheck;
import vn.giasu.ai.questions.QuestionWriter;
import vn.giasu.common.web.ApiException;

/** Puts the results of one or more exams into words for the tutor, who edits them. The numbers are the caller's and stay as they are. */
@Component
class ReportWriter {
    /** correct: null when an essay is among the questions; only percent counts then. */
    record Result(@Min(0) Integer correct, @Min(1) int total, double percent) {}
    /** results: one per exam, the oldest first, null where the exam has no question of the topic. trend: the caller's judgement of the change. */
    record Line(@NotBlank @Size(max = 10) String code, @NotBlank @Size(max = 200) String name, @NotEmpty @Size(max = 6) List<@Valid Result> results, Double change,
                @NotBlank @Size(max = 20) String trend) {}
    /** A question answered wrong, in the exam with this number (from 1). chosen: empty when it was not answered. */
    record Wrong(@NotBlank @Size(max = 10) String code, @NotBlank String topic, @Min(1) @Max(6) int exam, @NotBlank @Size(max = 4000) String content,
                 @Size(max = 1000) String chosen, @NotBlank @Size(max = 1000) String correct, @Size(max = 4000) String explanation) {}
    /** learnerId: whose results these are, only to check that they may go out. instruction: what the tutor wants different. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "TUTOR") String role, @NotNull UUID learnerId,
                   @NotBlank @Size(max = 32) String subject, @NotBlank @Size(max = 32) String level, @Min(1) @Max(6) int exams,
                   @NotEmpty @Size(max = 100) List<@NotNull @Valid Line> topics, @NotNull @Size(max = 40) List<@NotNull @Valid Wrong> questions,
                   @Size(max = 500) String instruction) {}
    /** evidence: the codes of topics and questions it rests on. */
    record Remark(String topic, String text, List<String> evidence) {}
    record Written(List<Remark> strengths, List<Remark> weaknesses, List<String> advice, String summary, String provider, String model, boolean simulated) {}

    private record Data(String subject, String level, int exams, List<Line> topics, List<Wrong> wrongQuestions) {}
    private record Answer(String refusal, List<Remark> strengths, List<Remark> weaknesses, List<String> advice, String summary) implements AiAnswer {}

    static final String NOT_ENOUGH = "NOT_ENOUGH_DATA";
    private static final int MAX_REMARKS = 8;
    private static final int MAX_TEXT = 600;
    private static final int MAX_SUMMARY = 1500;
    /** Two of them fit into the 180 seconds the caller waits. */
    private static final Duration ONE_CALL = Duration.ofSeconds(80);

    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - strengths, weaknesses: mỗi nhận xét một mục, tối đa 5 mục mỗi loại. topic là mã chủ đề; text là một hoặc hai câu; evidence là mã chủ đề hoặc mã \
            câu làm căn cứ, ít nhất một mã có trong dữ liệu. Nói về nguyên nhân sai, ví dụ nhầm dấu, thì phải dẫn mã câu cho thấy điều đó.
            - advice: tối đa 5 việc nên làm tiếp, mỗi việc một câu.
            - summary: hai đến bốn câu cho phụ huynh đọc.
            - Chỉ dùng số liệu đã cho, không tự tính và không nêu con số khác. Không ghi mã trong text, advice và summary: gọi chủ đề bằng tên.
            - correct là null khi chủ đề có bài viết do gia sư chấm: khi đó chỉ nói theo percent, là phần trăm điểm đạt được.
            - Chủ đề có trend NOT_ENOUGH_DATA thì không kết luận gì. Không đủ câu sai để biết nguyên nhân thì chỉ mô tả kết quả.
            - refusal: "NONE" khi viết được. "OUT_OF_SCOPE" khi yêu cầu của gia sư không phải là nhận xét kết quả học tập này, khi đó các mục khác để trống.
            """;
    private static final String ONE_EXAM = "Đây là kết quả của một bài duy nhất, nên không nói tiến bộ hay giảm sút.";
    private static final String MORE_EXAMS = "Kết quả xếp từ bài cũ nhất tới bài mới nhất. trend là kết luận của hệ thống: IMPROVED là tiến bộ, DECLINED là giảm, "
            + "UNCLEAR là chưa rõ thay đổi. Không kết luận khác đi.";

    private final AiService ai;
    private final JsonMapper json;

    ReportWriter(AiService ai, JsonMapper json) {
        this.ai = ai;
        this.json = json;
    }

    Written write(Request r) {
        boolean one = r.exams() == 1;
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.REPORT, one ? AiStep.EXAM_ANALYSIS : AiStep.REPORT, r.exams(), r.learnerId());
        String task = "Bạn giúp gia sư " + QuestionWriter.course(r.subject(), r.level(), null) + " viết nhận xét kết quả học tập bằng tiếng Việt, giọng khích lệ và cụ thể. "
                + "Gọi người học là \"học sinh\". " + (one ? ONE_EXAM : MORE_EXAMS);
        List<String> topics = r.topics().stream().map(Line::code).toList();
        List<String> questions = r.questions().stream().map(Wrong::code).toList();
        Map<String, Map<String, Object>> remark = AiSchema.fields();
        remark.put("topic", AiSchema.oneOf(topics));
        remark.put("text", AiSchema.TEXT);
        remark.put("evidence", AiSchema.listOf(AiSchema.oneOf(Stream.concat(topics.stream(), questions.stream()).toList())));
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        fields.put("strengths", AiSchema.listOf(AiSchema.object(remark)));
        fields.put("weaknesses", AiSchema.listOf(AiSchema.object(remark)));
        fields.put("advice", AiSchema.listOf(AiSchema.TEXT));
        fields.put("summary", AiSchema.TEXT);
        Answer a = ai.answer(work, new Ask(task, OUTPUT, new Data(r.subject(), r.level(), r.exams(), r.topics(), r.questions()), r.instruction(), AiSchema.answer(fields)),
                ONE_CALL, text -> usable(AiAnswer.read(json, text, Answer.class, x -> x.summary() != null), r));
        ai.finish(work, !a.refused());
        if (a.refused()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Yêu cầu không phải là nhận xét kết quả học tập.");
        return new Written(a.strengths(), a.weaknesses(), a.advice(), a.summary(), work.provider(), work.model(), work.simulated());
    }

    /** Only what rests on the data that was sent. */
    private static Answer usable(Answer a, Request r) {
        if (a.refused()) return a;
        Set<String> judged = r.topics().stream().filter(t -> !t.trend().equals(NOT_ENOUGH)).map(Line::code).collect(Collectors.toSet());
        Map<String, String> evidence = r.questions().stream().collect(Collectors.toMap(Wrong::code, Wrong::topic, (first, again) -> first));
        judged.forEach(t -> evidence.put(t, t));
        List<Remark> strengths = remarks(a.strengths(), judged, evidence);
        List<Remark> weaknesses = remarks(a.weaknesses(), judged, evidence);
        String summary = QuestionCheck.prose(a.summary(), MAX_SUMMARY);
        if (summary == null || strengths.isEmpty() && weaknesses.isEmpty()) throw new AiFailure(Kind.BAD_FORMAT, "Không có nhận xét nào có căn cứ trong số liệu");
        List<String> advice = a.advice() == null ? List.of()
                : a.advice().stream().map(t -> QuestionCheck.prose(t, MAX_TEXT)).filter(Objects::nonNull).limit(MAX_REMARKS).toList();
        return new Answer(a.refusal(), strengths, weaknesses, advice, summary);
    }

    /** evidence: the topic each code belongs to; a remark rests on its own topic only. */
    private static List<Remark> remarks(List<Remark> given, Set<String> topics, Map<String, String> evidence) {
        if (given == null) return List.of();
        return given.stream().filter(m -> m != null && topics.contains(m.topic()) && m.evidence() != null && QuestionCheck.prose(m.text(), MAX_TEXT) != null)
                .map(m -> new Remark(m.topic(), QuestionCheck.prose(m.text(), MAX_TEXT), m.evidence().stream().filter(e -> e != null && m.topic().equals(evidence.get(e))).distinct().toList()))
                .filter(m -> !m.evidence().isEmpty()).limit(MAX_REMARKS).toList();
    }
}
