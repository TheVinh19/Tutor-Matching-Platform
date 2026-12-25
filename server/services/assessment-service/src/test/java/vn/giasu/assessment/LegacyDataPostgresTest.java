package vn.giasu.assessment;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.time.DemoJob;

/**
 * Data written by the version already deployed (schema V2) goes through the later migrations, then through the API:
 * exams not started, in progress, submitted and submitted late, all with shuffled options.
 */
class LegacyDataPostgresTest extends ApiPostgresTest {
    @Autowired List<DemoJob> jobs;
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static final UUID LEARNER = UUID.randomUUID();
    static final UUID TUTOR = UUID.randomUUID();
    static final UUID PLAN = UUID.randomUUID();
    static final UUID SUBMITTED = UUID.randomUUID();
    static final UUID LATE = UUID.randomUUID();
    static final UUID IN_PROGRESS = UUID.randomUUID();
    static final UUID OVERDUE = UUID.randomUUID();
    static final UUID WAITING = UUID.randomUUID();

    static {
        postgres.start();
        DriverManagerDataSource db = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(db).target("2").load().migrate();
        JdbcClient jdbc = JdbcClient.create(db);
        String[] topics = {"Hình học", " hình  học", "HÌNH HỌC", "Đại số", "Đại số", "Hình học", "Đại số"};
        for (int i = 0; i < 7; i++) {
            jdbc.sql("""
                    INSERT INTO questions (id, subject_code, level_code, topic, difficulty, content, option_a, option_b, option_c, option_d,
                        correct, explanation, origin, status, created_by, created_at) VALUES (?, 'OLD', 'THCS', ?, ?, ?, 'một', 'hai', 'ba', 'bốn',
                        ?, 'Vì vậy', 'MANUAL', 'APPROVED', gen_random_uuid(), now() + make_interval(secs => ?))""")
                    .params(question(i), topics[i], i % 3 + 1, "Câu cũ " + i, String.valueOf("ABCD".charAt(i % 4)), i).update();
        }
        exam(jdbc, SUBMITTED, "PLACEMENT", 5, null);
        attempt(jdbc, SUBMITTED, 5, 3, "now() - interval '3 days'", false);
        exam(jdbc, LATE, "FINAL", 7, null);
        attempt(jdbc, LATE, 7, 1, "now() - interval '1 day'", true);
        exam(jdbc, IN_PROGRESS, "PERIODIC", 5, null);
        attempt(jdbc, IN_PROGRESS, 5, 0, "NULL", false);
        exam(jdbc, OVERDUE, "PERIODIC", 5, null);
        attempt(jdbc, OVERDUE, 5, 0, "NULL", false);
        jdbc.sql("UPDATE attempts SET deadline_at = date_trunc('second', now()) - interval '2 days' WHERE id = ?").param(OVERDUE).update();
        exam(jdbc, WAITING, "PERIODIC", 5, null);
        exam(jdbc, UUID.randomUUID(), "PERIODIC", 5, "đại số");
    }

    static UUID question(int i) { return UUID.nameUUIDFromBytes(("old-question-" + i).getBytes()); }

    static void exam(JdbcClient jdbc, UUID id, String kind, int count, String topics) {
        jdbc.sql("""
                INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, topics, question_count, duration_minutes)
                VALUES (?, ?, ?, ?, ?, 'OLD', 'THCS', 'Bài cũ', ?, ?, 30)""").params(id, PLAN, TUTOR, LEARNER, kind, topics, count).update();
    }

    /** Shows original C, A, D, B in this order. The first `correct` answers are right, the rest wrong; no answers while in progress. */
    static void attempt(JdbcClient jdbc, UUID exam, int total, int correct, String submittedAt, boolean late) {
        boolean done = !submittedAt.equals("NULL");
        jdbc.sql("INSERT INTO attempts (id, exam_id, learner_id, deadline_at, submitted_at, late, correct_count, total) VALUES (?, ?, ?, "
                        + "now() + interval '30 minutes', " + submittedAt + ", ?, ?, ?)")
                .params(exam, exam, LEARNER, late, done ? correct : null, total).update();
        for (int i = 0; i < total; i++) {
            String right = String.valueOf("ABCD".charAt(i % 4));
            String wrong = String.valueOf("ABCD".charAt((i + 1) % 4));
            jdbc.sql("INSERT INTO attempt_items (attempt_id, position, question_id, option_order, answer, correct) VALUES (?, ?, ?, 'CADB', ?, ?)")
                    .params(exam, i + 1, question(i), done ? (i < correct ? right : wrong) : null, done ? i < correct : null).update();
        }
    }

