package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.giasu.common.time.DemoJob;

class MaterialsPostgresTest extends CourseworkPostgresTest {
    private static final String SHARES = CW + "/shares";
    @Autowired List<DemoJob> jobs;
    private final UUID tutor = UUID.randomUUID();

    private ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }

    private String target(Course c, UUID session) { return "{\"planId\":\"%s\"%s}".formatted(c.plan(), session == null ? "" : ",\"sessionId\":\"" + session + "\""); }

    private ResultActions share(String item, String scope, String mode, String more, String... targets) throws Exception {
        return as(post(SHARES), "{\"batchId\":\"%s\",\"itemIds\":[\"%s\"],\"scope\":\"%s\",\"mode\":\"%s\",\"targets\":[%s]%s}".formatted(UUID.randomUUID(), item, scope, mode,
                String.join(",", targets), more)).andExpect(status().isOk());
    }

    private String shared(String item, String scope, String mode, Course c, UUID session) throws Exception {
        return read(share(item, scope, mode, "", target(c, session)).andExpect(jsonPath("$[0].code").isEmpty()), "$[0].shareIds[0]");
    }

    private int seen(Course c) throws Exception { return read(call(get(CW + "/materials"), c.learner(), "LEARNER", null).andExpect(status().isOk()), "$.length()"); }

    private ResultActions open(Course c, String file, String share) throws Exception {
        return call(get(CW + "/files/" + file + (share == null ? "" : "?share=" + share)), c.learner(), "LEARNER", null);
    }

    private ResultActions download(Course c, String file, String share) throws Exception {
        return call(get(CW + "/files/" + file + "/download" + (share == null ? "" : "?share=" + share)), c.learner(), "LEARNER", null);
    }

    private void release() { jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("ReleaseJob")).forEach(DemoJob::runDue); }

    private String stopped(String share) { return jdbc.sql("SELECT stopped_reason FROM material_shares WHERE id = ?::uuid").param(share).query(String.class).optional().orElse(null); }

    @Test
    void one_file_in_two_classes() throws Exception {
        String file = file(tutor, "TUTOR");
        String item = doc(tutor, "Đề cương", file);
        Course a = course(tutor);
        Course b = course(tutor);
        ResultActions both = share(item, "COURSE", "NOW", "", target(a, null), target(b, null));
        String inA = read(both, "$[0].shareIds[0]");
        String inB = read(both, "$[1].shareIds[0]");
        String second = shared(item, "PLAN", "NOW", a, null);
        String newer = file(tutor, "TUTOR");
        as(post(CW + "/library/items/" + item + "/versions"), "{\"fileId\":\"" + newer + "\"}").andExpect(status().isOk());
        as(post(SHARES + "/" + inA + "/version"), null).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        open(a, newer, inA).andExpect(status().isOk());
        open(b, newer, null).andExpect(status().isNotFound());
        open(b, file, inB).andExpect(status().isOk());
        assertEquals(1, notices(a.learner(), "MATERIAL_UPDATED"));
        assertEquals(0, notices(b.learner(), "MATERIAL_UPDATED"));
        // The old file is still there in the second place, until that is taken back too.
        as(delete(SHARES + "/" + inA), null).andExpect(status().isNoContent());
        open(a, newer, null).andExpect(status().isNotFound());
        open(a, file, null).andExpect(status().isOk());
        open(a, file, inA).andExpect(status().isNotFound());
        as(delete(SHARES + "/" + second), null).andExpect(status().isNoContent());
        open(a, file, null).andExpect(status().isNotFound());
        open(b, file, inB).andExpect(status().isOk());
        assertEquals(0, seen(a));
        as(delete(SHARES + "/" + inA), null).andExpect(status().isNotFound());
    }

    @Test
    void the_same_click_twice_shares_once_and_each_class_has_its_own_answer() throws Exception {
        String item = doc(tutor, "Một lần");
        Course a = course(tutor);
        Course over = course(tutor);
        period(over, "HOAN_TAT_NGHIA_VU");
        Course stranger = course(UUID.randomUUID());
        String body = "{\"batchId\":\"%s\",\"itemIds\":[\"%s\"],\"scope\":\"PLAN\",\"mode\":\"NOW\",\"targets\":[%s,%s,%s]}".formatted(UUID.randomUUID(), item, target(a, null), target(over, null), target(stranger, null));
        as(post(SHARES), body).andExpect(jsonPath("$[0].shareIds.length()").value(1)).andExpect(jsonPath("$[1].code").value("CLASS_OVER")).andExpect(jsonPath("$[2].code").value("PLAN_NOT_FOUND"));
        as(post(SHARES), body).andExpect(jsonPath("$[0].shareIds.length()").value(0));
        assertEquals(1, seen(a));
        assertEquals(1, notices(a.learner(), "MATERIAL_RELEASED"));
    }

    @Test
    void moving_the_lesson_moves_the_release() throws Exception {
        String item = doc(tutor, "Trước buổi");
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        String id = read(share(item, "SESSION", "BEFORE_SESSION", ",\"offsetMinutes\":120", target(c, session)), "$[0].shareIds[0]");
        as(get(SHARES + "?sessionId=" + session), null).andExpect(jsonPath("$[0].releasedAt").isEmpty()).andExpect(jsonPath("$[0].dueAt").isNotEmpty());
        // Moved to half an hour from now: two hours before that is past already.
        lesson(c, session, "SCHEDULED", OffsetDateTime.now().plusMinutes(30));
        told(c);
        release();
        assertEquals(1, seen(c));
        as(post(SHARES + "/" + id + "/release"), null).andExpect(status().isOk());
        assertEquals(1, notices(c.learner(), "MATERIAL_RELEASED"));
    }

    @Test
    void a_late_event_does_not_release_at_the_old_time() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, null, "SCHEDULED", OffsetDateTime.now().plusHours(1));
        String id = read(share(doc(tutor, "x"), "SESSION", "BEFORE_SESSION", ",\"offsetMinutes\":30", target(c, session)), "$[0].shareIds[0]");
        // Here it is due, but booking moved the lesson and its event has not come yet.
        jdbc.sql("UPDATE material_shares SET due_at = app_now() - interval '1 minute' WHERE id = ?::uuid").param(id).update();
        lesson(c, session, "SCHEDULED", OffsetDateTime.now().plusDays(3));
        release();
        assertEquals(0, seen(c));
        isDown(c);
        jdbc.sql("UPDATE material_shares SET due_at = app_now() - interval '1 minute' WHERE id = ?::uuid").param(id).update();
        release();
        assertEquals(0, seen(c));
    }

    @Test
    void a_makeup_keeps_the_material() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        String id = shared(doc(tutor, "x"), "SESSION", "ON_START", c, session);
        lesson(c, session, "MAKEUP_PENDING", OffsetDateTime.now().minusHours(1));
        told(c);
        assertEquals(null, stopped(id));
        lesson(c, session, "SCHEDULED", OffsetDateTime.now().plusDays(2));
        told(c);
        release();
        assertEquals(0, seen(c));
        lesson(c, session, "IN_PROGRESS", OffsetDateTime.now());
        told(c);
        release();
        assertEquals(1, seen(c));
    }

    @Test
    void a_cancelled_lesson_stops_it_and_it_can_move() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        UUID next = lesson(c, 48);
        String id = shared(doc(tutor, "x"), "SESSION", "AFTER_SESSION", c, session);
        lesson(c, session, "CANCELLED", OffsetDateTime.now().plusHours(24));
        told(c);
        told(c);
        assertEquals("SESSION_CANCELLED", stopped(id));
        assertEquals(1, notices(tutor, "MATERIAL_STOPPED"));
        as(post(SHARES + "/" + id + "/release"), null).andExpect(status().isConflict());
        as(post(SHARES + "/" + id + "/move"), "{\"sessionId\":\"" + session + "\"}").andExpect(status().isConflict());
        Course other = course(tutor);
        UUID elsewhere = lesson(other, 24);
        told(other);
        as(post(SHARES + "/" + id + "/move"), "{\"sessionId\":\"" + elsewhere + "\"}").andExpect(status().isNotFound());
        as(post(SHARES + "/" + id + "/move"), "{\"sessionId\":\"" + next + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.stoppedReason").isEmpty());
        lesson(c, next, "CONFIRMED", OffsetDateTime.now().minusHours(3));
        told(c);
        release();
        assertEquals(1, seen(c));
    }

    @Test
    void the_notice_comes_with_the_right_to_read() throws Exception {
        for (String mode : List.of("PRIVATE", "NOW", "AT", "BEFORE_SESSION", "ON_START", "AFTER_SESSION")) {
            for (String state : List.of("SCHEDULED", "IN_PROGRESS", "CONFIRMED", "MAKEUP_PENDING")) {
                Course c = course(tutor);
                UUID session = lesson(c, null, state, OffsetDateTime.now().plusHours(5));
                String file = file(tutor, "TUTOR");
                String more = "AT".equals(mode) ? ",\"releaseAt\":\"" + OffsetDateTime.now().plusHours(1) + "\"" : "";
                share(doc(tutor, mode, file), "SESSION", mode, more, target(c, session)).andExpect(jsonPath("$[0].code").isEmpty());
                release();
                assertEquals(notices(c.learner(), "MATERIAL_RELEASED") > 0 ? 200 : 404, open(c, file, null).andReturn().getResponse().getStatus(), mode + " " + state);
            }
        }
    }

    @Test
    void a_renewal_keeps_course_materials_and_another_tutor_sees_nothing() throws Exception {
        Course c = course(tutor);
        String file = file(tutor, "TUTOR");
        String id = shared(doc(tutor, "Cả lớp", file), "COURSE", "NOW", c, null);
        Course next = course(tutor, c.learner(), c.course());
        told(next);
        period(c, "HOAN_TAT_NGHIA_VU");
        told(c);
        open(next, file, id).andExpect(status().isOk());
        call(get(CW + "/materials?courseId=" + c.course()), c.learner(), "LEARNER", null).andExpect(jsonPath("$.length()").value(1));
        UUID otherTutor = UUID.randomUUID();
        told(course(otherTutor, c.learner(), null));
        call(get(CW + "/files/" + file), otherTutor, "TUTOR", null).andExpect(status().isNotFound());
        call(get(SHARES + "?courseId=" + c.course()), otherTutor, "TUTOR", null).andExpect(jsonPath("$.length()").value(0));
        call(post(SHARES + "/" + id + "/release"), otherTutor, "TUTOR", null).andExpect(status().isNotFound());
        call(post(CW + "/materials/" + id + "/opened"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
    }

    @Test
    void the_same_file_in_two_places_counts_apart() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        String file = file(tutor, "TUTOR");
        String item = doc(tutor, "x", file);
        String free = shared(item, "COURSE", "NOW", c, null);
        String viewOnly = read(share(item, "SESSION", "NOW", ",\"canDownload\":false", target(c, session)), "$[0].shareIds[0]");
        download(c, file, free).andExpect(status().isOk());
        download(c, file, viewOnly).andExpect(status().isNotFound());
        download(c, file, null).andExpect(status().isNotFound());
        open(c, file, viewOnly).andExpect(status().isOk());
        call(post(CW + "/materials/" + viewOnly + "/opened"), c.learner(), "LEARNER", null).andExpect(status().isNoContent());
        call(post(CW + "/materials/" + viewOnly + "/read"), c.learner(), "LEARNER", null).andExpect(status().isNoContent());
        call(put(CW + "/materials/" + viewOnly + "/star"), c.learner(), "LEARNER", "{\"starred\":true}").andExpect(status().isNoContent());
        List<Integer> downloads = read(as(get(SHARES + "?courseId=" + c.course()), null), "$[*].view.downloads");
        assertEquals(1, downloads.stream().mapToInt(Integer::intValue).sum());
        as(get(SHARES + "?sessionId=" + session), null).andExpect(jsonPath("$[0].view.opens").value(1)).andExpect(jsonPath("$[0].view.readAt").isNotEmpty())
                .andExpect(jsonPath("$[0].view.downloads").value(0));
        as(patch(SHARES + "/" + viewOnly), "{\"canDownload\":true}").andExpect(status().isOk());
        download(c, file, viewOnly).andExpect(status().isOk());
    }

    @Test
    void deleting_in_the_library_keeps_what_classes_use() throws Exception {
        Course a = course(tutor);
        Course b = course(tutor);
        String file = file(tutor, "TUTOR");
        String item = doc(tutor, "Sắp xóa", file);
        share(item, "COURSE", "NOW", "", target(a, null), target(b, null));
        as(get(CW + "/library/items/" + item + "/uses"), null).andExpect(jsonPath("$.classes").value(2));
        as(delete(CW + "/library/items/" + item), null).andExpect(status().isNoContent());
        as(post(CW + "/library/items/" + item + "/purge"), null).andExpect(status().isNoContent());
        open(a, file, null).andExpect(status().isOk());
        open(b, file, null).andExpect(status().isOk());
        call(get(CW + "/materials"), a.learner(), "LEARNER", null).andExpect(jsonPath("$[0].title").value("Sắp xóa"));
        share(item, "COURSE", "NOW", "", target(a, null)).andExpect(jsonPath("$[0].code").value("ITEM_NOT_FOUND"));
    }

    @Test
    void an_ended_period_does_not_release_though_the_next_one_runs() throws Exception {
        Course c = course(tutor);
        String in = ",\"releaseAt\":\"" + OffsetDateTime.now().plusHours(1) + "\"";
        String plan = read(share(doc(tutor, "Kỳ"), "PLAN", "AT", in, target(c, null)), "$[0].shareIds[0]");
        String whole = read(share(doc(tutor, "Lớp"), "COURSE", "AT", in, target(c, null)), "$[0].shareIds[0]");
        told(course(tutor, c.learner(), c.course()));
        period(c, "HET_KY_CON_NGHIA_VU");
        told(c);
        assertEquals("CLASS_ENDED", stopped(plan));
        assertEquals(null, stopped(whole));
        jdbc.sql("UPDATE material_shares SET release_at = app_now() - interval '1 minute', due_at = app_now() - interval '1 minute' WHERE course_id = ?").param(c.course()).update();
        release();
        assertEquals(1, seen(c));
    }

    @Test
    void the_last_lesson_still_releases_afterwards() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 1);
        shared(doc(tutor, "Đáp án"), "SESSION", "AFTER_SESSION", c, session);
        lesson(c, session, "CONFIRMED", OffsetDateTime.now().minusHours(3));
        period(c, "HOAN_TAT_NGHIA_VU");
        told(c);
        release();
        assertEquals(1, seen(c));
    }

    @Test
    void many_at_once_are_one_notice() throws Exception {
        Course c = course(tutor);
        as(post(SHARES), "{\"batchId\":\"%s\",\"itemIds\":[\"%s\",\"%s\",\"%s\"],\"scope\":\"PLAN\",\"mode\":\"NOW\",\"targets\":[%s]}".formatted(UUID.randomUUID(), doc(tutor, "1"), doc(tutor, "2"),
                doc(tutor, "3"), target(c, null))).andExpect(jsonPath("$[0].shareIds.length()").value(3));
        assertEquals(3, seen(c));
        assertEquals(1, notices(c.learner(), "MATERIAL_RELEASED"));
        assertTrue(jdbc.sql("SELECT body FROM outbox WHERE event_key = ?").param(c.learner().toString()).query(String.class).single().contains("3 tài liệu"));
    }

    @Test
    void wrong_requests_are_refused() throws Exception {
        Course c = course(tutor);
        String item = doc(tutor, "x");
        String body = "{\"batchId\":\"%s\",\"itemIds\":[\"%s\"],\"scope\":\"%s\",\"mode\":\"%s\",\"targets\":[%s]%s}";
        as(post(SHARES), body.formatted(UUID.randomUUID(), item, "PLAN", "ON_START", target(c, null), "")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MODE_NEEDS_SESSION"));
        as(post(SHARES), body.formatted(UUID.randomUUID(), item, "PLAN", "AT", target(c, null), ",\"releaseAt\":\"2020-01-01T00:00:00Z\"")).andExpect(status().isBadRequest());
        as(post(SHARES), body.formatted(UUID.randomUUID(), item, "SESSION", "NOW", target(c, null), "")).andExpect(status().isBadRequest());
        call(post(SHARES), c.learner(), "LEARNER", body.formatted(UUID.randomUUID(), item, "PLAN", "NOW", target(c, null), "")).andExpect(status().isForbidden());
    }

    private String planned(Course c) throws Exception {
        String share = read(share(doc(tutor, "Hẹn giờ"), "COURSE", "AT", ",\"releaseAt\":\"" + java.time.OffsetDateTime.now().plusDays(1) + "\"", target(c, null)), "$[0].shareIds[0]");
        jdbc.sql("UPDATE material_shares SET release_at = app_now() - interval '1 second', due_at = app_now() - interval '1 second' WHERE id = ?::uuid").param(share).update();
        return share;
    }

    @Test
    void a_class_that_ended_without_word_releases_nothing() throws Exception {
        Course c = course(tutor);
        String share = planned(c);
        isDown(c);
        release();
        assertEquals(0, seen(c));
        period(c, "HOAN_TAT_NGHIA_VU"); // the event is still on its way
        release();
        assertEquals(0, seen(c));
        assertEquals("CLASS_ENDED", stopped(share));
    }

    @Test
    void a_renewal_that_is_heard_of_late_keeps_the_plan() throws Exception {
        Course first = course(tutor);
        told(first);
        String share = planned(first);
        period(first, "HOAN_TAT_NGHIA_VU");
        Course next = course(tutor, first.learner(), first.course());
        told(first); // only the end is known so far
        assertNull(stopped(share));
        release();
        assertEquals(1, seen(next));
    }
}
