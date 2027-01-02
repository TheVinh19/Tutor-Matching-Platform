package vn.giasu.assessment.practice;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.Cell;
import vn.giasu.assessment.ai.AiClient.ExplainRequest;
import vn.giasu.assessment.ai.AiClient.Explained;
import vn.giasu.assessment.ai.AiClient.GenerateRequest;
import vn.giasu.assessment.ai.AiClient.Spec;
import vn.giasu.assessment.ai.AiClient.Written;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.ai.AiTasks.Outcome;
import vn.giasu.assessment.drafts.DraftConfig;
import vn.giasu.assessment.drafts.DraftConfig.TopicWeight;
import vn.giasu.assessment.drafts.DraftRules;
import vn.giasu.assessment.drafts.Targets;
import vn.giasu.assessment.drafts.Targets.Target;
import vn.giasu.assessment.exams.Comparison;
import vn.giasu.assessment.exams.Exams;
import vn.giasu.assessment.exams.Scoring;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.assessment.topics.Topics.Topic;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * Practice sessions of one learner. Questions come from the shared bank first and AI writes the rest; without AI the session is made from what
 * the bank has. Nothing here may help with an exam: no session while one runs, and no question of an exam whose answers are still closed.
 */
@Component
class Practice {
    enum Mode { PRACTICE, MOCK_EXAM }
    enum Again { WRONG_ONLY, SAME, WEAK_TOPICS }
    /** topicIds empty: any topic. difficulty empty: 30/50/20 percent easy, medium and hard. minutes: for a mock exam. */
    record Config(int questionCount, List<UUID> topicIds, Integer difficulty, Integer minutes) {}
    /** note: why there are fewer questions than asked for, or why there are none. correctCount and score: once it is done. */
    record Session(UUID id, Mode mode, String subjectCode, String levelCode, Integer grade, Config config, String status, String note, OffsetDateTime deadlineAt,
                   int total, int answered, Integer correctCount, Double score, UUID sourceSessionId, OffsetDateTime createdAt, OffsetDateTime finishedAt) {
        boolean done() { return status.equals("DONE"); }
    }
    record Turn(String question, String answer, boolean simulated) {}
    /** chosen and correctOption: letters as shown. The fields after chosen are empty until the learner may see them. */
    record Question(UUID id, int position, String source, String topic, int difficulty, String content, List<String> options, String chosen, Boolean correct,
                    String correctOption, String explanation, List<Turn> turns, boolean reported) {}
    /** now: business time of the server, because the clock of the learner's device may be wrong. */
    record View(Session session, OffsetDateTime now, List<Question> questions) {}
    record Choice(UUID questionId, String choice) {}
    /** weak: under 60 percent of at least 4 questions. */
    record TopicProgress(UUID topicId, String topic, int correct, int total, double percent, boolean weak) {}
    record Progress(List<TopicProgress> topics, List<Session> sessions) {}

    private record Row(UUID id, int position, String source, String topic, int difficulty, QuestionType type, String content,
                       QuestionBody body, String explanation, String optionOrder, String answer, Boolean isCorrect, String turns, boolean reported) {
        String shown(String original) { return AnswerCode.shown(type, original, optionOrder); }
        String original(String shown) { return AnswerCode.original(type, shown, optionOrder); }
        List<String> displayed() { return optionOrder.chars().mapToObj(c -> body.text((char) c)).toList(); }
    }
    /** What AI is asked for; kept with the task. */
    private record Order(UUID operationId, List<Target> targets) {}
    /** Exactly one of them is set. */
    private record Got(Written written, ApiException error) {}

    static final int MAX_QUESTIONS = 20;
    /** What ai-service takes: topics in one request, earlier follow-ups, questions to avoid. */
    private static final int MAX_TOPICS = 20;
    private static final int MAX_TURNS = 6;
    private static final int MAX_AVOID = 200;
    private static final RowMapper<Row> ROW = QuestionBody.rows(Row.class);
    private static final int PROGRESS_SESSIONS = 10;
    private static final TypeReference<List<Turn>> TURNS = new TypeReference<>() {};

