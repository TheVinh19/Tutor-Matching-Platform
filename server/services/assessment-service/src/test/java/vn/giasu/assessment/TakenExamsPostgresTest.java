package vn.giasu.assessment;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Exams a learner has taken, with as many right answers as the test wants. */
abstract class TakenExamsPostgresTest extends ApiPostgresTest {
    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();
    final Map<String, String> topics = new LinkedHashMap<>();

    void use(String subject, String... names) throws Exception {
        plan(plan, learner, tutor, subject, "CONFIRMED", null);
        for (String n : names) topics.put(n, topic(subject, n));
    }

    /** Assigns an exam whose right answer is always A. groups: "Đại số 5" is five questions of the topic. */
    String exam(UUID plan, String... groups) throws Exception {
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Bài so sánh\",\"kind\":\"PERIODIC\"}"), "$.draft.id");
        int revision = 1;
        for (String g : groups) {
            int cut = g.lastIndexOf(' ');
            for (int i = 0; i < Integer.parseInt(g.substring(cut + 1)); i++) {
                revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", """
                        {"question":{"topicId":"%s","difficulty":1,"content":"%s câu %d","options":["1","2","3","4"],"correct":"A","explanation":"Vì vậy"}}"""
                        .formatted(topics.get(g.substring(0, cut)), g, i)), "$.draft.revision");
            }
        }
        return read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}"
                .formatted(plan, revision)).andExpect(status().isCreated()), "$.examId");
    }

    String done(int right, UUID plan, String... groups) throws Exception { return take(right, exam(plan, groups)); }

    /** Starts and submits; right: how many of the first questions are answered well. */
    String take(int right, String exam) throws Exception {
        List<Integer> positions = read(call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk()), "$.items[*].position");
        String answers = String.join(",", positions.stream().map(p -> "{\"position\":%d,\"choice\":\"%s\"}".formatted(p, p <= right ? "A" : "B")).toList());
        call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", "{\"answers\":[" + answers + "]}").andExpect(status().isOk());
        return exam;
    }
}
