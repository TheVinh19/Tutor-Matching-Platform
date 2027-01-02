package vn.giasu.assessment.drafts;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.EditRequest;
import vn.giasu.assessment.ai.AiClient.Edited;
import vn.giasu.assessment.ai.AiClient.Intent;
import vn.giasu.assessment.ai.AiClient.IntentRequest;
import vn.giasu.assessment.ai.AiClient.Item;
import vn.giasu.assessment.ai.AiClient.ReviewRequest;
import vn.giasu.assessment.ai.AiClient.Target;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.ai.AiTasks.Outcome;
import vn.giasu.assessment.drafts.AiAction.Field;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.drafts.Proposals.Text;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.assessment.topics.Topics.Topic;
import vn.giasu.common.web.ApiException;

/**
 * AI on questions the draft already has. The tutor names the action and the questions first; both decide what is sent, and what of the answer is
 * looked at. Questions go out as q1, q2..., by their number.
 */
@Component
class DraftEdits {
    /** Kept with the task. */
    private record Order(UUID operationId, String instruction, List<UUID> questionIds) {}
    /** operationId: send it with the edit that follows, then both are one use; null for GENERATE and REVIEW, which start their own. */
    record IntentView(UUID operationId, AiAction action, List<UUID> questionIds, boolean simulated) {}
    record Remark(UUID questionId, String text) {}

    private final Drafts drafts;
    private final Proposals proposals;
    private final Topics topics;
    private final AiTasks tasks;
    private final AiClient ai;

    DraftEdits(Drafts drafts, Proposals proposals, Topics topics, AiTasks tasks, AiClient ai) {
        this.drafts = drafts;
        this.proposals = proposals;
        this.topics = topics;
        this.tasks = tasks;
        this.ai = ai;
    }

