package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.giasu.common.time.DemoJob;

class HomeworkPostgresTest extends CourseworkPostgresTest {
    private static final String HW = CW + "/homework";
    private static final String NO_DUE = "{\"mode\":\"NONE\"}";
    @Autowired List<DemoJob> jobs;
    private final UUID tutor = UUID.randomUUID();
    private final UUID q1 = UUID.randomUUID();
    private final UUID q2 = UUID.randomUUID();

    // ---- Words of the tests ----

    private ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }

    private ResultActions by(Course c, MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, c.learner(), "LEARNER", json); }

    private static OffsetDateTime at(int hours) { return OffsetDateTime.now().plusHours(hours).truncatedTo(ChronoUnit.MILLIS); }

    private static String fixed(OffsetDateTime due, String late) { return "{\"mode\":\"FIXED\",\"at\":\"" + due + "\"" + late + "}"; }

    private static String settings(String due, int tries, String solution) { return "{\"due\":%s,\"maxSubmissions\":%d,\"solution\":\"%s\"}".formatted(due, tries, solution); }

    /** One essay of 7 points and one choice of 3, whose right answer is B. SECRET marks what the learner must not see before its time. */
    private String content(String solutionFile) {
        return """
                {"instructions":"Làm hai câu","mode":"BOTH","grading":"PER_QUESTION","maxPoints":10,"questions":[
                  {"id":"%s","type":"OPEN","content":"Chứng minh","explanation":"SECRET","points":7},
                  {"id":"%s","type":"MULTIPLE_CHOICE","content":"Chọn","options":["1","2"],"correct":"B","explanation":"SECRET","points":3}],
                 "solution":"SECRET","solutionFiles":[%s]}""".formatted(q1, q2, solutionFile == null ? "" : "{\"fileId\":\"" + solutionFile + "\"}");
    }

    private String choices() {
        return """
                {"mode":"TEXT","grading":"PER_QUESTION","maxPoints":10,"questions":[
                  {"id":"%s","type":"MULTIPLE_CHOICE","content":"Chọn","options":["1","2"],"correct":"B","explanation":"SECRET","points":10}]}""".formatted(q2);
    }

    private static String plain(String mode, String grading) {
        return "{\"instructions\":\"Làm bài\",\"mode\":\"%s\",\"grading\":\"%s\"%s}".formatted(mode, grading, grading.equals("OVERALL") ? ",\"maxPoints\":10" : "");
    }

    private static String target(Course c, UUID session, String content, String settings) {
        return "{\"planId\":\"%s\"%s,\"title\":\"Bài về nhà\",\"content\":%s,\"settings\":%s}".formatted(c.plan(), session == null ? "" : ",\"sessionId\":\"" + session + "\"", content, settings);
    }

    private ResultActions batch(UUID batch, String start, String... targets) throws Exception {
        return as(post(HW + "/batches"), "{\"batchId\":\"%s\",%s,\"targets\":[%s]}".formatted(batch, start, String.join(",", targets)));
    }

    private String give(Course c, String content, String settings) throws Exception {
        return read(batch(UUID.randomUUID(), "\"start\":\"NOW\"", target(c, null, content, settings)).andExpect(status().isOk()).andExpect(jsonPath("$[0].code").isEmpty()), "$[0].homeworkId");
    }

    private String give(Course c) throws Exception { return give(c, content(null), settings(NO_DUE, 2, "WITH_RESULT")); }

    private ResultActions draft(Course c, String id, int revision, String essay, String choice, String... files) throws Exception {
        List<String> refs = new ArrayList<>();
        for (String f : files) refs.add("{\"fileId\":\"" + f + "\"}");
        return by(c, put(HW + "/" + id + "/draft"), "{\"revision\":%d,\"answers\":{\"%s\":\"%s\",\"%s\":\"%s\"},\"text\":\"\",\"files\":[%s]}".formatted(revision, q1, essay, q2, choice, String.join(",", refs)));
    }

    private ResultActions submit(Course c, String id, UUID client, int revision, int version) throws Exception {
        return by(c, post(HW + "/" + id + "/submissions"), "{\"clientId\":\"%s\",\"draftRevision\":%d,\"homeworkVersion\":%d}".formatted(client, revision, version));
    }

    /** Writes over whatever draft there is and hands it in. */
    private ResultActions handIn(Course c, String id, String essay, String choice) throws Exception {
        int revision = read(by(c, get(HW + "/" + id + "/draft"), null), "$.revision");
        int version = read(by(c, get(HW + "/" + id), null), "$.version");
        draft(c, id, revision, essay, choice).andExpect(status().isOk());
        return submit(c, id, UUID.randomUUID(), revision + 1, version);
    }

    private ResultActions seen(Course c, String id) throws Exception { return by(c, get(HW + "/" + id), null).andExpect(status().isOk()); }

    private ResultActions grade(String id, int no, String what, String json) throws Exception { return as(post(HW + "/" + id + "/submissions/" + no + "/" + what), json); }

    private ResultActions marks(String id, int no, int revision, String marks, String... files) throws Exception {
        List<String> refs = new ArrayList<>();
        for (String f : files) refs.add("{\"fileId\":\"" + f + "\"}");
        return as(put(HW + "/" + id + "/submissions/" + no + "/grade"), "{\"revision\":%d,\"marks\":%s,\"files\":[%s]}".formatted(revision, marks, String.join(",", refs)));
    }

    private String essay(String points) { return "{\"points\":{\"" + q1 + "\":" + points + "}}"; }

    private void run() { jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("HomeworkJobs")).forEach(DemoJob::runDue); }

    /** As if the homework had been given that much earlier. */
    private void later(String id, int hours) {
        jdbc.sql("""
                UPDATE homework SET due_at = due_at - :h * interval '1 hour', late_until = late_until - :h * interval '1 hour', opened_at = opened_at - :h * interval '1 hour',
                    due_set_at = due_set_at - :h * interval '1 hour', open_at = open_at - :h * interval '1 hour', next_at = next_at - :h * interval '1 hour' WHERE id = :id::uuid""")
                .param("h", hours).param("id", id).update();
        jdbc.sql("UPDATE redo_requests SET due_at = due_at - ? * interval '1 hour', set_at = set_at - ? * interval '1 hour' WHERE homework_id = ?::uuid").params(hours, hours, id).update();
    }

    private interface Step { Object run() throws Exception; }

    /** Both at once; what each answered. */
    private static List<Object> together(Step a, Step b) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> both = List.of(pool.submit(() -> { go.await(); return a.run(); }), pool.submit(() -> { go.await(); return b.run(); }));
            go.countDown();
            return List.of(both.get(0).get(), both.get(1).get());
        }
    }

    private static int code(ResultActions r) { return r.andReturn().getResponse().getStatus(); }

    // ---- Giving (5.4) ----

    @Test
    void one_template_two_classes() throws Exception {
        String file = file(tutor, "TUTOR");
        String template = read(as(post(CW + "/library/items"), "{\"id\":\"%s\",\"kind\":\"HOMEWORK\",\"title\":\"Mẫu\",\"content\":%s}".formatted(UUID.randomUUID(), content(file)))
                .andExpect(status().isCreated()), "$.id");
        as(get(CW + "/library/items/" + template + "/files"), null).andExpect(jsonPath("$[0].id").value(file)).andExpect(jsonPath("$[0].name").isNotEmpty());
        call(get(CW + "/library/items/" + template + "/files"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
        Course a = course(tutor);
        Course b = course(tutor);
        period(b, "HET_KY_CON_NGHIA_VU");
        UUID batch = UUID.randomUUID();
        String start = "\"sourceItemId\":\"" + template + "\",\"start\":\"NOW\"";
        String[] both = {target(a, null, content(file), settings(fixed(at(24), ""), 1, "WITH_RESULT")), target(b, null, content(file), settings(fixed(at(48), ""), 1, "WITH_RESULT"))};
        ResultActions first = batch(batch, start, both).andExpect(jsonPath("$[0].homeworkId").isNotEmpty()).andExpect(jsonPath("$[1].code").value("CLASS_OVER"));
        String inA = read(first, "$[0].homeworkId");
        period(b, "CONFIRMED");
        String inB = read(batch(batch, start, both).andExpect(jsonPath("$[0].homeworkId").value(inA)), "$[1].homeworkId");
        assertEquals(1, notices(a.learner(), "HOMEWORK_ASSIGNED"));
        as(get(HW), null).andExpect(jsonPath("$.length()").value(2));
        ResultActions list = by(a, get(HW), null).andExpect(jsonPath("$.length()").value(1));
        for (ResultActions r : List.of(list, seen(a, inA))) {
            assertFalse(body(r).contains(inB));
            assertFalse(body(r).contains(batch.toString()));
            assertFalse(body(r).contains(b.plan().toString()));
        }
        by(a, get(HW + "/" + inB), null).andExpect(status().isNotFound());
        call(get(HW + "/" + inA), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
        // The template goes, the homework keeps what it got.
        as(get(CW + "/library/items/" + template + "/uses"), null).andExpect(jsonPath("$.homework").value(2));
        as(delete(CW + "/library/items/" + template), null);
        as(post(CW + "/library/items/" + template + "/purge"), null).andExpect(status().isNoContent());
        as(get(HW + "/" + inA), null).andExpect(jsonPath("$.files.solution[0].purged").value(false));
        as(get(CW + "/files/" + file), null).andExpect(status().isOk());
    }

    @Test
    void the_learner_never_gets_the_solution_early() throws Exception {
        Course c = course(tutor);
        String file = file(tutor, "TUTOR");
        String withResult = give(c, content(file), settings(NO_DUE, 1, "WITH_RESULT"));
        String afterDue = give(c, content(file), settings(fixed(at(5), ""), 1, "AFTER_DUE"));
        String manual = give(c, content(file), settings(NO_DUE, 1, "MANUAL"));
        for (String id : List.of(withResult, afterDue, manual)) assertFalse(body(seen(c, id)).contains("SECRET"));
        by(c, get(CW + "/files/" + file), null).andExpect(status().isNotFound());
        by(c, get(CW + "/files/" + file + "/download"), null).andExpect(status().isNotFound());

        for (String id : List.of(withResult, manual)) {
            assertFalse(body(handIn(c, id, "Bài", "B").andExpect(status().isCreated())).contains("SECRET"));
            grade(id, 1, "grading", null).andExpect(status().isOk());
            marks(id, 1, 0, essay("5")).andExpect(status().isOk());
            assertFalse(body(by(c, get(HW + "/" + id + "/submissions/1"), null)).contains("SECRET"));
            grade(id, 1, "return", "{\"revision\":1}").andExpect(status().isOk());
        }
        by(c, get(HW + "/" + withResult + "/submissions/1"), null).andExpect(jsonPath("$.content.questions[1].correct").value("B")).andExpect(jsonPath("$.right['" + q2 + "']").value(true));
        by(c, get(CW + "/files/" + file), null).andExpect(status().isOk());
        assertFalse(body(by(c, get(HW + "/" + manual + "/submissions/1"), null)).contains("SECRET"));
        as(post(HW + "/" + manual + "/solution"), null).andExpect(status().isOk());
        assertTrue(body(seen(c, manual)).contains("SECRET"));
        as(post(HW + "/" + afterDue + "/solution"), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STILL_OPEN"));
        later(afterDue, 6);
        assertFalse(body(seen(c, afterDue)).contains("SECRET"));
        run();
        assertTrue(body(seen(c, afterDue)).contains("SECRET"));
        // From here on nothing can be handed in any more, whatever the tutor does.
        as(post(HW + "/" + afterDue + "/extend"), fixed(at(9), "")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOLUTION_OPEN"));
    }

    private OffsetDateTime due(String id) { return jdbc.sql("SELECT due_at FROM homework WHERE id = ?::uuid").param(id).query(OffsetDateTime.class).single(); }

    private OffsetDateTime startOf(Course c, UUID session) { return view(c).sessions().stream().filter(s -> s.id().equals(session)).findFirst().orElseThrow().startAt(); }

    @Test
    void a_moved_lesson_moves_the_due_date_and_the_reminder() throws Exception {
        Course c = course(tutor);
        UUID own = lesson(c, 2);
        UUID next = lesson(c, 30);
        lesson(c, 90);
        String id = read(batch(UUID.randomUUID(), "\"start\":\"NOW\"", target(c, own, content(null), settings("{\"mode\":\"NEXT_SESSION\"}", 1, "WITH_RESULT"))), "$[0].homeworkId");
        assertTrue(due(id).isEqual(startOf(c, next)));
        lesson(c, next, "SCHEDULED", at(60));
        told(c);
        assertTrue(due(id).isEqual(startOf(c, next)));
        assertEquals(1, notices(c.learner(), "HOMEWORK_CHANGED"));
        // Starting and teaching it change nothing.
        lesson(c, next, "IN_PROGRESS", startOf(c, next));
        told(c);
        lesson(c, next, "COMPLETED_PENDING_CONFIRM", startOf(c, next));
        told(c);
        assertTrue(due(id).isEqual(startOf(c, next)));
        lesson(c, next, "MAKEUP_PENDING", startOf(c, next));
        told(c);
        seen(c, id).andExpect(jsonPath("$.homework.dueWaiting").value(true)).andExpect(jsonPath("$.homework.right").value("NORMAL"));
        later(id, 100);
        run();
        assertEquals(0, notices(c.learner(), "HOMEWORK_OVERDUE"));
        lesson(c, next, "SCHEDULED", at(40));
        told(c);
        assertTrue(due(id).isEqual(startOf(c, next)));
        lesson(c, next, "CANCELLED", startOf(c, next));
        told(c);
        as(get(HW + "/" + id), null).andExpect(jsonPath("$.homework.status").value("OPEN")).andExpect(jsonPath("$.homework.dueMode").value("FIXED"));
        assertEquals(1, notices(tutor, "HOMEWORK_NEEDS_TUTOR"));
        // Its own lesson goes: the homework stays, and the tutor is told when they look.
        lesson(c, own, "CANCELLED", startOf(c, own));
        told(c);
        as(get(HW + "/" + id), null).andExpect(jsonPath("$.sessionStopped").value(true));
        handIn(c, id, "Bài", "A").andExpect(status().isCreated());
    }

    @Test
    void without_a_next_lesson_another_deadline_is_asked_for() throws Exception {
        Course c = course(tutor);
        lesson(c, null, "CONFIRMED", at(-30));
        batch(UUID.randomUUID(), "\"start\":\"NOW\"", target(c, null, content(null), settings("{\"mode\":\"NEXT_SESSION\"}", 1, "WITH_RESULT"))).andExpect(jsonPath("$[0].code").value("NO_NEXT_SESSION"));
    }

    @Test
    void a_scheduled_homework_of_an_ended_period_is_not_opened() throws Exception {
        Course c = course(tutor);
        Course d = course(tutor);
        String start = "\"start\":\"AT\",\"openAt\":\"" + at(3) + "\"";
        String lost = read(batch(UUID.randomUUID(), start, target(c, null, content(null), settings(NO_DUE, 1, "WITH_RESULT"))), "$[0].homeworkId");
        String fine = read(batch(UUID.randomUUID(), start, target(d, null, content(null), settings(fixed(at(5), ""), 1, "WITH_RESULT"))), "$[0].homeworkId");
        by(d, get(HW), null).andExpect(jsonPath("$.length()").value(0));
        by(d, get(HW + "/" + fine), null).andExpect(status().isNotFound());
        run();
        by(d, get(HW), null).andExpect(jsonPath("$.length()").value(0));
        period(c, "HOAN_TAT_NGHIA_VU"); // without an event
        isDown(d);
        later(lost, 4);
        later(fine, 4);
        run();
        as(get(HW + "/" + lost), null).andExpect(jsonPath("$.homework.status").value("DRAFT"));
        assertEquals(1, notices(tutor, "HOMEWORK_NEEDS_TUTOR"));
        as(get(HW + "/" + fine), null).andExpect(jsonPath("$.homework.status").value("SCHEDULED"));
        period(d, "CONFIRMED"); // booking is back
        run();
        seen(d, fine).andExpect(jsonPath("$.homework.status").value("OPEN"));
        assertEquals(1, notices(d.learner(), "HOMEWORK_ASSIGNED"));
        assertEquals(0, notices(c.learner(), "HOMEWORK_ASSIGNED"));
        as(post(HW + "/" + lost + "/open"), "{}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_OVER"));
        as(post(HW + "/" + lost + "/cancel"), null).andExpect(status().isNoContent());
        as(get(HW + "/" + lost), null).andExpect(status().isNotFound());
    }

    @Test
    void reminders_come_once_for_each_deadline() throws Exception {
        Course c = course(tutor);
        String id = give(c, content(null), settings(fixed(at(30), ""), 1, "WITH_RESULT"));
        run();
        assertEquals(0, notices(c.learner(), "HOMEWORK_DUE_SOON"));
        later(id, 7);
        run();
        run();
        assertEquals(1, notices(c.learner(), "HOMEWORK_DUE_SOON"));
        later(id, 22);
        run();
        assertEquals(2, notices(c.learner(), "HOMEWORK_DUE_SOON"));
        later(id, 2);
        run();
        run();
        assertEquals(1, notices(c.learner(), "HOMEWORK_OVERDUE"));
        // A new deadline is reminded of anew, the old one not any more.
        as(post(HW + "/" + id + "/extend"), fixed(at(10), "")).andExpect(status().isOk());
        later(id, 9);
        run();
        assertEquals(3, notices(c.learner(), "HOMEWORK_DUE_SOON"));
        handIn(c, id, "Bài", "B").andExpect(status().isCreated());
        later(id, 9);
        run();
        assertEquals(1, notices(c.learner(), "HOMEWORK_OVERDUE"));
    }

    @Test
    void one_jump_over_many_deadlines_and_reminders_turned_off() throws Exception {
        Course c = course(tutor);
        String all = give(c, content(null), settings(fixed(at(30), ""), 1, "WITH_RESULT"));
        later(all, 40);
        run();
        assertEquals(0, notices(c.learner(), "HOMEWORK_DUE_SOON"));
        assertEquals(1, notices(c.learner(), "HOMEWORK_OVERDUE"));
        Course d = course(tutor);
        String off = give(d, content(null), settings(fixed(at(30), ""), 1, "WITH_RESULT").replace("{\"due\"", "{\"remind\":false,\"due\""));
        later(off, 10);
        run();
        assertEquals(0, notices(d.learner(), "HOMEWORK_DUE_SOON"));
        later(off, 30);
        run();
        assertEquals(1, notices(d.learner(), "HOMEWORK_OVERDUE"));
        Course e = course(tutor);
        String never = give(e);
        later(never, 5000);
        run();
        assertEquals(0, notices(e.learner(), "HOMEWORK_OVERDUE"));
        seen(e, never).andExpect(jsonPath("$.homework.right").value("NORMAL"));
    }

    @Test
    void a_late_event_sends_no_wrong_reminder_and_refuses_nobody() throws Exception {
        Course c = course(tutor);
        UUID next = lesson(c, 30);
        String id = give(c, content(null), settings("{\"mode\":\"NEXT_SESSION\"}", 1, "AFTER_DUE"));
        later(id, 31);
        // As if the copy here still had the time from before: booking already moved it.
        jdbc.sql("UPDATE class_sessions SET start_at = start_at - interval '31 hours' WHERE session_id = ?").param(next).update();
        lesson(c, next, "SCHEDULED", at(50));
        isDown(c);
        run();
        draft(c, id, 0, "Bài", "B").andExpect(status().isOk());
        submit(c, id, UUID.randomUUID(), 1, 1).andExpect(status().isServiceUnavailable());
        by(c, get(HW + "/" + id + "/draft"), null).andExpect(jsonPath("$.revision").value(1));
        period(c, "CONFIRMED");
        submit(c, id, UUID.randomUUID(), 1, 1).andExpect(status().isCreated()).andExpect(jsonPath("$.late").value(false));
        run();
        assertEquals(0, notices(c.learner(), "HOMEWORK_OVERDUE"));
    }

    @Test
    void a_lesson_moved_without_word_neither_locks_the_page_nor_shows_the_solution() throws Exception {
        Course c = course(tutor);
        UUID next = lesson(c, 30);
        String id = give(c, content(null), settings("{\"mode\":\"NEXT_SESSION\"}", 1, "MANUAL"));
        later(id, 31);
        jdbc.sql("UPDATE class_sessions SET start_at = start_at - interval '31 hours' WHERE session_id = ?").param(next).update();
        isDown(c);
        seen(c, id).andExpect(jsonPath("$.homework.right").value("NONE"));
        as(post(HW + "/" + id + "/solution"), null).andExpect(status().isServiceUnavailable());
        lesson(c, next, "SCHEDULED", at(50));
        as(post(HW + "/" + id + "/solution"), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STILL_OPEN"));
        jdbc.sql("UPDATE homework SET due_at = now() - interval '1 hour' WHERE id = ?::uuid").param(id).update();
        seen(c, id).andExpect(jsonPath("$.homework.right").value("NORMAL"));
    }

    @Test
    void corrections_that_never_came_end_when_the_solution_opens() throws Exception {
        Course c = course(tutor);
        String id = give(c, content(null), settings(fixed(at(5), ""), 1, "AFTER_DUE"));
        handIn(c, id, "Một", "B").andExpect(status().isCreated());
        grade(id, 1, "grading", null).andExpect(status().isOk());
        grade(id, 1, "redo", "{\"dueAt\":\"" + at(8) + "\",\"comment\":\"Sửa\"}").andExpect(status().isOk());
        later(id, 6);
        run();
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("REDO")).andExpect(jsonPath("$.solutionShown").value(false));
        later(id, 3);
        run();
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("GRADING")).andExpect(jsonPath("$.solutionShown").value(true)).andExpect(jsonPath("$.homework.right").value("NONE"));
        assertEquals(1, notices(tutor, "HOMEWORK_NEEDS_TUTOR"));
        marks(id, 1, 0, essay("5")).andExpect(status().isOk());
        grade(id, 1, "return", "{\"revision\":1}").andExpect(status().isOk());
        as(post(HW + "/" + id + "/close"), null).andExpect(status().isOk());
        as(post(HW + "/" + id + "/archive"), null).andExpect(status().isOk());
    }

    @Test
    void closing_reopening_and_cancelling() throws Exception {
        Course c = course(tutor);
        String id = give(c);
        draft(c, id, 0, "Dở", "").andExpect(status().isOk());
        as(get(HW + "/" + id), null).andExpect(jsonPath("$.progress").value("IN_PROGRESS"));
        as(post(HW + "/" + id + "/close"), null).andExpect(status().isOk());
        submit(c, id, UUID.randomUUID(), 1, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOMEWORK_CLOSED"));
        by(c, get(HW + "/" + id + "/draft"), null).andExpect(jsonPath("$.answers['" + q1 + "']").value("Dở"));
        as(post(HW + "/" + id + "/reopen"), "{\"due\":" + fixed(at(5), "") + "}").andExpect(status().isOk()).andExpect(jsonPath("$.homework.dueMode").value("FIXED"));
        submit(c, id, UUID.randomUUID(), 1, 1).andExpect(status().isCreated());
        as(post(HW + "/" + id + "/archive"), null).andExpect(status().isConflict());
        as(post(HW + "/" + id + "/cancel"), null).andExpect(status().isNoContent());
        as(post(HW + "/" + id + "/cancel"), null).andExpect(status().isNoContent());
        assertEquals(1, notices(c.learner(), "HOMEWORK_CANCELLED"));
        by(c, get(HW + "/" + id + "/submissions/1"), null).andExpect(status().isOk()).andExpect(jsonPath("$.answers['" + q1 + "']").value("Dở"));
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("CANCELLED"));
        later(id, 6);
        run();
        assertEquals(0, notices(c.learner(), "HOMEWORK_OVERDUE"));
    }

    @Test
    void editing_correcting_and_replacing() throws Exception {
        Course c = course(tutor);
        String id = give(c);
        draft(c, id, 0, "Đang làm", "A").andExpect(status().isOk());
        String edit = "{\"version\":%d,\"title\":\"Bài sửa\",\"content\":%s,\"settings\":%s}";
        String changed = content(null).replace("Chứng minh", "Chứng minh lại");
        as(patch(HW + "/" + id), edit.formatted(1, changed, settings(NO_DUE, 2, "WITH_RESULT"))).andExpect(status().isOk()).andExpect(jsonPath("$.homework.version").value(2));
        as(patch(HW + "/" + id), edit.formatted(1, changed, settings(NO_DUE, 2, "WITH_RESULT"))).andExpect(status().isConflict());
        assertEquals(1, notices(c.learner(), "HOMEWORK_CHANGED"));
        submit(c, id, UUID.randomUUID(), 1, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOMEWORK_CHANGED"));
        by(c, get(HW + "/" + id + "/draft"), null).andExpect(jsonPath("$.answers['" + q1 + "']").value("Đang làm"));
        submit(c, id, UUID.randomUUID(), 1, 2).andExpect(status().isCreated());
        as(patch(HW + "/" + id), edit.formatted(2, content(null), settings(NO_DUE, 2, "WITH_RESULT"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HAS_SUBMISSIONS"));
        as(post(HW + "/" + id + "/correct"), "{\"note\":\"Câu 1 cho x > 0\"}").andExpect(status().isOk()).andExpect(jsonPath("$.notes[0].note").value("Câu 1 cho x > 0"));
        by(c, get(HW + "/" + id + "/submissions/1"), null).andExpect(jsonPath("$.content.questions[0].content").value("Chứng minh lại")).andExpect(jsonPath("$.versionNo").value(2));
        String replace = "{\"batchId\":\"%s\",\"start\":\"NOW\",\"targets\":[%s]}".formatted(UUID.randomUUID(), target(c, null, content(null), settings(NO_DUE, 1, "WITH_RESULT")));
        String made = read(as(post(HW + "/" + id + "/replace"), replace).andExpect(status().isOk()).andExpect(jsonPath("$.homework.replacesId").value(id)), "$.homework.id");
        as(post(HW + "/" + id + "/replace"), replace).andExpect(status().isOk()).andExpect(jsonPath("$.homework.id").value(made));
        as(post(HW + "/" + id + "/replace"), replace.replaceFirst("\"batchId\":\"[^\"]+\"", "\"batchId\":\"" + UUID.randomUUID() + "\"")).andExpect(status().isConflict());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM homework WHERE replaces_id = ?::uuid").param(id).query(Integer.class).single());
        seen(c, id).andExpect(jsonPath("$.homework.status").value("CANCELLED"));
        as(post(HW + "/" + made + "/template"), "{\"id\":\"%s\",\"title\":\"Từ bài đã giao\"}".formatted(UUID.randomUUID())).andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("HOMEWORK"));
    }

    @Test
    void only_what_is_the_tutors_goes_into_homework() throws Exception {
        bank("HW01", 2);
        UUID shared = jdbc.sql("SELECT id FROM questions WHERE subject_code = 'HW01' AND status = 'APPROVED' LIMIT 1").query(UUID.class).single();
        UUID other = jdbc.sql("SELECT id FROM questions WHERE subject_code = 'HW01' AND id <> ? LIMIT 1").param(shared).query(UUID.class).single();
        jdbc.sql("UPDATE questions SET owner_tutor_id = ? WHERE id = ?").params(UUID.randomUUID(), other).update();
        Course c = course(tutor, "HW01");
        String fromBank = "{\"mode\":\"TEXT\",\"grading\":\"OVERALL\",\"maxPoints\":10,\"questions\":[{\"id\":\"%s\",\"type\":\"MULTIPLE_CHOICE\",\"content\":\"giả\",\"bankId\":\"%s\"}]}";
        String id = give(c, fromBank.formatted(q1, shared), settings(NO_DUE, 1, "WITH_RESULT"));
        seen(c, id).andExpect(jsonPath("$.content.questions[0].options.length()").value(4)).andExpect(jsonPath("$.content.questions[0].content").value(org.hamcrest.Matchers.startsWith("Câu ")));
        batch(UUID.randomUUID(), "\"start\":\"NOW\"", target(c, null, fromBank.formatted(q1, other), settings(NO_DUE, 1, "WITH_RESULT"))).andExpect(jsonPath("$[0].code").value("QUESTION_NOT_USABLE"));
        // A file the learner handed in can be read by the tutor, not given to another class.
        String theirs = file(c.learner(), "LEARNER");
        String task = give(c, plain("FILE", "OVERALL"), settings(NO_DUE, 1, "WITH_RESULT"));
        draft(c, task, 0, "", "", theirs).andExpect(status().isOk());
        as(get(CW + "/files/" + theirs), null).andExpect(status().isNotFound());
        submit(c, task, UUID.randomUUID(), 1, 1).andExpect(status().isCreated());
        as(get(CW + "/files/" + theirs), null).andExpect(status().isOk());
        String stolen = "{\"instructions\":\"x\",\"mode\":\"TEXT\",\"grading\":\"COMMENT\",\"files\":[{\"fileId\":\"" + theirs + "\"}]}";
        batch(UUID.randomUUID(), "\"start\":\"NOW\"", target(course(tutor), null, stolen, settings(NO_DUE, 1, "WITH_RESULT"))).andExpect(jsonPath("$[0].homeworkId").isEmpty());
    }

    // ---- Handing in (5.5) ----

    @Test
    void what_the_page_no_longer_asks_for_is_not_handed_in_unseen() throws Exception {
        Course c = course(tutor);
        String id = give(c, plain("BOTH", "OVERALL"), settings(NO_DUE, 1, "WITH_RESULT"));
        String file = file(c.learner(), "LEARNER");
        String draft = "{\"revision\":%d,\"answers\":{},\"text\":\"%s\",\"files\":[%s]}";
        String ref = "{\"fileId\":\"" + file + "\"}";
        by(c, put(HW + "/" + id + "/draft"), draft.formatted(0, "Một", ref)).andExpect(status().isOk());
        String edit = "{\"version\":%d,\"title\":\"Bài\",\"content\":%s,\"settings\":%s}";
        as(patch(HW + "/" + id), edit.formatted(1, plain("TEXT", "OVERALL"), settings(NO_DUE, 1, "WITH_RESULT"))).andExpect(status().isOk());
        by(c, put(HW + "/" + id + "/draft"), draft.formatted(1, "Một hai", ref)).andExpect(status().isOk()); // writing goes on
        by(c, put(HW + "/" + id + "/draft"), draft.formatted(2, "Một hai", "{\"fileId\":\"" + file(c.learner(), "LEARNER") + "\"}")).andExpect(jsonPath("$.code").value("NO_FILES"));
        submit(c, id, UUID.randomUUID(), 2, 2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_MISFIT"));
        as(get(CW + "/files/" + file), null).andExpect(status().isNotFound());
        as(patch(HW + "/" + id), edit.formatted(2, plain("FILE", "OVERALL"), settings(NO_DUE, 1, "WITH_RESULT"))).andExpect(status().isOk());
        submit(c, id, UUID.randomUUID(), 2, 3).andExpect(jsonPath("$.code").value("DRAFT_MISFIT"));
        by(c, put(HW + "/" + id + "/draft"), draft.formatted(2, "", ref)).andExpect(status().isOk());
        submit(c, id, UUID.randomUUID(), 3, 3).andExpect(status().isCreated());
    }

    @Test
    void submitting_twice_at_once_is_one_submission() throws Exception {
        Course c = course(tutor);
        String id = give(c, content(null), settings(NO_DUE, 1, "WITH_RESULT"));
        draft(c, id, 0, "Bài", "B").andExpect(status().isOk());
        UUID same = UUID.randomUUID();
        List<Object> codes = together(() -> code(submit(c, id, same, 1, 1)), () -> code(submit(c, id, same, 1, 1)));
        assertEquals(List.of(201, 201), codes);
        seen(c, id).andExpect(jsonPath("$.submissions.length()").value(1)).andExpect(jsonPath("$.attemptsLeft").value(0));
        String other = give(c, content(null), settings(NO_DUE, 1, "WITH_RESULT"));
        draft(c, other, 0, "Bài", "B").andExpect(status().isOk());
        codes = together(() -> code(submit(c, other, UUID.randomUUID(), 1, 1)), () -> code(submit(c, other, UUID.randomUUID(), 1, 1)));
        assertEquals(List.of(201, 409), codes.stream().sorted().toList());
        assertEquals(1, notices(tutor, "HOMEWORK_SUBMITTED") - 1);
    }

    @Test
    void handing_in_against_everything_else() throws Exception {
        for (int round = 0; round < 3; round++) {
            Course c = course(tutor);
            String id = give(c);
            draft(c, id, 0, "Một", "B").andExpect(status().isOk());
            List<Object> r = together(() -> code(submit(c, id, UUID.randomUUID(), 1, 1)), () -> code(draft(c, id, 1, "Hai", "A")));
            if (r.get(0).equals(201)) by(c, get(HW + "/" + id + "/submissions/1"), null).andExpect(jsonPath("$.answers['" + q1 + "']").value("Một"));
            assertTrue(r.contains(409) && (r.contains(200) || r.contains(201)), r.toString());
            String edited = give(c);
            draft(c, edited, 0, "Một", "B").andExpect(status().isOk());
            String edit = "{\"version\":1,\"title\":\"x\",\"content\":%s,\"settings\":%s}".formatted(content(null), settings(NO_DUE, 2, "WITH_RESULT"));
            r = together(() -> code(submit(c, edited, UUID.randomUUID(), 1, 1)), () -> code(as(patch(HW + "/" + edited), edit)));
            assertTrue(r.contains(409) && (r.contains(200) || r.contains(201)), r.toString());
            for (String how : List.of("close", "cancel")) {
                String ended = give(c);
                draft(c, ended, 0, "Một", "B").andExpect(status().isOk());
                r = together(() -> code(submit(c, ended, UUID.randomUUID(), 1, 1)), () -> code(as(post(HW + "/" + ended + "/" + how), null)));
                int kept = read(seen(c, ended), "$.submissions.length()");
                assertEquals(r.get(0).equals(201) ? 1 : 0, kept);
            }
        }
    }

    @Test
    void a_multiple_choice_homework_with_attempts_left_shows_only_the_score() throws Exception {
        Course c = course(tutor);
        String id = give(c, choices(), settings(NO_DUE, 2, "WITH_RESULT"));
        ResultActions first = handIn(c, id, "", "A").andExpect(status().isCreated()).andExpect(jsonPath("$.state").value("RETURNED")).andExpect(jsonPath("$.results[0].score").value(0));
        for (String hidden : List.of("SECRET", "\"correct\":\"B\"")) assertFalse(body(first).contains(hidden));
        first.andExpect(jsonPath("$.right").isEmpty()).andExpect(jsonPath("$.results[0].marks.points").isEmpty());
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("GRADED"));
        handIn(c, id, "", "B").andExpect(jsonPath("$.results[0].score").value(10.0)).andExpect(jsonPath("$.content.questions[0].correct").value("B"));
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("DONE")).andExpect(jsonPath("$.homework.score").value(10.0));
        submit(c, id, UUID.randomUUID(), 4, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOLUTION_OPEN"));
        String confirm = give(c, plain("CONFIRM", "COMMENT"), settings(NO_DUE, 5, "WITH_RESULT"));
        submit(c, confirm, UUID.randomUUID(), 0, 1).andExpect(status().isCreated());
        seen(c, confirm).andExpect(jsonPath("$.homework.progress").value("DONE"));
    }

    @Test
    void before_and_after_the_deadline() throws Exception {
        Course c = course(tutor);
        String refuse = give(c, content(null), settings(fixed(at(1), ""), 1, "MANUAL"));
        String accept = give(c, content(null), settings(fixed(at(1), ",\"late\":\"ACCEPT\",\"lateUntil\":\"" + at(4) + "\""), 2, "MANUAL"));
        handIn(c, accept, "Sớm", "B").andExpect(jsonPath("$.late").value(false));
        later(refuse, 2);
        later(accept, 2);
        handIn(c, refuse, "Muộn", "B").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_LATE"));
        by(c, get(HW + "/" + refuse + "/draft"), null).andExpect(jsonPath("$.answers['" + q1 + "']").value("Muộn"));
        handIn(c, accept, "Muộn", "B").andExpect(status().isCreated()).andExpect(jsonPath("$.late").value(true));
        by(c, get(HW + "/" + accept + "/submissions/1"), null).andExpect(jsonPath("$.state").value("REPLACED"));
        // After the period, what was given can still be handed in, and given more time.
        period(c, "HOAN_TAT_NGHIA_VU");
        told(c);
        as(post(HW + "/" + refuse + "/extend"), fixed(at(5), "")).andExpect(status().isOk());
        handIn(c, refuse, "Muộn", "B").andExpect(status().isCreated()).andExpect(jsonPath("$.late").value(false));
        batch(UUID.randomUUID(), "\"start\":\"NOW\"", target(c, null, content(null), settings(NO_DUE, 1, "MANUAL"))).andExpect(jsonPath("$[0].code").value("CLASS_OVER"));
    }

    @Test
    void a_draft_is_the_learners_alone() throws Exception {
        Course c = course(tutor);
        String id = give(c);
        String mine = file(c.learner(), "LEARNER");
        draft(c, id, 0, "Bí mật", "B", mine).andExpect(status().isOk()).andExpect(jsonPath("$.files.length()").value(1));
        assertFalse(body(as(get(HW + "/" + id), null)).contains("Bí mật"));
        as(get(HW + "/" + id + "/draft"), null).andExpect(status().isForbidden());
        as(get(CW + "/files/" + mine), null).andExpect(status().isNotFound());
        call(get(HW + "/" + id + "/draft"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        draft(c, id, 0, "Bí mật", "B", mine).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)); // the answer got lost
        draft(c, id, 0, "Khác", "B", mine).andExpect(status().isConflict()).andExpect(jsonPath("$.details.answers['" + q1 + "']").value("Bí mật"));
        draft(c, id, 1, "x", "B", file(UUID.randomUUID(), "LEARNER")).andExpect(status().isNotFound());
        draft(c, id, 1, "x".repeat(20_001), "B").andExpect(status().isBadRequest());
    }

    // ---- Marking (5.6) ----

    @Test
    void the_whole_round() throws Exception {
        Course c = course(tutor);
        String id = give(c);
        handIn(c, id, "Lần một", "B").andExpect(status().isCreated());
        as(get(CW + "/grading"), null).andExpect(jsonPath("$.total").value(1));
        grade(id, 1, "grading", null).andExpect(status().isOk()).andExpect(jsonPath("$.submission.autoMarks.right['" + q2 + "']").value(true));
        submit(c, id, UUID.randomUUID(), 2, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BEING_GRADED"));
        grade(id, 1, "return", "{\"revision\":0}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_GRADED"));
        marks(id, 1, 0, "{\"points\":{\"%s\":6.5},\"comment\":\"NHAP\"}".formatted(q1)).andExpect(status().isOk()).andExpect(jsonPath("$.draft.revision").value(1));
        marks(id, 1, 0, essay("1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRADE_CHANGED"));
        marks(id, 1, 1, essay("7.5")).andExpect(status().isBadRequest());
        ResultActions during = by(c, get(HW + "/" + id + "/submissions/1"), null).andExpect(jsonPath("$.state").value("GRADING")).andExpect(jsonPath("$.results.length()").value(0));
        assertFalse(body(during).contains("NHAP"));
        String points = "\":6.5"; // as a number in JSON: a bare 6.5 is also in the time 04:11:06.5
        assertTrue(body(as(get(HW + "/" + id + "/submissions/1"), null)).contains(points));
        assertFalse(body(during).contains(points));
        grade(id, 1, "redo", "{\"dueAt\":\"%s\",\"questionIds\":[\"%s\"],\"notes\":{\"%s\":\"Viết rõ hơn\"}}".formatted(at(48), q1, q1)).andExpect(status().isOk());
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("REDO")).andExpect(jsonPath("$.redo.notes['" + q1 + "']").value("Viết rõ hơn")).andExpect(jsonPath("$.homework.right").value("REDO"));
        handIn(c, id, "Lần hai", "B").andExpect(status().isCreated()).andExpect(jsonPath("$.no").value(2));
        seen(c, id).andExpect(jsonPath("$.attemptsLeft").value(1));
        as(get(CW + "/grading?state=RESUBMITTED"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].correction").value(true));
        String chalk = file(tutor, "TUTOR");
        grade(id, 2, "grading", null).andExpect(status().isOk());
        marks(id, 2, 0, essay("7"), chalk).andExpect(status().isOk());
        by(c, get(CW + "/files/" + chalk), null).andExpect(status().isNotFound());
        grade(id, 2, "return", "{\"revision\":1}").andExpect(status().isOk()).andExpect(jsonPath("$.results[0].score").value(10.0)).andExpect(jsonPath("$.draft").isEmpty());
        by(c, get(CW + "/files/" + chalk), null).andExpect(status().isOk());
        seen(c, id).andExpect(jsonPath("$.homework.score").value(10.0));
        String fix = "{\"resultNo\":%d,\"marks\":%s,\"files\":[],\"reason\":\"%s\"}";
        grade(id, 2, "regrade", fix.formatted(1, essay("5.25"), "x")).andExpect(status().isBadRequest());
        grade(id, 2, "regrade", fix.formatted(1, essay("5.25"), "Cộng nhầm câu 1")).andExpect(status().isOk()).andExpect(jsonPath("$.results.length()").value(2));
        grade(id, 2, "regrade", fix.formatted(1, essay("1"), "Cộng nhầm câu 1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESULT_CHANGED"));
        by(c, get(HW + "/" + id + "/submissions/2"), null).andExpect(jsonPath("$.results[0].score").value(10.0)).andExpect(jsonPath("$.results[1].score").value(8.25))
                .andExpect(jsonPath("$.results[1].reason").value("Cộng nhầm câu 1")).andExpect(jsonPath("$.results[0].files.length()").value(1));
        assertEquals(2, notices(c.learner(), "HOMEWORK_RETURNED"));
        assertEquals(1, notices(c.learner(), "HOMEWORK_REDO"));
    }

    @Test
    void two_rounds_of_corrections_after_everything_else_is_over() throws Exception {
        Course c = course(tutor);
        String id = give(c, plain("TEXT", "OVERALL"), settings(fixed(at(5), ""), 1, "WITH_RESULT"));
        by(c, put(HW + "/" + id + "/draft"), "{\"revision\":0,\"answers\":{},\"text\":\"Một\",\"files\":[]}").andExpect(status().isOk());
        submit(c, id, UUID.randomUUID(), 1, 1).andExpect(status().isCreated());
        as(post(HW + "/" + id + "/close"), null).andExpect(status().isOk());
        period(c, "HOAN_TAT_NGHIA_VU");
        told(c);
        for (int no = 1; no <= 2; no++) {
            grade(id, no, "grading", null).andExpect(status().isOk());
            grade(id, no, "redo", "{\"dueAt\":\"" + at(30) + "\",\"comment\":\"Sửa\"}").andExpect(status().isOk());
            int revision = no + 1;
            List<Object> codes = together(() -> code(submit(c, id, UUID.randomUUID(), revision, 1)), () -> code(submit(c, id, UUID.randomUUID(), revision, 1)));
            assertEquals(List.of(201, 409), codes.stream().sorted().toList());
        }
        grade(id, 3, "grading", null).andExpect(status().isOk());
        grade(id, 3, "redo", "{\"dueAt\":\"" + at(30) + "\",\"comment\":\"Sửa\"}").andExpect(status().isOk());
        later(id, 8);
        run();
        assertEquals(1, notices(c.learner(), "HOMEWORK_DUE_SOON"));
        later(id, 23);
        run();
        assertEquals(1, notices(c.learner(), "HOMEWORK_OVERDUE"));
        submit(c, id, UUID.randomUUID(), 4, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_LATE"));
        as(patch(HW + "/" + id + "/submissions/3/redo"), "{\"dueAt\":\"" + at(3) + "\"}").andExpect(status().isOk());
        as(delete(HW + "/" + id + "/submissions/3/redo"), null).andExpect(status().isOk()).andExpect(jsonPath("$.submission.state").value("GRADING"));
        submit(c, id, UUID.randomUUID(), 4, 1).andExpect(status().isConflict());
        marks(id, 3, 0, "{\"total\":8}").andExpect(status().isOk());
        grade(id, 3, "return", "{\"revision\":1}").andExpect(status().isOk());
        seen(c, id).andExpect(jsonPath("$.homework.progress").value("DONE")).andExpect(jsonPath("$.solutionShown").value(true));
        grade(id, 3, "redo", "{\"comment\":\"Sửa\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOLUTION_OPEN"));
    }

    @Test
    void correcting_the_first_attempt_keeps_the_official_result() throws Exception {
        Course c = course(tutor);
        String id = give(c);
        for (int no = 1; no <= 2; no++) {
            handIn(c, id, "Bài " + no, "B").andExpect(status().isCreated());
            grade(id, no, "grading", null).andExpect(status().isOk());
            marks(id, no, 0, essay(no == 1 ? "2" : "6")).andExpect(status().isOk());
            grade(id, no, "return", "{\"revision\":1}").andExpect(status().isOk());
        }
        grade(id, 1, "regrade", "{\"resultNo\":1,\"marks\":%s,\"files\":[],\"reason\":\"Chấm sót một ý\"}".formatted(essay("7"))).andExpect(status().isOk());
        seen(c, id).andExpect(jsonPath("$.homework.score").value(9.0)).andExpect(jsonPath("$.submissions[1].score").value(10.0));
        as(get(HW), null).andExpect(jsonPath("$[0].score").value(9.0));
    }

    @Test
    void marking_against_handing_in_and_cancelling() throws Exception {
        for (int round = 0; round < 3; round++) {
            Course c = course(tutor);
            String id = give(c);
            handIn(c, id, "Một", "B").andExpect(status().isCreated());
            List<Object> r = together(() -> code(submit(c, id, UUID.randomUUID(), 2, 1)), () -> code(grade(id, 1, "grading", null)));
            assertTrue(r.contains(409) && (r.contains(200) || r.contains(201)), r.toString());
            String cancelled = give(c, plain("TEXT", "COMMENT"), settings(NO_DUE, 1, "MANUAL"));
            by(c, put(HW + "/" + cancelled + "/draft"), "{\"revision\":0,\"answers\":{},\"text\":\"Một\",\"files\":[]}").andExpect(status().isOk());
            submit(c, cancelled, UUID.randomUUID(), 1, 1).andExpect(status().isCreated());
            grade(cancelled, 1, "grading", null).andExpect(status().isOk());
            marks(cancelled, 1, 0, "{\"comment\":\"Tốt\"}").andExpect(status().isOk());
            r = together(() -> code(grade(cancelled, 1, "return", "{\"revision\":1}")), () -> code(as(post(HW + "/" + cancelled + "/cancel"), null)));
            assertEquals(204, r.get(1));
            int results = read(by(c, get(HW + "/" + cancelled + "/submissions/1"), null), "$.results.length()");
            assertEquals(r.get(0).equals(200) ? 1 : 0, results);
        }
    }

    @Test
    void the_queue_shows_what_waits() throws Exception {
        Course a = course(tutor);
        Course b = course(tutor);
        String inA = give(a);
        String inB = give(b, content(null), settings(fixed(at(1), ",\"late\":\"ACCEPT\""), 3, "MANUAL"));
        handIn(a, inA, "Một", "B").andExpect(status().isCreated());
        later(inB, 2);
        handIn(b, inB, "Một", "B").andExpect(status().isCreated());
        handIn(b, inB, "Hai", "B").andExpect(status().isCreated());
        String all = CW + "/grading";
        as(get(all), null).andExpect(jsonPath("$.total").value(2)); // the one that was replaced is not there
        as(get(all + "?state=NEW"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].homeworkId").value(inA));
        as(get(all + "?state=LATE"), null).andExpect(jsonPath("$.items[0].no").value(2));
        as(get(all + "?courseId=" + b.course()), null).andExpect(jsonPath("$.total").value(1));
        as(get(all + "?learnerId=" + a.learner()), null).andExpect(jsonPath("$.total").value(1));
        as(get(all + "?subject=VAN"), null).andExpect(jsonPath("$.total").value(0));
        as(get(all + "?homeworkId=" + inA), null).andExpect(jsonPath("$.total").value(1));
        as(get(all + "?attempt=2"), null).andExpect(jsonPath("$.total").value(1));
        as(get(all + "?submittedTo=2020-01-01"), null).andExpect(jsonPath("$.total").value(0));
        as(get(all + "?submittedFrom=2020-01-01&submittedTo=2100-01-01"), null).andExpect(jsonPath("$.total").value(2));
        grade(inA, 1, "grading", null).andExpect(status().isOk());
        as(get(all + "?state=GRADING"), null).andExpect(jsonPath("$.total").value(1));
        as(delete(HW + "/" + inA + "/submissions/1/grading"), null).andExpect(status().isOk()).andExpect(jsonPath("$.submission.state").value("SUBMITTED"));
        as(get(all + "?state=GRADING"), null).andExpect(jsonPath("$.total").value(0));
        call(get(all), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$.total").value(0));
        by(a, get(all), null).andExpect(status().isForbidden());
    }

    @Test
    void one_notice_until_the_messages_are_read() throws Exception {
        Course c = course(tutor);
        String id = give(c);
        String path = HW + "/" + id + "/comments";
        UUID client = UUID.randomUUID();
        for (int i = 0; i < 2; i++) by(c, post(path), "{\"clientId\":\"" + client + "\",\"body\":\"Câu 1 là gì ạ?\"}").andExpect(status().isNoContent());
        by(c, post(path), "{\"clientId\":\"" + UUID.randomUUID() + "\",\"body\":\"Em hỏi thêm\"}").andExpect(status().isNoContent());
        assertEquals(1, notices(tutor, "HOMEWORK_COMMENT"));
        as(get(HW), null).andExpect(jsonPath("$[0].unread").value(2));
        as(post(path + "/read"), null).andExpect(status().isNoContent());
        as(get(HW), null).andExpect(jsonPath("$[0].unread").value(0));
        by(c, post(path), "{\"clientId\":\"" + UUID.randomUUID() + "\",\"body\":\"Nữa ạ\"}").andExpect(status().isNoContent());
        assertEquals(2, notices(tutor, "HOMEWORK_COMMENT"));
        as(get(path), null).andExpect(jsonPath("$.length()").value(3));
        call(get(path), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
    }

    @Test
    void the_first_page_of_both_sides() throws Exception {
        Course c = course(tutor);
        String later = give(c, choices(), settings(fixed(at(48), ""), 1, "MANUAL"));
        String soon = give(c, content(null), settings(fixed(at(24), ""), 2, "MANUAL"));
        String never = give(c, content(null), settings(NO_DUE, 2, "MANUAL"));
        by(c, get(CW + "/overview"), null).andExpect(status().isOk()).andExpect(jsonPath("$.counts.assigned").value(3)).andExpect(jsonPath("$.counts.average.score").isEmpty())
                .andExpect(jsonPath("$.todo[0].id").value(soon)).andExpect(jsonPath("$.todo[1].id").value(later)).andExpect(jsonPath("$.todo[2].id").value(never));
        by(c, put(HW + "/" + later + "/draft"), "{\"revision\":0,\"answers\":{\"%s\":\"B\"},\"text\":\"\",\"files\":[]}".formatted(q2)).andExpect(status().isOk());
        submit(c, later, UUID.randomUUID(), 1, 1);
        by(c, get(CW + "/overview"), null).andExpect(jsonPath("$.counts.average.score").value(10.0)).andExpect(jsonPath("$.returned[0].homeworkId").value(later)).andExpect(jsonPath("$.todo.length()").value(2));
        as(get(CW + "/overview"), null).andExpect(jsonPath("$.counts.completion.done").value(1)).andExpect(jsonPath("$.counts.completion.of").value(3)).andExpect(jsonPath("$.todo").isEmpty());
        call(get(CW + "/overview"), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$.counts.assigned").value(0)).andExpect(jsonPath("$.todo").isEmpty());
        call(get(CW + "/overview"), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isForbidden());
    }
}
