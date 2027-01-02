package vn.giasu.assessment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.ai.AiClient.ExplainRequest;
import vn.giasu.assessment.ai.AiClient.Explained;
import vn.giasu.assessment.ai.AiClient.GenerateRequest;
import vn.giasu.assessment.ai.AiClient.Question;
import vn.giasu.assessment.ai.AiClient.Written;
import vn.giasu.common.web.ApiException;

/** T-12: a learner practises alone. No period is needed, and nothing here may help with an exam. */
class PracticePostgresTest extends TakenExamsPostgresTest {
    static final String PRACTICE = API + "/practice";
    final List<GenerateRequest> asked = new ArrayList<>();
    /** Open by default; a test that looks at a session while AI still writes closes it first. */
    CountDownLatch aiMayAnswer = new CountDownLatch(0);

    ResultActions create(UUID who, String mode, String subject, int count) throws Exception {
        return call(post(PRACTICE), who, "LEARNER", "{\"mode\":\"%s\",\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"questionCount\":%d}".formatted(mode, subject, count));
    }

    ResultActions createEasy(UUID who, String subject, int count) throws Exception {
        return call(post(PRACTICE), who, "LEARNER", "{\"mode\":\"PRACTICE\",\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"difficulty\":1,\"questionCount\":%d}".formatted(subject, count));
    }

    ResultActions view(UUID who, String id) throws Exception { return call(get(PRACTICE + "/" + id), who, "LEARNER", null); }

    /** Answers the question at this place (from 0) well or badly, whatever the order of its options. */
    ResultActions answer(String id, int at, boolean well) throws Exception {
        String question = read(view(learner, id), "$.questions[" + at + "].id");
        return call(post(PRACTICE + "/" + id + "/questions/" + question + "/answer"), learner, "LEARNER", "{\"choice\":\"" + letter(question, well) + "\"}");
    }

    String letter(String question, boolean well) {
        String order = jdbc.sql("SELECT option_order FROM practice_questions WHERE id = ?::uuid").param(question).query(String.class).single();
        String right = jdbc.sql("SELECT body ->> 'correct' FROM practice_questions WHERE id = ?::uuid").param(question).query(String.class).single();
        return String.valueOf("ABCD".charAt((order.indexOf(right) + (well ? 0 : 1)) % 4));
    }

    /** AI writes all but `missing` of what it is asked for; the right answer is A. */
    void aiWrites(int missing) {
        doAnswer(i -> {
            GenerateRequest r = i.getArgument(0);
            asked.add(r);
            assertTrue(aiMayAnswer.await(10, SECONDS));
            List<Question> all = r.spec().cells().stream().flatMap(c -> IntStream.range(0, c.count()).mapToObj(n ->
                    new Question("Câu AI " + UUID.randomUUID(), List.of("đúng", "sai 1", "sai 2", "sai 3"), "A", "Vì vậy", c.topic(), c.difficulty()))).toList();
            return new Written(all.subList(0, all.size() - missing), List.of(), "OPENAI", "m");
        }).when(ai).generate(any());
    }

    /** The answer as soon as AI is done. */
    ResultActions ready(UUID who, String id) throws Exception {
        long end = System.nanoTime() + SECONDS.toNanos(10);
        while (read(view(who, id), "$.session.status").equals("GENERATING") && System.nanoTime() < end) Thread.sleep(30);
        return view(who, id);
    }

