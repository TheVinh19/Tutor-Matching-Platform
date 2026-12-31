package vn.giasu.assessment;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;

/** Profile demo: the sample questions are there, usable, and still there after a demo reset. */
@ActiveProfiles("demo")
@DirtiesContext
class DemoSeedPostgresTest extends ApiPostgresTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine"); // its own database: the reset empties it

    @Test
    void sampleQuestionsAreUsableAndSurviveAReset() throws Exception {
        String sample = " FROM questions WHERE subject_code = 'TOAN' AND level_code = 'THCS' AND status = 'APPROVED' AND owner_tutor_id IS NULL";
        List<Integer> perTopic = jdbc.sql("SELECT count(*)" + sample + " GROUP BY topic_id").query(Integer.class).list();
        assertTrue(perTopic.size() >= 4 && perTopic.stream().mapToInt(n -> n).sum() >= 60, "per topic: " + perTopic);
        assertEquals(0, jdbc.sql("SELECT count(*)" + sample + " AND (topic_id IS NULL OR grade IS NULL OR explanation = '')").query(Integer.class).single());
        // Options are shuffled in an exam, so an explanation must not point at a letter; and the four options must differ.
        assertEquals(List.of(), jdbc.sql("SELECT content" + sample + " AND explanation ~* '(đáp án|phương án|chọn) [ABCD]\\M'").query(String.class).list());
        assertEquals(List.of(), jdbc.sql("SELECT content" + sample
                + " AND (SELECT count(DISTINCT o) FROM unnest(ARRAY[option_a, option_b, option_c, option_d]) o) < 4").query(String.class).list());
        Map<String, Object> letters = jdbc.sql("SELECT count(DISTINCT correct) AS n" + sample).query().singleRow();
        assertEquals(4L, letters.get("n"));
        // Every other subject and level waits for a person: none of it may reach an exam by itself.
        List<Integer> waiting = jdbc.sql("SELECT count(*) FROM questions WHERE source = 'Câu mẫu do AI soạn, chờ duyệt' AND status = 'PENDING'"
                + " AND origin = 'AI' AND topic_id IS NOT NULL GROUP BY subject_code, level_code").query(Integer.class).list();
        assertTrue(!waiting.isEmpty() && waiting.stream().allMatch(n -> n >= 60), "per group: " + waiting);
        assertEquals(0, jdbc.sql("SELECT count(*) FROM questions WHERE source = 'Câu mẫu do AI soạn, chờ duyệt' AND status <> 'PENDING'")
                .query(Integer.class).single());

        UUID tutor = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        plan(planId, learner, tutor, "TOAN", "CONFIRMED", null);
        assign(planId, tutor, "PLACEMENT", 5);
        jdbc.sql("INSERT INTO ai_tasks (id, owner_id, draft_id, kind, client_request_id, request, requested) "
                + "SELECT gen_random_uuid(), tutor_id, id, 'GENERATE', gen_random_uuid(), '{}', 1 FROM exam_drafts").update();
        jdbc.sql("INSERT INTO ai_proposals (id, task_id, no, op, after) SELECT gen_random_uuid(), id, 1, 'ADD', '{}' FROM ai_tasks").update();
        call(post(API + "/internal/demo/reset"), UUID.randomUUID(), "SERVICE", null).andExpect(status().isOk());
        // An event sent after the reset would tell a learner about an exam that is gone.
        assertEquals(0, jdbc.sql("SELECT (SELECT count(*) FROM exams) + (SELECT count(*) FROM outbox)").query(Integer.class).single());
        String exam = assign(planId, tutor, "PLACEMENT", 30);
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(jsonPath("$.items", hasSize(30)));
        assertTrue(jdbc.sql("SELECT count(DISTINCT i.option_order) FROM attempt_items i JOIN attempts a ON a.id = i.attempt_id WHERE a.exam_id = ?::uuid")
                .param(exam).query(Integer.class).single() >= 5, "options keep their order");
        papersInARowDiffer(tutor, planId);
    }

    /** Twenty papers of 20 questions from the 64 of one group. Picking blindly repeats about 31% between two papers; much more would mean a bad pick. */
    private void papersInARowDiffer(UUID tutor, UUID planId) throws Exception {
        List<Set<String>> papers = new ArrayList<>();
        String draft = null;
        for (int i = 0; i < 20; i++) {
            draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"%s\",\"kind\":\"PERIODIC\",\"title\":\"Đề %d\"}".formatted(planId, i))
                    .andExpect(status().isCreated()), "$.draft.id");
            call(post(API + "/drafts/" + draft + "/pick-from-bank"), tutor, "TUTOR", "{\"count\":20}").andExpect(status().isOk());
            Set<String> paper = new HashSet<>(jdbc.sql("SELECT source_question_id::text FROM draft_questions WHERE draft_id = ?::uuid").param(draft).query(String.class).list());
            assertEquals(20, paper.size(), "one paper never repeats a question");
            papers.add(paper);
        }
        List<Integer> shared = new ArrayList<>();
        for (int a = 0; a < papers.size(); a++) {
            for (int b = a + 1; b < papers.size(); b++) {
                Set<String> both = new HashSet<>(papers.get(a));
                both.retainAll(papers.get(b));
                shared.add(both.size());
            }
        }
        double average = shared.stream().mapToInt(n -> n).average().orElseThrow() / 20;
        System.out.printf("OVERLAP of two papers: average %.0f%%, worst %d of 20 questions%n", average * 100, Collections.max(shared));
        assertTrue(average > 0.2 && average < 0.45, "average overlap " + average);
        assertTrue(Collections.max(shared) < 20, "two papers are the same");
        // The last draft already has 20 of the 64: 50 more are not there, and nothing is added.
        call(post(API + "/drafts/" + draft + "/pick-from-bank"), tutor, "TUTOR", "{\"count\":50}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ENOUGH_QUESTIONS")).andExpect(jsonPath("$.details.available").value(44));
        assertEquals(20, jdbc.sql("SELECT count(*) FROM draft_questions WHERE draft_id = ?::uuid").param(draft).query(Integer.class).single());
    }
}
