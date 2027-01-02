package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;

/** Numbers about one exam, over every class it was given to, against a table made by hand. */
class ExamStatsPostgresTest extends NotebookPostgresTest {
    private static final String TWO = UUID.randomUUID().toString();
    private final List<Course> classes = new ArrayList<>();
    private String subject, draft, second;

    @BeforeEach
    void start() {
        subject = null;
        classes.clear();
    }

    /** Learners in the same subject, each in a class of their own; the first is the one the helpers speak for. */
    private void learners(String code, int n) throws Exception {
        subject = code;
        use(code);
        second = topic(code, "Hình học");
        classes.add(course);
        for (int i = 1; i < n; i++) {
            Course c = course(tutor, code);
            plan(c.plan(), c.learner(), tutor, code, "CONFIRMED", null);
            classes.add(c);
        }
    }

    private int revision() throws Exception { return read(as(get(API + "/drafts/" + draft), null), "$.draft.revision"); }

    private String add(String content, String topicId, int difficulty, String section) throws Exception {
        String body = content.equals(ESSAY) ? "\"type\":\"ESSAY\",\"maxPoints\":4" : "\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\",\"explanation\":\"Vì vậy\"";
        as(post(API + "/drafts/" + draft + "/questions"), "{\"question\":{\"topicId\":\"%s\",\"content\":\"%s\",\"difficulty\":%d,%s}%s}".formatted(topicId, content, difficulty, body, section == null ? "" : ",\"sectionId\":\"" + section + "\""))
                .andExpect(status().isCreated());
        return jdbc.sql("SELECT id::text FROM draft_questions WHERE draft_id = ?::uuid AND content = ?").params(draft, content).query(String.class).single();
    }

    private String give(int learner, String more) throws Exception {
        return read(as(post(API + "/drafts/" + draft + "/assign"), "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false%s}".formatted(UUID.randomUUID(), classes.get(learner).plan(), revision(), more))
                .andExpect(status().isCreated()), "$.examId");
    }

    private String takes(int learner, String exam, String... answers) throws Exception {
        course = classes.get(learner);
        taken(exam, answers);
        return jdbc.sql("SELECT id::text FROM attempts WHERE exam_id = ?::uuid ORDER BY no DESC LIMIT 1").param(exam).query(String.class).single();
    }

    private ResultActions stats() throws Exception { return as(get(API + "/drafts/" + draft + "/stats"), null).andExpect(status().isOk()); }

    private static String count(int answers, int right, int partial, int wrong, int blank, int waiting) {
        return "{answers=%d, right=%d, partial=%d, wrong=%d, blank=%d, waiting=%d}".formatted(answers, right, partial, wrong, blank, waiting);
    }

    private static ResultMatcher counts(String path, String... counts) {
        return r -> assertEquals(List.of(counts), ((List<?>) JsonPath.read(r.getResponse().getContentAsString(), path)).stream().map(Object::toString).toList(), path);
    }

    private void times(String attempt, int... seconds) {
        for (int i = 0; i < seconds.length; i++) {
            jdbc.sql("INSERT INTO attempt_times (attempt_id, tab_id, position, seconds, updated_at) SELECT id, 't', ?, ?, submitted_at FROM attempts WHERE id = ?::uuid").params(i + 1, seconds[i], attempt).update();
        }
    }