    private static final String SESSION = """
            SELECT s.*, (SELECT count(*) FROM practice_questions q WHERE q.session_id = s.id)::int AS total,
                   (SELECT count(*) FROM practice_questions q WHERE q.session_id = s.id AND q.answer IS NOT NULL)::int AS answered
            FROM practice_sessions s""";
    private static final String OPEN = "status IN ('GENERATING', 'IN_PROGRESS')";
    /**
     * SQL: a question with this source and content is in an exam of the learner whose answers are not open to them. The same rule as
     * Exams.answersVisible; the content is compared too, because a tutor may have typed or changed the question.
     */
    private static final String IN_CLOSED_EXAM = """
            EXISTS (SELECT 1 FROM exam_questions x JOIN exams e ON e.id = x.exam_id LEFT JOIN attempts a ON a.exam_id = e.id
                    WHERE e.learner_id = :learner AND e.cancelled_at IS NULL AND (x.source_question_id = %s OR x.content = %s)
                      AND NOT (a.submitted_at IS NOT NULL AND (e.answer_policy <> 'WHEN_RELEASED' OR e.answers_released_at IS NOT NULL)))""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Topics topics;
    private final Exams exams;
    private final AiTasks tasks;
    private final AiClient ai;

    Practice(JdbcClient jdbc, JsonMapper json, Topics topics, Exams exams, AiTasks tasks, AiClient ai) {
        this.jdbc = jdbc;
        this.json = json;
        this.topics = topics;
        this.exams = exams;
        this.tasks = tasks;
        this.ai = ai;
    }

    // ---- making a session ----

    /** An unfinished session of the subject is given back instead of a new one, so pressing twice does not make two or take two uses of AI. */
    @Transactional
    UUID create(UUID learner, Mode mode, String subject, String level, Integer grade, Config c) {
        Optional<UUID> open = open(learner, subject);
        if (open.isPresent()) return open.get();
        List<Topic> known = topics.active(subject, level, grade);
        List<Topic> chosen = new ArrayList<>(c.topicIds().isEmpty() ? known : known.stream().filter(t -> c.topicIds().contains(t.id())).toList());
        if (known.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NO_TOPICS", "Môn và cấp này chưa có chủ đề để luyện");
        if (chosen.size() < c.topicIds().size()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOPIC", "Có chủ đề không thuộc môn, cấp và lớp này");
        Collections.shuffle(chosen); // with more topics than questions, not always the same ones are left out
        return fill(learner, mode, subject, level, grade, c, chosen.stream().limit(Math.min(MAX_TOPICS, c.questionCount())).toList(), null);
    }

    /** From a session that is over: its questions once more, or new ones on the topics that went badly. */
    @Transactional
    UUID again(UUID learner, UUID id, Again type) {
        Session s = own(learner, id, "");
        if (!s.done()) throw new ApiException(HttpStatus.CONFLICT, "PRACTICE_NOT_DONE", "Làm xong phiên này rồi mới luyện lại được");
        Optional<UUID> open = open(learner, s.subjectCode());
        if (open.isPresent()) return open.get();
        if (type == Again.WEAK_TOPICS) {
            List<TopicProgress> all = progress(learner, s.subjectCode(), s.levelCode(), s.grade()).topics();
            List<UUID> weak = Stream.of(all.stream().filter(TopicProgress::weak), all.stream().filter(t -> t.correct() < t.total()))
                    .map(t -> t.map(TopicProgress::topicId).toList()).filter(t -> !t.isEmpty()).findFirst().orElse(List.of());
            List<Topic> chosen = topics.active(s.subjectCode(), s.levelCode(), s.grade()).stream().filter(t -> weak.contains(t.id())).limit(MAX_TOPICS).toList();
            if (chosen.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NO_WEAK_TOPICS", "Chưa thấy chủ đề nào cần luyện thêm. Bạn tạo đề mới nhé");
            Config c = new Config(s.config().questionCount(), chosen.stream().map(Topic::id).toList(), s.config().difficulty(), s.config().minutes());
            return fill(learner, s.mode(), s.subjectCode(), s.levelCode(), s.grade(), c, chosen, id);
        }
        Mode mode = type == Again.WRONG_ONLY ? Mode.PRACTICE : s.mode();
        UUID copy = insert(learner, mode, s.subjectCode(), s.levelCode(), s.grade(), s.config(), id);
        if (copy == null) return open(learner, s.subjectCode()).orElseThrow();
        int copied = jdbc.sql("""
                INSERT INTO practice_questions (id, session_id, source, source_question_id, topic_id, topic, difficulty, type, content, body, passage,
                    passage_format, explanation)
                SELECT gen_random_uuid(), :copy, q.source, coalesce(q.source_question_id, q.id), q.topic_id, q.topic, q.difficulty, q.type, q.content, q.body,
                    q.passage, q.passage_format, q.explanation
                FROM practice_questions q WHERE q.session_id = :source AND q.reported_reason IS NULL AND (:all OR q.is_correct = false) AND NOT\s"""
                + IN_CLOSED_EXAM.formatted("q.source_question_id", "q.content")).param("copy", copy).param("source", id).param("all", type == Again.SAME)
                .param("learner", learner).update();
        if (copied == 0) throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PRACTICE", "Không còn câu nào của phiên này để luyện lại");
        ready(copy, null);
        return copy;
    }

    private UUID fill(UUID learner, Mode mode, String subject, String level, Integer grade, Config c, List<Topic> chosen, UUID source) {
        UUID id = insert(learner, mode, subject, level, grade, c, source);
        if (id == null) return open(learner, subject).orElseThrow();
        Integer d = c.difficulty();
        List<Target> missing = new ArrayList<>();
        for (Target t : Targets.of(new DraftConfig(c.questionCount(), d == null ? null : d == 1 ? 100 : 0, d == null ? null : d == 2 ? 100 : 0,
                d == null ? null : d == 3 ? 100 : 0, chosen.stream().map(x -> new TopicWeight(x.id(), 1)).toList(), null))) {
            int found = fromBank(learner, id, List.of(t.topicId()), t.difficulty(), t.count());
            if (found < t.count()) missing.add(new Target(t.topicId(), t.difficulty(), t.count() - found));
        }
        if (missing.isEmpty()) {
            ready(id, null);
            return id;
        }
        UUID operation = UUID.randomUUID();
        List<UUID> ids = chosen.stream().map(Topic::id).toList();
        List<String> avoid = jdbc.sql("""
                SELECT q.content FROM practice_questions q JOIN practice_sessions s ON s.id = q.session_id WHERE s.learner_id = ? AND s.subject_code = ?
                ORDER BY s.created_at DESC LIMIT ?""").params(learner, subject, MAX_AVOID).query(String.class).list();
        GenerateRequest request = new GenerateRequest(operation, learner, "LEARNER", new Spec(subject, level, grade,
                chosen.stream().map(t -> new AiClient.Topic(code(ids.indexOf(t.id())), t.name(), t.grade())).toList(),
                missing.stream().map(t -> new Cell(code(ids.indexOf(t.topicId())), t.difficulty(), t.count())).toList(), null), avoid);
        tasks.start(learner, UUID.randomUUID(), On.PRACTICE, id, "PRACTICE", new Order(operation, missing), missing.stream().mapToInt(Target::count).sum(), () -> {
            try {
                return new Got(ai.generate(request), null);
            } catch (ApiException e) {
                return new Got(null, e); // the bank may still have enough for a shorter session
            }
        }, (task, got) -> write(learner, id, chosen, got));
        return id;
    }

    /** Adds what AI wrote. Where that is not enough, the bank gives questions of the same topics whatever their difficulty. */
    private Outcome write(UUID learner, UUID id, List<Topic> chosen, Got got) {
        Session s = own(learner, id, " FOR UPDATE");
        int written = 0;
        for (AiClient.Question q : got.written() == null ? List.<AiClient.Question>of() : got.written().items()) {
            Topic t = chosen.get(Integer.parseInt(q.topic().substring(1)) - 1);
            // AI may come up with a question of an exam whose answers are still closed.
            written += jdbc.sql("""
                    INSERT INTO practice_questions (id, session_id, source, topic_id, topic, difficulty, content, body, explanation)
                    SELECT :id, :session, 'AI', :topic, :name, :difficulty, :content, :body::jsonb, :explanation WHERE NOT\s"""
                    + IN_CLOSED_EXAM.formatted("cast(NULL AS uuid)", ":content")).param("learner", learner).param("id", UUID.randomUUID()).param("session", id)
                    .param("topic", t.id()).param("name", t.name()).param("difficulty", q.difficulty()).param("content", q.content())
                    .param("body", QuestionBody.plain(q.options(), q.correct()).json()).param("explanation", q.explanation()).update();
        }
        int wanted = s.config().questionCount();
        int total = s.total() + written;
        if (total < wanted) total += fromBank(learner, id, chosen.stream().map(Topic::id).toList(), null, wanted - total);
        String reason = got.error() == null ? "AI không soạn đủ câu đạt kiểm tra." : got.error().getMessage();
        if (total == 0) {
            throw got.error() != null ? got.error() : new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_QUESTIONS", reason);
        }
        ready(id, total == wanted ? null : "Chỉ có " + total + "/" + wanted + " câu. " + reason);
        return new Outcome(written, Map.of(), got.written() == null ? null : got.written().provider(), got.written() == null ? null : got.written().model());
    }

    /** Null when the learner has an unfinished session of the subject by now. */
    private UUID insert(UUID learner, Mode mode, String subject, String level, Integer grade, Config c, UUID source) {
        UUID id = UUID.randomUUID();
        int added = jdbc.sql("""
                INSERT INTO practice_sessions (id, learner_id, mode, subject_code, level_code, grade, config, source_session_id) VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT (learner_id, subject_code) WHERE status IN ('GENERATING', 'IN_PROGRESS') DO NOTHING""")
                .params(id, learner, mode.name(), subject, level, grade, json.writeValueAsString(c), source).update();
        return added == 0 ? null : id;
    }

    /** Copies up to n questions that everybody may use, first those this learner has not practised yet. Returns how many there were. */
    private int fromBank(UUID learner, UUID session, Collection<UUID> topicIds, Integer difficulty, int n) {
        return jdbc.sql("""
                INSERT INTO practice_questions (id, session_id, source, source_question_id, topic_id, topic, difficulty, type, content, body, passage,
                    passage_format, explanation)
                SELECT gen_random_uuid(), :session, 'BANK', q.id, q.topic_id, q.topic, q.difficulty, q.type, q.content, q.body, q.passage, q.passage_format,
                    q.explanation
                FROM questions q
                WHERE q.status = 'APPROVED' AND q.type <> 'ESSAY' AND q.owner_tutor_id IS NULL AND q.topic_id IN (:topics)
                  AND (cast(:difficulty AS smallint) IS NULL OR q.difficulty = :difficulty)
                  AND NOT EXISTS (SELECT 1 FROM practice_questions p WHERE p.session_id = :session AND p.source_question_id = q.id)
                  AND NOT\s""" + IN_CLOSED_EXAM.formatted("q.id", "q.content") + """

