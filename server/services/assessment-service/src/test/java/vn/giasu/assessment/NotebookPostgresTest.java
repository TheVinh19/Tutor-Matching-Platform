package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** What the tests of the notebook of mistakes share: exams, practice and homework with known answers. */
abstract class NotebookPostgresTest extends CourseworkPostgresTest {
    static final String M = API + "/mistakes", HW = CW + "/homework", Q1 = "Hai cộng hai", Q2 = "Ba cộng ba", ESSAY = "Chứng minh định lý";
    final UUID tutor = UUID.randomUUID();
    Course course;
    String topic;

    // ---- Words of the tests ----

    void use(String subject) throws Exception {
        course = course(tutor, subject);
        plan(course.plan(), course.learner(), tutor, subject, "CONFIRMED", null);
        topic = topic(subject, "Đại số");
    }

    ResultActions me(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, course.learner(), "LEARNER", json); }
    ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }
    ResultActions notebook(String query) throws Exception { return me(get(M + query), null).andExpect(status().isOk()); }
    String key(String content) throws Exception { return read(notebook(""), "$.items[?(@.content == '" + content + "')].key").toString().replaceAll("[\\[\\]\"]", ""); }
    ResultActions detail(String key) throws Exception { return me(get(M + "/" + key), null); }

    /** Choices whose right answer is A; the one called ESSAY is written and is worth 10 points. */
    String exam(String more, String... questions) throws Exception {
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
    String taken(String exam, String... answers) throws Exception {
        int no = jdbc.sql("SELECT count(*)::int + 1 FROM attempts WHERE exam_id = ?::uuid").param(exam).query(Integer.class).single();
        String attempt = read(me(post(API + "/exams/" + exam + "/start"), "{\"no\":" + no + "}").andExpect(status().isOk()), "$.attemptId");
        String all = IntStream.range(0, answers.length).filter(i -> !answers[i].equals("-"))
                .mapToObj(i -> "{\"position\":%d,\"%s\":\"%s\",\"version\":0}".formatted(i + 1, answers[i].length() == 1 ? "choice" : "text", answers[i])).collect(Collectors.joining(","));
        me(post(API + "/exams/" + exam + "/attempts/" + attempt + "/submit"), "{\"answers\":[" + all + "]}").andExpect(status().isOk());
        return exam;
    }

    void answers(String exam, boolean open) throws Exception { as(patch(API + "/exams/" + exam), "{\"answersReleased\":" + open + "}").andExpect(status().isOk()); }

    static String choice(UUID id, String content) {
        return "{\"id\":\"%s\",\"type\":\"MULTIPLE_CHOICE\",\"content\":\"%s\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\",\"explanation\":\"Nhẩm\",\"points\":3}".formatted(id, content);
    }

    static String open(UUID id, String content) { return "{\"id\":\"%s\",\"type\":\"OPEN\",\"content\":\"%s\",\"points\":7}".formatted(id, content); }

    String content(String... questions) {
        return "{\"mode\":\"BOTH\",\"grading\":\"PER_QUESTION\",\"maxPoints\":%d,\"questions\":[%s]}".formatted(Arrays.stream(questions).mapToInt(q -> q.contains("OPEN") ? 7 : 3).sum(), String.join(",", questions));
    }

    /** The solution opens with the result of the last try. */
    String homework(int tries, String... questions) throws Exception {
        return read(as(post(HW + "/batches"), "{\"batchId\":\"%s\",\"start\":\"NOW\",\"targets\":[{\"planId\":\"%s\",\"title\":\"Bài về nhà\",\"content\":%s,\"settings\":%s}]}"
                .formatted(UUID.randomUUID(), course.plan(), content(questions), "{\"due\":{\"mode\":\"NONE\"},\"maxSubmissions\":" + tries + ",\"solution\":\"WITH_RESULT\"}")).andExpect(status().isOk()), "$[0].homeworkId");
    }

    /** answers: "id":"what", separated by commas. Returns the number of the submission. */
    int handIn(String homework, String answers) throws Exception {
        int revision = read(me(get(HW + "/" + homework + "/draft"), null), "$.revision"), version = read(me(get(HW + "/" + homework), null), "$.version");
        me(put(HW + "/" + homework + "/draft"), "{\"revision\":%d,\"answers\":{%s},\"text\":\"\",\"files\":[]}".formatted(revision, answers)).andExpect(status().isOk());
        return read(me(post(HW + "/" + homework + "/submissions"), "{\"clientId\":\"%s\",\"draftRevision\":%d,\"homeworkVersion\":%d}".formatted(UUID.randomUUID(), revision + 1, version))
                .andExpect(status().isCreated()), "$.no");
    }

    ResultActions work(String homework, int no, String what, String json) throws Exception { return as(post(HW + "/" + homework + "/submissions/" + no + "/" + what), json).andExpect(status().isOk()); }

    /** points: "id":number, for the questions the tutor marks. */
    void returned(String homework, int no, String points) throws Exception {
        work(homework, no, "grading", null);
        as(put(HW + "/" + homework + "/submissions/" + no + "/grade"), "{\"revision\":0,\"marks\":{\"points\":{" + points + "},\"comment\":\"Xem lại\"},\"files\":[]}").andExpect(status().isOk());
        work(homework, no, "return", "{\"revision\":1}");
    }

    ResultActions practise(String... keys) throws Exception {
        return me(post(M + "/practice"), "{\"keys\":[" + Arrays.stream(keys).map(k -> "\"" + k + "\"").collect(Collectors.joining(",")) + "]}");
    }

    /** Answers every question of the session and so ends it. */
    void answered(String session, boolean well) throws Exception {
        for (String q : jdbc.sql("SELECT id::text FROM practice_questions WHERE session_id = ?::uuid").param(session).query(String.class).list()) {
            String order = jdbc.sql("SELECT option_order FROM practice_questions WHERE id = ?::uuid").param(q).query(String.class).single();
            me(post(API + "/practice/" + session + "/questions/" + q + "/answer"), "{\"choice\":\"" + "ABCD".charAt((order.indexOf('A') + (well ? 0 : 1)) % 4) + "\"}").andExpect(status().isOk());
        }
    }
}
