package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.ai.AiClient.Explained;
import vn.giasu.assessment.ai.AiClient.Finding;
import vn.giasu.assessment.ai.AiClient.Plan;
import vn.giasu.assessment.ai.AiClient.PlanRequest;
import vn.giasu.assessment.ai.AiClient.Report;
import vn.giasu.assessment.ai.AiClient.ReportRequest;
import vn.giasu.assessment.ai.AiClient.Weight;
import vn.giasu.common.web.ApiException;

/** T-10: the tutor writes a report, with AI or without, and the learner sees only what is shared and published. */
class ReportPostgresTest extends TakenExamsPostgresTest {
    final List<ReportRequest> asked = Collections.synchronizedList(new ArrayList<>());

    void aiWrites(String provider) {
        String mark = provider.equals("MOCK") ? "[Mock] " : "";
        doAnswer(i -> {
            asked.add(i.getArgument(0));
            return new Report(List.of(new Finding("t1", mark + "Vững", List.of("t1"))), List.of(new Finding("t1", mark + "Nhầm cạnh", List.of("q1"))), List.of(mark + "Ôn thêm"),
                    mark + "Tổng quan", provider, "m");
        }).when(ai).report(any());
    }

    ResultActions create(boolean useAi, String... exams) throws Exception {
        return call(post(API + "/plans/" + plan + "/reports"), tutor, "TUTOR",
                "{\"examIds\":[" + String.join(",", Arrays.stream(exams).map(e -> "\"" + e + "\"").toList()) + "],\"useAi\":" + useAi + "}");
    }

    ResultActions view(String report, UUID who, String role) throws Exception { return call(get(API + "/reports/" + report), who, role, null); }

    ResultActions edit(String report, String fields) throws Exception { return call(patch(API + "/reports/" + report), tutor, "TUTOR", "{" + fields + "}"); }

    ResultActions publish(String report, String body) throws Exception { return call(post(API + "/reports/" + report + "/publish"), tutor, "TUTOR", body); }

