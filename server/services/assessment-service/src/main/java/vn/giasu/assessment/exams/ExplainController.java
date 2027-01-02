package vn.giasu.assessment.exams;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.ExplainRequest;
import vn.giasu.assessment.ai.AiClient.Explained;
import vn.giasu.assessment.ai.AiClient.Target;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Exams.Exam;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.exams.Releases.Seen;
import vn.giasu.common.web.ApiException;

/** AI explains one answer of an exam to its learner or tutor, as soon as that person may see the right answers. */
@RestController
class ExplainController {
    record Explanation(String text, boolean simulated) {}
    private record Question(UUID id, QuestionType type, String content, QuestionBody body, String explanation, String answer) {}

    /**
     * Wrong answers AI is explaining right now, so that two devices asking at once do not pay twice.
     * shortcut: known to this instance only, keep it in the database once the service runs more than one.
     */
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private static final RowMapper<Question> QUESTION = QuestionBody.rows(Question.class);
    private final JdbcClient jdbc;
    private final Exams exams;
    private final AiClient ai;

    ExplainController(JdbcClient jdbc, Exams exams, AiClient ai) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.ai = ai;
    }

    /** No transaction: AI may take a minute. The sample text of the mock provider is not kept, so a real explanation can replace it. */
    @PostMapping("/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/explain")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    Explanation explain(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID attemptId, @PathVariable int position) {
        return explain(jwt, id, e -> exams.attempt(e.id(), attemptId), position);
    }

    /** For a tab opened before requests named the attempt. */
    @PostMapping("/api/v1/assessments/exams/{id}/questions/{position}/explain")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    Explanation explain(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int position) {
        return explain(jwt, id, e -> exams.only(e).orElse(null), position);
    }

    private Explanation explain(Jwt jwt, UUID id, Function<Exam, AttemptSummary> which, int position) {
        UUID caller = UUID.fromString(jwt.getSubject());
        Exam e = exams.get(id);
        boolean learner = caller.equals(e.learnerId());
        if (!learner && !caller.equals(e.tutorId())) throw Exams.notFound();
        AttemptSummary a = which.apply(e);
        Seen seen = Releases.seen(e, a, learner);
        if (!seen.answers()) throw new ApiException(HttpStatus.CONFLICT, "ANSWERS_CLOSED", "Đáp án của bài này chưa được mở");
        Question q = jdbc.sql("""
                SELECT q.id, q.type, q.content, q.body, q.explanation, i.answer
                FROM attempt_items i JOIN exam_questions q ON q.id = i.exam_question_id 
                WHERE i.attempt_id = ? AND i.position = ? AND q.type <> 'ESSAY'""")
                .params(a.id(), position).query(QUESTION).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QUESTION_NOT_FOUND", "Không tìm thấy câu hỏi này"));
        if (!q.body().classic(q.type())) throw new ApiException(HttpStatus.CONFLICT, "TYPE_NOT_FOR_AI", "AI chỉ giải thích được câu một đáp án với bốn phương án bằng chữ");
        String chosen = q.answer() == null ? "-" : q.answer();
        boolean solution = seen.explanations(); // closed: AI must not know it, and a text AI wrote from it stays hidden
        Explanation told = told(caller, learner, e, position, q, chosen, solution);
        Seen now = Releases.seen(exams.get(id), a, learner); // the tutor may have closed them while AI was writing
        if (!now.answers()) throw new ApiException(HttpStatus.CONFLICT, "ANSWERS_CLOSED", "Đáp án của bài này vừa được đóng");
        if (solution && !now.explanations()) throw new ApiException(HttpStatus.CONFLICT, "EXPLANATIONS_CLOSED", "Lời giải của bài này vừa được đóng. Bấm lại để AI giải thích không dựa vào lời giải");
        return told;
    }

    private Explanation told(UUID caller, boolean learner, Exam e, int position, Question q, String chosen, boolean solution) {
        Optional<Explanation> kept = kept(q.id(), chosen, solution);
        if (kept.isPresent()) return kept.get();
        String key = q.id() + chosen + solution;
        if (!running.add(key)) throw new ApiException(HttpStatus.CONFLICT, "AI_RUNNING", "AI đang giải thích câu này. Chờ vài giây rồi bấm lại nhé");
        try {
            return kept(q.id(), chosen, solution).orElseGet(() -> { // the one before may just have finished
                Explained x = ai.explain(new ExplainRequest(UUID.randomUUID(), caller, learner ? "LEARNER" : "TUTOR", learner ? null : e.learnerId(), e.subjectCode(),
                        e.levelCode(), null, new Target("q" + position, q.content(), q.body().texts(), q.body().correct(),
                        solution ? q.explanation() : "", null, null), q.answer(), List.of(), null));
                if (!x.simulated()) {
                    jdbc.sql("INSERT INTO answer_explanations (exam_question_id, chosen, with_solution, text) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING").params(q.id(), chosen, solution, x.text()).update();
                }
                return new Explanation(x.text(), x.simulated());
            });
        } finally {
            running.remove(key);
        }
    }

    private Optional<Explanation> kept(UUID question, String chosen, boolean solution) {
        return jdbc.sql("SELECT text FROM answer_explanations WHERE exam_question_id = ? AND chosen = ? AND with_solution = ?").params(question, chosen, solution).query(String.class).optional()
                .map(text -> new Explanation(text, false));
    }
}
