package vn.giasu.assessment.mistakes;

import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.exams.Exams;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.practice.Practice;
import vn.giasu.assessment.practice.SimilarPractice;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;

/**
 * Every answer a learner has given whose right answer they may see now: in exams, in practice and in homework. It is read each time and never kept, so a
 * corrected mark counts at once and closed answers are gone at once.
 */
@Component
class Answers {
    /** SIMILAR: a session of questions like this one, which counts as one answer to it. */
    enum Source { EXAM, PRACTICE, MOCK_EXAM, HOMEWORK, SIMILAR }
    /** One answer. ref: the attempt, the practice question or the submission; item: the question in the exam or the homework. */
    record Ref(@NotNull Source source, @NotNull UUID ref, UUID item) {
        boolean of(Full a) { return equals(new Ref(a.source(), a.ref(), a.item())); }
        boolean of(Short a) { return equals(new Ref(a.source(), a.ref(), a.item())); }
    }
    /** Enough to say how well a question sits. topicId, topic: a merged topic is the one that replaced it; empty for a question typed into homework. */
    record Short(String textKey, Source source, OffsetDateTime at, Outcome outcome, String subjectCode, QuestionType type, UUID topicId, String topic, UUID ref, UUID item) {}
    /** Questions like one that was wrong. at: empty until the session is over. total: those that were answered and not reported. */
    record Similar(UUID id, String textKey, Source kind, UUID ref, UUID item, OffsetDateTime at, int hits, int total) {
        private static final int RIGHT_PERCENT = 80;
        Ref of() { return new Ref(kind, ref, item); }
        /** Empty: too few to say anything. */
        Outcome outcome() { return at == null || total < SimilarPractice.ENOUGH ? null : hits * 100 >= total * RIGHT_PERCENT ? Outcome.RIGHT : Outcome.WRONG; }
    }
    /**
     * from, fromRef, fromItem, fromQuestion: what a practice question made of it is a copy of. home: the exam, session or homework. no: the attempt or the
     * submission. place: of the question there. answer: in original letters. comment: what the tutor wrote to it.
     */
    record Full(String textKey, Source source, OffsetDateTime at, Outcome outcome, String subjectCode, String levelCode, Integer grade, UUID topicId, String topic, int difficulty,
                QuestionType type, String content, QuestionBody body, String passage, String passageFormat, String explanation, boolean explanationOpen, String optionOrder,
                String answer, String answerText, String comment, String from, UUID fromRef, UUID fromItem, UUID fromQuestion, UUID home, int no, int place, String title, UUID ref, UUID item) {}

