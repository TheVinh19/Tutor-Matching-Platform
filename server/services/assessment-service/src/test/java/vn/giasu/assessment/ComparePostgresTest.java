package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** T-09: exams of one renewal chain side by side. The thresholds themselves are in ComparisonTest. */
class ComparePostgresTest extends TakenExamsPostgresTest {
    ResultActions compare(UUID id, String role, String... exams) throws Exception {
        return call(get(API + "/plans/" + plan + "/compare?examIds=" + String.join(",", exams)), id, role, null);
    }

    @Test
    void examsAreLinedUpFromTheFirstToTheLastSubmitted() throws Exception {
        use("CP1", "Đại số", "Hình học");
        String second = exam(plan, "Đại số 5", "Hình học 1"); // given first, done last
        String first = done(2, plan, "Đại số 5"); // 40%
        take(5, second); // 83.3%, all five of "Đại số"
        compare(tutor, "TUTOR", second, first).andExpect(status().isOk())
                .andExpect(jsonPath("$.exams[*].exam.id", contains(first, second))).andExpect(jsonPath("$.exams[*].percent", contains(40.0, 83.3)))
                .andExpect(jsonPath("$.exams[0].attempt.submittedAt").exists()).andExpect(jsonPath("$.exams[0].averageDifficulty").value(1.0))
                .andExpect(jsonPath("$.overall.change").value(43.3)).andExpect(jsonPath("$.overall.trend").value("IMPROVED"))
                .andExpect(jsonPath("$.topics[*].topic", contains("Đại số", "Hình học")))
                .andExpect(jsonPath("$.topics[0].cells[1].correct").value(5)).andExpect(jsonPath("$.topics[0].cells[1].total").value(5))
                .andExpect(jsonPath("$.topics[0].change").value(60.0)).andExpect(jsonPath("$.topics[1].cells[0]").isEmpty())
                .andExpect(jsonPath("$.topics[1].trend").value("NOT_ENOUGH_DATA")).andExpect(jsonPath("$.warnings", hasSize(0)));
        compare(learner, "LEARNER", first, second).andExpect(status().isOk());
        compare(admin, "ADMIN", first, second).andExpect(status().isOk());

        // The numbers never carry a question or an answer.
        String body = body(compare(learner, "LEARNER", first, second));
        assertFalse(body.contains("câu 0") || body.contains("Vì vậy") || body.contains("rightAnswer"), body);
    }

    @Test
    void aMergedTopicCountsAsTheOneThatReplacedIt() throws Exception {
        use("CP2", "Hình phẳng", "Hình học");
        String first = done(1, plan, "Hình phẳng 4");
        String second = done(4, plan, "Hình học 4");
        compare(tutor, "TUTOR", first, second).andExpect(jsonPath("$.topics", hasSize(2))).andExpect(jsonPath("$.overall.trend").value("NOT_COMPARABLE"));
        call(post(API + "/admin/topics/" + topics.get("Hình phẳng") + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + topics.get("Hình học") + "\"}")
                .andExpect(status().is2xxSuccessful());
        compare(tutor, "TUTOR", first, second).andExpect(jsonPath("$.topics", hasSize(1))).andExpect(jsonPath("$.topics[0].topic").value("Hình học"))
                .andExpect(jsonPath("$.topics[0].change").value(75.0)).andExpect(jsonPath("$.overall.trend").value("IMPROVED"));
    }

    @Test
    void onlySubmittedExamsOfTheSameChainAreCompared() throws Exception {
        use("CP3", "Đại số");
        UUID renewed = UUID.randomUUID();
        UUID other = UUID.randomUUID(); // same tutor, learner and subject, but not a renewal: another child of the account, for example
        plan(renewed, learner, tutor, "CP3", "CONFIRMED", plan);
        plan(other, learner, tutor, "CP3", "CONFIRMED", null);
        String first = done(1, plan, "Đại số 4");
        String second = done(4, renewed, "Đại số 4");
        String elsewhere = done(4, other, "Đại số 4");
        String open = exam(plan, "Đại số 4");
        compare(tutor, "TUTOR", first, second).andExpect(status().isOk()).andExpect(jsonPath("$.overall.trend").value("IMPROVED"));
        for (String wrong : List.of(elsewhere, open, UUID.randomUUID().toString())) {
            compare(tutor, "TUTOR", first, wrong).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        }
        compare(tutor, "TUTOR", first).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EXAMS"));
        compare(tutor, "TUTOR", first, first).andExpect(status().isBadRequest());
        compare(tutor, "TUTOR", Stream.generate(() -> UUID.randomUUID().toString()).limit(7).toArray(String[]::new))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EXAMS"));

        compare(UUID.randomUUID(), "TUTOR", first, second).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));
        compare(UUID.randomUUID(), "LEARNER", first, second).andExpect(status().isNotFound());
        compare(UUID.randomUUID(), "SUPPORT", first, second).andExpect(status().isNotFound());
        compare(null, null, first, second).andExpect(status().isUnauthorized());
    }
}