    /** Waits for the task on its way. */
    ResultActions finished(String report) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (!"RUNNING".equals(read(view(report, tutor, "TUTOR"), "$.task.status"))) break;
            Thread.sleep(50);
        }
        return view(report, tutor, "TUTOR");
    }

    @Test
    void aReportIsWrittenWithoutAiAndTheLearnerSeesOnlyWhatIsShared() throws Exception {
        use("RP1", "Đại số", "Hình học");
        String first = done(4, plan, "Đại số 4", "Hình học 4"), second = done(8, plan, "Đại số 4", "Hình học 4");
        String report = read(create(false, first, second).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.enoughData").value(true))
                .andExpect(jsonPath("$.metrics.topics[1].change").value(100.0)).andExpect(jsonPath("$.task").isEmpty()), "$.id");
        create(false, second, first).andExpect(jsonPath("$.id").value(report)); // the same exams are the same report

        edit(report, "\"tutorContent\":{\"SUMMARY\":\"Em học tốt\",\"NOTE\":\"Hỏi thêm mẹ\"},\"metrics\":{\"topics\":[]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics.topics", hasSize(2))).andExpect(jsonPath("$.tutorContent.SUMMARY").value("Em học tốt"));
        for (Object[] who : new Object[][] {{learner, "LEARNER"}, {admin, "ADMIN"}, {UUID.randomUUID(), "TUTOR"}, {UUID.randomUUID(), "SUPPORT"}}) {
            view(report, (UUID) who[0], (String) who[1]).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REPORT_NOT_FOUND"));
        }
        call(get(API + "/plans/" + plan + "/reports"), learner, "LEARNER", null).andExpect(jsonPath("$", hasSize(0)));
        call(get(API + "/plans/" + plan + "/reports"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(1)));
        call(get(API + "/plans/" + plan + "/reports"), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isNotFound());

        publish(report, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        String seen = body(view(report, learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.content.SUMMARY").value("Em học tốt"))
                .andExpect(jsonPath("$.metrics.topics", hasSize(2))));
        assertFalse(seen.contains("Hỏi thêm mẹ"), seen);
        view(report, admin, "ADMIN").andExpect(status().isOk());
        view(report, UUID.randomUUID(), "LEARNER").andExpect(status().isNotFound());
        call(get(API + "/plans/" + plan + "/reports"), learner, "LEARNER", null).andExpect(jsonPath("$[0].content.SUMMARY").value("Em học tốt"));
        List<String> events = jdbc.sql("SELECT body FROM outbox WHERE event_key = ?").param(report).query(String.class).list();
        assertEquals(1, events.size());
        assertTrue(events.getFirst().contains("REPORT_PUBLISHED") && events.getFirst().contains(learner.toString()), events.getFirst());

        edit(report, "\"tutorContent\":{\"SUMMARY\":\"Khác\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPORT_PUBLISHED"));
        call(post(API + "/reports/" + report + "/unpublish"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.tutorContent.NOTE").value("Hỏi thêm mẹ"));
        view(report, learner, "LEARNER").andExpect(status().isNotFound());
        verify(ai, never()).report(any());
    }

    @Test
    void aiWritesFromNumbersAndWrongAnswersAndNeverPublishes() throws Exception {
        use("RP2", "Đại số", "Hình học");
        aiWrites("OPENAI");
        String exam = done(5, plan, "Đại số 4", "Hình học 4");
        String report = read(create(true, exam).andExpect(status().isCreated()), "$.id");
        finished(report).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.aiContent.strengths[0].topic").value("Đại số"))
                .andExpect(jsonPath("$.aiContent.weaknesses[0].evidence", contains("Bài 1, câu 6"))).andExpect(jsonPath("$.tutorContent").isEmpty());
        ReportRequest r = asked.getFirst();
        assertEquals(1, r.exams());
        assertEquals(learner, r.learnerId());
        assertEquals(List.of("NOT_COMPARABLE", "NOT_COMPARABLE"), r.topics().stream().map(t -> t.trend()).toList()); // one exam shows no progress
        assertEquals(List.of("t2", "t2", "t2"), r.questions().stream().map(q -> q.topic()).toList());
        assertEquals("2", r.questions().getFirst().chosen());
        assertEquals("1", r.questions().getFirst().correct());

        publish(report, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REPORT_EMPTY")); // the tutor has written nothing
        edit(report, "\"tutorContent\":{\"SUMMARY\":\"Bản của tôi\"}").andExpect(status().isOk());
        call(post(API + "/reports/" + report + "/ai-rewrite"), tutor, "TUTOR", "{\"instruction\":\"Ngắn hơn\"}").andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").exists());
        finished(report).andExpect(jsonPath("$.tutorContent.SUMMARY").value("Bản của tôi"));
        assertEquals("Ngắn hơn", asked.getLast().instruction());
        publish(report, null).andExpect(status().isOk());
        call(post(API + "/reports/" + report + "/ai-rewrite"), tutor, "TUTOR", "{}").andExpect(status().isConflict());
        String seen = body(view(report, learner, "LEARNER"));
        assertFalse(seen.contains("Nhầm cạnh"), seen);
    }

    /** A corrected grade makes new numbers; words about the old ones do not stand beside them, whether AI was done or still writing. */
    @Test
    void whatAiWroteAboutOldNumbersGoes() throws Exception {
        use("RP8", "Đại số");
        aiWrites("OPENAI");
        String exam = done(1, plan, "Đại số 4");
        String report = read(create(true, exam), "$.id");
        finished(report).andExpect(jsonPath("$.aiContent.summary").value("Tổng quan"));
        create(false, exam).andExpect(jsonPath("$.aiContent.summary").value("Tổng quan")); // nothing changed
        edit(report, "\"tutorContent\":{\"SUMMARY\":\"Của tôi\"}");
        correct(exam, 2);
        create(false, exam).andExpect(jsonPath("$.aiContent").isEmpty()).andExpect(jsonPath("$.tutorContent.SUMMARY").value("Của tôi"));

        CountDownLatch asked = new CountDownLatch(1), mayAnswer = new CountDownLatch(1);
        doAnswer(i -> {
            asked.countDown();
            mayAnswer.await(10, TimeUnit.SECONDS);
            return new Report(List.of(new Finding("t1", "Vững", List.of("t1"))), List.of(), List.of(), "Số cũ", "OPENAI", "m");
        }).when(ai).report(any());
        call(post(API + "/reports/" + report + "/ai-rewrite"), tutor, "TUTOR", "{}").andExpect(status().isAccepted());
        asked.await(10, TimeUnit.SECONDS);
        correct(exam, 3);
        create(false, exam);
        mayAnswer.countDown();
        finished(report).andExpect(jsonPath("$.task.errorCode").value("NUMBERS_CHANGED")).andExpect(jsonPath("$.aiContent").isEmpty());
    }

    /** The answer at this place counts as right from now on. */
    void correct(String exam, int position) {
        assertEquals(1, jdbc.sql("UPDATE attempt_items SET credit = 1 WHERE position = ? AND attempt_id = (SELECT id FROM attempts WHERE exam_id = ?::uuid)")
                .params(position, exam).update());
    }

    @Test
    void sampleTextIsPublishedOnlyOnPurposeAndAFailureLeavesTheReport() throws Exception {
        use("RP3", "Đại số");
        aiWrites("MOCK");
        String report = read(create(true, done(1, plan, "Đại số 4")), "$.id");
        finished(report).andExpect(jsonPath("$.task.simulated").value(true));
        edit(report, "\"tutorContent\":{\"SUMMARY\":\"[Mock] Tổng quan\"},\"sections\":[\"SUMMARY\"]");
        publish(report, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MOCK_CONTENT"));
        publish(report, "{\"acceptMock\":true}").andExpect(status().isOk());
        call(post(API + "/reports/" + report + "/unpublish"), tutor, "TUTOR", null);

        doAnswer(i -> { throw new ApiException(HttpStatus.FORBIDDEN, "LEARNER_CONSENT_REQUIRED", "Người học chưa đồng ý"); }).when(ai).report(any());
        call(post(API + "/reports/" + report + "/ai-rewrite"), tutor, "TUTOR", "{}").andExpect(status().isAccepted());
        finished(report).andExpect(jsonPath("$.task.errorCode").value("LEARNER_CONSENT_REQUIRED")).andExpect(jsonPath("$.aiContent.summary").value("[Mock] Tổng quan"));
    }

    @Test
    void withTooFewQuestionsAiIsNotAsked() throws Exception {
        use("RP4", "Đại số");
        String exam = done(1, plan, "Đại số 3");
        String report = read(create(true, exam).andExpect(status().isCreated()).andExpect(jsonPath("$.enoughData").value(false)).andExpect(jsonPath("$.task").isEmpty()), "$.id");
        call(post(API + "/reports/" + report + "/ai-rewrite"), tutor, "TUTOR", "{}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_DATA"));
        verify(ai, never()).report(any());
    }

    @Test
    void oneExamOfSomebodyElseRefusesTheWholeRequest() throws Exception {
        use("RP5", "Đại số");
        UUID other = UUID.randomUUID();
        plan(other, UUID.randomUUID(), tutor, "RP5", "CONFIRMED", null);
        String mine = done(1, plan, "Đại số 4"), theirs = exam(other, "Đại số 4"), open = exam(plan, "Đại số 4");
        for (String wrong : List.of(theirs, open, UUID.randomUUID().toString())) {
            create(false, mine, wrong).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        }
        create(false).andExpect(status().isBadRequest());
        call(post(API + "/plans/" + plan + "/reports"), UUID.randomUUID(), "TUTOR", "{\"examIds\":[\"" + mine + "\"],\"useAi\":false}").andExpect(status().isNotFound());
        call(post(API + "/plans/" + plan + "/reports"), learner, "LEARNER", "{\"examIds\":[\"" + mine + "\"],\"useAi\":false}").andExpect(status().isForbidden());
    }

    /** T-11: the last exam with enough questions of a topic counts, and the change since the first such exam. */
    @Test
    void theNextExamStartsFromWeakAndImprovedTopics() throws Exception {
        use("RP7", "Đại số", "Hình học", "Xác suất");
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Bài sau\",\"kind\":\"PERIODIC\"}"), "$.draft.id");
        String url = API + "/drafts/" + draft + "/ai-plan";
        call(post(url), tutor, "TUTOR", "{\"fromResults\":true}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_DATA"));
        verify(ai, never()).plan(any());
        done(0, plan, "Đại số 4");
        done(5, plan, "Đại số 4", "Hình học 4", "Xác suất 2");
        List<PlanRequest> plans = new ArrayList<>();
        doAnswer(i -> {
            plans.add(i.getArgument(0));
            return new Plan(12, null, 30, 50, 20, List.of(new Weight("t2", 3), new Weight("t1", 1)), null, false);
        }).when(ai).plan(any());
        call(post(url), tutor, "TUTOR", "{\"fromResults\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.config.questionCount").value(12))
                .andExpect(jsonPath("$.config.topics", hasSize(2))).andExpect(jsonPath("$.basis[*].topic", contains("Đại số", "Hình học")))
                .andExpect(jsonPath("$.basis[0].trend").value("IMPROVED")).andExpect(jsonPath("$.basis[*].weak", contains(false, true)));
        assertEquals(learner, plans.getFirst().learnerId());
        assertEquals(List.of(100.0, 25.0), plans.getFirst().results().stream().map(r -> r.percent()).toList());
        call(post(url), tutor, "TUTOR", "{}").andExpect(status().isBadRequest());
        call(get(API + "/drafts/" + draft), tutor, "TUTOR", null).andExpect(jsonPath("$.draft.config.questionCount").isEmpty()); // nothing changes until the tutor agrees
    }

    ResultActions explain(String exam, int position, UUID who, String role) throws Exception {
        return call(post(API + "/exams/" + exam + "/questions/" + position + "/explain"), who, role, null);
    }

    @Test
    void aWrongAnswerIsExplainedOnceAndOnlyWhenTheAnswersAreOpen() throws Exception {
        use("RP6", "Đại số");
        doAnswer(i -> new Explained("Vì vậy nên", "OPENAI", "m", false)).when(ai).explain(any());
        String exam = exam(plan, "Đại số 4");
        explain(exam, 1, learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANSWERS_CLOSED"));
        take(1, exam);
        explain(exam, 2, learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Vì vậy nên"));
        explain(exam, 2, tutor, "TUTOR").andExpect(status().isOk());
        verify(ai, times(1)).explain(argThat(r -> "B".equals(r.chosen()) && r.learnerId() == null && r.message() == null && r.question().topic() == null));
        explain(exam, 9, learner, "LEARNER").andExpect(status().isNotFound());
        for (Object[] who : new Object[][] {{UUID.randomUUID(), "LEARNER"}, {admin, "ADMIN"}, {UUID.randomUUID(), "SUPPORT"}}) {
            assertTrue(explain(exam, 2, (UUID) who[0], (String) who[1]).andReturn().getResponse().getStatus() >= 403);
        }
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"answersReleased\":false}").andExpect(status().isOk());
        explain(exam, 2, learner, "LEARNER").andExpect(status().isConflict());
        explain(exam, 3, tutor, "TUTOR").andExpect(status().isOk());
        verify(ai).explain(argThat(r -> learner.equals(r.learnerId())));
    }

    @Test
    void twoDevicesAskingAtOncePayOnce() throws Exception {
        use("RP9", "Đại số");
        CountDownLatch asked = new CountDownLatch(1), mayAnswer = new CountDownLatch(1);
        doAnswer(i -> {
            asked.countDown();
            mayAnswer.await(10, TimeUnit.SECONDS);
            return new Explained("Vì vậy nên", "OPENAI", "m", false);
        }).when(ai).explain(any());
        String exam = done(1, plan, "Đại số 4");
        var first = CompletableFuture.supplyAsync(() -> {
            try { return explain(exam, 2, learner, "LEARNER").andReturn().getResponse().getStatus(); } catch (Exception e) { throw new IllegalStateException(e); }
        });
        asked.await(10, TimeUnit.SECONDS);
        try {
            CompletableFuture.runAsync(mayAnswer::countDown, CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS));
            explain(exam, 2, learner, "LEARNER").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_RUNNING"));
        } finally {
            mayAnswer.countDown();
        }
        assertEquals(200, first.get());
        explain(exam, 2, learner, "LEARNER").andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Vì vậy nên"));
        verify(ai, times(1)).explain(any());
    }
}
