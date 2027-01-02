package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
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
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.ai.AiClient.AnalyseRequest;
import vn.giasu.assessment.ai.AiClient.Analysis;
import vn.giasu.assessment.ai.AiClient.Question;
import vn.giasu.assessment.ai.AiClient.Similar;
import vn.giasu.assessment.ai.AiClient.SimilarRequest;
import vn.giasu.common.web.ApiException;

/** AI on one mistake: what went wrong, and questions like it, which count once for the question they are like. */
class MistakeAiPostgresTest extends NotebookPostgresTest {
    private static final String PRACTICE = API + "/practice";
    private final List<AnalyseRequest> analysed = Collections.synchronizedList(new ArrayList<>());
    private final List<SimilarRequest> asked = Collections.synchronizedList(new ArrayList<>());
    private String exam;

    // ---- Words of the tests ----

    /** One question, answered wrong, with its answers open. Returns its key. */
    private String mistake(String subject) throws Exception {
        use(subject);
        exam = taken(exam("", Q1), "B");
        return key(Q1);
    }

    private String occurrence(String key) throws Exception {
        ResultActions d = detail(key);
        return "{\"source\":\"%s\",\"ref\":\"%s\",\"item\":\"%s\"}".formatted(read(d, "$.answers[0].source"), read(d, "$.answers[0].ref"), read(d, "$.answers[0].item"));
    }

    private ResultActions analyse(String key, UUID request, String occurrence, String more) throws Exception {
        return me(post(M + "/" + key + "/analyse"), "{\"clientRequestId\":\"" + request + "\",\"occurrence\":" + occurrence + more + "}");
    }

    private ResultActions similar(String key, UUID request, String occurrence, String from) throws Exception {
        return me(post(M + "/" + key + "/similar"), "{\"clientRequestId\":\"" + request + "\",\"occurrence\":" + occurrence + ",\"from\":\"" + from + "\"}");
    }

    private void analyst() {
        doAnswer(i -> {
            analysed.add(i.getArgument(0));
            return new Analysis(List.of("Viết 2 + 2 = 3"), List.of("Cộng nhầm"), null, List.of("Cộng lại"), List.of("Phép cộng"), "OPENAI", "m");
        }).when(ai).analyse(any());
    }

    private void writer(String... contents) {
        doAnswer(i -> {
            SimilarRequest r = i.getArgument(0);
            asked.add(r);
            return new Similar(IntStream.range(0, contents.length).mapToObj(n -> new Question(contents[n], List.of("1", "2", "3", "4"), "A", "Vì vậy", "t1", r.difficulty().get(n))).toList(), 5 - contents.length, "OPENAI", "m");
        }).when(ai).similar(any());
    }

    /** The last two are like each other, which is no reason to leave one out. */
    private static final String[] FIVE = {"Tính tổng bảy và tám", "Mười lăm trừ sáu còn mấy", "Nhân ba với chín", "Một lớp học có hai mươi bạn chia đều thành 4 nhóm thì mỗi nhóm có mấy bạn", "Một lớp học có hai mươi bạn chia đều thành 5 nhóm thì mỗi nhóm có mấy bạn"};

    /** The session once it is made. */
    private ResultActions ready(String session) throws Exception {
        for (int i = 0; i < 200 && read(me(get(PRACTICE + "/" + session), null), "$.session.status").equals("GENERATING"); i++) Thread.sleep(25);
        return me(get(PRACTICE + "/" + session), null);
    }

    private ResultActions analysisOf(String key) throws Exception {
        for (int i = 0; i < 200 && body(detail(key)).contains("\"RUNNING\""); i++) Thread.sleep(25);
        return detail(key);
    }

    private void idle() throws Exception {
        for (int i = 0; i < 200 && jdbc.sql("SELECT count(*) FROM ai_tasks WHERE owner_id = ? AND status = 'RUNNING'").param(course.learner()).query(Integer.class).single() > 0; i++) Thread.sleep(25);
    }