    /**
     * SQL. Before the tutor has handed an attempt back, or while its score is closed, an essay waits and another question has its own mark only, as the result page shows it.
     * Practice leaves out what an exam with closed answers asks too, what the learner says is wrong, and similar questions, see {@link #similar}. Of homework the last submission that was handed
     * back counts, with the questions as they were then: the points of the tutor, else of the server; an essay without points of its own tells nothing.
     */
    private static final String ANSWERS = """
            SELECT x.text_key, 'EXAM' AS source, a.submitted_at AS at, CASE WHEN a.score IS NOT NULL AND a.score_visible_at <= app_now() THEN i.outcome WHEN x.type = 'ESSAY' THEN 'WAITING'
                    WHEN i.credit >= 1 THEN 'RIGHT' WHEN i.credit > 0 THEN 'PARTIAL' WHEN i.answer IS NULL THEN 'BLANK' ELSE 'WRONG' END AS outcome,
                e.subject_code, e.level_code, NULL::int AS grade, x.topic_id, x.topic, x.difficulty, x.type, x.content, x.body, x.passage, x.passage_format, x.explanation,
                %1$s AS explanation_open, i.option_order, i.answer, i.answer_text, CASE WHEN a.score IS NOT NULL AND a.score_visible_at <= app_now() THEN i.essay_comment END AS comment,
                'EXAM' AS "from", x.id AS from_ref, NULL::uuid AS from_item, x.id AS from_question, e.id AS home, a.no, i.position AS place, e.title, a.id AS ref, x.id AS item
            FROM attempts a JOIN exams e ON e.id = a.exam_id JOIN attempt_items i ON i.attempt_id = a.id JOIN exam_questions x ON x.id = i.exam_question_id
            WHERE a.learner_id = :learner AND a.submitted_at IS NOT NULL AND e.cancelled_at IS NULL AND %2$s
            UNION ALL
            SELECT q.text_key, CASE s.mode WHEN 'PRACTICE' THEN 'PRACTICE' ELSE 'MOCK_EXAM' END, q.answered_at, q.outcome, s.subject_code, s.level_code, s.grade, q.topic_id, q.topic,
                q.difficulty, q.type, q.content, q.body, q.passage, q.passage_format, q.explanation, %3$s, q.option_order, q.answer, NULL, NULL,
                q.source, q.source_ref, q.source_item, coalesce(q.source_question_id, q.id), s.id, 1, q.position, NULL, q.id, NULL
            FROM practice_sessions s JOIN practice_questions q ON q.session_id = s.id
            WHERE s.learner_id = :learner AND q.outcome IS NOT NULL AND q.reported_reason IS NULL AND s.origin <> 'SIMILAR' AND %4$s
              AND NOT EXISTS (SELECT 1 FROM exam_questions x JOIN exams e ON e.id = x.exam_id WHERE e.learner_id = :learner AND e.cancelled_at IS NULL AND NOT %2$s AND x.text_key = q.text_key)
            UNION ALL
            SELECT question_key(w.type, w.content, w.body, ''), 'HOMEWORK', s.submitted_at, w.outcome, p.subject_code, p.level_code, NULL, b.topic_id, b.topic, coalesce(b.difficulty, 2), w.type,
                w.content, w.body, '', 'PLAIN', w.explanation, true, NULL, CASE WHEN w.type <> 'ESSAY' THEN w.answer END, CASE WHEN w.type = 'ESSAY' THEN w.answer END, g.marks -> 'notes' ->> w.id,
                'HOMEWORK', s.id, w.id::uuid, w.id::uuid, h.id, s.no, w.place, h.title, s.id, w.id::uuid
            FROM homework h JOIN class_plans p ON p.plan_id = h.plan_id
                JOIN LATERAL (SELECT * FROM submissions s WHERE s.homework_id = h.id AND s.state = 'RETURNED' ORDER BY s.no DESC LIMIT 1) s ON true
                JOIN homework_versions v ON v.homework_id = h.id AND v.no = s.version_no
                LEFT JOIN LATERAL (SELECT marks FROM grade_versions g WHERE g.submission_id = s.id ORDER BY g.no DESC LIMIT 1) g ON true
                CROSS JOIN LATERAL (
                    SELECT r.*, CASE WHEN r.points >= r.most THEN 'RIGHT' WHEN r.points > 0 THEN 'PARTIAL' WHEN r.nothing THEN 'BLANK' WHEN r.points = 0 THEN 'WRONG'
                        WHEN r.own THEN 'RIGHT' WHEN NOT r.own THEN 'WRONG' END AS outcome
                    FROM (SELECT j.q ->> 'id' AS id, j.n::int AS place, CASE j.q ->> 'type' WHEN 'OPEN' THEN 'ESSAY' ELSE j.q ->> 'type' END AS type, coalesce(j.q ->> 'content', '') AS content,
                            coalesce(j.q ->> 'explanation', '') AS explanation, (j.q ->> 'bankId')::uuid AS bank, nullif(btrim(s.answers ->> (j.q ->> 'id')), '') AS answer,
                            coalesce(g.marks -> 'points' ->> (j.q ->> 'id'), s.auto_marks -> 'points' ->> (j.q ->> 'id'))::numeric AS points, (j.q ->> 'points')::numeric AS most,
                            (s.auto_marks -> 'right' ->> (j.q ->> 'id'))::boolean AS own,
                            nullif(btrim(s.answers ->> (j.q ->> 'id')), '') IS NULL AND (j.q ->> 'type' <> 'OPEN' OR btrim(s.text) = ''
                                AND NOT EXISTS (SELECT 1 FROM file_uses u WHERE u.kind = 'SUBMISSION' AND u.ref_id = s.id)) AS nothing,
                            jsonb_build_object('format', 'PLAIN', 'correct', j.q -> 'correct', 'fixedOrder', false, 'options', coalesce((SELECT jsonb_agg(jsonb_build_object('id', chr(64 + o.n::int),
                                'text', o.text) ORDER BY o.n) FROM jsonb_array_elements_text(j.q -> 'options') WITH ORDINALITY o(text, n)), '[]')) AS body
                          FROM jsonb_array_elements(v.content -> 'questions') WITH ORDINALITY j(q, n)) r) w
                LEFT JOIN questions b ON b.id = w.bank
            WHERE h.learner_id = :learner AND h.solution_released_at IS NOT NULL AND h.status <> 'CANCELLED' AND w.outcome IS NOT NULL"""
            .formatted(Exams.EXPLANATIONS_OPEN, Exams.ANSWERS_OPEN, Practice.SOURCE_EXPLANATIONS_OPEN, Practice.SOURCE_ANSWERS_OPEN);
    private static final String TOPICS = " LEFT JOIN topics t ON t.id = a.topic_id LEFT JOIN topics m ON m.id = t.merged_into ";
    private static final String TOPIC = "coalesce(m.id, t.id) AS topic_id, coalesce(m.name, t.name) AS topic";

