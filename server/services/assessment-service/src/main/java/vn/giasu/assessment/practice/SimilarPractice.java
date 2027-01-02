package vn.giasu.assessment.practice;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.Asked;
import vn.giasu.assessment.ai.AiClient.Similar;
import vn.giasu.assessment.ai.AiClient.SimilarRequest;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.practice.Practice.Candidate;
import vn.giasu.assessment.practice.Practice.Config;
import vn.giasu.assessment.practice.Practice.Made;
import vn.giasu.assessment.practice.Practice.Mode;
import vn.giasu.assessment.practice.Practice.Origin;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.web.ApiException;

/** A session of five questions like one the learner got wrong, written by AI or taken from the bank. */
@Component
public class SimilarPractice {
    /** key: of the question in the notebook. kind, ref, item: the answer that was wrong. topicId, topic: empty when nobody has given it one. */
    public record Original(String key, String kind, UUID ref, UUID item, String subject, String level, Integer grade, UUID topicId, String topic, int difficulty, String content) {}

    /** With fewer that count, a session says nothing about the question it is for. */
    public static final int ENOUGH = 3;
    private static final int QUESTIONS = 5;
    /** How many practised questions are compared with a new one, how many AI is told of, and how much of each. */
    private static final int COMPARED = 200, AVOID = 30, AVOID_LENGTH = 500;

    private final JdbcClient jdbc;
    private final Practice practice;
    private final AiTasks tasks;
    private final AiClient ai;

    SimilarPractice(JdbcClient jdbc, Practice practice, AiTasks tasks, AiClient ai) {
        this.jdbc = jdbc;
        this.practice = practice;
        this.tasks = tasks;
        this.ai = ai;
    }

    /** Without AI, so there is no task and nothing to count: pressed twice, the second finds the session open. */
    @Transactional
    public Made fromBank(UUID learner, Original o) {
        UUID id = create(learner, o);
        if (id == null) return new Made(practice.open(learner, o.subject()).orElseThrow(), false, List.of());
        int found = bank(learner, id, o, QUESTIONS, List.of());
        if (found < ENOUGH) throw tooFew(found);
        practice.ready(id, note(0, found));
        return new Made(id, true, List.of());
    }

    /** request: what the learner sent; the same one again is the same session. asked: the question as the learner may see it now, or a refusal when it has been closed. */
    @Transactional
    public Made byAi(UUID learner, Original o, UUID clientRequestId, Object request, Supplier<Asked> asked) {
        Optional<Made> before = before(learner, clientRequestId, request);
        if (before.isPresent()) return before.get();
        UUID id = create(learner, o);
        if (id == null) return before(learner, clientRequestId, request).orElseGet(() -> new Made(practice.open(learner, o.subject()).orElseThrow(), false, List.of()));
        int d = o.difficulty(), next = Math.min(d + 1, 3);
        tasks.startAs(learner, clientRequestId, On.PRACTICE, id, "PRACTICE", request, QUESTIONS, task -> ai.similar(new SimilarRequest(task, learner, "LEARNER", o.subject(), o.level(), o.grade(),
                o.topic(), asked.get(), List.of(d, d, next, next, 3), avoid(learner, o.subject()))), (task, s) -> {
            asked.get(); // the answers may have been closed while AI was writing
            return write(learner, id, o, s);
        });
        return new Made(id, true, List.of());
    }

    private Optional<Made> before(UUID learner, UUID clientRequestId, Object request) {
        return tasks.earlier(learner, clientRequestId, On.PRACTICE, request).map(e -> new Made(e.target(), true, List.of()));
    }

    /** Null when the learner has an unfinished session of the subject. */
    private UUID create(UUID learner, Original o) {
        if (practice.open(learner, o.subject()).isPresent()) return null;
        return practice.insert(learner, Mode.PRACTICE, o.subject(), o.level(), o.grade(), new Config(QUESTIONS, o.topicId() == null ? List.of() : List.of(o.topicId()), null, null), null,
                Origin.SIMILAR, o);
    }

    private AiTasks.Outcome write(UUID learner, UUID id, Original o, Similar s) {
        List<Candidate> not = new ArrayList<>(practised(learner, o.subject()));
        not.addAll(practice.inClosedExams(learner));
        not.add(self(o));
        List<Candidate> written = new ArrayList<>(); // these may be like each other: the same kind of sum with other numbers
        for (AiClient.Question q : s.items()) {
            Candidate c = new Candidate(null, null, null, q.content());
            if (not.stream().anyMatch(c::like)) continue;
            written.add(c);
            practice.add(id, o.topicId(), o.topic(), q);
        }
        int n = written.size(), found = n >= ENOUGH ? 0 : bank(learner, id, o, QUESTIONS - n, written);
        if (n + found < ENOUGH) throw tooFew(n + found);
        practice.ready(id, note(n, found));
        return new AiTasks.Outcome(n, Map.of(), s.provider(), s.model());
    }

    private int bank(UUID learner, UUID id, Original o, int n, List<Candidate> written) {
        return o.topicId() == null ? 0 : practice.fromBank(learner, id, List.of(o.topicId()), null, o.difficulty(), n, Stream.concat(Stream.of(self(o)), written.stream()).toList());
    }

    private static Candidate self(Original o) { return new Candidate(null, null, o.key(), o.content()); }

    private List<Candidate> practised(UUID learner, String subject) {
        return jdbc.sql("""
                SELECT q.id, q.source_question_id AS source, q.text_key, q.content FROM practice_questions q JOIN practice_sessions s ON s.id = q.session_id
                WHERE s.learner_id = ? AND s.subject_code = ? ORDER BY s.created_at DESC, q.position LIMIT ?""").params(learner, subject, COMPARED).query(Candidate.class).list();
    }

    /** What an exam with closed answers asks too is not even named. */
    private List<String> avoid(UUID learner, String subject) {
        List<Candidate> closed = practice.inClosedExams(learner);
        return practised(learner, subject).stream().filter(c -> closed.stream().noneMatch(c::like)).map(c -> RichText.spoken(c.content())).distinct().limit(AVOID)
                .map(c -> c.length() > AVOID_LENGTH ? c.substring(0, AVOID_LENGTH) : c).toList();
    }

    private static String note(int written, int found) {
        if (written == QUESTIONS) return null;
        String from = Stream.of(written == 0 ? null : written + " câu do AI viết", found == 0 ? null : found + " câu lấy từ ngân hàng cùng chủ đề").filter(x -> x != null)
                .reduce((a, b) -> a + ", " + b).orElseThrow() + ".";
        return written + found == QUESTIONS ? from : "Chỉ có " + (written + found) + "/" + QUESTIONS + " câu: " + from;
    }

    private static ApiException tooFew(int found) {
        return new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_QUESTIONS", "Chưa đủ câu tương tự: chỉ tìm được " + found + " câu, cần ít nhất " + ENOUGH + ". Bạn luyện lại chính câu này nhé");
    }
}
