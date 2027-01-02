package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.ai.AiClient.ExplainRequest;
import vn.giasu.assessment.ai.AiClient.Explained;

/** What a learner finds out about an exam, on every way to it, while its answers or explanations are closed. The explanation of every question is "Vì vậy". */
class ReleasePostgresTest extends TakenExamsPostgresTest {
    static final String PATH = API + "/exams/";

    ResultActions read(String path) throws Exception { return call(get(API + path), learner, "LEARNER", null); }

    ResultActions result(String exam) throws Exception { return read("/exams/" + exam + "/result"); }

    ResultActions open(String exam, boolean open) throws Exception { return call(patch(PATH + exam), tutor, "TUTOR", "{\"answersReleased\":" + open + "}"); }

    void closed(String exam) { jdbc.sql("UPDATE exams SET answer_policy = 'WHEN_RELEASED' WHERE id = ?::uuid").param(exam).update(); }

    /** Everything the learner can read about the exams of the period, but the result. */
    String everything() throws Exception {
        return String.join("\n", body(read("/exams/me")), body(read("/exams?planId=" + plan)), body(read("/plans/" + plan + "/gradebook")), body(read("/plans/" + plan + "/reports")));
    }

    @Test
    void nothingIsToldBeforeItsTime() throws Exception {
        use("RL1", "Đại số", "Hình học");
        doAnswer(i -> new Explained("AI: " + i.<ExplainRequest>getArgument(0).question().explanation(), "OPENAI", "m", false)).when(ai).explain(any());
        String first = done(5, plan, "Đại số 4", "Hình học 4"), exam = exam(plan, "Đại số 4");
        closed(exam);
        call(post(PATH + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        // while the learner works on it
        open(exam, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ATTEMPT_OPEN"));
        explain(exam, learner, "LEARNER").andExpect(jsonPath("$.code").value("ANSWERS_CLOSED"));
        explain(exam, tutor, "TUTOR").andExpect(status().isConflict());

        // handed in, answers closed
        take(2, exam);
        String report = read(call(post(API + "/plans/" + plan + "/reports"), tutor, "TUTOR", "{\"examIds\":[\"%s\",\"%s\"],\"useAi\":false}".formatted(first, exam))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.closedExamIds", contains(exam))), "$.id");
        call(patch(API + "/reports/" + report), tutor, "TUTOR", "{\"tutorContent\":{\"SUMMARY\":\"Khá\"}}").andExpect(status().isOk());
        call(post(API + "/reports/" + report + "/publish"), tutor, "TUTOR", null).andExpect(status().isOk());
        answersAreClosed(first, exam, report);

        // answers open, explanations closed
        open(exam, true).andExpect(status().isOk()).andExpect(jsonPath("$.exam.answersOpen").value(true));
        jdbc.sql("UPDATE exams SET explanations_visible_at = NULL WHERE id = ?::uuid").param(exam).update();
        result(exam).andExpect(jsonPath("$.answersVisible").value(true)).andExpect(jsonPath("$.explanationsVisible").value(false)).andExpect(jsonPath("$.items[0].correctOption").value("A"))
                .andExpect(jsonPath("$.items[0].explanation").value(nullValue())).andExpect(jsonPath("$.attempt.correctCount").value(2));
        explain(exam, tutor, "TUTOR").andExpect(jsonPath("$.text").value("AI: Vì vậy"));
        explain(exam, learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.text").value("AI: ")); // not what was written for the tutor
        read("/plans/" + plan + "/compare?examIds=" + first + "," + exam).andExpect(jsonPath("$.topics[0].cells[1].percent").value(50.0));
        assertEquals(List.of("true"), jdbc.sql("SELECT (answers_opened_once_at IS NOT NULL)::text FROM exams WHERE id = ?::uuid").param(exam).query(String.class).list());

        // closed again
        open(exam, false).andExpect(status().isOk()).andExpect(jsonPath("$.exam.answersOpen").value(false));
        answersAreClosed(first, exam, report);
        assertEquals(List.of("true"), jdbc.sql("SELECT (answers_opened_once_at IS NOT NULL)::text FROM exams WHERE id = ?::uuid").param(exam).query(String.class).list());

        open(exam, true);
        result(exam).andExpect(jsonPath("$.items[0].explanation").value("Vì vậy"));
        explain(exam, learner, "LEARNER").andExpect(jsonPath("$.text").value("AI: Vì vậy"));
    }

    @Test
    void whatAiSaysIsNotToldWhenTheExamClosedMeanwhile() throws Exception {
        use("RL9", "Đại số");
        String exam = done(0, plan, "Đại số 3");
        for (String[] way : new String[][] {{"explanations_visible_at", "EXPLANATIONS_CLOSED"}, {"answers_visible_at", "ANSWERS_CLOSED"}}) {
            doAnswer(i -> {
                jdbc.sql("UPDATE exams SET " + way[0] + " = NULL WHERE id = ?::uuid").param(exam).update();
                return new Explained("KIN", "OPENAI", "m", false);
            }).when(ai).explain(any());
            assertFalse(body(explain(exam, learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(way[1]))).contains("KIN"));
        }
    }

    ResultActions explain(String exam, UUID who, String role) throws Exception { return call(post(PATH + exam + "/questions/3/explain"), who, role, null); }

    /** The score of 5 points shows; that it was 2 of 4, and in which topic, does not. */
    void answersAreClosed(String first, String exam, String report) throws Exception {
        result(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(5.0)).andExpect(jsonPath("$.percent").value(50.0))
                .andExpect(jsonPath("$.answersVisible").value(false)).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.byTopic", hasSize(0)))
                .andExpect(jsonPath("$.attempt.correctCount").value(nullValue()));
        explain(exam, learner, "LEARNER").andExpect(status().isConflict());
        for (String path : List.of("/exams/" + exam, "/exams/me", "/plans/" + plan + "/gradebook")) assertFalse(body(read(path)).contains("\"correctCount\":2"), path);
        for (String path : List.of("/plans/" + plan + "/compare?examIds=" + first + "," + exam, "/reports/" + report)) {
            String root = path.contains("compare") ? "$" : "$.metrics";
            read(path).andExpect(status().isOk()).andExpect(jsonPath(root + ".exams[1].percent").value(50.0)).andExpect(jsonPath(root + ".exams[1].attempt.correctCount").value(nullValue()))
                    .andExpect(jsonPath(root + ".topics", hasSize(2))).andExpect(jsonPath(root + ".topics[0].cells[0].percent").value(100.0))
                    .andExpect(jsonPath(root + ".topics[0].cells[1]").value(nullValue())).andExpect(jsonPath(root + ".topics[0].change").value(nullValue()));
        }
        String all = everything();
        assertFalse(all.contains("Vì vậy") || all.contains("\"correctCount\":2"), all);
        // the tutor sees all of it
        call(get(API + "/reports/" + report), tutor, "TUTOR", null).andExpect(jsonPath("$.metrics.topics[0].cells[1].percent").value(50.0));
        call(get(PATH + exam + "/result"), tutor, "TUTOR", null).andExpect(jsonPath("$.items[0].explanation").value("Vì vậy")).andExpect(jsonPath("$.attempt.correctCount").value(2));
    }

    @Test
    void openedBeforeTheLearnerStartsTheyShowRightAfterSubmitting() throws Exception {
        use("RL2", "Đại số");
        String exam = exam(plan, "Đại số 1");
        closed(exam);
        open(exam, true).andExpect(status().isOk()).andExpect(jsonPath("$.exam.answersOpen").value(false));
        call(post(PATH + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        explain(exam, learner, "LEARNER").andExpect(status().isConflict());
        take(1, exam);
        result(exam).andExpect(jsonPath("$.items[0].explanation").value("Vì vậy"));
    }

    @Test
    void oneOfTwoEssaysMarkedTellsTheLearnerNothing() throws Exception {
        use("RL3", "Đại số");
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Hai bài viết\"}"), "$.draft.id");
        int revision = 0;
        for (int i = 1; i <= 2; i++) {
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"%s\",\"type\":\"ESSAY\",\"maxPoints\":5,\"content\":\"Bài %d\"}}"
                    .formatted(topics.get("Đại số"), i)).andExpect(status().isCreated()), "$.draft.revision");
        }
        String exam = read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}"
                .formatted(UUID.randomUUID(), plan, revision)).andExpect(status().isCreated()), "$.examId");
        call(post(PATH + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        call(post(PATH + exam + "/submit"), learner, "LEARNER", "{\"answers\":[{\"position\":1,\"text\":\"một\",\"version\":0},{\"position\":2,\"text\":\"hai\",\"version\":0}]}").andExpect(status().isOk());
        call(put(PATH + exam + "/questions/1/grade"), tutor, "TUTOR", "{\"points\":4,\"comment\":\"Nhận xét kín\"}").andExpect(status().isOk());
        String seen = body(result(exam).andExpect(jsonPath("$.answersVisible").value(true)).andExpect(jsonPath("$.attempt.score").value(nullValue()))
                .andExpect(jsonPath("$.items[*].outcome", contains("WAITING", "WAITING"))).andExpect(jsonPath("$.items[0].points").value(nullValue())));
        assertFalse(seen.contains("Nhận xét kín"), seen);
        call(put(PATH + exam + "/questions/2/grade"), tutor, "TUTOR", "{\"points\":3}").andExpect(status().isOk());
        result(exam).andExpect(jsonPath("$.attempt.score").value(7.0)).andExpect(jsonPath("$.items[0].comment").value("Nhận xét kín"));
        String event = jdbc.sql("SELECT body FROM outbox WHERE event_key = ? AND body LIKE '%EXAM_GRADED%'").param(exam).query(String.class).single();
        assertTrue(event.contains("Hai bài viết") && !event.contains("score"), event);
    }

    /** The question comes back in practice only once its answer is open. */
    @Test
    void practiceLeavesOutWhatIsClosed() throws Exception {
        use("RL4", "Đại số");
        call(post(API + "/admin/questions"), admin, "ADMIN", "{\"subjectCode\":\"RL4\",\"levelCode\":\"THCS\",\"topicId\":\"" + topics.get("Đại số")
                + "\",\"difficulty\":1,\"content\":\"Đại số 1 câu 0\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"}").andExpect(status().isCreated());
        doAnswer(i -> { throw new IllegalStateException("no AI"); }).when(ai).generate(any());
        String exam = exam(plan, "Đại số 1");
        closed(exam);
        take(1, exam);
        String practice = "{\"mode\":\"PRACTICE\",\"subjectCode\":\"RL4\",\"levelCode\":\"THCS\",\"difficulty\":1,\"questionCount\":3}";
        String id = read(call(post(API + "/practice"), learner, "LEARNER", practice).andExpect(jsonPath("$.questions", hasSize(0))), "$.session.id");
        for (int i = 0; i < 200 && read(read("/practice/" + id), "$.session.status").equals("GENERATING"); i++) Thread.sleep(30);
        read("/practice/" + id).andExpect(jsonPath("$.session.status").value("FAILED"));
        open(exam, true).andExpect(status().isOk());
        call(post(API + "/practice"), learner, "LEARNER", practice).andExpect(status().isAccepted());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM practice_questions q JOIN practice_sessions s ON s.id = q.session_id WHERE s.learner_id = ? AND q.content = 'Đại số 1 câu 0'")
                .param(learner).query(Integer.class).single());
    }
}
