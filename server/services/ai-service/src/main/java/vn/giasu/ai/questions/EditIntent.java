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
import vn.giasu.common.web.ApiException;

/** Reads what a tutor wants done with an exam, and with which questions. Nothing is changed: the tutor sees what was understood and confirms it. */
@Component
class EditIntent {
    /** The five edits of {@link QuestionEditor}, and two wishes that are none: new questions, or remarks only. */
    enum Action { REPLACE, ADJUST, DISTRACTORS, EXPLANATION, METADATA, GENERATE, REVIEW }
    /** topic: its name. */
    record Item(@NotBlank @Size(max = 10) String ref, @Size(max = 200) String topic, @Min(1) @Max(3) Integer difficulty) {}
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "TUTOR") String role, @NotBlank @Size(max = 32) String subject,
                   @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade, @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> questions,
                   @NotBlank @Size(max = 1000) String message) {}
    /** refs: empty when the sentence names no question. */
    record Intent(Action action, List<String> refs, boolean simulated) {}

    private record Data(String subject, String level, Integer grade, List<Item> questions) {}
    private record Answer(String refusal, Action action, List<String> refs) implements AiAnswer {}

    private static final String OUTPUT = """
            Trả về JSON theo schema:
            - action: việc gia sư muốn làm.
              REPLACE: thay câu đang có bằng câu khác.
              ADJUST: sửa câu đang có, ví dụ đổi độ khó, số liệu hay cách hỏi.
              DISTRACTORS: chỉ đổi các phương án sai.
              EXPLANATION: chỉ viết lại lời giải.
              METADATA: chỉ gắn lại chủ đề hoặc độ khó, không sửa nội dung.
              GENERATE: thêm câu mới vào đề.
              REVIEW: kiểm tra, tìm lỗi, nhận xét, chưa sửa gì.
            - refs: mã các câu được nhắc tới. "Câu 3" là q3; "các câu khó" hay "các câu hình học" là những câu có độ khó hay chủ đề đó. \
            Không nói tới câu nào thì để trống, không tự chọn.
            - refusal: "NONE" khi yêu cầu nói về đề này. "OUT_OF_SCOPE" khi không phải, khi đó refs để trống.
            """;
    /** The tutor's browser waits for this, and nginx gives up after 60 seconds: two calls must fit. */
    private static final Duration ONE_CALL = Duration.ofSeconds(25);

    private final AiService ai;
    private final JsonMapper json;

    EditIntent(AiService ai, JsonMapper json) {
        this.ai = ai;
        this.json = json;
    }

    Intent read(Request r) {
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.EDIT, AiStep.EDIT_INTENT, 0);
        String task = "Gia sư ra yêu cầu bằng lời về đề trắc nghiệm " + QuestionWriter.course(r.subject(), r.level(), r.grade())
                + " đang soạn. Bạn cho biết gia sư muốn làm gì và với những câu nào, không thực hiện yêu cầu.";
        List<String> refs = r.questions().stream().map(Item::ref).toList();
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        fields.put("action", AiSchema.oneOf(Arrays.stream(Action.values()).map(Action::name).toList()));
        fields.put("refs", AiSchema.listOf(AiSchema.oneOf(refs)));
        Answer a = ai.answer(work, new Ask(task, OUTPUT, new Data(r.subject(), r.level(), r.grade(), r.questions()), r.message(), AiSchema.answer(fields)), ONE_CALL,
                text -> AiAnswer.read(json, text, Answer.class, x -> x.action() != null));
        if (a.refused() || a.action() == Action.GENERATE || a.action() == Action.REVIEW) ai.finish(work, false); // no edit follows
        if (a.refused()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Yêu cầu không phải là sửa đề của môn học này.");
        return new Intent(a.action(), a.refs() == null ? List.of() : a.refs().stream().filter(refs::contains).distinct().toList(), work.simulated());
    }
}
