package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.ai.AiClient.EditRequest;
import vn.giasu.assessment.ai.AiClient.GenerateRequest;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;

/** T-16: essays of literature exams, from writing the exam to the score. Every test uses the subject VAN, each with its own accounts and topics. */
class EssayPostgresTest extends ApiPostgresTest {
    @Autowired List<DemoJob> jobs;
    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();
    String draft;
    String topic;

    void draft() throws Exception {
        plan(plan, learner, tutor, "VAN", "CONFIRMED", null);
        topic = topic("VAN", "Chủ đề " + UUID.randomUUID());
        draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Bài Văn\"}"), "$.draft.id");
    }

    ResultActions add(String fields) throws Exception {
        return call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"" + topic + "\"," + fields + "}}");
    }

    void essay(double points) throws Exception {
        add("\"type\":\"ESSAY\",\"maxPoints\":" + points + ",\"content\":\"Phân tích bài thơ " + points + "\"").andExpect(status().isCreated());
    }

    /** The right answer is always C. */
    void choices(int n) throws Exception {
        for (int i = 1; i <= n; i++) add("\"content\":\"Câu số " + i + "\",\"options\":[\"một\",\"hai\",\"ba\",\"bốn\"],\"correct\":\"C\"").andExpect(status().isCreated());
    }

    ResultActions assign() throws Exception {
        int revision = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.draft.revision");
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}"
                .formatted(UUID.randomUUID(), plan, revision));
    }

    /** An essay worth 6 points, then 8 choices: the example of QĐ-11. */
    String exam() throws Exception {
        draft();
        essay(6);
        choices(8);
        return started();
    }

    String started() throws Exception {
        String exam = read(assign().andExpect(status().isCreated()), "$.examId");
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        return exam;
    }

    ResultActions write(String exam, String text, int version) throws Exception {
        return call(put(API + "/exams/" + exam + "/answers"), learner, "LEARNER", "{\"answers\":[{\"position\":1,\"text\":\"%s\",\"version\":%d,\"answerId\":\"w%d\"}]}"
                .formatted(text, version, version));
    }

    /** right: how many of the choices, questions 2 to 9, get the right letter. */
    ResultActions submit(String exam, int right) throws Exception {
        StringBuilder answers = new StringBuilder();
        for (int i = 0; i < right; i++) answers.append(i == 0 ? "" : ",").append("{\"position\":").append(i + 2).append(",\"choice\":\"C\",\"version\":0}");
        return call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", "{\"answers\":[" + answers + "]}");
    }

    ResultActions grade(String exam, int position, String points, String comment) throws Exception {
        return mark(exam, position, "\"points\":%s,\"comment\":\"%s\",\"reason\":\"Xem lại\"".formatted(points, comment));
    }

    ResultActions result(String exam, UUID who, String role) throws Exception { return call(get(API + "/exams/" + exam + "/result"), who, role, null); }

    List<String> events(String exam, String type) {
        return jdbc.sql("SELECT body FROM outbox WHERE event_key = ? AND body::jsonb ->> 'type' = ?").params(exam, type).query(String.class).list();
    }

    @Test
    void sixPointsAndEightChoicesGiveTheScoreOfThePlan() throws Exception {
        String exam = exam();
        write(exam, "Bài thơ mở ra\\nmột mùa thu", 0).andExpect(jsonPath("$.saved[0].version").value(1));
        submit(exam, 7).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.correctCount").value(7)).andExpect(jsonPath("$.attempt.total").value(8))
                .andExpect(jsonPath("$.attempt.score").value(nullValue())).andExpect(jsonPath("$.percent").value(nullValue()))
                .andExpect(jsonPath("$.items[0].text").value("Bài thơ mở ra\nmột mùa thu")).andExpect(jsonPath("$.items[0].correct").value(nullValue()))
                .andExpect(jsonPath("$.byTopic[0].correct").value(7)).andExpect(jsonPath("$.byTopic[0].percent").value(nullValue()));
        assertEquals(true, JsonPath.<Boolean>read(events(exam, "EXAM_SUBMITTED").getFirst(), "$.payload.needsGrading"));
        call(get(API + "/exams/to-grade"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].exam.id").value(exam))
                .andExpect(jsonPath("$[0].state").value("GRADING"));

        grade(exam, 1, "4.25", "Bố cục rõ").andExpect(status().isOk());
        handBack(exam).andExpect(jsonPath("$.attempt.score").value(7.75)); // 7 x 0.5 + 4.25
        result(exam, learner, "LEARNER").andExpect(jsonPath("$.percent").value(77.5)).andExpect(jsonPath("$.items[0].points").value(4.25))
                .andExpect(jsonPath("$.items[0].comment").value("Bố cục rõ")).andExpect(jsonPath("$.byTopic[0].percent").value(77.5))
                .andExpect(jsonPath("$.byTopic[0].points").value(7.75)).andExpect(jsonPath("$.byTopic[0].maxPoints").value(10.0));
        call(get(API + "/exams/" + exam), learner, "LEARNER", null).andExpect(jsonPath("$.state").value("SUBMITTED"));
        call(get(API + "/exams/to-grade"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
        assertFalse(events(exam, "EXAM_GRADED").getFirst().contains("score"));

        grade(exam, 1, "5", "").andExpect(status().isOk());
        result(exam, learner, "LEARNER").andExpect(jsonPath("$.attempt.score").value(8.5));
        assertEquals(1, events(exam, "EXAM_GRADED").size()); // a correction is not announced again
    }

    /** Essays never go to AI, not even as something to stay away from. */
    @Test
    void aiNeverSeesAnEssayOfAMixedDraft() throws Exception {
        draft();
        essay(4);
        choices(2);
        List<List<String>> avoided = Collections.synchronizedList(new ArrayList<>());
        doAnswer(i -> {
            avoided.add(i.<GenerateRequest>getArgument(0).avoid());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "x");
        }).when(ai).generate(any());
        doAnswer(i -> {
            avoided.add(i.<EditRequest>getArgument(0).avoid());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "x");
        }).when(ai).edit(any());
        int revision = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.draft.revision");
        call(patch(API + "/drafts/" + draft), tutor, "TUTOR", "{\"revision\":%d,\"config\":{\"questionCount\":2,\"topics\":[{\"topicId\":\"%s\",\"weight\":1}]}}".formatted(revision, topic))
                .andExpect(status().isOk());
        String choice = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.questions[1].id");
        ask("\"action\":\"GENERATE\"");
        ask("\"action\":\"EXPLANATION\",\"questionIds\":[\"" + choice + "\"]");
        assertEquals(List.of(List.of("Câu số 1", "Câu số 2"), List.of("Câu số 2")), avoided);
    }

    /** Starts an AI task and waits until it is over. */
    void ask(String fields) throws Exception {
        String task = read(call(post(API + "/drafts/" + draft + "/ai-tasks"), tutor, "TUTOR", "{\"clientRequestId\":\"" + UUID.randomUUID() + "\"," + fields + "}")
                .andExpect(status().isAccepted()), "$.taskId");
        for (int i = 0; i < 200 && read(call(get(API + "/ai-tasks/" + task), tutor, "TUTOR", null), "$.task.status").equals("RUNNING"); i++) Thread.sleep(25);
    }

    @Test
    void anExamThatWaitsForItsTutorCountsNowhere() throws Exception {
        String waiting = exam();
        write(waiting, "Bài viết", 0);
        submit(waiting, 8);
        draft();
        choices(4);
        String other = started();
        submit(other, 0);
        String compare = API + "/plans/" + plan + "/compare?examIds=" + waiting + "," + other;
        call(get(compare), tutor, "TUTOR", null).andExpect(status().isNotFound());
        call(get(API + "/plans/" + plan + "/gradebook"), learner, "LEARNER", null).andExpect(jsonPath("$.exams[0].percent").value(nullValue()));

        grade(waiting, 1, "3", "").andExpect(status().isOk());
        call(get(compare), tutor, "TUTOR", null).andExpect(status().isNotFound());
        handBack(waiting).andExpect(status().isOk());
        jdbc.sql("UPDATE attempts SET submitted_at = submitted_at - interval '1 day' WHERE exam_id = ?::uuid").param(other).update();
        call(get(compare), tutor, "TUTOR", null).andExpect(status().isOk()).andExpect(jsonPath("$.exams[1].percent").value(70.0))
                .andExpect(jsonPath("$.exams[0].percent").value(0.0));
    }

    @Test
    void anEssaySavedBeforeTimeRanOutIsKeptForGradingAndAnEmptyOneGetsNothing() throws Exception {
        draft();
        essay(4);
        essay(6);
        String exam = started();
        write(exam, "Viết dở", 0).andExpect(status().isOk());
        jdbc.sql("UPDATE attempts SET started_at = now() - interval '2 hours', deadline_at = now() - interval '5 minutes' WHERE exam_id = ?::uuid").param(exam).update();
        jobs.forEach(DemoJob::runDue);
        result(exam, tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.submitKind").value("AUTO"))
                .andExpect(jsonPath("$.items[0].text").value("Viết dở")).andExpect(jsonPath("$.items[0].points").value(nullValue()))
                .andExpect(jsonPath("$.items[1].text").value(nullValue())).andExpect(jsonPath("$.items[1].points").value(0.0));
        grade(exam, 2, "1", "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_POINTS"));
        grade(exam, 1, "2.5", "").andExpect(status().isOk());
        handBack(exam).andExpect(jsonPath("$.attempt.score").value(2.5)).andExpect(jsonPath("$.percent").value(25.0));
    }

    @Test
    void anExamOfEmptyEssaysNeedsNoGrading() throws Exception {
        draft();
        essay(10);
        String exam = started();
        write(exam, "   ", 0).andExpect(status().isOk());
        submit(exam, 0).andExpect(jsonPath("$.attempt.score").value(0.0)).andExpect(jsonPath("$.percent").value(0.0));
        assertEquals(false, JsonPath.<Boolean>read(events(exam, "EXAM_SUBMITTED").getFirst(), "$.payload.needsGrading"));
    }

    @Test
    void theLearnerSeesPointsOnlyWhenEveryEssayIsGraded() throws Exception {
        draft();
        essay(4);
        essay(6);
        String exam = started();
        call(put(API + "/exams/" + exam + "/answers"), learner, "LEARNER",
                "{\"answers\":[{\"position\":1,\"text\":\"Một\",\"version\":0},{\"position\":2,\"text\":\"Hai\",\"version\":0}]}").andExpect(status().isOk());
        grade(exam, 1, "3", "Tốt").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_SUBMITTED"));
        submit(exam, 0);
        grade(exam, 1, "3", "Tốt").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        result(exam, tutor, "TUTOR").andExpect(jsonPath("$.items[0].points").value(3.0)).andExpect(jsonPath("$.attempt.score").value(nullValue()));
        handBack(exam).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_GRADED")).andExpect(jsonPath("$.details.positions[0]").value(2));
        result(exam, learner, "LEARNER").andExpect(jsonPath("$.items[0].points").value(nullValue())).andExpect(jsonPath("$.items[0].comment").value(nullValue()))
                .andExpect(jsonPath("$.byTopic[0].points").value(nullValue()));
        assertEquals(0, events(exam, "EXAM_GRADED").size());
        grade(exam, 2, "6", "").andExpect(status().isOk());
        result(exam, learner, "LEARNER").andExpect(jsonPath("$.items[0].comment").value(nullValue())).andExpect(jsonPath("$.attempt.score").value(nullValue()));
        handBack(exam).andExpect(jsonPath("$.attempt.score").value(9.0));
        result(exam, learner, "LEARNER").andExpect(jsonPath("$.items[0].comment").value("Tốt"));
    }

    @Test
    void onlyTheTutorOfTheExamGradesAndSupportSeesNothing() throws Exception {
        String exam = exam();
        write(exam, "Bài viết riêng", 0);
        submit(exam, 1);
        String attempt = jdbc.sql("SELECT id::text FROM attempts WHERE exam_id = ?::uuid").param(exam).query(String.class).single();
        String path = API + "/exams/" + exam + "/attempts/" + attempt + "/questions/1/grade", points = "{\"points\":1,\"version\":0}";
        call(put(API + "/exams/" + exam + "/questions/1/grade"), tutor, "TUTOR", points).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RELOAD_NEEDED"));
        call(put(path), UUID.randomUUID(), "TUTOR", points).andExpect(status().isNotFound());
        for (String role : List.of("LEARNER", "SUPPORT", "ADMIN")) call(put(path), learner, role, points).andExpect(status().isForbidden());
        result(exam, UUID.randomUUID(), "SUPPORT").andExpect(status().isForbidden());
        call(get(API + "/exams/to-grade"), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isForbidden());
        call(get(API + "/exams/to-grade"), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
        for (String wrong : List.of("-1", "6.01", "1.234", "null")) grade(exam, 1, wrong, "").andExpect(status().isBadRequest());
        grade(exam, 10, "0", "").andExpect(status().isNotFound());
        grade(exam, 1, "6", "").andExpect(status().isOk());
    }

    @Test
    void anEssayIsSavedByVersionLikeAnyAnswer() throws Exception {
        String exam = exam();
        write(exam, "Bản một", 0).andExpect(jsonPath("$.saved[0].version").value(1));
        write(exam, "Bản một", 0).andExpect(jsonPath("$.saved[0].version").value(1)); // sent again, the reply was lost
        write(exam, "Máy khác", 0).andExpect(jsonPath("$.conflicts[0].text").value("Bản một")).andExpect(jsonPath("$.conflicts[0].version").value(1));
        write(exam, "Bản hai", 1).andExpect(jsonPath("$.saved[0].version").value(2));
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(jsonPath("$.items[0].text").value("Bản hai"))
                .andExpect(jsonPath("$.items[0].type").value("ESSAY")).andExpect(jsonPath("$.items[0].maxPoints").value(6.0))
                .andExpect(jsonPath("$.items[0].options", hasSize(0))).andExpect(jsonPath("$.items[1].type").value("MULTIPLE_CHOICE"));
        for (String wrong : List.of("{\"position\":1,\"choice\":\"A\",\"version\":2}", "{\"position\":2,\"text\":\"chữ\",\"version\":0}",
                "{\"position\":1,\"version\":2,\"text\":\"" + "x".repeat(20_001) + "\"}")) {
            call(put(API + "/exams/" + exam + "/answers"), learner, "LEARNER", "{\"answers\":[" + wrong + "]}").andExpect(status().isBadRequest());
        }
    }

    @Test
    void everySubjectHasEssaysAndAiLeavesThemAlone() throws Exception {
        plan(plan, learner, tutor, "ESS1", "CONFIRMED", null);
        topic = topic("ESS1", "Đại số");
        draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\"}"), "$.draft.id");
        add("\"type\":\"ESSAY\",\"maxPoints\":5,\"content\":\"Viết\"").andExpect(status().isCreated());

        plan(plan, learner, tutor, "VAN", "CONFIRMED", null);
        draft();
        essay(6);
        String id = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.questions[0].id");
        assign().andExpect(status().isBadRequest()).andExpect(jsonPath("$.details[0].code").value("SECTION_POINTS"));
        call(post(API + "/drafts/" + draft + "/questions/" + id + "/suggest-to-bank"), tutor, "TUTOR", null).andExpect(status().isUnprocessableContent());
        call(post(API + "/drafts/" + draft + "/ai-tasks"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"action\":\"EXPLANATION\",\"questionIds\":[\"%s\"]}"
                .formatted(UUID.randomUUID(), id)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ESSAY_NOT_FOR_AI"));
        verify(ai, never()).edit(any());
        String path = API + "/drafts/" + draft + "/questions/" + id;
        call(patch(path), tutor, "TUTOR", "{\"version\":2,\"maxPoints\":10,\"options\":[\"a\",\"b\",\"c\",\"d\"],\"correct\":\"A\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.question.maxPoints").value(10.0)).andExpect(jsonPath("$.question.options", hasSize(0)))
                .andExpect(jsonPath("$.question.correct").value(nullValue()));
        String exam = started();
        write(exam, "Bài viết", 0);
        submit(exam, 0);
        call(post(API + "/exams/" + exam + "/questions/1/explain"), learner, "LEARNER", null).andExpect(status().isNotFound());
        call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromExamId\":\"" + exam + "\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.questions[0].type").value("ESSAY")).andExpect(jsonPath("$.questions[0].maxPoints").value(10.0));
    }
}