    @Test
    void practiceFromTheBankTellsRightOrWrongAtOnceAndStaysOutOfTheGradebook() throws Exception {
        plan(plan, learner, tutor, "PR1", "CONFIRMED", null);
        bank("PR1", 12);
        ResultActions r = create(learner, "PRACTICE", "PR1", 3).andExpect(status().isAccepted()).andExpect(jsonPath("$.session.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.questions", hasSize(3))).andExpect(jsonPath("$.questions[*].source", everyItem(is("BANK"))))
                .andExpect(jsonPath("$.questions[*].correctOption", everyItem(nullValue()))).andExpect(jsonPath("$.questions[*].explanation", everyItem(nullValue())));
        verify(ai, never()).generate(any());
        String id = read(r, "$.session.id");
        assertEquals(id, read(create(learner, "MOCK_EXAM", "PR1", 5), "$.session.id")); // the unfinished one of the subject comes back
        answer(id, 0, true).andExpect(status().isOk()).andExpect(jsonPath("$.questions[0].correct").value(true)).andExpect(jsonPath("$.questions[0].explanation").value(containsString("Cộng")))
                .andExpect(jsonPath("$.questions[1].correctOption").isEmpty()).andExpect(jsonPath("$.session.correctCount").isEmpty());
        answer(id, 0, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_ANSWERED"));
        answer(id, 1, false).andExpect(jsonPath("$.questions[1].correct").value(false));
        answer(id, 2, true).andExpect(jsonPath("$.session.status").value("DONE")).andExpect(jsonPath("$.session.correctCount").value(2)).andExpect(jsonPath("$.session.score").value(6.67));
        view(UUID.randomUUID(), id).andExpect(status().isNotFound());
        call(get(PRACTICE + "/" + id), tutor, "TUTOR", null).andExpect(status().isForbidden());
        call(get(PRACTICE + "/" + id), admin, "ADMIN", null).andExpect(status().isForbidden());

        call(get(API + "/plans/" + plan + "/gradebook"), tutor, "TUTOR", null).andExpect(jsonPath("$.exams", hasSize(0)));
    }

    @Test
    void privateQuestionsAndTheOnesOfAClosedExamAreLeftOut() throws Exception {
        use("PR2", "Đại số");
        String question = "{\"subjectCode\":\"PR2\",\"levelCode\":\"THCS\",\"topicId\":\"" + topics.get("Đại số") + "\",\"difficulty\":1,\"content\":\"%s\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"}";
        call(post(API + "/questions"), tutor, "TUTOR", question.formatted("Câu riêng của gia sư")).andExpect(status().isCreated());
        for (int i = 0; i < 4; i++) call(post(API + "/admin/questions"), admin, "ADMIN", question.formatted("Đại số 4 câu " + i)).andExpect(status().isCreated());
        String exam = exam(plan, "Đại số 4"); // the tutor typed the same questions, so only their text gives them away
        aiWrites(0);
        aiMayAnswer = new CountDownLatch(1);
        String id = read(createEasy(learner, "PR2", 4).andExpect(jsonPath("$.session.status").value("GENERATING")).andExpect(jsonPath("$.questions", hasSize(0))), "$.session.id");
        aiMayAnswer.countDown();
        ready(learner, id).andExpect(jsonPath("$.questions", hasSize(4))).andExpect(jsonPath("$.questions[*].source", everyItem(is("AI"))));
        assertEquals("LEARNER", asked.getFirst().role());
        take(4, exam);
        String other = read(createEasy(UUID.randomUUID(), "PR2", 4), "$.questions[0].content"); // somebody without that exam gets them from the bank
        assertTrue(other.startsWith("Đại số 4 câu"), other);
        call(post(PRACTICE + "/" + id + "/finish"), learner, "LEARNER", null).andExpect(jsonPath("$.session.status").value("DONE"));
        createEasy(learner, "PR2", 4).andExpect(jsonPath("$.questions[*].source", everyItem(is("BANK")))); // handed in, so its answers are open
        assertEquals(0, jdbc.sql("SELECT count(*) FROM practice_questions WHERE content LIKE 'Câu riêng%'").query(Integer.class).single());
    }

    /** The learner would read the right answer of the exam in the practice session. */
    @Test
    void whatAiWritesIsLeftOutTooWhenItIsInAClosedExam() throws Exception {
        use("PR10", "Đại số");
        exam(plan, "Đại số 1"); // its question is "Đại số 1 câu 0"
        doAnswer(i -> new Written(Stream.of("Đại số 1 câu 0", "Câu mới 1", "Câu mới 2").map(c ->
                new Question(c, List.of("1", "2", "3", "4"), "A", "Vì vậy", "t1", 1)).toList(), List.of(), "OPENAI", "m")).when(ai).generate(any());
        String id = read(createEasy(learner, "PR10", 3), "$.session.id");
        ready(learner, id).andExpect(jsonPath("$.questions", hasSize(2))).andExpect(jsonPath("$.questions[*].content", everyItem(containsString("Câu mới"))))
                .andExpect(jsonPath("$.session.note").value(containsString("2/3")));
    }

    /** One wrong answer in one question says little; a topic known to be weak goes first. */
    @Test
    void aTopicWithTooFewQuestionsIsNotWeakBesideOneThatIs() throws Exception {
        use("PR11", "Đại số", "Hình học");
        aiWrites(0);
        String config = "{\"mode\":\"PRACTICE\",\"subjectCode\":\"PR11\",\"levelCode\":\"THCS\",\"topicIds\":[\"%s\"],\"questionCount\":%d}";
        String few = read(call(post(PRACTICE), learner, "LEARNER", config.formatted(topics.get("Hình học"), 3)), "$.session.id");
        ready(learner, few);
        for (int i = 0; i < 3; i++) answer(few, i, false);
        String many = read(call(post(PRACTICE), learner, "LEARNER", config.formatted(topics.get("Đại số"), 5)), "$.session.id");
        ready(learner, many);
        for (int i = 0; i < 5; i++) answer(many, i, i < 2);
        again(many, "WEAK_TOPICS").andExpect(jsonPath("$.session.config.topicIds[*]", contains(topics.get("Đại số").toString())));
    }

