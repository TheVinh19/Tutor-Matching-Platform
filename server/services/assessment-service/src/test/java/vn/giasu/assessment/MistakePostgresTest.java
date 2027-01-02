package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The learner's notebook: what went wrong in exams, practice and homework, one line for each question, and only while its answers are open. */
class MistakePostgresTest extends CourseworkPostgresTest {
    private static final String M = API + "/mistakes", HW = CW + "/homework", Q1 = "Hai cộng hai", Q2 = "Ba cộng ba", ESSAY = "Chứng minh định lý";
    private final UUID tutor = UUID.randomUUID();
    private Course course;
    private String topic;

    // ---- Words of the tests ----

    private void use(String subject) throws Exception {
        course = course(tutor, subject);
        plan(course.plan(), course.learner(), tutor, subject, "CONFIRMED", null);
        topic = topic(subject, "Đại số");
    }

    private ResultActions me(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, course.learner(), "LEARNER", json); }
    private ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }
    private ResultActions notebook(String query) throws Exception { return me(get(M + query), null).andExpect(status().isOk()); }
    private String key(String content) throws Exception { return read(notebook(""), "$.items[?(@.content == '" + content + "')].key").toString().replaceAll("[\\[\\]\"]", ""); }
    private ResultActions detail(String key) throws Exception { return me(get(M + "/" + key), null); }

    /** Choices whose right answer is A; the one called ESSAY is written and is worth 10 points. */
    private String exam(String more, String... questions) throws Exception {
        String draft = read(as(post(API + "/drafts"), "{\"planId\":\"" + course.plan() + "\",\"title\":\"Bài kiểm tra 1\"}"), "$.draft.id");
        int revision = 0;
        for (String q : questions) {
            String body = q.equals(ESSAY) ? "\"type\":\"ESSAY\",\"maxPoints\":10" : "\"difficulty\":1,\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\",\"explanation\":\"Vì vậy\"";
            revision = read(as(post(API + "/drafts/" + draft + "/questions"), "{\"question\":{\"topicId\":\"" + topic + "\",\"content\":\"" + q + "\"," + body + "}}").andExpect(status().isCreated()), "$.draft.revision");
        }
        return read(as(post(API + "/drafts/" + draft + "/assign"), "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false%s}".formatted(UUID.randomUUID(), course.plan(), revision, more))
                .andExpect(status().isCreated()), "$.examId");
    }

    /** answers: in the order of the questions, a letter, "-" for nothing or words for an essay. */
    private String taken(String exam, String... answers) throws Exception {
        int no = jdbc.sql("SELECT count(*)::int + 1 FROM attempts WHERE exam_id = ?::uuid").param(exam).query(Integer.class).single();
        String attempt = read(me(post(API + "/exams/" + exam + "/start"), "{\"no\":" + no + "}").andExpect(status().isOk()), "$.attemptId");
        String all = IntStream.range(0, answers.length).filter(i -> !answers[i].equals("-"))
                .mapToObj(i -> "{\"position\":%d,\"%s\":\"%s\",\"version\":0}".formatted(i + 1, answers[i].length() == 1 ? "choice" : "text", answers[i])).collect(Collectors.joining(","));
        me(post(API + "/exams/" + exam + "/attempts/" + attempt + "/submit"), "{\"answers\":[" + all + "]}").andExpect(status().isOk());
        return exam;
    }

    private void answers(String exam, boolean open) throws Exception { as(patch(API + "/exams/" + exam), "{\"answersReleased\":" + open + "}").andExpect(status().isOk()); }

    private static String choice(UUID id, String content) {
        return "{\"id\":\"%s\",\"type\":\"MULTIPLE_CHOICE\",\"content\":\"%s\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\",\"explanation\":\"Nhẩm\",\"points\":3}".formatted(id, content);
    }

    private static String open(UUID id, String content) { return "{\"id\":\"%s\",\"type\":\"OPEN\",\"content\":\"%s\",\"points\":7}".formatted(id, content); }

    private String content(String... questions) {
        return "{\"mode\":\"BOTH\",\"grading\":\"PER_QUESTION\",\"maxPoints\":%d,\"questions\":[%s]}".formatted(Arrays.stream(questions).mapToInt(q -> q.contains("OPEN") ? 7 : 3).sum(), String.join(",", questions));
    }

    /** The solution opens with the result of the last try. */
    private String homework(int tries, String... questions) throws Exception {
        return read(as(post(HW + "/batches"), "{\"batchId\":\"%s\",\"start\":\"NOW\",\"targets\":[{\"planId\":\"%s\",\"title\":\"Bài về nhà\",\"content\":%s,\"settings\":%s}]}"
                .formatted(UUID.randomUUID(), course.plan(), content(questions), "{\"due\":{\"mode\":\"NONE\"},\"maxSubmissions\":" + tries + ",\"solution\":\"WITH_RESULT\"}")).andExpect(status().isOk()), "$[0].homeworkId");
    }

    /** answers: "id":"what", separated by commas. Returns the number of the submission. */
    private int handIn(String homework, String answers) throws Exception {
        int revision = read(me(get(HW + "/" + homework + "/draft"), null), "$.revision"), version = read(me(get(HW + "/" + homework), null), "$.version");
        me(put(HW + "/" + homework + "/draft"), "{\"revision\":%d,\"answers\":{%s},\"text\":\"\",\"files\":[]}".formatted(revision, answers)).andExpect(status().isOk());
        return read(me(post(HW + "/" + homework + "/submissions"), "{\"clientId\":\"%s\",\"draftRevision\":%d,\"homeworkVersion\":%d}".formatted(UUID.randomUUID(), revision + 1, version))
                .andExpect(status().isCreated()), "$.no");
    }

    private ResultActions work(String homework, int no, String what, String json) throws Exception { return as(post(HW + "/" + homework + "/submissions/" + no + "/" + what), json).andExpect(status().isOk()); }

    /** points: "id":number, for the questions the tutor marks. */
    private void returned(String homework, int no, String points) throws Exception {
        work(homework, no, "grading", null);
        as(put(HW + "/" + homework + "/submissions/" + no + "/grade"), "{\"revision\":0,\"marks\":{\"points\":{" + points + "},\"comment\":\"Xem lại\"},\"files\":[]}").andExpect(status().isOk());
        work(homework, no, "return", "{\"revision\":1}");
    }

    private ResultActions practise(String... keys) throws Exception {
        return me(post(M + "/practice"), "{\"keys\":[" + Arrays.stream(keys).map(k -> "\"" + k + "\"").collect(Collectors.joining(",")) + "]}");
    }

    /** Answers every question of the session and so ends it. */
    private void answered(String session, boolean well) throws Exception {
        for (String q : jdbc.sql("SELECT id::text FROM practice_questions WHERE session_id = ?::uuid").param(session).query(String.class).list()) {
            String order = jdbc.sql("SELECT option_order FROM practice_questions WHERE id = ?::uuid").param(q).query(String.class).single();
            me(post(API + "/practice/" + session + "/questions/" + q + "/answer"), "{\"choice\":\"" + "ABCD".charAt((order.indexOf('A') + (well ? 0 : 1)) % 4) + "\"}").andExpect(status().isOk());
        }
    }

    // ---- What is in it ----

    @Test
    void oneQuestionInThreePlacesIsOneMistake() throws Exception {
        use("MI1");
        String exam = taken(exam("", Q1, Q2), "B", "A");
        UUID q = UUID.randomUUID();
        String homework = homework(1, choice(q, Q1));
        handIn(homework, "\"" + q + "\":\"C\""); // only choices: handed back at once
        String session = read(practise(key(Q1)).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(true)), "$.sessionId");
        answered(session, false);

        notebook("").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].content").value(Q1)).andExpect(jsonPath("$.items[0].topic").value("Đại số"))
                .andExpect(jsonPath("$.items[0].wrong").value(3)).andExpect(jsonPath("$.items[0].status").value("UNFIXED")).andExpect(jsonPath("$.items[0].sources", containsInAnyOrder("EXAM", "HOMEWORK", "PRACTICE")));
        detail(key(Q1)).andExpect(status().isOk()).andExpect(jsonPath("$.answers[*].source", contains("PRACTICE", "HOMEWORK", "EXAM")))
                .andExpect(jsonPath("$.answers[*].link", contains("/learner/practice/" + session + "#q1", "/learner/homework/" + homework + "?tab=ket-qua&lan=1#q1", "/learner/exams/" + exam + "?luot=1#q1")))
                .andExpect(jsonPath("$.answers[2].chosen").value("B")).andExpect(jsonPath("$.answers[2].correctOption").value("A")).andExpect(jsonPath("$.answers[2].explanation").value("Vì vậy"))
                .andExpect(jsonPath("$.answers[1].chosen").value("C")).andExpect(jsonPath("$.answers[1].explanation").value("Nhẩm")).andExpect(jsonPath("$.answers[1].title").value("Bài về nhà"));
        notebook("?source=MOCK_EXAM").andExpect(jsonPath("$.total").value(0));
        notebook("?source=HOMEWORK&subject=MI1&topicId=" + topic + "&status=UNFIXED").andExpect(jsonPath("$.total").value(1));
        notebook("?status=MASTERED").andExpect(jsonPath("$.total").value(0));
        notebook("?to=2020-01-01").andExpect(jsonPath("$.total").value(0));
        notebook("?from=2020-01-01").andExpect(jsonPath("$.total").value(1));
        me(get(M + "/summary"), null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].topicId").value(topic)).andExpect(jsonPath("$[0].subjectCode").value("MI1"))
                .andExpect(jsonPath("$[0].total").value(1)).andExpect(jsonPath("$[0].mastered").value(0)).andExpect(jsonPath("$[0].due").value(0));
    }

    @Test
    void theSameWordsUnderAnotherTextAreAnotherQuestion() throws Exception {
        use("MI2");
        taken(exam("", Q1), "B");
        String second = exam("", Q1);
        jdbc.sql("UPDATE exam_questions SET passage = 'Đọc đoạn sau' WHERE exam_id = ?::uuid").param(second).update();
        taken(second, "B");
        notebook("").andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[*].wrong", contains(1, 1)));
    }

    @Test
    void aCorrectedMistakeLeavesTheNotebook() throws Exception {
        use("MI3");
        String exam = taken(exam("", Q1, Q2), "B", "B");
        notebook("").andExpect(jsonPath("$.total").value(2));
        mark(exam, 1, "\"points\":5,\"reason\":\"Đề in sai\"").andExpect(status().isOk());
        notebook("").andExpect(jsonPath("$.items[*].content", contains(Q2)));
    }

    @Test
    void nothingOfAClosedExamIsThere() throws Exception {
        use("MI4");
        String exam = taken(exam("", Q1, Q2), "B", "A"), key = key(Q1);
        me(put(M + "/" + key + "/note"), "{\"note\":\"Cộng có nhớ\"}").andExpect(status().isNoContent());
        answers(exam, false);
        notebook("").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.waiting").value(0));
        me(get(M + "/summary"), null).andExpect(jsonPath("$", hasSize(0)));
        detail(key).andExpect(status().isNotFound());
        me(put(M + "/" + key + "/note"), "{\"note\":\"\"}").andExpect(status().isNotFound());
        practise(key).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_PRACTICE"));
        answers(exam, true);
        detail(key).andExpect(jsonPath("$.note").value("Cộng có nhớ"));
    }

    /** What the learner practised is not shown either while an exam with the same question keeps its answers closed. */
    @Test
    void practiceDoesNotTellWhatAnExamKeepsClosed() throws Exception {
        use("MI5");
        taken(exam("", Q1, Q2), "B", "B");
        answered(read(practise(key(Q1)), "$.sessionId"), false);
        String key = key(Q1), other = key(Q2);
        taken(exam(",\"answerPolicy\":\"WHEN_RELEASED\"", Q1), "B");
        detail(key).andExpect(jsonPath("$.answers[*].source", contains("EXAM")));
        practise(key, other).andExpect(status().isOk()).andExpect(jsonPath("$.skipped", hasSize(1))).andExpect(jsonPath("$.skipped[0].key").value(key)).andExpect(jsonPath("$.skipped[0].reason").value("CLOSED"));
    }

    @Test
    void anEssayWaitsForTheTutor() throws Exception {
        use("MI6");
        String exam = taken(exam("", ESSAY), "Bài làm của em");
        notebook("").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.waiting").value(1));
        notebook("?status=WAITING").andExpect(jsonPath("$.items[0].content").value(ESSAY));
        mark(exam, 1, "\"points\":4,\"comment\":\"Thiếu bước hai\"").andExpect(status().isOk());
        notebook("").andExpect(jsonPath("$.total").value(0)); // not handed back yet
        handBack(exam).andExpect(status().isOk());
        String key = key(ESSAY);
        detail(key).andExpect(jsonPath("$.status").value("UNFIXED")).andExpect(jsonPath("$.answers[0].outcome").value("PARTIAL")).andExpect(jsonPath("$.answers[0].text").value("Bài làm của em"))
                .andExpect(jsonPath("$.answers[0].comment").value("Thiếu bước hai")).andExpect(jsonPath("$.practicable").value(false));
        practise(key).andExpect(jsonPath("$.code").value("NOTHING_TO_PRACTICE"));
        me(post(M + "/" + key + "/self-check"), null).andExpect(status().isNoContent());
        detail(key).andExpect(jsonPath("$.status").value("UNFIXED")).andExpect(jsonPath("$.selfCheckedAt").isNotEmpty());
    }

    @Test
    void onlyAnEssayIsCheckedByOneself() throws Exception {
        use("MI7");
        taken(exam("", Q1), "B");
        me(post(M + "/" + key(Q1) + "/self-check"), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_AN_ESSAY"));
    }

    @Test
    void aQuestionLeftEmptyAndOneWithoutATopic() throws Exception {
        use("MI8");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        String homework = homework(1, choice(a, Q1), open(b, ESSAY));
        int no = handIn(homework, "\"" + b + "\":\"Bài làm\"");
        notebook("").andExpect(jsonPath("$.total").value(0));
        returned(homework, no, "\"" + b + "\":7");
        String key = key(Q1);
        notebook("").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].topic").value(nullValue()));
        detail(key).andExpect(jsonPath("$.answers[0].outcome").value("BLANK")).andExpect(jsonPath("$.answers[0].chosen").value(nullValue()));
        String session = read(practise(key).andExpect(status().isOk()), "$.sessionId");
        me(get(API + "/practice/" + session), null).andExpect(jsonPath("$.session.origin").value("MISTAKES")).andExpect(jsonPath("$.questions[0].content").value(Q1)).andExpect(jsonPath("$.questions[0].topic").value("Chưa rõ chủ đề"));
        answered(session, true);
        detail(key).andExpect(jsonPath("$.status").value("PRACTISING")).andExpect(jsonPath("$.streak").value(1));
    }

    /** Only the last submission that was handed back counts, with the questions as they were then. */
    @Test
    void theWayOfAHomework() throws Exception {
        use("MI9");
        UUID q = UUID.randomUUID();
        String homework = homework(2, choice(q, Q1), open(UUID.randomUUID(), ESSAY)), essay = jdbc.sql("SELECT content -> 'questions' -> 1 ->> 'id' FROM homework_versions WHERE homework_id = ?::uuid").param(homework).query(String.class).single();
        handIn(homework, "\"" + q + "\":\"B\"");
        int second = handIn(homework, "\"" + q + "\":\"C\"");
        work(homework, second, "grading", null);
        work(homework, second, "redo", "{\"comment\":\"Làm lại\"}");
        notebook("").andExpect(jsonPath("$.total").value(0));
        int third = handIn(homework, "\"" + q + "\":\"D\",\"" + essay + "\":\"Bài làm\"");
        returned(homework, third, "\"" + essay + "\":7");
        detail(key(Q1)).andExpect(jsonPath("$.answers", hasSize(1))).andExpect(jsonPath("$.answers[0].chosen").value("D")).andExpect(jsonPath("$.answers[0].link").value("/learner/homework/" + homework + "?tab=ket-qua&lan=" + third + "#q1"));
        jdbc.sql("INSERT INTO homework_versions (homework_id, no, title, content) SELECT homework_id, no + 1, title, replace(content::text, ?, 'Câu đã sửa')::jsonb FROM homework_versions WHERE homework_id = ?::uuid ORDER BY no DESC LIMIT 1").params(Q1, homework).update();
        detail(key(Q1)).andExpect(jsonPath("$.answers[0].content").value(Q1));
        work(homework, third, "regrade", "{\"resultNo\":1,\"marks\":{\"points\":{\"%s\":3,\"%s\":7}},\"files\":[],\"reason\":\"Đáp án in sai\"}".formatted(q, essay));
        notebook("").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void aQuestionOnPaperIsShownButNotPractised() throws Exception {
        use("MI10");
        String exam = exam("", Q1, Q2), page = UUID.randomUUID().toString();
        jdbc.sql("UPDATE exams SET paper = jsonb_build_object('pages', jsonb_build_array(jsonb_build_object('fileId', ?))) WHERE id = ?::uuid").params(page, exam).update();
        jdbc.sql("UPDATE exam_questions SET content = '', body = jsonb_set(body, '{paper}', jsonb_build_object('fileId', ?, 'page', 1, 'no', 7)) WHERE exam_id = ?::uuid AND position = 1").params(page, exam).update();
        taken(exam, "B", "B");
        String key = key("");
        notebook("").andExpect(jsonPath("$.items[?(@.content == '')].paper.no", contains(7))).andExpect(jsonPath("$.items[?(@.content == '')].practicable", contains(false)));
        detail(key).andExpect(jsonPath("$.answers[0].paper.page").value(1)).andExpect(jsonPath("$.answers[0].pages", contains(page)));
        practise(key).andExpect(jsonPath("$.code").value("NOTHING_TO_PRACTICE"));
        practise(key, key(Q2)).andExpect(status().isOk()).andExpect(jsonPath("$.skipped[0].reason").value("PAPER"));
    }

    @Test
    void practiceIsOfOneSubjectAndOneSessionAtATime() throws Exception {
        use("MI11");
        taken(exam("", Q1, Q2), "B", "B");
        String one = key(Q1), two = key(Q2), learner = course.learner().toString();
        String session = read(practise(one), "$.sessionId");
        practise(two).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.sessionId").value(session));
        practise(IntStream.range(0, 21).mapToObj(i -> one + i).toArray(String[]::new)).andExpect(status().isBadRequest());
        practise().andExpect(status().isBadRequest());

        jdbc.sql("UPDATE exams SET subject_code = 'MI11B' WHERE learner_id = ?::uuid").param(learner).update();
        answered(session, false); // stays a mistake of the first subject
        practise(one, two).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MIXED_SUBJECTS"));
    }

    @Test
    void itIsClosedWhileAnExamRuns() throws Exception {
        use("MI12");
        taken(exam("", Q1), "B");
        String key = key(Q1);
        me(post(API + "/exams/" + exam("", Q2) + "/start"), "{\"no\":1}").andExpect(status().isOk());
        for (String path : List.of("", "/summary", "/" + key)) me(get(M + path), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_IN_PROGRESS"));
        practise(key).andExpect(jsonPath("$.code").value("EXAM_IN_PROGRESS"));
    }

    @Test
    void itIsTheLearnersAlone() throws Exception {
        use("MI13");
        taken(exam("", Q1), "B");
        String key = key(Q1);
        for (String path : List.of("", "/summary", "/" + key)) {
            as(get(M + path), null).andExpect(status().isForbidden());
            call(get(M + path), admin, "ADMIN", null).andExpect(status().isForbidden());
            call(get(M + path), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isForbidden());
        }
        UUID other = UUID.randomUUID();
        call(get(M), other, "LEARNER", null).andExpect(jsonPath("$.total").value(0));
        call(get(M + "/" + key), other, "LEARNER", null).andExpect(status().isNotFound());
        call(put(M + "/" + key + "/note"), other, "LEARNER", "{\"note\":\"x\"}").andExpect(status().isNotFound());
        call(post(M + "/" + key + "/self-check"), other, "LEARNER", null).andExpect(status().isNotFound());
        call(post(M + "/practice"), other, "LEARNER", "{\"keys\":[\"" + key + "\"]}").andExpect(jsonPath("$.code").value("NOTHING_TO_PRACTICE"));
        assertFalse(body(call(get(M + "/" + key), other, "LEARNER", null)).contains(Q1));
    }
}