                ORDER BY EXISTS (SELECT 1 FROM practice_questions p JOIN practice_sessions s ON s.id = p.session_id
                                 WHERE s.learner_id = :learner AND p.source_question_id = q.id), random()
                LIMIT :n""").param("session", session).param("topics", topicIds).param("difficulty", difficulty).param("learner", learner).param("n", n).update();
    }

    /** Mixes questions and options and opens the session; the time of a mock exam starts now. */
    private void ready(UUID id, String note) {
        List<Row> rows = new ArrayList<>(rows(id));
        Collections.shuffle(rows);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            jdbc.sql("UPDATE practice_questions SET position = ?, option_order = ? WHERE id = ?")
                    .params(i + 1, AnswerCode.order(r.type(), r.body(), DraftRules.tiedToOrder(r.explanation(), r.body().texts()) ? null : ThreadLocalRandom.current()),
                            r.id()).update();
        }
        jdbc.sql("""
                UPDATE practice_sessions SET status = 'IN_PROGRESS', note = left(?, 500),
                    deadline_at = CASE WHEN mode = 'MOCK_EXAM' THEN app_now() + make_interval(mins => (config ->> 'minutes')::int) END WHERE id = ?""").params(note, id).update();
    }

    // ---- working on it ----

    @Transactional
    View view(UUID learner, UUID id) {
        requireNoExam(learner);
        settle(learner);
        Session s = own(learner, id, "");
        if (s.status().equals("GENERATING")) return new View(s, AppTime.now(), List.of());
        return new View(s, AppTime.now(), rows(id).stream().map(r -> question(s, r)).toList());
    }

    /** Practice mode: right or wrong is told at once, so a question is answered once. */
    @Transactional
    View answer(UUID learner, UUID id, UUID question, String choice) {
        Session s = working(learner, id);
        if (s.mode() != Mode.PRACTICE) throw new ApiException(HttpStatus.CONFLICT, "MOCK_EXAM", "Đề thi thử chỉ chấm khi nộp bài");
        Row r = row(id, question);
        if (r.answer() != null) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ANSWERED", "Bạn đã trả lời câu này");
        String original = r.original(choice);
        if (original == null) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ANSWER", "Chưa có câu trả lời");
        jdbc.sql("UPDATE practice_questions SET answer = ?, is_correct = ?, answered_at = app_now() WHERE id = ?")
                .params(original, Marking.credit(r.type(), r.body(), original) == 1, question).update();
        if (s.answered() + 1 == s.total()) close(s);
        return view(learner, id);
    }

    /** Mock exam: answers may change until the end; choice null clears one. */
    @Transactional
    void save(UUID learner, UUID id, List<Choice> choices) {
        Session s = working(learner, id);
        if (s.mode() != Mode.MOCK_EXAM) throw new ApiException(HttpStatus.CONFLICT, "NOT_A_MOCK_EXAM", "Phiên này chấm từng câu một");
        if (over(id)) throw new ApiException(HttpStatus.CONFLICT, "TIME_OVER", "Đã hết giờ làm bài");
        put(id, choices);
    }

    /** choices: what a mock exam has not saved yet; ignored when it comes too late. Finishing again changes nothing. */
    @Transactional
    View finish(UUID learner, UUID id, List<Choice> choices) {
        requireNoExam(learner);
        Session s = own(learner, id, " FOR UPDATE");
        if (!s.done()) {
            requireOpen(s);
            if (s.mode() == Mode.MOCK_EXAM && !over(id)) put(id, choices);
            close(s);
        }
        return view(learner, id);
    }

    /** No transaction: AI may take a minute. */
    Turn ask(UUID learner, UUID id, UUID question, String message) {
        requireNoExam(learner);
        Session s = own(learner, id, "");
        Row r = visible(s, row(id, question));
        if (!r.body().classic(r.type())) throw new ApiException(HttpStatus.CONFLICT, "TYPE_NOT_FOR_AI", "AI chỉ giải thích được câu một đáp án với bốn phương án bằng chữ");
        List<Turn> before = turns(r);
        Explained x = ai.explain(new ExplainRequest(UUID.randomUUID(), learner, "LEARNER", null, s.subjectCode(), s.levelCode(), s.grade(),
                new AiClient.Target("q1", r.content(), r.body().texts(), r.body().correct(), r.explanation(), null, null), r.answer(),
                before.stream().skip(Math.max(0, before.size() - MAX_TURNS)).map(t -> new AiClient.Turn(t.question(), t.answer())).toList(), message));
        Turn turn = new Turn(message, x.text(), x.simulated());
        jdbc.sql("UPDATE practice_questions SET turns = turns || ?::jsonb WHERE id = ?").params(json.writeValueAsString(List.of(turn)), question).update();
        return turn;
    }

    /** The reason may be changed until an admin has dealt with it. */
    @Transactional
    void report(UUID learner, UUID id, UUID question, String reason) {
        Session s = own(learner, id, "");
        visible(s, row(id, question));
        jdbc.sql("UPDATE practice_questions SET reported_reason = ?, reported_at = app_now() WHERE id = ? AND report_resolved_at IS NULL").params(reason, question).update();
    }

    // ---- looking back ----

    /** The latest first. Empty filters: everything. */
    @Transactional
    List<Session> list(UUID learner, String subject, String level, Integer grade) {
        settle(learner);
        return jdbc.sql(SESSION + """
                 WHERE s.learner_id = :learner AND (cast(:subject AS varchar) IS NULL OR s.subject_code = :subject)
                  AND (cast(:level AS varchar) IS NULL OR s.level_code = :level) AND (cast(:grade AS smallint) IS NULL OR s.grade = :grade)
                ORDER BY s.created_at DESC LIMIT 50""").param("learner", learner).param("subject", subject).param("level", level).param("grade", grade)
                .query((rs, n) -> session(rs)).list();
    }

    /** From the latest sessions that are over. A question done more than once counts as it went the last time. The weakest topic comes first. */
    Progress progress(UUID learner, String subject, String level, Integer grade) {
        List<Session> latest = jdbc.sql(SESSION + """
                 WHERE s.learner_id = :learner AND s.status = 'DONE' AND s.subject_code = :subject AND s.level_code = :level AND s.grade IS NOT DISTINCT FROM :grade
                ORDER BY s.finished_at DESC LIMIT :limit""").param("learner", learner).param("subject", subject).param("level", level)
                .param("grade", grade, Types.SMALLINT).param("limit", PROGRESS_SESSIONS).query((rs, n) -> session(rs)).list();
        if (latest.isEmpty()) return new Progress(List.of(), List.of());
        List<TopicProgress> byTopic = jdbc.sql("""
                WITH last AS (SELECT DISTINCT ON (coalesce(q.source_question_id, q.id)) q.topic_id, q.is_correct
                              FROM practice_questions q JOIN practice_sessions s ON s.id = q.session_id
                              WHERE s.id IN (:sessions) AND q.is_correct IS NOT NULL ORDER BY coalesce(q.source_question_id, q.id), s.finished_at DESC)
                SELECT coalesce(m.id, t.id) AS id, coalesce(m.name, t.name) AS name, count(*) FILTER (WHERE last.is_correct)::int AS correct, count(*)::int AS total
                FROM last JOIN topics t ON t.id = last.topic_id LEFT JOIN topics m ON m.id = t.merged_into
                GROUP BY 1, 2 ORDER BY count(*) FILTER (WHERE last.is_correct)::float8 / count(*), 2""").param("sessions", latest.stream().map(Session::id).toList())
                .query((rs, n) -> {
                    int correct = rs.getInt("correct"), total = rs.getInt("total");
                    return new TopicProgress(rs.getObject("id", UUID.class), rs.getString("name"), correct, total, Scoring.percent(correct, total),
                            total >= Comparison.MIN_QUESTIONS && correct * 100.0 / total < Comparison.WEAK_PERCENT);
                }).list();
        return new Progress(byTopic, latest.reversed());
    }

    // ---- helpers ----

    /** Ends what nobody works on any more: mock exams whose time is over, and sessions whose questions never came. */
    private void settle(UUID learner) {
        jdbc.sql("SELECT id FROM practice_sessions WHERE learner_id = ? AND status = 'IN_PROGRESS' AND " + Exams.CUT_OFF + " <= app_now() FOR UPDATE").param(learner)
                .query(UUID.class).list().forEach(id -> close(own(learner, id, "")));
        jdbc.sql("""
                UPDATE practice_sessions s SET status = 'FAILED', finished_at = app_now(),
                    note = (SELECT message FROM ai_tasks t WHERE t.practice_id = s.id ORDER BY t.created_at DESC LIMIT 1)
                WHERE learner_id = ? AND status = 'GENERATING' AND NOT EXISTS (SELECT 1 FROM ai_tasks t WHERE t.practice_id = s.id AND t.status = 'RUNNING')""")
                .param(learner).update();
    }

    private Optional<UUID> open(UUID learner, String subject) {
        requireNoExam(learner);
        settle(learner);
        return jdbc.sql("SELECT id FROM practice_sessions WHERE learner_id = ? AND subject_code = ? AND " + OPEN).params(learner, subject).query(UUID.class).optional();
    }

    /** The one place that ends a session. The caller holds the lock on it. A question left out of a mock exam is wrong, in practice it does not count. */
    private void close(Session s) {
        if (s.mode() == Mode.MOCK_EXAM) {
            for (Row r : rows(s.id())) {
                jdbc.sql("UPDATE practice_questions SET is_correct = ?, answered_at = coalesce(answered_at, app_now()) WHERE id = ?")
                        .params(Marking.credit(r.type(), r.body(), r.answer()) == 1, r.id()).update();
            }
        }
        int correct = jdbc.sql("SELECT count(*) FROM practice_questions WHERE session_id = ? AND is_correct").param(s.id()).query(Integer.class).single();
        jdbc.sql("UPDATE practice_sessions SET status = 'DONE', correct_count = ?, score = ?, finished_at = least(app_now(), deadline_at) WHERE id = ?")
                .params(correct, Scoring.score(correct * Scoring.FULL / s.total()), s.id()).update();
    }

    private void put(UUID id, List<Choice> choices) {
        for (Choice c : choices) {
            Row r = row(id, c.questionId());
            jdbc.sql("UPDATE practice_questions SET answer = ?, answered_at = app_now() WHERE id = ?").params(r.original(c.choice()), r.id()).update();
        }
    }

    private boolean over(UUID id) {
        return jdbc.sql("SELECT " + Exams.CUT_OFF + " <= app_now() FROM practice_sessions WHERE id = ?").param(id).query(Boolean.class).single();
    }

    private Session working(UUID learner, UUID id) {
        requireNoExam(learner);
        Session s = own(learner, id, " FOR UPDATE");
        requireOpen(s);
        return s;
    }

    private static void requireOpen(Session s) {
        if (!s.status().equals("IN_PROGRESS")) throw new ApiException(HttpStatus.CONFLICT, "PRACTICE_CLOSED", "Phiên luyện tập này không mở để trả lời");
    }

    private void requireNoExam(UUID learner) {
        if (exams.taking(learner)) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_IN_PROGRESS", "Bạn đang làm bài kiểm tra. Nộp bài xong rồi luyện tập tiếp nhé");
        }
    }

    /** Whether the learner may see the right answer: in practice once it is answered, in a mock exam once it is over. */
    private static boolean open(Session s, Row r) { return s.mode() == Mode.PRACTICE ? r.answer() != null : s.done(); }

    private static Row visible(Session s, Row r) {
        if (!open(s, r)) throw new ApiException(HttpStatus.CONFLICT, "NOT_ANSWERED", s.mode() == Mode.PRACTICE ? "Trả lời câu này trước đã" : "Nộp bài thi thử trước đã");
        return r;
    }

    private Question question(Session s, Row r) {
        boolean open = open(s, r);
        return new Question(r.id(), r.position(), r.source(), r.topic(), r.difficulty(), r.content(), r.displayed(), r.shown(r.answer()), open ? r.isCorrect() : null,
                open ? r.shown(r.body().correct()) : null, open ? r.explanation() : null, open ? turns(r) : List.of(), r.reported());
    }

    private List<Turn> turns(Row r) { return json.readValue(r.turns(), TURNS); }

    private List<Row> rows(UUID session) {
        return jdbc.sql("SELECT *, reported_reason IS NOT NULL AS reported FROM practice_questions WHERE session_id = ? ORDER BY position").param(session)
                .query(ROW).list();
    }

    private Row row(UUID session, UUID question) {
        return rows(session).stream().filter(r -> r.id().equals(question)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QUESTION_NOT_FOUND", "Không tìm thấy câu hỏi này"));
    }

    /** Somebody else's session looks the same as none. */
    private Session own(UUID learner, UUID id, String lock) {
        if (!lock.isEmpty()) jdbc.sql("SELECT 1 FROM practice_sessions WHERE id = ?" + lock).param(id).query(Integer.class).optional();
        return jdbc.sql(SESSION + " WHERE s.id = ? AND s.learner_id = ?").params(id, learner).query((rs, n) -> session(rs)).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRACTICE_NOT_FOUND", "Không tìm thấy phiên luyện tập"));
    }

    private Session session(ResultSet rs) throws SQLException {
        BigDecimal score = rs.getBigDecimal("score");
        return new Session(rs.getObject("id", UUID.class), Mode.valueOf(rs.getString("mode")), rs.getString("subject_code"), rs.getString("level_code"),
                rs.getObject("grade", Integer.class), json.readValue(rs.getString("config"), Config.class), rs.getString("status"), rs.getString("note"),
                rs.getObject("deadline_at", OffsetDateTime.class), rs.getInt("total"), rs.getInt("answered"), rs.getObject("correct_count", Integer.class),
                score == null ? null : score.doubleValue(), rs.getObject("source_session_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class));
    }

    private static String code(int index) { return "t" + (index + 1); }
}
