package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Who sees a picture inside a question, on its way from one tutor's draft through the shared bank to the learner of another. */
class PicturePostgresTest extends TakenExamsPostgresTest {
    final UUID other = UUID.randomUUID();

    String picture(UUID owner) {
        return jdbc.sql("INSERT INTO files (owner_id, client_id, name, mime, size, sha256, data) VALUES (?, gen_random_uuid(), 'a.png', 'image/png', 1, ?, '\\x00') RETURNING id::text")
                .params(owner, UUID.randomUUID().toString()).query(String.class).single();
    }

    int opens(String file, UUID who, String role) throws Exception { return call(get("/api/v1/coursework/files/" + file), who, role, null).andReturn().getResponse().getStatus(); }

    String draft(UUID who, String subject) throws Exception {
        return read(call(post(API + "/drafts"), who, "TUTOR", "{\"subjectCode\":\"" + subject + "\",\"levelCode\":\"THCS\",\"title\":\"Đề có hình\"}").andExpect(status().isCreated()), "$.draft.id");
    }

    ResultActions add(UUID who, String draft, String content, String explanation) throws Exception {
        return call(post(API + "/drafts/" + draft + "/questions"), who, "TUTOR", """
                {"question":{"type":"MULTIPLE_CHOICE","topicId":"%s","difficulty":1,"content":"%s","explanation":"%s","body":{"format":"RICH","correct":"A",
                 "options":[{"id":"A","text":"1"},{"id":"B","text":"2"},{"id":"C","text":"3"}]}}}""".formatted(topics.get("Đại số"), content, explanation));
    }

    int uses(String kind, String ref) { return jdbc.sql("SELECT count(*) FROM file_uses WHERE kind = ? AND ref_id = ?::uuid").params(kind, ref).query(Integer.class).single(); }

    static String img(String file) { return "![Tam giác ABC](file:" + file + ")"; }

    @Test
    void aPictureGoesWithItsQuestionAndNoFurther() throws Exception {
        use("PX1", "Đại số"); // the period is that of tutor B
        String shown = picture(other), solution = picture(other), secret = picture(other);
        String first = draft(other, "PX1");
        String question = read(add(other, first, "Cho hình " + img(shown), "Xem " + img(solution)).andExpect(status().isCreated()), "$.questions[0].id");
        assertEquals(404, opens(shown, tutor, "TUTOR"));
        String bank = read(call(post(API + "/drafts/" + first + "/questions/" + question + "/suggest-to-bank"), other, "TUTOR", null).andExpect(status().isCreated()), "$.questionId");
        assertEquals(List.of(404, 200), List.of(opens(shown, tutor, "TUTOR"), opens(shown, admin, "ADMIN")));
        call(post(API + "/admin/questions/" + bank + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        assertEquals(List.of(200, 404, 404), List.of(opens(shown, tutor, "TUTOR"), opens(shown, learner, "LEARNER"), opens(secret, admin, "ADMIN")));

        String mine = draft(tutor, "PX1");
        call(post(API + "/drafts/" + mine + "/questions"), tutor, "TUTOR", "{\"fromQuestionIds\":[\"" + bank + "\"]}").andExpect(status().isCreated());
        add(tutor, mine, "Lấy trộm " + img(secret), "").andExpect(status().isNotFound());
        jdbc.sql("UPDATE files SET source_at = app_now() WHERE id = ?::uuid").param(secret).update();
        add(tutor, mine, "Lấy trộm " + img(secret), "").andExpect(status().isNotFound()); // and not told that it is the source of an exam
        call(post(API + "/drafts/" + mine + "/questions"), tutor, "TUTOR", "{\"fromQuestionIds\":[\"" + question + "\"]}").andExpect(status().isNotFound());
        int revision = read(call(get(API + "/drafts/" + mine), tutor, "TUTOR", null).andExpect(jsonPath("$.questions", hasSize(1))), "$.draft.revision");
        String exam = read(call(post(API + "/drafts/" + mine + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}"
                .formatted(plan, revision)).andExpect(status().isCreated()), "$.examId");

        // A takes theirs away and the bank lets go of it: what was given stays whole.
        jdbc.sql("UPDATE questions SET status = 'REJECTED' WHERE id = ?::uuid").param(bank).update();
        call(post(API + "/drafts/" + first + "/questions/bulk"), other, "TUTOR", "{\"action\":\"DELETE\",\"ids\":[\"%s\"],\"revision\":2}".formatted(question)).andExpect(status().isOk());
        assertEquals(0, uses("EXAM_DRAFT", first));
        assertEquals(List.of(200, 404), List.of(opens(shown, tutor, "TUTOR"), opens(shown, learner, "LEARNER"))); // not begun
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk());
        assertEquals(List.of(200, 404), List.of(opens(shown, learner, "LEARNER"), opens(solution, learner, "LEARNER")));
        take(0, exam);
        assertEquals(200, opens(solution, learner, "LEARNER"));
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"answersReleased\":false}").andExpect(status().isOk());
        assertEquals(List.of(200, 404), List.of(opens(shown, learner, "LEARNER"), opens(solution, learner, "LEARNER")));
        assertEquals(404, opens(shown, UUID.randomUUID(), "LEARNER"));
    }

