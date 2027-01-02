package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class LessonsPostgresTest extends CourseworkPostgresTest {
    private final UUID tutor = UUID.randomUUID();
    private final UUID warmUp = UUID.randomUUID();
    private final UUID main = UUID.randomUUID();

    private ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }

    private static String path(UUID session) { return CW + "/sessions/" + session + "/lesson"; }

    /** SECRET marks everything a learner must never see. */
    private String content(String item, int minutes, String shown) {
        return """
                {"goals":["Hiểu hàm số"],"preparation":"SECRET","activities":[
                  {"id":"%s","name":"Khởi động","minutes":%d,"content":"%s","method":"SECRET","itemIds":[%s]},
                  {"id":"%s","name":"Bài mới SECRET","minutes":60,"content":"SECRET","method":"SECRET"}],
                 "examples":"SECRET","practice":"SECRET","answers":"SECRET","privateNotes":"SECRET","attachments":[]}""".formatted(warmUp, minutes, shown, item == null ? "" : "\"" + item + "\"", main);
    }

    private String template(String item) throws Exception {
        return read(as(post(CW + "/library/items"), "{\"id\":\"%s\",\"kind\":\"LESSON\",\"title\":\"Mẫu\",\"content\":%s}".formatted(UUID.randomUUID(), content(item, 10, "Ôn bài cũ")))
                .andExpect(status().isCreated()), "$.id");
    }

    private ResultActions save(UUID session, int revision, String content) throws Exception { return as(put(path(session)), "{\"revision\":" + revision + ",\"content\":" + content + "}"); }

    private ResultActions publish(UUID session, int revision, UUID activity, boolean materials) throws Exception {
        return as(post(path(session) + "/publish"), "{\"revision\":%d,\"goals\":true,\"activityIds\":[\"%s\"],\"withMaterials\":%s}".formatted(revision, activity, materials));
    }

    private ResultActions shown(Course c, UUID session) throws Exception { return call(get(path(session) + "/shown"), c.learner(), "LEARNER", null); }

    @Test
    void one_template_for_two_learners() throws Exception {
        String template = template(doc(tutor, "Phiếu"));
        Course a = course(tutor);
        Course b = course(tutor);
        UUID inA = lesson(a, 24);
        UUID inB = lesson(b, 24);
        as(get(path(inA) + "?planId=" + a.plan()), null).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(0)).andExpect(jsonPath("$.minutes").value(120));
        told(b);
        for (UUID s : new UUID[] {inA, inB}) as(post(path(s) + "/apply"), "{\"itemId\":\"" + template + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.materials.length()").value(1));
        save(inA, 1, content(null, 25, "Riêng cho A")).andExpect(status().isOk()).andExpect(jsonPath("$.materials.length()").value(0));
        as(get(path(inB)), null).andExpect(jsonPath("$.content.activities[0].minutes").value(10)).andExpect(jsonPath("$.materials.length()").value(1));
        as(get(CW + "/library/items/" + template), null).andExpect(jsonPath("$.content.activities[0].minutes").value(10));
        as(post(path(inA) + "/apply"), "{\"itemId\":\"" + template + "\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LESSON_EXISTS"));
        as(post(path(inA) + "/apply"), "{\"itemId\":\"" + template + "\",\"overwrite\":true,\"revision\":1}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LESSON_CHANGED"));
        as(post(path(inA) + "/apply"), "{\"itemId\":\"" + template + "\",\"overwrite\":true,\"revision\":2}").andExpect(status().isOk());
        save(inA, 1, content(null, 1, "x")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LESSON_CHANGED"));
        as(get(CW + "/library/items/" + template + "/uses"), null).andExpect(jsonPath("$.lessons").value(2));
    }

    @Test
    void the_learner_never_gets_private_parts() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        String file = file(tutor, "TUTOR");
        save(session, 0, content(doc(tutor, "Phiếu", file), 10, "Ôn bài cũ")).andExpect(status().isOk());
        shown(c, session).andExpect(status().isOk()).andExpect(jsonPath("$.lesson").isEmpty());
        call(get(CW + "/files/" + file), c.learner(), "LEARNER", null).andExpect(status().isNotFound());
        publish(session, 1, warmUp, true).andExpect(status().isOk()).andExpect(jsonPath("$.outdated").value(false));
        publish(session, 1, warmUp, true).andExpect(status().isOk());
        ResultActions r = shown(c, session).andExpect(jsonPath("$.lesson.activities[0].content").value("Ôn bài cũ")).andExpect(jsonPath("$.lesson.goals[0]").value("Hiểu hàm số"));
        assertFalse(body(r).contains("SECRET"));
        assertEquals(body(r).replaceAll(".*\"lesson\":|}$", ""), body(as(get(path(session) + "/preview?goals=true&activityIds=" + warmUp), null)));
        // Shared once, though published twice.
        call(get(CW + "/materials"), c.learner(), "LEARNER", null).andExpect(jsonPath("$.length()").value(1));
        call(get(path(session)), c.learner(), "LEARNER", null).andExpect(status().isForbidden());
        call(get(path(session) + "/shown"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        call(get(path(session)), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
    }

    @Test
    void editing_a_published_activity_changes_nothing_until_published_again() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        save(session, 0, content(null, 10, "Bản một")).andExpect(status().isOk());
        publish(session, 1, warmUp, false).andExpect(status().isOk());
        save(session, 1, content(null, 10, "Bản hai")).andExpect(status().isOk()).andExpect(jsonPath("$.outdated").value(true));
        shown(c, session).andExpect(jsonPath("$.lesson.activities[0].content").value("Bản một"));
        as(post(path(session) + "/apply"), "{\"itemId\":\"" + template(null) + "\",\"overwrite\":true,\"revision\":2}").andExpect(status().isOk());
        shown(c, session).andExpect(jsonPath("$.lesson.activities[0].content").value("Bản một"));
        publish(session, 1, warmUp, false).andExpect(status().isConflict());
        publish(session, 3, warmUp, false).andExpect(status().isOk());
        shown(c, session).andExpect(jsonPath("$.lesson.activities[0].content").value("Ôn bài cũ"));
        as(post(path(session) + "/unpublish"), null).andExpect(status().isOk());
        shown(c, session).andExpect(jsonPath("$.lesson").isEmpty());
    }

    @Test
    void carrying_twice_adds_once_and_another_class_is_refused() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        UUID next = lesson(c, 48);
        told(c);
        Course other = course(tutor);
        UUID elsewhere = lesson(other, 24);
        told(other);
        String file = file(tutor, "TUTOR");
        String item = doc(tutor, "Phiếu", file);
        save(session, 0, content(item, 10, "x")).andExpect(status().isOk());
        as(post(path(session) + "/taught"), "{\"activityIds\":[\"" + main + "\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.taught.length()").value(1));
        // Gone from the library, still in the plan.
        as(delete(CW + "/library/items/" + item), null);
        as(post(CW + "/library/items/" + item + "/purge"), null).andExpect(status().isNoContent());
        String body = "{\"toSessionId\":\"%s\",\"activityIds\":[\"%s\"]}";
        for (int i = 0; i < 2; i++) as(post(path(session) + "/carry"), body.formatted(next, warmUp)).andExpect(status().isOk()).andExpect(jsonPath("$.content.activities.length()").value(1));
        as(get(path(next)), null).andExpect(jsonPath("$.materials[0].gone").value(true)).andExpect(jsonPath("$.materials[0].file.id").value(file));
        as(get(CW + "/files/" + file), null).andExpect(status().isOk());
        as(post(path(session) + "/carry"), body.formatted(elsewhere, warmUp)).andExpect(status().isBadRequest());
        as(post(path(session) + "/carry"), body.formatted(session, warmUp)).andExpect(status().isBadRequest());
    }

    @Test
    void a_lesson_becomes_a_template_without_the_private_notes() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        save(session, 0, content(null, 10, "x")).andExpect(status().isOk());
        as(post(path(session) + "/template"), "{\"id\":\"%s\",\"title\":\"Từ buổi học\"}".formatted(UUID.randomUUID())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.privateNotes").value("")).andExpect(jsonPath("$.subjectCode").value("TOAN"));
    }

    @Test
    void wrong_plans_are_refused() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        save(session, 0, content(UUID.randomUUID().toString(), 10, "x")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ITEM_MISSING"));
        String foreign = doc(UUID.randomUUID(), "Của người khác");
        save(session, 0, content(foreign, 10, "x")).andExpect(status().isBadRequest());
        save(session, 0, content(null, 900, "x")).andExpect(status().isBadRequest());
        save(session, 0, "{\"attachments\":[\"" + doc(tutor, "Giáo án có sẵn") + "\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.materials.length()").value(1));
        as(post(CW + "/library/items"), "{\"id\":\"%s\",\"kind\":\"LESSON\",\"title\":\"x\"}".formatted(UUID.randomUUID())).andExpect(status().isBadRequest());
        as(post(CW + "/library/items"), "{\"id\":\"%s\",\"kind\":\"LESSON\",\"title\":\"x\",\"content\":{\"activities\":[{\"id\":\"%s\"}]}}".formatted(UUID.randomUUID(), UUID.randomUUID())).andExpect(status().isBadRequest());
    }

    @Test
    void a_material_that_left_the_library_can_still_be_opened_for_the_learner() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        String file = file(tutor, "TUTOR");
        String item = doc(tutor, "Phiếu", file);
        save(session, 0, content(item, 10, "x")).andExpect(status().isOk());
        as(delete(CW + "/library/items/" + item), null);
        as(post(CW + "/library/items/" + item + "/purge"), null).andExpect(status().isNoContent());
        publish(session, 1, warmUp, true).andExpect(status().isOk());
        call(get(CW + "/files/" + file), c.learner(), "LEARNER", null).andExpect(status().isOk());
    }
}