    @Test
    void nothingOpensWhileAnExamRuns() throws Exception {
        use("PR3", "Đại số");
        bankOf("PR3", 6);
        String done = read(create(learner, "PRACTICE", "PR3", 3), "$.session.id");
        for (int i = 0; i < 3; i++) answer(done, i, false);
        String open = read(create(learner, "PRACTICE", "PR3", 3), "$.session.id");
        String first = read(view(learner, open), "$.questions[0].id"), answered = read(view(learner, done), "$.questions[0].id");
        String exam = exam(plan, "Đại số 2");
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        List<ResultActions> all = List.of(create(learner, "PRACTICE", "PR3", 3), view(learner, open), view(learner, done),
                call(post(PRACTICE + "/" + open + "/questions/" + first + "/answer"), learner, "LEARNER", "{\"choice\":\"A\"}"),
                call(post(PRACTICE + "/" + open + "/finish"), learner, "LEARNER", null),
                call(post(PRACTICE + "/" + done + "/questions/" + answered + "/ask"), learner, "LEARNER", "{\"message\":\"Vì sao?\"}"),
                call(post(PRACTICE + "/" + done + "/again"), learner, "LEARNER", "{\"type\":\"SAME\"}"));
        for (ResultActions r : all) r.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_IN_PROGRESS"));
        verify(ai, never()).explain(any());
        call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", "{\"answers\":[]}").andExpect(status().isOk());
        view(learner, open).andExpect(status().isOk());
    }