    @Test
    void aSuggestedQuestionTakesItsSharedTextAlong() throws Exception {
        use("PX4", "Đại số");
        String shown = picture(other), draft = draft(other, "PX4"), section = UUID.randomUUID().toString(), text = UUID.randomUUID().toString();
        List<String> in = new ArrayList<>();
        for (String passage : List.of("Xem " + img(shown), "Đoạn khác")) {
            String question = read(add(other, draft, "Ý chính của đoạn là gì", "").andExpect(status().isCreated()), "$.questions[-1].id");
            int revision = read(call(put(API + "/drafts/" + draft + "/layout"), other, "TUTOR", """
                    {"revision":%d,"sections":[{"id":"%s","title":"I","points":10}],"stimuli":[{"id":"%s","sectionId":"%s","format":"RICH","content":"%s"}]}"""
                    .formatted((int) read(call(get(API + "/drafts/" + draft), other, "TUTOR", null), "$.draft.revision"), section, text, section, passage)).andExpect(status().isOk()), "$.draft.revision");
            List<String> all = read(call(get(API + "/drafts/" + draft), other, "TUTOR", null), "$.questions[*].id");
            call(put(API + "/drafts/" + draft + "/order"), other, "TUTOR", "{\"revision\":%d,\"items\":[%s]}".formatted(revision, String.join(",", all.stream()
                    .map(q -> "{\"id\":\"%s\",\"sectionId\":\"%s\",\"stimulusId\":\"%s\"}".formatted(q, section, text)).toList()))).andExpect(status().isOk());
            in.add(read(call(post(API + "/drafts/" + draft + "/questions/" + question + "/suggest-to-bank"), other, "TUTOR", null).andExpect(status().isCreated()), "$.questionId"));
        }
        assertEquals(List.of("Xem " + img(shown) + "|RICH", "Đoạn khác|RICH"), in.stream().map(q -> jdbc.sql("SELECT passage || '|' || passage_format FROM questions WHERE id = ?::uuid").param(q)
                .query(String.class).single()).toList());
        assertEquals(List.of(1, 200), List.of(uses("QUESTION", in.getFirst()), opens(shown, admin, "ADMIN")));
    }