    /** Made by AI and answered: the first {@code right} questions well, the others not. Returns the session. */
    private String done(String key, int right) throws Exception {
        String session = read(similar(key, UUID.randomUUID(), occurrence(key), "AI").andExpect(status().isOk()).andExpect(jsonPath("$.created").value(true)), "$.sessionId");
        ready(session).andExpect(jsonPath("$.session.status").value("IN_PROGRESS"));
        int n = 0;
        for (String q : questions(session)) give(session, q, n++ < right);
        return session;
    }

    private List<String> questions(String session) {
        return jdbc.sql("SELECT id::text FROM practice_questions WHERE session_id = ?::uuid ORDER BY position").param(session).query(String.class).list();
    }

    private void give(String session, String question, boolean well) throws Exception {
        String order = jdbc.sql("SELECT option_order FROM practice_questions WHERE id = ?::uuid").param(question).query(String.class).single();
        me(post(PRACTICE + "/" + session + "/questions/" + question + "/answer"), "{\"choice\":\"" + "ABCD".charAt((order.indexOf('A') + (well ? 0 : 1)) % 4) + "\"}").andExpect(status().isOk());
    }

    private void report(String session, String question) throws Exception {
        me(post(PRACTICE + "/" + session + "/questions/" + question + "/report"), "{\"reason\":\"Đáp án sai\"}").andExpect(status().isNoContent());
    }

    private void banked(String subject, String... contents) {
        for (String c : contents) jdbc.sql("""
                INSERT INTO questions (id, subject_code, level_code, topic_id, topic, difficulty, type, content, body, explanation, origin, status, created_by)
                SELECT gen_random_uuid(), ?, 'THCS', id, name, 1, 'MULTIPLE_CHOICE', ?, ?::jsonb, 'Vì vậy', 'MANUAL', 'APPROVED', ? FROM topics WHERE id = ?::uuid""")
                .params(subject, c, "{\"format\":\"PLAIN\",\"correct\":\"A\",\"options\":[{\"id\":\"A\",\"text\":\"1\"},{\"id\":\"B\",\"text\":\"2\"},{\"id\":\"C\",\"text\":\"3\"},{\"id\":\"D\",\"text\":\"4\"}]}", admin, topic).update();
    }

    // ---- What went wrong ----

    @Test
    void anAnalysisStaysWithTheAnswer() throws Exception {
        String key = mistake("MA1"), at = occurrence(key);
        me(put(M + "/" + key + "/note"), "{\"note\":\"GHI-CHU-RIENG\"}").andExpect(status().isNoContent());
        analyst();
        UUID request = UUID.randomUUID();
        String id = read(analyse(key, request, at, ",\"working\":\"2 + 2 = 3\",\"message\":\"Sai ở đâu?\"").andExpect(status().isOk()).andExpect(jsonPath("$.taskId").isNotEmpty()), "$.analysisId");
        analysisOf(key).andExpect(jsonPath("$.answers[0].analyses", hasSize(1))).andExpect(jsonPath("$.answers[0].analyses[0].status").value("DONE"))
                .andExpect(jsonPath("$.answers[0].analyses[0].findings.observed", contains("Viết 2 + 2 = 3"))).andExpect(jsonPath("$.answers[0].analyses[0].simulated").value(false));
        AnalyseRequest sent = analysed.getFirst();
        assertEquals("2", sent.answer()); // in words, not the letter
        assertEquals("1", sent.question().correct());
        assertEquals("Vì vậy", sent.question().explanation());
        String all = new JsonMapper().writeValueAsString(sent);
        for (String no : List.of("GHI-CHU-RIENG", "Bài kiểm tra 1", exam, course.plan().toString())) assertFalse(all.contains(no), no);

        // The same request again is the same analysis; another content under its name is refused.
        assertEquals(id, read(analyse(key, request, at, ",\"working\":\"2 + 2 = 3\",\"message\":\"Sai ở đâu?\""), "$.analysisId"));
        analyse(key, request, at, ",\"working\":\"khác\"").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_ID_REUSED"));
        idle();
        assertEquals(1, analysed.size());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM attempts WHERE exam_id = ?::uuid AND score IS DISTINCT FROM 0").param(exam).query(Integer.class).single());
    }

