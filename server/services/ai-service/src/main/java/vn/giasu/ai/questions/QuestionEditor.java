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
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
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
import vn.giasu.ai.questions.QuestionWriter.Topic;
import vn.giasu.common.web.ApiException;

/**
 * Changes questions a tutor already has. Whatever the model sends, only the questions of the request come back, and of those only the allowed
 * fields differ. A change of which one part cannot be used is not taken at all: a new option with the old letter would be a wrong key.
 */
@Component
class QuestionEditor {
    enum Action {
        REPLACE("Viết cho mỗi câu trong dữ liệu một câu mới hoàn toàn để thay thế. Giữ chủ đề và độ khó của câu cũ, trừ khi gia sư yêu cầu khác."),
        ADJUST("Sửa mỗi câu trong dữ liệu theo yêu cầu của gia sư, vẫn thuộc chủ đề cũ. Đổi số liệu hay cách hỏi thì tính lại đáp án và viết lại lời giải cho khớp."),
        DISTRACTORS("Viết ba phương án sai mới cho mỗi câu trong dữ liệu. Câu hỏi và phương án đúng giữ nguyên."),
        EXPLANATION("Viết lại lời giải của mỗi câu trong dữ liệu cho đúng và dễ hiểu. Câu hỏi và phương án giữ nguyên. "
                + "Tính ra khác đáp án đang chọn thì nêu đúng kết quả tính được, không tìm lý do cho một đáp án sai."),
        METADATA("Chọn lại chủ đề và độ khó cho đúng với nội dung mỗi câu trong dữ liệu. Nội dung câu giữ nguyên.");

        private final String task;

        Action(String task) { this.task = task; }
    }

    /** A question as the tutor has it, maybe unfinished, and as it comes back. ref: made for one request, such as q3 for the third question. */
    record Target(@NotBlank @Size(max = 10) String ref, @NotNull @Size(max = 4000) String content, @NotNull @Size(max = 4) List<@NotNull @Size(max = 1000) String> options,
                  @Pattern(regexp = "[A-D]") String correct, @Size(max = 4000) String explanation, @Size(max = 10) String topic, @Min(1) @Max(3) Integer difficulty) {
        /** For the model: the right option counts from 0, as in its answers. */
        Shown shown() { return new Shown(ref, content, options, correct == null ? null : "ABCD".indexOf(correct), explanation, topic, difficulty); }
    }
    record Shown(String ref, String content, List<String> options, Integer correct, String explanation, String topic, Integer difficulty) {}
    /** avoid: the other questions of the exam. */
    record Request(@NotNull UUID operationId, @NotNull UUID userId, @NotNull @Pattern(regexp = "TUTOR") String role, @NotBlank @Size(max = 32) String subject,
                   @NotBlank @Size(max = 32) String level, @Min(1) @Max(12) Integer grade, @NotNull @Size(max = 120) List<@NotNull @Valid Topic> topics,
                   @NotNull Action action, @NotEmpty Set<@NotNull Field> allowedFields, @Size(max = 1000) String instruction,
                   @NotEmpty @Size(max = 50) List<@NotNull @Valid Target> targets, @Size(max = 200) List<@NotNull String> avoid) {}
    /** changes: whole questions, in the order of the request. untouched: the questions that stay as they are. */
    record Edited(List<Target> changes, List<String> untouched, String provider, String model, boolean simulated) {}

    private record Data(Action action, String subject, String level, Integer grade, List<Topic> topics, List<Shown> questions, List<String> avoid) {}
    private record Raw(String ref, String content, List<String> options, List<String> distractors, Integer correct, String explanation, String topic, Integer difficulty) {}
    private record Answer(String refusal, List<Raw> changes) implements AiAnswer {}

    private final AiService ai;
    private final JsonMapper json;
    private final Batches batches;

    QuestionEditor(AiService ai, JsonMapper json, Batches batches) {
        this.ai = ai;
        this.json = json;
        this.batches = batches;
    }