    @Test
    void picturesOfAPractisedQuestionComeFromTheBank() throws Exception {
        use("PX2", "Đại số");
        String shown = picture(other), solution = picture(other), draft = draft(other, "PX2");
        String question = read(add(other, draft, "Hình " + img(shown), img(solution)), "$.questions[0].id");
        String bank = read(call(post(API + "/drafts/" + draft + "/questions/" + question + "/suggest-to-bank"), other, "TUTOR", null), "$.questionId");
        call(post(API + "/admin/questions/" + bank + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        bankMore("PX2");
        String id = read(call(post(API + "/practice"), learner, "LEARNER", "{\"mode\":\"PRACTICE\",\"subjectCode\":\"PX2\",\"levelCode\":\"THCS\",\"difficulty\":1,\"questionCount\":3}")
                .andExpect(status().isAccepted()), "$.session.id");
        assertEquals(List.of(200, 404), List.of(opens(shown, learner, "LEARNER"), opens(solution, learner, "LEARNER")));
        jdbc.sql("UPDATE practice_questions SET answer = 'B', is_correct = false, credit = 0, outcome = 'WRONG' WHERE session_id = ?::uuid").param(id).update();
        assertEquals(200, opens(solution, learner, "LEARNER"));
        call(post(API + "/practice/" + id + "/finish"), learner, "LEARNER", null).andExpect(status().isOk());
        jdbc.sql("DELETE FROM file_uses WHERE kind = 'QUESTION' AND ref_id = ?::uuid").param(bank).update();
        String again = read(call(post(API + "/practice/" + id + "/again"), learner, "LEARNER", "{\"type\":\"SAME\"}").andExpect(status().isAccepted()), "$.session.id");
        assertEquals(List.of("PRACTICE", "PRACTICE_SOLUTION"), jdbc.sql("""
                SELECT u.kind FROM file_uses u JOIN practice_questions q ON q.id = u.ref_id WHERE q.session_id = ?::uuid ORDER BY 1""").param(again).query(String.class).list());
    }

    void bankMore(String subject) throws Exception {
        for (int i = 0; i < 2; i++) {
            call(post(API + "/admin/questions"), admin, "ADMIN", "{\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"topicId\":\"%s\",\"difficulty\":1,\"content\":\"Câu không hình %d\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"}"
                    .formatted(subject, topics.get("Đại số"), i)).andExpect(status().isCreated());
        }
    }

    @Test
    void aVersionKeepsItsPictureAndALostOneIsTold() throws Exception {
        use("PX3", "Đại số");
        String file = picture(tutor), draft = draft(tutor, "PX3");
        String question = read(add(tutor, draft, "![](file:" + file + ")", ""), "$.questions[0].id"), check = API + "/drafts/" + draft + "/validation";
        call(get(check), tutor, "TUTOR", null).andExpect(jsonPath("$.ready").value(true)).andExpect(jsonPath("$.issues[*].code", contains("ALT_MISSING")));
        call(post(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        int version = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.questions[0].version");
        call(patch(API + "/drafts/" + draft + "/questions/" + question), tutor, "TUTOR", "{\"version\":%d,\"content\":\"Bỏ hình\"}".formatted(version)).andExpect(status().isOk());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM file_uses WHERE file_id = ?::uuid").param(file).query(Integer.class).single());
        jdbc.sql("UPDATE files SET data = NULL, purged_at = app_now() WHERE id = ?::uuid").param(file).update();
        int revision = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.draft.revision");
        call(post(API + "/drafts/" + draft + "/versions/1/restore"), tutor, "TUTOR", "{\"revision\":" + revision + "}").andExpect(status().isOk());
        call(get(check), tutor, "TUTOR", null).andExpect(jsonPath("$.ready").value(false)).andExpect(jsonPath("$.issues[*].code", hasItem("IMAGE_BROKEN")));
    }

    @Test
    void aVersionThatIsDroppedLetsGoOfItsPicture() throws Exception {
        use("PX5", "Đại số");
        String draft = draft(tutor, "PX5"), path = API + "/drafts/" + draft;
        String question = read(add(tutor, draft, "Hình " + img(picture(tutor)), ""), "$.questions[0].id");
        call(post(path + "/versions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        call(patch(path + "/questions/" + question), tutor, "TUTOR", "{\"version\":%d,\"content\":\"Bỏ hình\"}".formatted((int) read(call(get(path), tutor, "TUTOR", null), "$.questions[0].version"))).andExpect(status().isOk());
        for (int i = 0; i < 30; i++) {
            assertEquals(1, uses("EXAM_DRAFT", draft));
            call(post(path + "/versions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        }
        assertEquals(0, uses("EXAM_DRAFT", draft));
    }
}