    @Test
    void twoAtOnceAreOne() throws Exception {
        String key = mistake("MA2"), at = occurrence(key);
        analyst();
        writer(FIVE);
        UUID one = UUID.randomUUID(), two = UUID.randomUUID();
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Callable<String>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) calls.add(() -> body(analyse(key, one, at, "").andExpect(status().isOk())));
            assertEquals(1, pool.invokeAll(calls).stream().map(MistakeAiPostgresTest::got).distinct().count());
            calls.clear();
            for (int i = 0; i < 4; i++) calls.add(() -> body(similar(key, two, at, "AI").andExpect(status().isOk()).andExpect(jsonPath("$.created").value(true))));
            assertEquals(1, pool.invokeAll(calls).stream().map(MistakeAiPostgresTest::got).distinct().count());
        }
        idle();
        assertEquals(1, analysed.size());
        assertEquals(1, asked.size());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM mistake_analyses WHERE learner_id = ?").param(course.learner()).query(Integer.class).single());
    }

    private static String got(java.util.concurrent.Future<String> f) {
        try { return f.get(); } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test
    void whatIsClosedMeanwhileIsNotKept() throws Exception {
        String key = mistake("MA3"), at = occurrence(key);
        doAnswer(i -> {
            answers(exam, false);
            return new Analysis(List.of(), List.of("x"), null, List.of("y"), List.of(), "OPENAI", "m");
        }).when(ai).analyse(any());
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isOk());
        idle();
        assertEquals(0, jdbc.sql("SELECT count(*) FROM mistake_analyses WHERE learner_id = ? AND content IS NOT NULL").param(course.learner()).query(Integer.class).single());
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isNotFound());
        answers(exam, true);

        doAnswer(i -> {
            answers(exam, false);
            return new Similar(List.of(new Question(FIVE[0], List.of("1", "2", "3", "4"), "A", "", "t1", 1)), 4, "OPENAI", "m");
        }).when(ai).similar(any());
        String session = read(similar(key, UUID.randomUUID(), at, "AI").andExpect(status().isOk()), "$.sessionId");
        ready(session).andExpect(jsonPath("$.session.status").value("FAILED")).andExpect(jsonPath("$.questions", hasSize(0)));
    }

    /** An analysis made with the explanation at hand may repeat it. */
    @Test
    void aClosedExplanationHidesTheAnalysisMadeWithIt() throws Exception {
        String key = mistake("MA4"), at = occurrence(key);
        analyst();
        analyse(key, UUID.randomUUID(), at, "");
        analysisOf(key).andExpect(jsonPath("$.answers[0].analyses", hasSize(1)));
        explanations(false);
        detail(key).andExpect(status().isOk()).andExpect(jsonPath("$.answers[0].explanationClosed").value(true)).andExpect(jsonPath("$.answers[0].analyses", hasSize(0)));
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isOk());
        analysisOf(key).andExpect(jsonPath("$.answers[0].analyses", hasSize(1)));
        assertEquals("", analysed.getLast().question().explanation());

        explanations(true);
        doAnswer(i -> {
            explanations(false);
            return new Analysis(List.of(), List.of("NHO-LOI-GIAI"), null, List.of("y"), List.of(), "OPENAI", "m");
        }).when(ai).analyse(any());
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isOk());
        idle();
        assertEquals(0, jdbc.sql("SELECT count(*) FROM mistake_analyses WHERE content::text LIKE '%NHO-LOI-GIAI%'").query(Integer.class).single());
    }

    private void explanations(boolean open) { jdbc.sql("UPDATE exams SET explanations_visible_at = " + (open ? "answers_visible_at" : "NULL") + " WHERE id = ?::uuid").param(exam).update(); }

    /** Letters mean nothing to AI: the learner saw the options in another order. */
    @Test
    void everyAnswerGoesOutInWords() throws Exception {
        mistake("MAC");
        jdbc.sql("UPDATE exam_questions SET type = 'TRUE_FALSE', body = jsonb_set(body, '{correct}', '\"A1B0C1D0\"') WHERE exam_id = ?::uuid").param(exam).update();
        jdbc.sql("UPDATE attempt_items SET answer = 'A1B1' WHERE exam_question_id IN (SELECT id FROM exam_questions WHERE exam_id = ?::uuid)").param(exam).update();
        String key = key(Q1);
        analyst();
        analyse(key, UUID.randomUUID(), occurrence(key), "").andExpect(status().isOk());
        idle();
        assertEquals("1: đúng\n2: đúng", analysed.getFirst().answer());
        assertEquals("1: đúng\n2: sai\n3: đúng\n4: sai", analysed.getFirst().question().correct());
    }

    @Test
    void whatAiCannotHelpWith() throws Exception {
        String key = mistake("MA5"), at = occurrence(key);
        doThrow(new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", "Bạn đã dùng hết 3 lượt hôm nay")).when(ai).analyse(any());
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isOk());
        analysisOf(key).andExpect(jsonPath("$.answers[0].analyses[0].status").value("FAILED")).andExpect(jsonPath("$.answers[0].analyses[0].message").value("Bạn đã dùng hết 3 lượt hôm nay"));
        analyse(key, UUID.randomUUID(), at.replaceAll("\"ref\":\"[^\"]*\"", "\"ref\":\"" + UUID.randomUUID() + "\""), "").andExpect(status().isNotFound());
        call(post(M + "/" + key + "/analyse"), UUID.randomUUID(), "LEARNER", "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"occurrence\":" + at + "}").andExpect(status().isNotFound());
        as(post(M + "/" + key + "/analyse"), "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"occurrence\":" + at + "}").andExpect(status().isForbidden());
        as(post(M + "/" + key + "/similar"), "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"occurrence\":" + at + ",\"from\":\"AI\"}").andExpect(status().isForbidden());

        jdbc.sql("UPDATE exam_questions SET content = ?, body = jsonb_set(body, '{format}', '\"RICH\"') WHERE exam_id = ?::uuid").params("![Hình vẽ](file:" + UUID.randomUUID() + ")", exam).update();
        String picture = read(notebook(""), "$.items[0].key"), there = occurrence(picture);
        analyse(picture, UUID.randomUUID(), there, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PICTURE_ONLY"));
        similar(picture, UUID.randomUUID(), there, "AI").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PICTURE_ONLY"));
    }

    // ---- Questions like it ----

    @Test
    void fiveQuestionsCountOnceForTheOneTheyAreLike() throws Exception {
        String key = mistake("MA6");
        writer(FIVE);
        String session = done(key, 4); // four of five
        me(get(PRACTICE + "/" + session), null).andExpect(jsonPath("$.session.origin").value("SIMILAR")).andExpect(jsonPath("$.session.status").value("DONE"));
        assertEquals(List.of(1, 1, 2, 2, 3), asked.getFirst().difficulty());
        assertEquals(List.of(1, 1, 2, 2, 3), jdbc.sql("SELECT difficulty FROM practice_questions WHERE session_id = ?::uuid ORDER BY position").param(session).query(Integer.class).list());
        assertEquals("Đại số", asked.getFirst().topic());
        detail(key).andExpect(jsonPath("$.status").value("PRACTISING")).andExpect(jsonPath("$.streak").value(1)).andExpect(jsonPath("$.similar", hasSize(1)))
                .andExpect(jsonPath("$.similar[0].right").value(4)).andExpect(jsonPath("$.similar[0].total").value(5)).andExpect(jsonPath("$.similar[0].outcome").value("RIGHT"));
        notebook("").andExpect(jsonPath("$.total").value(1)); // the one that went wrong is no mistake of its own
        me(get(M + "/similar/" + session), null).andExpect(status().isOk()).andExpect(jsonPath("$.key").value(key)).andExpect(jsonPath("$.outcome").value("RIGHT"));
        call(get(M + "/similar/" + session), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());

        // The wrong one is reported: 4 of 4. Two right ones as well: 2 of 2, too few to count.
        List<String> questions = questions(session);
        report(session, questions.get(4));
        detail(key).andExpect(jsonPath("$.similar[0].right").value(4)).andExpect(jsonPath("$.similar[0].total").value(4)).andExpect(jsonPath("$.streak").value(1));
        report(session, questions.get(0));
        report(session, questions.get(1));
        detail(key).andExpect(jsonPath("$.similar[0].total").value(2)).andExpect(jsonPath("$.similar[0].outcome").value(nullValue())).andExpect(jsonPath("$.streak").value(0)).andExpect(jsonPath("$.status").value("UNFIXED"));
    }

    @Test
    void aReportTurnsARightIntoAWrong() throws Exception {
        String key = mistake("MA7");
        writer(FIVE);
        String session = done(key, 4);
        detail(key).andExpect(jsonPath("$.streak").value(1));
        report(session, questions(session).get(0));
        report(session, questions(session).get(1)); // 2 of 3
        detail(key).andExpect(jsonPath("$.similar[0].outcome").value("WRONG")).andExpect(jsonPath("$.streak").value(0));
        notebook("").andExpect(jsonPath("$.items[0].wrong").value(2)).andExpect(jsonPath("$.items[0].sources", contains("EXAM", "SIMILAR")));
    }

    /** The answers of the source close after the session is made, after it is done and after it is done again: never a way back to the source, never a result. */
    @Test
    void aClosedSourceIsNotToldAndNotCounted() throws Exception {
        String key = mistake("MA8");
        writer(FIVE);
        String session = read(similar(key, UUID.randomUUID(), occurrence(key), "AI"), "$.sessionId");
        ready(session);
        answers(exam, false);
        me(get(PRACTICE + "/" + session), null).andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(5)));
        for (String q : questions(session)) give(session, q, true);
        me(get(M + "/similar/" + session), null).andExpect(status().isNotFound());
        String seen = body(me(get(PRACTICE + "/" + session), null));
        for (String no : List.of(exam, key, Q1, "Bài kiểm tra 1")) assertFalse(seen.contains(no), no);
        detail(key).andExpect(status().isNotFound());
        answers(exam, true);
        detail(key).andExpect(jsonPath("$.streak").value(1));

        answers(exam, false);
        String again = read(me(post(PRACTICE + "/" + session + "/again"), "{\"type\":\"SAME\"}").andExpect(status().isAccepted()), "$.session.id");
        assertNotEquals(session, again);
        for (String q : questions(again)) give(again, q, true);
        me(get(M + "/similar/" + again), null).andExpect(status().isNotFound());
        answers(exam, true);
        detail(key).andExpect(jsonPath("$.streak").value(2)).andExpect(jsonPath("$.similar", hasSize(2)));
    }

    /** What is like the question, like one already practised or like one of an exam that is closed is not taken; the last is not even sent. */
    @Test
    void nothingTooCloseIsTaken() throws Exception {
        String key = mistake("MA9"), at = occurrence(key);
        banked("MA9", "Một phần hai của mười là mấy");
        String before = read(similar(key, UUID.randomUUID(), at, "BANK").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_QUESTIONS")), "$.code");
        assertTrue(before.startsWith("NOT"));
        String secret = "Một hình chữ nhật có chiều dài mười hai và chiều rộng năm thì chu vi bằng bao nhiêu";
        taken(exam(",\"answerPolicy\":\"WHEN_RELEASED\"", secret), "B");
        writer(Q1, secret.replace("thì", "hỏi"), FIVE[0], FIVE[1], FIVE[2]);
        String session = read(similar(key, UUID.randomUUID(), at, "AI"), "$.sessionId");
        ready(session).andExpect(jsonPath("$.questions", hasSize(3))).andExpect(jsonPath("$.questions[*].source", contains("AI", "AI", "AI")));
        assertFalse(new JsonMapper().writeValueAsString(asked.getFirst()).contains("hình chữ nhật"));
        for (String q : questions(session)) give(session, q, true);
        // Now these three have been practised: two new ones are too few, the bank fills up.
        writer(FIVE[0], FIVE[1], FIVE[2], FIVE[3], FIVE[4]);
        session = read(similar(key, UUID.randomUUID(), at, "AI"), "$.sessionId");
        ready(session).andExpect(jsonPath("$.questions", hasSize(3))).andExpect(jsonPath("$.questions[?(@.source == 'BANK')]", hasSize(1)))
                .andExpect(jsonPath("$.session.note").value("Chỉ có 3/5 câu: 2 câu do AI viết, 1 câu lấy từ ngân hàng cùng chủ đề."));
        assertTrue(asked.getLast().avoid().contains(FIVE[0]));
    }

    @Test
    void withoutAiTheBankHasQuestionsOfTheTopic() throws Exception {
        String key = mistake("MAA"), at = occurrence(key);
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "FEATURE_DISABLED", "Tính năng AI đang tạm tắt")).when(ai).similar(any());
        String failed = read(similar(key, UUID.randomUUID(), at, "AI").andExpect(status().isOk()), "$.sessionId");
        ready(failed).andExpect(jsonPath("$.session.status").value("FAILED")).andExpect(jsonPath("$.session.note").value("Tính năng AI đang tạm tắt"));
        banked("MAA", FIVE);
        banked("MAA", Q1); // the question itself does not come
        String session = read(similar(key, UUID.randomUUID(), at, "BANK").andExpect(status().isOk()).andExpect(jsonPath("$.created").value(true)), "$.sessionId");
        me(get(PRACTICE + "/" + session), null).andExpect(jsonPath("$.session.status").value("IN_PROGRESS")).andExpect(jsonPath("$.questions", hasSize(5)))
                .andExpect(jsonPath("$.questions[?(@.content == '" + Q1 + "')]", hasSize(0)));
        similar(key, UUID.randomUUID(), at, "BANK").andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.sessionId").value(session));
    }

    @Test
    void notForAnEssayAndNotWhileAnExamRuns() throws Exception {
        use("MAB");
        String essay = taken(exam("", ESSAY), "Bài làm của em");
        mark(essay, 1, "\"points\":4,\"comment\":\"NHAN-XET-RIENG\"").andExpect(status().isOk());
        handBack(essay).andExpect(status().isOk());
        String key = key(ESSAY), at = occurrence(key);
        similar(key, UUID.randomUUID(), at, "BANK").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_FOR_ESSAY"));
        analyst();
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isOk());
        analysisOf(key).andExpect(jsonPath("$.answers[0].analyses[0].status").value("DONE"));
        assertEquals("Bài làm của em", analysed.getFirst().answer());
        assertFalse(new JsonMapper().writeValueAsString(analysed.getFirst()).contains("NHAN-XET-RIENG"));

        me(post(API + "/exams/" + exam("", Q2) + "/start"), "{\"no\":1}").andExpect(status().isOk());
        analyse(key, UUID.randomUUID(), at, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_IN_PROGRESS"));
        similar(key, UUID.randomUUID(), at, "AI").andExpect(jsonPath("$.code").value("EXAM_IN_PROGRESS"));
        verify(ai, never()).similar(any());
    }
}
