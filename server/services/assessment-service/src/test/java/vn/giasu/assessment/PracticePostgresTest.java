package vn.giasu.assessment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

    @Test
    void aQuestionAlmostLikeOneInAClosedExamIsLeftOutToo() throws Exception {
        use("PR15", "Đại số");
        String secret = "Một hình chữ nhật có chiều dài mười hai và chiều rộng năm thì chu vi bằng bao nhiêu", almost = secret.replace("thì", "hỏi");
        for (String content : List.of(almost, "Số nguyên tố nhỏ nhất", "Tổng ba góc của tam giác")) {
            call(post(API + "/admin/questions"), admin, "ADMIN", "{\"subjectCode\":\"PR15\",\"levelCode\":\"THCS\",\"topicId\":\"%s\",\"difficulty\":1,\"content\":\"%s\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"}"
                    .formatted(topics.get("Đại số"), content)).andExpect(status().isCreated());
        }
        String before = read(createEasy(learner, "PR15", 3).andExpect(jsonPath("$.questions", hasSize(3))), "$.session.id");
        finish(before);
        String exam = exam(plan, "Đại số 1");
        jdbc.sql("UPDATE exam_questions SET content = ? WHERE exam_id = ?::uuid").params(secret, exam).update();
        String again = read(again(before, "SAME").andExpect(jsonPath("$.questions", hasSize(2))).andExpect(jsonPath("$.questions[*].content", everyItem(not(almost)))), "$.session.id");
        finish(again);
        doAnswer(i -> new Written(Stream.of(almost, "Câu mới").map(c -> new Question(c, List.of("1", "2", "3", "4"), "A", "Vì vậy", "t1", 1)).toList(), List.of(), "OPENAI", "m")).when(ai).generate(any());
        ready(learner, read(createEasy(learner, "PR15", 3), "$.session.id"))
                .andExpect(jsonPath("$.questions[*].content", containsInAnyOrder("Số nguyên tố nhỏ nhất", "Tổng ba góc của tam giác", "Câu mới")));
    }

    @Test
    void whatAiSaysIsNotToldWhenTheExamClosedMeanwhile() throws Exception {
        use("PR16", "Đại số");
        String exam = done(0, plan, "Đại số 1"), id = copied(exam, "PR16", "PRACTICE"), content = "Đại số 1 câu 0", ask = PRACTICE + "/" + id + "/questions/" + question(id, content) + "/ask";
        respond(id, content, "B");
        for (String[] way : new String[][] {{"explanations_visible_at", "EXPLANATIONS_CLOSED"}, {"answers_visible_at", "SOURCE_CLOSED"}}) {
            doAnswer(i -> {
                jdbc.sql("UPDATE exams SET " + way[0] + " = NULL WHERE id = ?::uuid").param(exam).update();
                return new Explained("KIN", "OPENAI", "m", false);
            }).when(ai).explain(any());
            assertFalse(body(call(post(ask), learner, "LEARNER", "{\"message\":\"Vì sao?\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(way[1]))).contains("KIN"));
        }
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

    /** A bank question of this type; body without braces. */
    void banked(String subject, String type, String content, String body) {
        jdbc.sql("""
                INSERT INTO questions (id, subject_code, level_code, topic_id, topic, difficulty, type, content, body, explanation, origin, status, created_by)
                SELECT gen_random_uuid(), ?, 'THCS', id, name, 1, ?, ?, ?::jsonb, 'Vì vậy', 'MANUAL', 'APPROVED', ? FROM topics WHERE id = ?::uuid""")
                .params(subject, type, content, "{" + body + "}", admin, topics.get("Đại số")).update();
    }

    @Test
    void everyKindOfQuestionThatIsMarkedByItselfIsPractised() throws Exception {
        use("PR21", "Đại số");
        String options = "\"format\":\"PLAIN\",\"options\":[{\"id\":\"A\",\"text\":\"a\"},{\"id\":\"B\",\"text\":\"b\"},{\"id\":\"C\",\"text\":\"c\"},{\"id\":\"D\",\"text\":\"d\"}";
        banked("PR21", "MULTIPLE_CHOICE", "Một đáp án", options + ",{\"id\":\"E\",\"text\":\"e\"}],\"correct\":\"E\"");
        banked("PR21", "MULTI_SELECT", "Nhiều đáp án", options + "],\"correct\":\"AC\"");
        banked("PR21", "TRUE_FALSE", "Đúng sai", options + "],\"correct\":\"A1B0C1D0\"");
        banked("PR21", "SHORT_ANSWER", "Trả lời ngắn", "\"format\":\"PLAIN\",\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"3,5\"}]");
        banked("PR21", "ESSAY", "Tự luận", "\"format\":\"PLAIN\"");
        String id = read(createEasy(learner, "PR21", 4).andExpect(jsonPath("$.questions[*].type", containsInAnyOrder("MULTIPLE_CHOICE", "MULTI_SELECT", "TRUE_FALSE", "SHORT_ANSWER")))
                .andExpect(jsonPath("$.questions[?(@.numeric == true)].type", contains("SHORT_ANSWER"))).andExpect(jsonPath("$.questions[*].accepted[*]", hasSize(0))), "$.session.id");
        respond(id, "Trả lời ngắn", "B".repeat(201)).andExpect(status().isBadRequest());
        respond(id, "Đúng sai", "AB").andExpect(jsonPath("$.code").value("INVALID_ANSWER"));
        respond(id, "Một đáp án", String.valueOf("ABCDE".charAt(order(id, "Một đáp án").indexOf('E')))).andExpect(only("Một đáp án", "outcome", "RIGHT"));
        String order = order(id, "Nhiều đáp án");
        respond(id, "Nhiều đáp án", Stream.of('A', 'C').map(c -> String.valueOf("ABCD".charAt(order.indexOf(c)))).sorted().reduce("", String::concat)).andExpect(only("Nhiều đáp án", "outcome", "RIGHT"));
        respond(id, "Đúng sai", "A1B0C1D1").andExpect(only("Đúng sai", "outcome", "PARTIAL")).andExpect(only("Đúng sai", "correct", false));
        respond(id, "Trả lời ngắn", "7/2").andExpect(only("Trả lời ngắn", "outcome", "RIGHT")).andExpect(only("Trả lời ngắn", "askable", false))
                .andExpect(jsonPath("$.session.status").value("DONE")).andExpect(jsonPath("$.session.correctCount").value(3)).andExpect(jsonPath("$.session.score").value(8.75));
        call(post(PRACTICE + "/" + id + "/questions/" + question(id, "Trả lời ngắn") + "/ask"), learner, "LEARNER", "{\"message\":\"Vì sao?\"}").andExpect(jsonPath("$.code").value("TYPE_NOT_FOR_AI"));
        again(id, "WRONG_ONLY").andExpect(jsonPath("$.questions[*].content", contains("Đúng sai")));
    }

    static org.springframework.test.web.servlet.ResultMatcher only(String content, String field, Object value) { return jsonPath("$.questions[?(@.content == '" + content + "')]." + field, contains(value)); }

    String question(String session, String content) { return of(session, content, "id::text"); }

    String order(String session, String content) { return of(session, content, "option_order"); }

    String of(String session, String content, String column) {
        return jdbc.sql("SELECT " + column + " FROM practice_questions WHERE session_id = ?::uuid AND content = ?").params(session, content).query(String.class).single();
    }

    ResultActions respond(String id, String content, String choice) throws Exception {
        return call(post(PRACTICE + "/" + id + "/questions/" + question(id, content) + "/answer"), learner, "LEARNER", "{\"choice\":\"" + choice + "\"}");
    }

    /** A session with the questions of an exam, as the notebook of mistakes makes it. */
    String copied(String exam, String subject, String mode) {
        String id = UUID.randomUUID().toString();
        jdbc.sql("""
                INSERT INTO practice_sessions (id, learner_id, mode, subject_code, level_code, config, status, origin, deadline_at)
                VALUES (?::uuid, ?, ?, ?, 'THCS', '{"questionCount":4,"topicIds":[],"minutes":30}', 'IN_PROGRESS', 'MISTAKES', CASE WHEN ? = 'MOCK_EXAM' THEN app_now() + interval '30 minutes' END)""")
                .params(id, learner, mode, subject, mode).update();
        jdbc.sql("""
                INSERT INTO practice_questions (id, session_id, position, source, source_ref, topic_id, topic, difficulty, type, content, body, explanation, option_order)
                SELECT gen_random_uuid(), ?::uuid, position, 'EXAM', id, topic_id, topic, difficulty, type, content, body, explanation, 'ABCD' FROM exam_questions WHERE exam_id = ?::uuid""")
                .params(id, exam).update();
        return id;
    }

    void answersOpen(String exam, boolean open) throws Exception {
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"answersReleased\":" + open + "}").andExpect(status().isOk());
    }

    ResultActions finish(String id) throws Exception { return call(post(PRACTICE + "/" + id + "/finish"), learner, "LEARNER", null); }

    String file(String question, String kind) {
        String file = UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO files (id, owner_id, client_id, name, mime, size, sha256, data) VALUES (?::uuid, ?, gen_random_uuid(), 'a.png', 'image/png', 1, ?, '\\x00')").params(file, tutor, file).update();
        jdbc.sql("INSERT INTO file_uses (file_id, kind, ref_id, position) VALUES (?::uuid, ?, ?::uuid, 1)").params(file, kind, question).update();
        return file;
    }

    boolean readable(String file) throws Exception { return call(get("/api/v1/coursework/files/" + file), learner, "LEARNER", null).andReturn().getResponse().getStatus() != 404; }

    @Test
    void aQuestionFromAnExamIsGoneWhileTheExamKeepsItsAnswersClosed() throws Exception {
        use("PR12", "Đại số");
        String exam = done(0, plan, "Đại số 3"), other = done(0, plan, "Đại số 1");
        String id = copied(exam, "PR12", "PRACTICE"), last = "Đại số 1 câu 0";
        jdbc.sql("""
                INSERT INTO practice_questions (id, session_id, position, source, source_ref, topic_id, topic, difficulty, type, content, body, explanation, option_order)
                SELECT gen_random_uuid(), ?::uuid, 4, 'EXAM', id, topic_id, topic, difficulty, type, content, body, explanation, 'ABCD' FROM exam_questions WHERE exam_id = ?::uuid""").params(id, other).update();
        String first = question(id, "Đại số 3 câu 0"), picture = file(first, "PRACTICE");
        respond(id, "Đại số 3 câu 0", "A").andExpect(only("Đại số 3 câu 0", "correct", true));
        assertTrue(readable(picture));

        answersOpen(exam, false);
        ResultActions seen = view(learner, id).andExpect(jsonPath("$.questions[*].closed", contains(true, true, true, false))).andExpect(jsonPath("$.session.total").value(1))
                .andExpect(jsonPath("$.session.answered").value(0)).andExpect(jsonPath("$.session.closed").value(3));
        assertFalse(body(seen).contains("Đại số 3"), body(seen));
        assertFalse(readable(picture));
        respond(id, "Đại số 3 câu 1", "A").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOURCE_CLOSED"));
        for (String[] way : new String[][] {{"ask", "{\"message\":\"Vì sao?\"}"}, {"report", "{\"reason\":\"Sai\"}"}}) {
            call(post(PRACTICE + "/" + id + "/questions/" + first + "/" + way[0]), learner, "LEARNER", way[1]).andExpect(jsonPath("$.code").value("SOURCE_CLOSED"));
        }
        respond(id, last, "B").andExpect(jsonPath("$.session.status").value("IN_PROGRESS")); // two are unanswered, and may open again
        finish(id).andExpect(jsonPath("$.session.correctCount").value(0)).andExpect(jsonPath("$.session.score").value(0.0));
        String progress = PRACTICE + "/progress?subject=PR12&level=THCS";
        call(get(progress), learner, "LEARNER", null).andExpect(jsonPath("$.topics[0].total").value(1));
        String copy = read(again(id, "SAME").andExpect(jsonPath("$.questions[*].content", contains(last))), "$.session.id");
        finish(copy);

        answersOpen(other, false);
        finish(id).andExpect(jsonPath("$.session.status").value("DONE")).andExpect(jsonPath("$.session.score").isEmpty()).andExpect(jsonPath("$.session.correctCount").isEmpty());
        call(get(progress), learner, "LEARNER", null).andExpect(jsonPath("$.topics", hasSize(0)));
        again(id, "SAME").andExpect(jsonPath("$.code").value("NOTHING_TO_PRACTICE"));

        answersOpen(exam, true);
        view(learner, id).andExpect(jsonPath("$.session.total").value(3)).andExpect(jsonPath("$.session.correctCount").value(1)).andExpect(jsonPath("$.session.score").value(3.33))
                .andExpect(jsonPath("$.questions[0].content").value("Đại số 3 câu 0"));
        assertTrue(readable(picture));
    }

    @Test
    void aSessionWithNothingOpenCanStillBeEnded() throws Exception {
        use("PR13", "Đại số");
        bankOf("PR13", 3);
        String exam = done(0, plan, "Đại số 2"), id = copied(exam, "PR13", "MOCK_EXAM"), question = question(id, "Đại số 2 câu 0");
        String right = "{\"answers\":[{\"questionId\":\"" + question + "\",\"choice\":\"A\"}]}";
        call(put(PRACTICE + "/" + id + "/answers"), learner, "LEARNER", right).andExpect(status().isNoContent());
        answersOpen(exam, false);
        call(put(PRACTICE + "/" + id + "/answers"), learner, "LEARNER", right.replace("\"A\"", "\"B\"")).andExpect(status().isNoContent()); // kept as it was
        finish(id).andExpect(jsonPath("$.session.status").value("DONE")).andExpect(jsonPath("$.session.score").isEmpty()).andExpect(jsonPath("$.questions[*].closed", contains(true, true)));
        assertNotEquals(id, read(create(learner, "PRACTICE", "PR13", 3).andExpect(status().isAccepted()), "$.session.id"));
        answersOpen(exam, true);
        view(learner, id).andExpect(jsonPath("$.session.score").value(5.0)).andExpect(jsonPath("$.questions[*].outcome", contains("RIGHT", "BLANK")));
    }

    @Test
    void anExplanationTheExamKeepsClosedIsNotTold() throws Exception {
        use("PR14", "Đại số");
        List<String> told = new ArrayList<>();
        doAnswer(i -> {
            told.add(i.<ExplainRequest>getArgument(0).question().explanation() + "|" + i.<ExplainRequest>getArgument(0).history().size());
            return new Explained("AI nói " + told.size(), "OPENAI", "m", false);
        }).when(ai).explain(any());
        String exam = done(0, plan, "Đại số 1"), id = copied(exam, "PR14", "PRACTICE"), content = "Đại số 1 câu 0", question = question(id, content);
        String ask = PRACTICE + "/" + id + "/questions/" + question + "/ask", solution = file(question, "PRACTICE_SOLUTION");
        assertFalse(readable(solution)); // not answered yet
        respond(id, content, "B").andExpect(only(content, "explanation", "Vì vậy"));
        assertTrue(readable(solution));
        call(post(ask), learner, "LEARNER", "{\"message\":\"Một\"}").andExpect(status().isOk());
        Runnable hide = () -> jdbc.sql("UPDATE exams SET explanations_visible_at = NULL WHERE id = ?::uuid").param(exam).update();
        hide.run();
        call(post(ask), learner, "LEARNER", "{\"message\":\"Hai\"}").andExpect(status().isOk());
        assertEquals(List.of("Vì vậy|0", "|0"), told);
        ResultActions seen = view(learner, id).andExpect(jsonPath("$.questions[0].explanationClosed").value(true)).andExpect(jsonPath("$.questions[0].correctOption").value("A"))
                .andExpect(jsonPath("$.questions[0].turns[*].answer", contains("AI nói 2")));
        assertFalse(body(seen).contains("Vì vậy"));
        assertFalse(readable(solution));
        String copy = read(again(id, "SAME"), "$.session.id");
        respond(copy, content, letter(question(copy, content), false)); // its options are in another order
        String third = read(again(copy, "WRONG_ONLY"), "$.session.id");
        assertFalse(body(respond(third, content, "A").andExpect(jsonPath("$.questions[0].explanationClosed").value(true))).contains("Vì vậy"));
        jdbc.sql("UPDATE exams SET explanations_visible_at = answers_visible_at WHERE id = ?::uuid").param(exam).update();
        view(learner, third).andExpect(only(content, "explanation", "Vì vậy"));
        view(learner, id).andExpect(jsonPath("$.questions[0].turns", hasSize(2)));
    }
}