    /** What a sentence asks for. questionIds: those the tutor named already; AI only finds the ones in the sentence when there are none. */
    IntentView intent(Draft d, String message, List<UUID> questionIds) {
        List<DraftQuestion> all = drafts.questions(d.id()).stream().filter(DraftQuestion::classic).toList();
        if (all.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_DRAFT", "Đề chưa có câu trắc nghiệm nào");
        UUID operation = UUID.randomUUID();
        Intent i = ai.intent(new IntentRequest(operation, d.tutorId(), "TUTOR", d.subjectCode(), d.levelCode(), d.grade(),
                all.stream().map(q -> new Item(ref(q), q.topic(), q.difficulty())).toList(), message));
        AiAction action = AiAction.valueOf(i.action());
        List<UUID> named = questionIds.isEmpty() ? all.stream().filter(q -> i.refs().contains(ref(q))).map(DraftQuestion::id).toList() : questionIds;
        return new IntentView(action.edits() ? operation : null, action, named, i.simulated());
    }

    /** Part of the caller's transaction, which has locked the draft. */
    UUID start(Draft d, UUID clientRequestId, UUID operation, AiAction action, List<UUID> ids, String instruction) {
        if (ids.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "QUESTIONS_REQUIRED", "Chọn câu cần AI làm");
        List<DraftQuestion> all = drafts.questions(d.id());
        List<DraftQuestion> chosen = all.stream().filter(q -> ids.contains(q.id())).toList();
        if (chosen.size() != new HashSet<>(ids).size()) throw Drafts.noQuestion();
        refuse(chosen.stream().filter(DraftQuestion::essay), HttpStatus.BAD_REQUEST, "ESSAY_NOT_FOR_AI", "là bài viết. AI chỉ làm việc với câu trắc nghiệm");
        refuse(chosen.stream().filter(q -> !q.classic()), HttpStatus.BAD_REQUEST, "TYPE_NOT_FOR_AI", "không phải câu một đáp án với bốn phương án bằng chữ. AI chỉ làm việc với câu như vậy");
        Order order = new Order(operation, instruction, chosen.stream().map(DraftQuestion::id).toList());
        List<Topic> known = topics(d, action, chosen);
        List<Target> targets = chosen.stream().map(q -> target(q, known)).toList();
        if (!action.edits()) {
            ReviewRequest request = new ReviewRequest(operation, d.tutorId(), "TUTOR", d.subjectCode(), d.levelCode(), d.grade(), DraftAiController.coded(known),
                    instruction, targets);
            return tasks.start(d.tutorId(), clientRequestId, On.DRAFT, d.id(), action.name(), order, chosen.size(), () -> ai.review(request), (task, r) -> {
                Map<String, UUID> byRef = chosen.stream().collect(Collectors.toMap(DraftEdits::ref, DraftQuestion::id));
                List<UUID> untouched = r.untouched().stream().map(byRef::get).toList();
                return new Outcome(chosen.size() - untouched.size(), Map.of("untouched", untouched, "remarks", r.remarks().stream()
                        .filter(m -> byRef.containsKey(m.ref())).map(m -> new Remark(byRef.get(m.ref()), m.text())).toList()), r.provider(), r.model());
            });
        }
        refuse(chosen.stream().filter(DraftQuestion::locked), HttpStatus.CONFLICT, "QUESTION_LOCKED", "đang khóa. Mở khóa rồi thử lại");
        refuse(chosen.stream().filter(q -> !ready(action, q)), HttpStatus.BAD_REQUEST, "QUESTION_INCOMPLETE", "chưa đủ nội dung, phương án hoặc đáp án đúng");
        if (action.fields.contains(Field.TOPIC) && known.isEmpty()) throw DraftAiController.noTopics();
        // The other questions, and the new ones that may still join them.
        List<String> avoid = Stream.concat(all.stream().filter(q -> !chosen.contains(q) && !q.essay()).map(DraftQuestion::content),
                proposals.pending(d.id()).stream().filter(p -> !ids.contains(p.questionId())).map(p -> p.after().content()))
                .filter(c -> !c.isBlank()).distinct().limit(DraftAiController.MAX_AVOID).toList();
        EditRequest request = new EditRequest(operation, d.tutorId(), "TUTOR", d.subjectCode(), d.levelCode(), d.grade(), DraftAiController.coded(known), action.name(),
                action.fields.stream().map(Field::name).toList(), instruction, targets, avoid);
        return tasks.start(d.tutorId(), clientRequestId, On.DRAFT, d.id(), action.name(), order, chosen.size(), () -> ai.edit(request),
                (task, edited) -> write(d, task, action, chosen, known, edited));
    }

    /** Whatever else the answer holds is not looked at: other questions, other fields, another right option. */
    private Outcome write(Draft asked, UUID task, AiAction action, List<DraftQuestion> chosen, List<Topic> known, Edited edited) {
        drafts.find(asked.id(), asked.tutorId(), " FOR UPDATE");
        Map<String, Target> answers = edited.changes().stream().collect(Collectors.toMap(Target::ref, Function.identity(), (first, again) -> first));
        List<UUID> untouched = new ArrayList<>();
        int no = 0;
        for (DraftQuestion q : chosen) {
            Target t = answers.get(ref(q));
            Text before = Text.of(q), after = t == null ? before : before.with(text(q, t, action, known), action.fields);
            if (action.fields.stream().allMatch(f -> after.same(before, f))) untouched.add(q.id());
            else proposals.change(task, ++no, q, action.fields, after);
        }
        return new Outcome(no, Map.of("untouched", untouched), edited.provider(), edited.model());
    }

    private static Text text(DraftQuestion q, Target t, AiAction action, List<Topic> known) {
        List<String> options = t.options();
        if (action == AiAction.DISTRACTORS) {
            int right = DraftRules.LETTERS.indexOf(q.correct());
            options = new ArrayList<>(options);
            options.set(right, q.options().get(right));
        }
        Topic topic = action.fields.contains(Field.TOPIC) ? known.get(DraftAiController.index(t.topic())) : null;
        return new Text(t.content(), options, t.correct(), t.explanation(), topic == null ? null : topic.id(), topic == null ? null : topic.name(), t.difficulty());
    }

    /** All the draft may use when the topic can change, otherwise those the questions have. A hidden topic is neither offered nor kept by a new choice. */
    private List<Topic> topics(Draft d, AiAction action, List<DraftQuestion> chosen) {
        List<UUID> own = chosen.stream().map(DraftQuestion::topicId).toList();
        return topics.active(d.subjectCode(), d.levelCode(), null).stream().filter(t -> own.contains(t.id()) || action.fields.contains(Field.TOPIC)
                && (d.grade() == null || t.grade() == null || t.grade().equals(d.grade()))).limit(DraftAiController.MAX_KNOWN).toList();
    }

    private static Target target(DraftQuestion q, List<Topic> known) {
        int topic = known.stream().map(Topic::id).toList().indexOf(q.topicId());
        return new Target(ref(q), q.content(), q.options(), q.correct(), q.explanation(), topic < 0 ? null : DraftAiController.code(topic), q.difficulty());
    }

    /** What AI must see before it can change a part. A question to be replaced may be empty, and wrong options to be written may be missing. */
    private static boolean ready(AiAction action, DraftQuestion q) {
        if (action == AiAction.REPLACE) return true;
        if (q.content().isBlank() || q.correct() == null || q.options().get(DraftRules.LETTERS.indexOf(q.correct())).isBlank()) return false;
        return action == AiAction.DISTRACTORS || q.options().stream().noneMatch(String::isBlank);
    }

    private static void refuse(Stream<DraftQuestion> questions, HttpStatus status, String code, String why) {
        List<DraftQuestion> found = questions.toList();
        if (found.isEmpty()) return;
        throw new ApiException(status, code, "Câu " + found.stream().map(q -> String.valueOf(q.position())).collect(Collectors.joining(", ")) + " " + why,
                Map.of("questionIds", found.stream().map(DraftQuestion::id).toList()));
    }

    private static String ref(DraftQuestion q) { return "q" + q.position(); }
}