    /*
     * Two classes, three attempts. Q1 is in the first section about algebra, Q2 and the essay in the second about geometry. Q2 is changed between the classes.
     *            Q1      Q2 (1)  Q2 (2)  essay
     * class 1/1  right   wrong           blank
     * class 1/2  right   right           blank    counts for the score only
     * class 2/1  blank           right   waits
     */
    @Test
    void theTableMadeByHand() throws Exception {
        learners("ST1", 2);
        draft = read(as(post(API + "/drafts"), "{\"planId\":\"" + course.plan() + "\",\"title\":\"Đề thống kê\"}"), "$.draft.id");
        as(get(API + "/drafts/" + draft + "/stats"), null).andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(0))).andExpect(jsonPath("$.exam.averageScore").value(nullValue()));
        String one = UUID.randomUUID().toString();
        as(put(API + "/drafts/" + draft + "/layout"), "{\"revision\":%d,\"sections\":[{\"id\":\"%s\",\"title\":\"Phần A\",\"points\":5},{\"id\":\"%s\",\"title\":\"Phần B\",\"points\":9}],\"stimuli\":[]}".formatted(revision(), one, TWO)).andExpect(status().isOk());
        add(Q1, topic, 1, one);
        String changing = add(Q2, second, 2, TWO);
        add(ESSAY, second, 3, TWO);
        String first = give(0, ",\"maxAttempts\":2");
        String attempt = takes(0, first, "A", "B");
        takes(0, first, "A", "A");
        int version = jdbc.sql("SELECT version FROM draft_questions WHERE id = ?::uuid").param(changing).query(Integer.class).single();
        as(patch(API + "/drafts/" + draft + "/questions/" + changing), "{\"version\":" + version + ",\"content\":\"Ba cộng ba là mấy\"}").andExpect(status().isOk());
        String other = give(1, "");
        String late = takes(1, other, "-", "A", "Bài làm của em");

        stats().andExpect(jsonPath("$.exam.exams").value(2)).andExpect(jsonPath("$.exam.attempts").value(2)).andExpect(jsonPath("$.exam.scored").value(1))
                .andExpect(counts("$.sections[*].count", count(2, 1, 0, 0, 1, 0), count(3, 1, 0, 1, 1, 1))).andExpect(jsonPath("$.sections[*].name", contains("Phần A", "Phần B")))
                .andExpect(counts("$.topics[*].count", count(2, 1, 0, 0, 1, 0), count(3, 1, 0, 1, 1, 1))).andExpect(jsonPath("$.topics[*].name", contains("Đại số", "Hình học")))
                .andExpect(counts("$.questions[*].count", count(2, 1, 0, 0, 1, 0), count(1, 0, 0, 1, 0, 0), count(1, 1, 0, 0, 0, 0), count(1, 0, 0, 0, 1, 1)))
                .andExpect(jsonPath("$.questions[*].content", contains(Q1, Q2, "Ba cộng ba là mấy", ESSAY))).andExpect(jsonPath("$.questions[*].version", contains(nullValue(), is(1), is(2), nullValue())))
                .andExpect(jsonPath("$.difficulty[*].questions", contains(1, 2, 1))).andExpect(jsonPath("$.hardest", hasSize(0))) // nowhere five answers
                .andExpect(jsonPath("$.questions[0].seconds").value(nullValue())).andExpect(jsonPath("$.questions[0].missed").value(nullValue()));

        // A corrected mark counts at once, and so does a marked essay.
        jdbc.sql("UPDATE attempt_items SET override_points = 1, outcome = 'PARTIAL', correct = false WHERE attempt_id = ?::uuid AND position = 1").param(attempt).update();
        stats().andExpect(counts("$.questions[0:1].count", count(2, 0, 1, 0, 1, 0)));
        mark(other, 3, "\"points\":4").andExpect(status().isOk());
        handBack(other).andExpect(status().isOk());
        stats().andExpect(counts("$.questions[3:4].count", count(2, 1, 0, 0, 1, 0))).andExpect(jsonPath("$.exam.scored").value(2));

        // Time: the median of the attempts that were counted. One whose network went away long before it was handed in by the clock says nothing.
        jdbc.sql("UPDATE attempts SET started_at = submitted_at - interval '600 seconds' WHERE id IN (?::uuid, ?::uuid)").params(attempt, late).update();
        times(attempt, 100, 50, 10);
        times(late, 40, 20, 300);
        stats().andExpect(jsonPath("$.questions[0].seconds").value(70)).andExpect(jsonPath("$.questions[0].timed").value(2)).andExpect(jsonPath("$.exam.timed").value(2)).andExpect(jsonPath("$.exam.untimed").value(0));
        jdbc.sql("UPDATE attempts SET submit_kind = 'AUTO' WHERE id = ?::uuid").param(late).update();
        jdbc.sql("UPDATE attempt_times SET updated_at = updated_at - interval '59 seconds' WHERE attempt_id = ?::uuid").param(late).update();
        stats().andExpect(jsonPath("$.questions[0].timed").value(2));
        jdbc.sql("UPDATE attempt_times SET updated_at = updated_at - interval '2 seconds' WHERE attempt_id = ?::uuid").param(late).update();
        stats().andExpect(jsonPath("$.questions[0].seconds").value(100)).andExpect(jsonPath("$.questions[0].timed").value(1)).andExpect(jsonPath("$.exam.untimed").value(1));

        // One class alone, and what is taken back is in neither.
        as(get(API + "/exams/" + first + "/stats"), null).andExpect(status().isOk()).andExpect(jsonPath("$.exam.attempts").value(1)).andExpect(jsonPath("$.questions", hasSize(3)))
                .andExpect(jsonPath("$.questions[*].version", contains(nullValue(), nullValue(), nullValue())));
        give(0, "");
        stats().andExpect(jsonPath("$.exam.exams").value(3)).andExpect(jsonPath("$.exam.attempts").value(2));
    }

    /** Five classes: now a question may be called a hard one, and how many have it in hand by now is told, but never of fewer than three learners. */
    @Test
    void fromFiveClassesOn() throws Exception {
        learners("ST2", 5);
        draft = read(as(post(API + "/drafts"), "{\"planId\":\"" + course.plan() + "\",\"title\":\"Đề thống kê\"}"), "$.draft.id");
        add(Q1, topic, 1, null);
        add(Q2, topic, 3, null);
        for (int i = 0; i < 5; i++) takes(i, give(i, ""), i < 3 ? "B" : "A", i < 2 ? "B" : "A");
        stats().andExpect(jsonPath("$.hardest", hasSize(2))).andExpect(jsonPath("$.questions[0].missed").value(3)).andExpect(jsonPath("$.questions[0].fixed").value(0))
                .andExpect(jsonPath("$.questions[1].missed").value(nullValue())).andExpect(jsonPath("$.exam.missed").value(3))
                .andExpect(r -> assertEquals(read(stats(), "$.questions[0].id").toString(), read(stats(), "$.hardest[0]").toString()));
        course = classes.getFirst();
        for (int i = 0; i < 3; i++) {
            String session = read(practise(key(Q1)).andExpect(status().isOk()), "$.sessionId");
            answered(session, true);
            jdbc.sql("UPDATE practice_questions SET answered_at = answered_at + make_interval(days => ?) WHERE session_id = ?::uuid").params(i, session).update();
        }
        stats().andExpect(jsonPath("$.questions[0].missed").value(3)).andExpect(jsonPath("$.questions[0].fixed").value(1));
    }

    /** Exams from before phase 6 do not know where a typed question came from, and saving it to the library in between gives it another origin. */
    @Test
    void theSameQuestionIsOneLineWhereverItCameFrom() throws Exception {
        learners("ST4", 3);
        draft = read(as(post(API + "/drafts"), "{\"planId\":\"" + course.plan() + "\",\"title\":\"Đề thống kê\"}"), "$.draft.id");
        add(Q1, topic, 1, null);
        String old = give(0, ""), saved = give(1, "");
        give(2, "");
        jdbc.sql("UPDATE exam_questions SET source_question_id = NULL, section_id = NULL WHERE exam_id = ?::uuid").param(old).update();
        jdbc.sql("UPDATE exams SET layout = NULL WHERE id = ?::uuid").param(old).update();
        jdbc.sql("UPDATE exam_questions SET source_question_id = gen_random_uuid() WHERE exam_id = ?::uuid").param(saved).update();
        takes(0, old, "A");
        takes(1, saved, "B");
        stats().andExpect(counts("$.questions[*].count", count(2, 1, 0, 1, 0, 0))).andExpect(jsonPath("$.questions[0].version").value(nullValue()));
        as(get(API + "/exams/" + old + "/stats"), null).andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(1)));
    }

    @Test
    void onlyForTheTutorOfTheExam() throws Exception {
        learners("ST3", 1);
        draft = read(as(post(API + "/drafts"), "{\"planId\":\"" + course.plan() + "\",\"title\":\"Đề thống kê\"}"), "$.draft.id");
        add(Q1, topic, 1, null);
        String exam = give(0, "");
        for (String path : List.of("/drafts/" + draft, "/exams/" + exam)) {
            call(get(API + path + "/stats"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
            me(get(API + path + "/stats"), null).andExpect(status().isForbidden());
        }
    }
}
