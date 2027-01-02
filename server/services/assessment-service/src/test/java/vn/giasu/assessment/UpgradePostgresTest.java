package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Data of the version before phase 6 (schema V22) goes through the later migrations, then through the API. */
class UpgradePostgresTest extends ApiPostgresTest {
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static final UUID LEARNER = UUID.randomUUID(), OTHER_LEARNER = UUID.randomUUID(), TUTOR = UUID.randomUUID(), PLAN = UUID.randomUUID(), TOPIC = UUID.randomUUID();
    static final UUID DRAFT = UUID.randomUUID(), DRAFT_QUESTION = UUID.randomUUID(), TASK = UUID.randomUUID(), PROPOSAL = UUID.randomUUID();
    static final UUID NOT_COPIED = UUID.randomUUID(), IN_PROGRESS = UUID.randomUUID(), GRADED = UUID.randomUUID(), HALF_GRADED = UUID.randomUUID();
    static final UUID PRACTICE = UUID.randomUUID(), REPORT = UUID.randomUUID();
    /** Exams whose tutor opens the answers by hand: opened while the learner works on it, opened, closed. */
    static final UUID OPENED_EARLY = UUID.randomUUID(), OPENED = UUID.randomUUID(), CLOSED = UUID.randomUUID(), THIRD_LEARNER = UUID.randomUUID();
    static List<String> before;
    /** Everything a learner has been told about a result. */
    private static final String NUMBERS = """
            SELECT concat_ws('|', a.exam_id, a.score, a.correct_count, a.total, a.submitted_at, i.position, i.option_order, i.answer, i.correct, i.answer_text, i.essay_points)
            FROM attempts a JOIN attempt_items i ON i.attempt_id = a.id ORDER BY a.exam_id, i.position""";