    private static final RowMapper<Full> FULL = QuestionBody.rows(Full.class);
    private final JdbcClient jdbc;

    Answers(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** In the order they were given. */
    List<Short> of(UUID learner) {
        return jdbc.sql("SELECT a.text_key, a.source, a.at, a.outcome, a.subject_code, a.type, " + TOPIC + ", a.ref, a.item FROM (" + ANSWERS + ") a" + TOPICS + "ORDER BY a.at, a.from_ref, a.place")
                .param("learner", learner).query(Short.class).list();
    }

    /** The latest first, whether the answer they are for is open or not. */
    List<Similar> similar(UUID learner) {
        return jdbc.sql("""
                SELECT s.id, s.source_key AS text_key, s.source_kind AS kind, s.source_ref AS ref, s.source_item AS item, CASE s.status WHEN 'DONE' THEN s.finished_at END AS at,
                    count(*) FILTER (WHERE q.outcome = 'RIGHT' AND q.reported_reason IS NULL)::int AS hits, count(*) FILTER (WHERE q.outcome IS NOT NULL AND q.reported_reason IS NULL)::int AS total
                FROM practice_sessions s LEFT JOIN practice_questions q ON q.session_id = s.id WHERE s.learner_id = ? AND s.origin = 'SIMILAR'
                GROUP BY s.id ORDER BY s.created_at DESC""").param(learner).query(Similar.class).list();
    }

    /** All there is to these questions, the latest answer first. */
    List<Full> full(UUID learner, List<String> keys) {
        return keys.isEmpty() ? List.of() : jdbc.sql("SELECT a.text_key, a.source, a.at, a.outcome, a.subject_code, a.level_code, a.grade, " + TOPIC + """
                , a.difficulty, a.type, a.content, a.body, a.passage, a.passage_format, a.explanation, a.explanation_open, a.option_order, a.answer, a.answer_text, a.comment,
                a."from", a.from_ref, a.from_item, a.from_question, a.home, a.no, a.place, a.title, a.ref, a.item FROM (""" + ANSWERS + ") a" + TOPICS + "WHERE a.text_key IN (:keys) ORDER BY a.at DESC, a.place")
                .param("learner", learner).param("keys", keys).query(FULL).list();
    }
}