    @Test
    void everyOldTopicStringIsLinkedToOneTopic() {
        assertEquals(0, jdbc.sql("SELECT count(*) FROM questions WHERE topic_id IS NULL").query(Integer.class).single());
        assertEquals(List.of("Hình học:4", "Đại số:3"), jdbc.sql("""
                SELECT t.name || ':' || count(*) FROM questions q JOIN topics t ON t.id = q.topic_id AND t.name = q.topic
                GROUP BY t.name ORDER BY count(*) DESC""").query(String.class).list());
    }

    @Test
    void submittedExamsKeepTheirScoreAnswersAndLateMark() throws Exception {
        call(get(API + "/exams/" + SUBMITTED + "/result"), LEARNER, "LEARNER", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.percent").value(60.0)).andExpect(jsonPath("$.attempt.score").value(6.0))
                .andExpect(jsonPath("$.attempt.correctCount").value(3)).andExpect(jsonPath("$.attempt.late").value(false))
                .andExpect(jsonPath("$.attempt.submitKind").value("LEARNER")).andExpect(jsonPath("$.items", hasSize(5)))
                // question 0: right answer A, shown as B because the order is C, A, D, B
                .andExpect(jsonPath("$.items[0].options[0]").value("ba")).andExpect(jsonPath("$.items[0].correctOption").value("B"))
                .andExpect(jsonPath("$.items[0].chosen").value("B")).andExpect(jsonPath("$.items[0].correct").value(true))
                .andExpect(jsonPath("$.items[4].correct").value(false));
        call(get(API + "/exams/" + LATE + "/result"), TUTOR, "TUTOR", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.percent").value(14.3)).andExpect(jsonPath("$.attempt.score").value(1.43))
                .andExpect(jsonPath("$.attempt.late").value(true));
        // Counted again from the copied questions: the same numbers as the stored ones.
        assertEquals(0, jdbc.sql("""
                SELECT count(*) FROM attempts a WHERE submitted_at IS NOT NULL AND correct_count IS DISTINCT FROM (
                    SELECT count(*) FROM attempt_items i JOIN exam_questions q ON q.id = i.exam_question_id
                    WHERE i.attempt_id = a.id AND i.answer = q.correct)""").query(Integer.class).single());
    }

    @Test
    void anExamInProgressContinuesWithTheSameQuestions() throws Exception {
        call(post(API + "/exams/" + IN_PROGRESS + "/start"), LEARNER, "LEARNER", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.attemptId").value(IN_PROGRESS.toString())).andExpect(jsonPath("$.items", hasSize(5)))
                .andExpect(jsonPath("$.items[1].content").value("Câu cũ 1")).andExpect(jsonPath("$.items[1].options[3]").value("hai"));
        assertEquals("true", jdbc.sql("SELECT (submit_kind IS NULL AND score IS NULL)::text FROM attempts WHERE id = ?").param(IN_PROGRESS)
                .query(String.class).single());
    }

    /** The old version kept answers in the browser only, so there is nothing to grade; it must not count as the latest exam either. */
    @Test
    void anExamLeftOpenLongAgoClosesOnceAtItsDeadline() throws Exception {
        jobs.forEach(DemoJob::runDue);
        jobs.forEach(DemoJob::runDue);
        call(get(API + "/exams/" + OVERDUE + "/result"), LEARNER, "LEARNER", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.submitKind").value("AUTO")).andExpect(jsonPath("$.attempt.score").value(0.0))
                .andExpect(jsonPath("$.attempt.late").value(false));
        assertEquals("1|1", jdbc.sql("""
                SELECT (SELECT count(*) FROM attempts WHERE id = :id AND submitted_at = deadline_at) || '|'
                    || (SELECT count(*) FROM outbox WHERE event_key = :id::text)""").param("id", OVERDUE).query(String.class).single());
    }

    @Test
    void anExamNotStartedPicksItsQuestionsOnceAtTheStart() throws Exception {
        assertEquals(0, jdbc.sql("SELECT count(*) FROM exam_questions WHERE exam_id = ?").param(WAITING).query(Integer.class).single());
        call(post(API + "/exams/" + WAITING + "/start"), LEARNER, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)));
        call(post(API + "/exams/" + WAITING + "/start"), LEARNER, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)));
        assertEquals(5, jdbc.sql("SELECT count(*) FROM exam_questions q JOIN exams e ON e.id = q.exam_id WHERE e.id = ? AND e.snapshot_at IS NOT NULL")
                .param(WAITING).query(Integer.class).single());
    }
}