    static {
        postgres.start();
        DriverManagerDataSource db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("22").load().migrate();
        JdbcClient jdbc = JdbcClient.create(db);
        jdbc.sql("INSERT INTO topics (id, subject_code, level_code, name) VALUES (?, 'UPG', 'THCS', 'Chủ đề')").param(TOPIC).update();
        for (int i = 0; i < 6; i++) {
            jdbc.sql("""
                    INSERT INTO questions (id, subject_code, level_code, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                        explanation, origin, status, created_by) VALUES (gen_random_uuid(), 'UPG', 'THCS', ?, 'Chủ đề', 1, ?, 'một', 'hai', 'ba', 'bốn', 'B', 'Vì vậy',
                        'MANUAL', 'APPROVED', gen_random_uuid())""").params(TOPIC, "Câu ngân hàng " + i).update();
        }
        jdbc.sql("INSERT INTO exam_drafts (id, tutor_id, title, kind, subject_code, level_code, duration_minutes) VALUES (?, ?, 'Đề cũ', 'PERIODIC', 'UPG', 'THCS', 45)")
                .params(DRAFT, TUTOR).update();
        jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, topic_id, content, option_a, option_b, option_c, option_d, correct, explanation, version, origin, last_changed_by)
                VALUES (?, ?, 1, ?, 'Câu nháp', 'w', 'x', 'y', 'z', 'D', 'Giải', 1, 'MANUAL', 'TUTOR')""").params(DRAFT_QUESTION, DRAFT, TOPIC).update();
        jdbc.sql("""
                INSERT INTO draft_questions (id, draft_id, position, type, max_points, topic_id, content, version, origin, last_changed_by)
                VALUES (gen_random_uuid(), ?, 2, 'ESSAY', 4, ?, 'Viết bài', 1, 'MANUAL', 'TUTOR')""").params(DRAFT, TOPIC).update();
        jdbc.sql("""
                INSERT INTO draft_versions (id, draft_id, no, reason, snapshot) VALUES (gen_random_uuid(), ?, 1, 'MANUAL', ?::jsonb)""").params(DRAFT, """
                {"title":"Đề lúc đầu","kind":"PERIODIC","grade":null,"instructions":"","durationMinutes":30,"config":{},"questions":[
                  {"id":"%s","position":1,"type":"MULTIPLE_CHOICE","maxPoints":null,"topicId":"%s","topic":"Chủ đề","difficulty":2,"content":"Câu lúc đầu",
                   "options":["p","q","r","s"],"correct":"C","explanation":"","version":1,"locked":false,"reviewed":true,"origin":"MANUAL","lastChangedBy":"TUTOR",
                   "sourceQuestionId":null,"aiTaskId":null,"editedByTutor":false},
                  {"id":"%s","position":2,"type":"ESSAY","maxPoints":4.0,"topicId":"%s","topic":"Chủ đề","difficulty":2,"content":"Viết lúc đầu",
                   "options":[],"correct":null,"explanation":"","version":1,"locked":false,"reviewed":true,"origin":"MANUAL","lastChangedBy":"TUTOR",
                   "sourceQuestionId":null,"aiTaskId":null,"editedByTutor":false}]}""".formatted(DRAFT_QUESTION, TOPIC, UUID.randomUUID(), TOPIC)).update();
        jdbc.sql("""
                INSERT INTO ai_tasks (id, owner_id, draft_id, kind, client_request_id, request, requested, produced, status, finished_at)
                VALUES (?, ?, ?, 'DISTRACTORS', gen_random_uuid(), '{}', 1, 1, 'SUCCEEDED', now())""").params(TASK, TUTOR, DRAFT).update();
        String text = "{\"content\":\"Câu nháp\",\"options\":[%s,\"z\"],\"correct\":\"D\",\"explanation\":\"Giải\",\"topicId\":\"" + TOPIC + "\",\"topic\":\"Chủ đề\",\"difficulty\":2}";
        jdbc.sql("INSERT INTO ai_proposals (id, task_id, no, op, question_id, fields, before, after) VALUES (?, ?, 1, 'UPDATE', ?, '{OPTIONS}', ?::jsonb, ?::jsonb)")
                .params(PROPOSAL, TASK, DRAFT_QUESTION, text.formatted("\"w\",\"x\",\"y\""), text.formatted("\"w2\",\"x2\",\"y2\"")).update();

        exam(jdbc, NOT_COPIED, 5, false);
        exam(jdbc, IN_PROGRESS, 2, true);
        attempt(jdbc, IN_PROGRESS, "NULL", null, 2);
        item(jdbc, IN_PROGRESS, 1, "BDAC", "C", null);
        item(jdbc, IN_PROGRESS, 2, "ABCD", null, null);
        exam(jdbc, GRADED, 3, true);
        attempt(jdbc, GRADED, "now() - interval '1 day'", 6.5, 2);
        item(jdbc, GRADED, 1, "CADB", "C", true);
        item(jdbc, GRADED, 2, "ABCD", null, false);
        essay(jdbc, GRADED, 3, "Bài viết", 3.5);
        exam(jdbc, HALF_GRADED, 3, true);
        attempt(jdbc, HALF_GRADED, "now() - interval '1 day'", null, 1);
        item(jdbc, HALF_GRADED, 1, "ABCD", "A", false);
        essay(jdbc, HALF_GRADED, 2, "Đã chấm", 2.0);
        essay(jdbc, HALF_GRADED, 3, "Chưa chấm", null);

        for (UUID id : List.of(OPENED_EARLY, OPENED, CLOSED)) {
            exam(jdbc, id, 1, true);
            attempt(jdbc, id, id == OPENED_EARLY ? "NULL" : "now() - interval '2 days'", id == OPENED_EARLY ? null : 10.0, 1);
            item(jdbc, id, 1, "ABCD", "C", id == OPENED_EARLY ? null : true);
            jdbc.sql("UPDATE exams SET learner_id = ?, answer_policy = 'WHEN_RELEASED', answers_released_at = CASE WHEN ? THEN now() - interval '1 day' END WHERE id = ?")
                    .params(THIRD_LEARNER, id != CLOSED, id).update();
            jdbc.sql("UPDATE attempts SET learner_id = ? WHERE exam_id = ?").params(THIRD_LEARNER, id).update();
        }

        jdbc.sql("""
                INSERT INTO practice_sessions (id, learner_id, mode, subject_code, level_code, config, status, correct_count, score, finished_at)
                VALUES (?, ?, 'PRACTICE', 'UPG', 'THCS', '{"questionCount":2,"topicIds":[]}', 'DONE', 1, 5, now())""").params(PRACTICE, OTHER_LEARNER).update();
        for (int i = 1; i <= 2; i++) {
            jdbc.sql("""
                    INSERT INTO practice_questions (id, session_id, position, source, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct,
                        option_order, answer, is_correct, answered_at) VALUES (gen_random_uuid(), ?, ?, 'AI', ?, 'Chủ đề', 1, ?, '1', '2', '3', '4', 'B', 'DCBA', ?, ?, now())""")
                    .params(PRACTICE, i, TOPIC, "Câu luyện " + i, i == 1 ? "B" : "A", i == 1).update();
        }
        jdbc.sql("""
                INSERT INTO learning_reports (id, plan_id, tutor_id, learner_id, exam_ids, metrics, status, published_content, published_at)
                VALUES (?, ?, ?, ?, ARRAY[?], '{"exams":[{"exam":{"id":"%s","planId":"%s","tutorId":"%s","learnerId":"%s","kind":"PERIODIC","subjectCode":"UPG","levelCode":"THCS","title":"Bài cũ",
                  "topics":null,"questionCount":3,"durationMinutes":45,"instructions":"","shuffleOptions":true,"openAt":null,"dueAt":null,"answerPolicy":"AFTER_SUBMIT","answersReleasedAt":null,
                  "cancelledAt":null,"tutorComment":null,"createdAt":"2026-12-01T00:00:00Z"},"attempt":{"id":"%s","startedAt":"2026-12-01T00:00:00Z","deadlineAt":"2026-12-01T01:00:00Z",
                  "submittedAt":"2026-12-01T00:30:00Z","late":false,"correctCount":1,"total":2,"submitKind":"LEARNER","score":6.5},"percent":65.0,"averageDifficulty":1.0}],"overall":{"change":null,"trend":"NOT_COMPARABLE"},"topics":[],"warnings":[]}', 'PUBLISHED', '{"SUMMARY":"Em làm tốt"}', now())""".formatted(GRADED, PLAN, TUTOR, LEARNER, GRADED))
                .params(REPORT, PLAN, TUTOR, LEARNER, GRADED).update();
        before = jdbc.sql(NUMBERS).query(String.class).list();
    }

    static void exam(JdbcClient jdbc, UUID id, int count, boolean copied) {
        jdbc.sql("""
                INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, question_count, duration_minutes, snapshot_at)
                VALUES (?, ?, ?, ?, 'PERIODIC', 'UPG', 'THCS', 'Bài cũ', ?, 45, CASE WHEN ? THEN now() END)""").params(id, PLAN, TUTOR, LEARNER, count, copied).update();
    }

    static void attempt(JdbcClient jdbc, UUID exam, String submitted, Double score, int total) {
        jdbc.sql("INSERT INTO attempts (id, exam_id, learner_id, deadline_at, submitted_at, submit_kind, score, correct_count, total) VALUES (?, ?, ?, now() + interval '30 minutes', "
                + submitted + ", ?, ?, ?, ?)").params(exam, exam, LEARNER, submitted.equals("NULL") ? null : "LEARNER", score, submitted.equals("NULL") ? null : score == null ? 0 : 1, total).update();
    }

    static UUID question(UUID exam, int position) { return UUID.nameUUIDFromBytes((exam + "-" + position).getBytes()); }

    static void item(JdbcClient jdbc, UUID exam, int position, String order, String answer, Boolean correct) {
        jdbc.sql("""
                INSERT INTO exam_questions (id, exam_id, position, topic_id, topic, difficulty, content, option_a, option_b, option_c, option_d, correct, explanation)
                VALUES (?, ?, ?, ?, 'Chủ đề', 1, ?, 'một', 'hai', 'ba', 'bốn', 'C', 'Lời giải')""").params(question(exam, position), exam, position, TOPIC, "Câu thi " + position).update();
        jdbc.sql("INSERT INTO attempt_items (attempt_id, position, exam_question_id, option_order, answer, correct) VALUES (?, ?, ?, ?, ?, ?)")
                .params(exam, position, question(exam, position), order, answer, correct).update();
    }

    static void essay(JdbcClient jdbc, UUID exam, int position, String text, Double points) {
        jdbc.sql("INSERT INTO exam_questions (id, exam_id, position, topic_id, topic, difficulty, type, max_points, content) VALUES (?, ?, ?, ?, 'Chủ đề', 1, 'ESSAY', 4, 'Viết')")
                .params(question(exam, position), exam, position, TOPIC).update();
        jdbc.sql("INSERT INTO attempt_items (attempt_id, position, exam_question_id, option_order, answer_text, essay_points, graded_at) VALUES (?, ?, ?, 'ABCD', ?, ?, CASE WHEN ? THEN now() END)")
                .params(exam, position, question(exam, position), text, points, points != null).update();
    }

    @BeforeEach
    void period() { plan(PLAN, LEARNER, TUTOR, "UPG", "CONFIRMED", null); }

    @Test
    void resultsStayAsTheyWere() throws Exception {
        List<String> graded = before.stream().filter(r -> !r.startsWith(IN_PROGRESS.toString())).toList();
        assertEquals(graded, jdbc.sql(NUMBERS).query(String.class).list().stream().filter(graded::contains).toList());
        call(get(API + "/exams/" + GRADED + "/result"), LEARNER, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(6.5))
                .andExpect(jsonPath("$.items[0].options", contains("ba", "một", "bốn", "hai"))).andExpect(jsonPath("$.items[0].chosen").value("A"))
                .andExpect(jsonPath("$.items[0].correctOption").value("A")).andExpect(jsonPath("$.items[0].correct").value(true))
                .andExpect(jsonPath("$.items[1].chosen").isEmpty()).andExpect(jsonPath("$.items[1].correctOption").value("C"))
                .andExpect(jsonPath("$.items[2].points").value(3.5)).andExpect(jsonPath("$.items[2].text").value("Bài viết"));
        assertEquals(List.of("RIGHT", "BLANK", "PARTIAL"), outcomes(GRADED));
        assertEquals(List.of("WRONG", "PARTIAL", "WAITING"), outcomes(HALF_GRADED));
    }

    List<String> outcomes(UUID attempt) {
        return jdbc.sql("SELECT outcome FROM attempt_items WHERE attempt_id = ? ORDER BY position").param(attempt).query(String.class).list();
    }

    @Test
    void anExamInProgressGoesOnWithTheSameQuestionsAndAnswers() throws Exception {
        call(post(API + "/exams/" + IN_PROGRESS + "/start"), LEARNER, "LEARNER", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].options", contains("hai", "bốn", "một", "ba"))).andExpect(jsonPath("$.items[0].chosen").value("D"));
        call(post(API + "/exams/" + IN_PROGRESS + "/submit"), LEARNER, "LEARNER", "{\"answers\":[{\"position\":2,\"choice\":\"A\",\"version\":0}]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.score").value(5.0)).andExpect(jsonPath("$.items[0].correct").value(true)).andExpect(jsonPath("$.items[1].correct").value(false));
    }

    @Test
    void anOldExamWithoutQuestionsGetsThemAtTheStart() throws Exception {
        List<String> files = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString()); // in the bank by now: one in every question, one in every explanation
        for (String f : files) {
            jdbc.sql("INSERT INTO files (id, owner_id, client_id, name, mime, size, sha256, data) VALUES (?::uuid, gen_random_uuid(), gen_random_uuid(), 'a.png', 'image/png', 1, ?, '\\x00')").params(f, f).update();
            jdbc.sql("INSERT INTO file_uses (file_id, kind, ref_id, position) SELECT ?::uuid, 'QUESTION', id, 0 FROM questions WHERE subject_code = 'UPG'").param(f).update();
        }
        jdbc.sql("UPDATE questions SET content = content || ?, explanation = explanation || ? WHERE subject_code = 'UPG'").params(" ![](file:" + files.get(0) + ")", " ![](file:" + files.get(1) + ")").update();
        call(post(API + "/exams/" + NOT_COPIED + "/start"), LEARNER, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)))
                .andExpect(jsonPath("$.items[0].options", hasSize(4)));
        call(get("/api/v1/coursework/files/" + files.get(0)), LEARNER, "LEARNER", null).andExpect(status().isOk());
        call(get("/api/v1/coursework/files/" + files.get(1)), LEARNER, "LEARNER", null).andExpect(status().isNotFound());
        assertEquals(List.of("EXAM", "EXAM_SOLUTION"), jdbc.sql("SELECT kind FROM file_uses WHERE ref_id = ? ORDER BY 1").param(NOT_COPIED).query(String.class).list());
    }

    /** The proposal first, because going back to the old version takes the question it is about away from what it was. */
    @Test
    void oldProposalsAndOldVersionsCanStillBeTaken() throws Exception {
        call(get(API + "/drafts/" + DRAFT), TUTOR, "TUTOR", null).andExpect(jsonPath("$.questions[0].options", contains("w", "x", "y", "z")))
                .andExpect(jsonPath("$.questions[0].correct").value("D")).andExpect(jsonPath("$.questions[1].options", hasSize(0)));
        call(post(API + "/ai-tasks/" + TASK + "/proposals/decide"), TUTOR, "TUTOR", "{\"accept\":[\"" + PROPOSAL + "\"],\"reject\":[]}").andExpect(status().isOk());
        int revision = read(call(get(API + "/drafts/" + DRAFT), TUTOR, "TUTOR", null).andExpect(jsonPath("$.questions[0].options", contains("w2", "x2", "y2", "z"))), "$.draft.revision");
        call(post(API + "/drafts/" + DRAFT + "/versions/1/restore"), TUTOR, "TUTOR", "{\"revision\":" + revision + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.title").value("Đề lúc đầu")).andExpect(jsonPath("$.questions[0].content").value("Câu lúc đầu"))
                .andExpect(jsonPath("$.questions[0].options", contains("p", "q", "r", "s"))).andExpect(jsonPath("$.questions[0].correct").value("C"))
                .andExpect(jsonPath("$.questions[1].type").value("ESSAY")).andExpect(jsonPath("$.questions[1].maxPoints").value(4.0));
    }

    @Test
    void practiceAndReportsStay() throws Exception {
        call(get(API + "/practice/" + PRACTICE), OTHER_LEARNER, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.session.score").value(5.0))
                .andExpect(jsonPath("$.questions[0].options", contains("4", "3", "2", "1"))).andExpect(jsonPath("$.questions[0].chosen").value("C"))
                .andExpect(jsonPath("$.questions[0].correct").value(true)).andExpect(jsonPath("$.questions[1].correct").value(false));
        call(get(API + "/reports/" + REPORT), LEARNER, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.content.SUMMARY").value("Em làm tốt"))
                .andExpect(jsonPath("$.metrics.exams[0].percent").value(65.0));
        call(get(API + "/reports/" + REPORT), TUTOR, "TUTOR", null).andExpect(status().isOk());
    }

    @Test
    void answersOpenForWhomTheyWereOpen() throws Exception {
        call(get(API + "/exams/" + OPENED + "/result"), THIRD_LEARNER, "LEARNER", null).andExpect(jsonPath("$.attempt.score").value(10.0)).andExpect(jsonPath("$.items[0].explanation").value("Lời giải"));
        call(get(API + "/exams/" + CLOSED + "/result"), THIRD_LEARNER, "LEARNER", null).andExpect(jsonPath("$.attempt.score").value(10.0)).andExpect(jsonPath("$.items", hasSize(0)));
        call(get(API + "/exams/" + HALF_GRADED + "/result"), LEARNER, "LEARNER", null).andExpect(jsonPath("$.attempt.score").isEmpty()).andExpect(jsonPath("$.items[0].correctOption").value("C"))
                .andExpect(jsonPath("$.items[1].points").isEmpty());
        // The tutor pressed "open" while the learner was still working: closed until the learner hands in.
        call(get(API + "/exams/" + OPENED_EARLY), THIRD_LEARNER, "LEARNER", null).andExpect(jsonPath("$.exam.answersOpen").value(false));
        call(post(API + "/exams/" + OPENED_EARLY + "/questions/1/explain"), THIRD_LEARNER, "LEARNER", null).andExpect(status().isConflict());
        call(post(API + "/exams/" + OPENED_EARLY + "/submit"), THIRD_LEARNER, "LEARNER", "{\"answers\":[]}").andExpect(jsonPath("$.items[0].explanation").value("Lời giải"));
    }

    @Test
    void newWorkOnAnUpgradedDatabase() throws Exception {
        UUID learner = UUID.randomUUID(), plan = UUID.randomUUID();
        plan(plan, learner, TUTOR, "UPG", "CONFIRMED", null);
        String exam = assign(plan, TUTOR, "PERIODIC", 5);
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", "{\"answers\":[]}").andExpect(jsonPath("$.attempt.score").value(0.0))
                .andExpect(jsonPath("$.items[0].correctOption").isNotEmpty());
        call(post(API + "/practice"), learner, "LEARNER", "{\"mode\":\"PRACTICE\",\"subjectCode\":\"UPG\",\"levelCode\":\"THCS\",\"questionCount\":5,\"topicIds\":[]}").andExpect(status().is2xxSuccessful());
    }
}