    Edited edit(Request r) {
        Job job = new Job(r);
        if (job.fields.contains(Field.TOPIC) && r.topics().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TOPIC", "Không có chủ đề nào để chọn");
        if (job.onlyWrongOptions && r.targets().stream().anyMatch(t -> t.correct() == null || t.options().size() != 4)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUESTION_INCOMPLETE", "Câu cần sửa chưa có đủ phương án và đáp án");
        }
        Work work = ai.begin(r.operationId(), r.userId(), r.role(), AiFeature.EDIT, AiStep.QUESTION_EDIT, r.targets().size());
        try {
            var run = batches.run(size -> {
                List<String> taken = job.taken();
                return Batches.split(r.targets().stream().filter(t -> !job.answers.containsKey(t.ref())).toList(), size).stream()
                        .map(batch -> new Call<>(wait -> ask(work, job, batch, taken, wait), a -> job.take(batch, a.changes()))).toList();
            });
            if (job.answers.isEmpty()) throw run.failure("Yêu cầu không phải là sửa câu hỏi của môn học này.");
            Map<Boolean, List<Target>> changed = r.targets().stream().collect(Collectors.partitioningBy(t -> !job.answers.getOrDefault(t.ref(), t).equals(t)));
            return new Edited(changed.get(true).stream().map(t -> job.answers.get(t.ref())).toList(), changed.get(false).stream().map(Target::ref).toList(),
                    work.provider(), work.model(), work.simulated());
        } finally {
            ai.finish(work, !job.answers.isEmpty());
        }
    }

    private Answer ask(Work work, Job job, List<Target> batch, List<String> taken, Duration wait) {
        Request r = job.r;
        String task = "Gia sư đang sửa đề trắc nghiệm " + QuestionWriter.course(r.subject(), r.level(), r.grade())
                + ", theo chương trình giáo dục phổ thông 2018 của Việt Nam. " + r.action().task;
        Map<String, Map<String, Object>> change = AiSchema.fields();
        change.put("ref", AiSchema.oneOf(batch.stream().map(Target::ref).toList()));
        if (job.onlyWrongOptions) change.put("distractors", AiSchema.listOf(AiSchema.TEXT));
        change.putAll(Field.schemas(job.asked(), r.topics().stream().map(Topic::code).toList()));
        String output = """
                Trả về JSON theo schema:
                - changes: mỗi câu trong "questions" của dữ liệu đúng một mục, ref là mã của câu đó. Trả đủ các trường sau, trường nào không cần đổi thì chép lại:
                """ + (job.onlyWrongOptions ? """
                - distractors: đúng 3 phương án sai, khác nhau và khác phương án đúng, mỗi phương án ứng với một lỗi học sinh hay gặp, không ghi chữ cái ở đầu.
                """ : "") + Field.rules(job.asked()) + (job.fields.contains(Field.CONTENT) ? """
                - Không lặp lại câu trong "avoid", kể cả khi chỉ đổi cách diễn đạt.
                """ : "") + """
                - refusal: "NONE" khi sửa được. "OUT_OF_SCOPE" khi yêu cầu không phải là sửa câu hỏi của môn học này, khi đó changes để trống.
                """;
        return ai.call(work, new Ask(task, output, new Data(r.action(), r.subject(), r.level(), r.grade(), r.topics(), batch.stream().map(Target::shown).toList(), taken),
                r.instruction(), AiSchema.answer(Map.of("changes", AiSchema.listOf(AiSchema.object(change))))), wait,
                text -> AiAnswer.read(json, text, Answer.class, a -> a.changes() != null));
    }

    private static final class Job {
        final Request r;
        final Set<Field> fields;
        /** The right option stays, so the model is asked for the three others only. */
        final boolean onlyWrongOptions;
        /** The questions as they would be, by ref; also those the model would leave as they are. */
        final Map<String, Target> answers = new HashMap<>();
        private final Set<String> topics;
        private final Set<String> seen = new HashSet<>();

        Job(Request r) {
            this.r = r;
            this.fields = EnumSet.copyOf(r.allowedFields());
            this.onlyWrongOptions = fields.contains(Field.OPTIONS) && !fields.contains(Field.CORRECT);
            this.topics = r.topics().stream().map(Topic::code).collect(Collectors.toSet());
            Stream.concat(others(), r.targets().stream().map(Target::content)).forEach(s -> seen.add(QuestionCheck.words(s)));
        }

        private Stream<String> others() { return r.avoid() == null ? Stream.empty() : r.avoid().stream(); }

        Set<Field> asked() {
            Set<Field> asked = EnumSet.copyOf(fields);
            if (onlyWrongOptions) asked.remove(Field.OPTIONS);
            return asked;
        }

        /** The other questions and what has been written so far; they only matter while contents change. */
        List<String> taken() {
            return fields.contains(Field.CONTENT) ? QuestionWriter.shortened(Stream.concat(others(), answers.values().stream().map(Target::content))) : List.of();
        }

        void take(List<Target> batch, List<Raw> changes) {
            Map<String, List<Raw>> sent = changes.stream().filter(c -> c != null && c.ref() != null).collect(Collectors.groupingBy(Raw::ref));
            for (Target t : batch) {
                List<Raw> mine = sent.getOrDefault(t.ref(), List.of());
                Target changed = mine.size() == 1 ? changed(t, mine.getFirst()) : null; // two versions of one question: nobody knows which is meant
                if (changed != null && (!fields.contains(Field.CONTENT) || isNew(t, changed))) answers.put(t.ref(), changed);
            }
        }

        /** Another wording of the same question is a change, but not a replacement. */
        private boolean isNew(Target t, Target changed) {
            String words = QuestionCheck.words(changed.content());
            return words.equals(QuestionCheck.words(t.content())) ? r.action() != Action.REPLACE : seen.add(words);
        }

        /** Null when one of the allowed fields is missing or cannot be used. */
        private Target changed(Target t, Raw given) {
            String content = t.content(), correct = t.correct(), explanation = t.explanation(), topic = t.topic();
            List<String> options = t.options();
            Integer difficulty = t.difficulty();
            for (Field f : fields) {
                Object taken = switch (f) {
                    case CONTENT -> content = QuestionCheck.text(given.content());
                    case OPTIONS -> options = onlyWrongOptions ? besideTheRightOne(t, given.distractors()) : QuestionCheck.options(given.options());
                    case CORRECT -> correct = QuestionCheck.letter(given.correct());
                    case EXPLANATION -> explanation = QuestionCheck.text(given.explanation());
                    case TOPIC -> topic = topics.contains(given.topic()) ? given.topic() : null;
                    case DIFFICULTY -> difficulty = given.difficulty() == null || given.difficulty() < 1 || given.difficulty() > 3 ? null : given.difficulty();
                };
                if (taken == null) return null;
            }
            return new Target(t.ref(), content, options, correct, explanation, topic, difficulty);
        }

        /** The new ones take the places of the wrong options; the right one stays where it is, to the letter. */
        private static List<String> besideTheRightOne(Target t, List<String> wrong) {
            if (wrong == null || wrong.size() != 3) return null;
            int at = "ABCD".indexOf(t.correct());
            List<String> four = new ArrayList<>(wrong);
            four.add(at, t.options().get(at));
            four = QuestionCheck.options(four);
            if (four == null) return null;
            four = new ArrayList<>(four);
            four.set(at, t.options().get(at));
            return four;
        }
    }
}