    @Test
    void aMockExamKeepsItsAnswersUntilItIsOver() throws Exception {
        use("PR4", "Đại số");
        bankOf("PR4", 6);
        String id = read(create(learner, "MOCK_EXAM", "PR4", 4).andExpect(jsonPath("$.session.deadlineAt").isNotEmpty()).andExpect(jsonPath("$.session.config.minutes").value(8)), "$.session.id");
        List<String> ids = read(view(learner, id), "$.questions[*].id");
        answer(id, 0, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MOCK_EXAM"));
        save(id, ids.get(0), letter(ids.get(0), false)).andExpect(status().isNoContent());
        save(id, ids.get(0), letter(ids.get(0), true)).andExpect(status().isNoContent()); // may still change
        save(id, ids.get(1), letter(ids.get(1), true)).andExpect(status().isNoContent());
        save(id, UUID.randomUUID().toString(), "A").andExpect(status().isNotFound());
        view(learner, id).andExpect(jsonPath("$.questions[0].chosen").isNotEmpty()).andExpect(jsonPath("$.questions[*].correct", everyItem(nullValue())))
                .andExpect(jsonPath("$.questions[*].correctOption", everyItem(nullValue()))).andExpect(jsonPath("$.questions[*].explanation", everyItem(nullValue())))
                .andExpect(jsonPath("$.session.correctCount").isEmpty());
        for (String to : List.of("/ask", "/report")) {
            call(post(PRACTICE + "/" + id + "/questions/" + ids.get(0) + to), learner, "LEARNER", "{\"message\":\"?\",\"reason\":\"?\"}").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("NOT_ANSWERED"));
        }
        jdbc.sql("UPDATE practice_sessions SET deadline_at = app_now() - interval '50 seconds' WHERE id = ?::uuid").param(id).update();
        save(id, ids.get(2), letter(ids.get(2), true)).andExpect(status().isNoContent()); // on its way when the time was up
        jdbc.sql("UPDATE practice_sessions SET deadline_at = app_now() - interval '61 seconds' WHERE id = ?::uuid").param(id).update();
        save(id, ids.get(3), letter(ids.get(3), true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TIME_OVER"));
        call(post(PRACTICE + "/" + id + "/finish"), learner, "LEARNER", "{\"answers\":[{\"questionId\":\"" + ids.get(3) + "\",\"choice\":\"" + letter(ids.get(3), true) + "\"}]}")
                .andExpect(jsonPath("$.session.status").value("DONE")).andExpect(jsonPath("$.session.score").value(7.5))
                .andExpect(jsonPath("$.questions[3].correct").value(false)).andExpect(jsonPath("$.questions[3].correctOption").isNotEmpty());
    }

    ResultActions save(String id, String question, String choice) throws Exception {
        return call(put(PRACTICE + "/" + id + "/answers"), learner, "LEARNER", "{\"answers\":[{\"questionId\":\"" + question + "\",\"choice\":\"" + choice + "\"}]}");
    }

    @Test
    void aMockExamNobodyHandedInEndsByItself() throws Exception {
        use("PR5", "Đại số");
        bankOf("PR5", 6); // enough of each difficulty: with a question missing, AI would still be at work below
        String id = read(create(learner, "MOCK_EXAM", "PR5", 4), "$.session.id");
        jdbc.sql("UPDATE practice_sessions SET deadline_at = app_now() - interval '2 hours', created_at = app_now() - interval '3 hours' WHERE id = ?::uuid").param(id).update();
        call(get(PRACTICE), learner, "LEARNER", null).andExpect(jsonPath("$[0].status").value("DONE")).andExpect(jsonPath("$[0].score").value(0.0));
    }

    /** `n` approved questions of difficulty 1 to 3 about "Đại số". */
    void bankOf(String subject, int n) throws Exception {
        for (int i = 0; i < n; i++) {
            call(post(API + "/admin/questions"), admin, "ADMIN", """
                    {"subjectCode":"%s","levelCode":"THCS","topicId":"%s","difficulty":%d,"content":"Câu ngân hàng %d","options":["1","2","3","4"],"correct":"A","explanation":"Vì thế"}"""
                    .formatted(subject, topics.get("Đại số"), i % 3 + 1, i)).andExpect(status().isCreated());
        }
    }

    @Test
    void withoutAiTheBankMakesAShorterSessionOrNone() throws Exception {
        use("PR6", "Đại số");
        doThrow(new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", "Bạn đã dùng hết 3 lượt hôm nay")).when(ai).generate(any());
        String none = read(create(learner, "PRACTICE", "PR6", 5), "$.session.id");
        ready(learner, none).andExpect(jsonPath("$.session.status").value("FAILED")).andExpect(jsonPath("$.session.note").value("Bạn đã dùng hết 3 lượt hôm nay"));
        bankOf("PR6", 3);
        String few = read(create(learner, "PRACTICE", "PR6", 5), "$.session.id");
        assertNotEquals(none, few);
        ready(learner, few).andExpect(jsonPath("$.session.status").value("IN_PROGRESS")).andExpect(jsonPath("$.questions", hasSize(3)))
                .andExpect(jsonPath("$.session.note").value(containsString("3/5")));
        call(post(PRACTICE), learner, "LEARNER", "{\"mode\":\"PRACTICE\",\"subjectCode\":\"KHONGCO\",\"levelCode\":\"THCS\",\"questionCount\":5}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_TOPICS"));
        create(learner, "PRACTICE", "PR6", 21).andExpect(status().isBadRequest());
    }

    @Test
    void aFollowUpIsAboutAnAnsweredQuestionAndKnowsTheEarlierOnes() throws Exception {
        use("PR7", "Đại số");
        bankOf("PR7", 3);
        List<ExplainRequest> sent = new ArrayList<>();
        doAnswer(i -> {
            sent.add(i.getArgument(0));
            return new Explained("Trả lời " + sent.size(), "OPENAI", "m", false);
        }).when(ai).explain(any());
        String id = read(create(learner, "PRACTICE", "PR7", 3), "$.session.id"), question = read(view(learner, id), "$.questions[0].id");
        String url = PRACTICE + "/" + id + "/questions/" + question + "/ask";
        call(post(url), learner, "LEARNER", "{\"message\":\"Vì sao?\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ANSWERED"));
        answer(id, 0, false);
        for (int i = 1; i <= 8; i++) call(post(url), learner, "LEARNER", "{\"message\":\"Hỏi " + i + "\"}").andExpect(jsonPath("$.answer").value("Trả lời " + i));
        assertEquals(6, sent.getLast().history().size());
        assertEquals("Hỏi 7", sent.getLast().history().getLast().question());
        assertEquals("Hỏi 8", sent.getLast().message());
        view(learner, id).andExpect(jsonPath("$.questions[0].turns", hasSize(8)));
        call(post(url), UUID.randomUUID(), "LEARNER", "{\"message\":\"x\"}").andExpect(status().isNotFound());
    }

    @Test
    void aReportedQuestionReachesTheAdminWithoutTheLearnerAndLeavesTheBank() throws Exception {
        use("PR8", "Đại số");
        bankOf("PR8", 3);
        String id = read(create(learner, "PRACTICE", "PR8", 3), "$.session.id"), question = read(view(learner, id), "$.questions[0].id");
        answer(id, 0, false);
        call(post(PRACTICE + "/" + id + "/questions/" + question + "/report"), learner, "LEARNER", "{\"reason\":\"Đáp án sai\"}").andExpect(status().isNoContent());
        view(learner, id).andExpect(jsonPath("$.questions[0].reported").value(true));
        String reports = API + "/admin/practice-reports", mine = "$[?(@.id == '" + question + "')]";
        ResultActions seen = call(get(reports), admin, "ADMIN", null).andExpect(jsonPath(mine + ".reason").value("Đáp án sai"));
        assertFalse(body(seen).contains(learner.toString()) || body(seen).contains(id));
        call(get(reports), learner, "LEARNER", null).andExpect(status().isForbidden());
        call(post(reports + "/" + question + "/resolve"), learner, "LEARNER", null).andExpect(status().isForbidden());
        call(post(reports + "/" + question + "/resolve"), admin, "ADMIN", "{\"withdraw\":true}").andExpect(status().isNoContent());
        call(get(reports), admin, "ADMIN", null).andExpect(jsonPath(mine, hasSize(0)));
        call(get(reports + "?resolved=true"), admin, "ADMIN", null).andExpect(jsonPath(mine, hasSize(1)));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM questions WHERE subject_code = 'PR8' AND status = 'REJECTED'").query(Integer.class).single());
        call(post(reports + "/" + UUID.randomUUID() + "/resolve"), admin, "ADMIN", null).andExpect(status().isNotFound());
    }

    @Test
    void whatWentWrongIsPractisedAgainAndProgressCountsTheLastTry() throws Exception {
        use("PR9", "Đại số", "Hình học");
        bankOf("PR9", 9);
        String config = "{\"mode\":\"PRACTICE\",\"subjectCode\":\"PR9\",\"levelCode\":\"THCS\",\"topicIds\":[\"" + topics.get("Đại số") + "\"],\"difficulty\":%d,\"questionCount\":3}";
        String id = read(call(post(PRACTICE), learner, "LEARNER", config.formatted(2)).andExpect(jsonPath("$.questions[*].difficulty", everyItem(is(2)))), "$.session.id");
        call(post(PRACTICE + "/" + id + "/again"), learner, "LEARNER", "{\"type\":\"SAME\"}").andExpect(jsonPath("$.code").value("PRACTICE_NOT_DONE"));
        answer(id, 0, true);
        answer(id, 1, false);
        answer(id, 2, false);
        String progress = PRACTICE + "/progress?subject=PR9&level=THCS";
        call(get(progress), learner, "LEARNER", null).andExpect(jsonPath("$.topics[0].percent").value(33.3)).andExpect(jsonPath("$.topics[0].weak").value(false)) // only 3 questions
                .andExpect(jsonPath("$.sessions", hasSize(1)));
        String again = read(again(id, "WRONG_ONLY").andExpect(jsonPath("$.questions", hasSize(2))).andExpect(jsonPath("$.questions[*].chosen", everyItem(nullValue()))), "$.session.id");
        answer(again, 0, true);
        answer(again, 1, true);
        call(get(progress), learner, "LEARNER", null).andExpect(jsonPath("$.topics", hasSize(1))).andExpect(jsonPath("$.topics[0].total").value(3)).andExpect(jsonPath("$.topics[0].percent").value(100.0))
                .andExpect(jsonPath("$.sessions", hasSize(2)));
        again(again, "WRONG_ONLY").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_PRACTICE"));
        again(again, "WEAK_TOPICS").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_WEAK_TOPICS"));
        String same = read(again(id, "SAME").andExpect(jsonPath("$.questions", hasSize(3))), "$.session.id");
        for (int i = 0; i < 3; i++) answer(same, i, false);
        aiWrites(0);
        again(same, "WEAK_TOPICS").andExpect(jsonPath("$.session.config.topicIds", hasSize(1))).andExpect(jsonPath("$.session.sourceSessionId").value(same))
                .andExpect(jsonPath("$.questions[*].topic", everyItem(is("Đại số"))));
        call(get(PRACTICE + "/progress?subject=PR9&level=THCS&grade=9"), learner, "LEARNER", null).andExpect(jsonPath("$.topics", hasSize(0)));
        again(id, "SAME").andExpect(jsonPath("$.session.id", not(id)));
    }

    ResultActions again(String id, String type) throws Exception { return call(post(PRACTICE + "/" + id + "/again"), learner, "LEARNER", "{\"type\":\"" + type + "\"}"); }
}
