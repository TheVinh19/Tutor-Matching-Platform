package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.common.time.DemoJob;

/** One exam taken several times: which attempt a request means, which one counts, and that no answer opens while the learner may still go on. */
class RetakePostgresTest extends TakenExamsPostgresTest {
    static final String PATH = API + "/exams/";
    @Autowired List<DemoJob> jobs;

    /** more: fields of the request to give the exam. */
    String given(int questions, String more) throws Exception { return read(assign(draft(questions, 0), more).andExpect(status().isCreated()), "$.examId"); }

    private int revision;

    String draft(int questions, int essays) throws Exception {
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Thi nhiều lượt\"}"), "$.draft.id");
        for (int i = 0; i < questions + essays; i++) {
            String body = i < questions ? "\"content\":\"Câu gốc %d\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\",\"explanation\":\"Vì vậy\"" : "\"type\":\"ESSAY\",\"maxPoints\":5,\"content\":\"Bài %d\"";
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", ("{\"question\":{\"topicId\":\"" + topics.get("Đại số") + "\",\"difficulty\":1," + body + "}}").formatted(i))
                    .andExpect(status().isCreated()), "$.draft.revision");
        }
        return draft;
    }

    ResultActions assign(String draft, String more) throws Exception {
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false,%s}".formatted(UUID.randomUUID(), plan, revision, more));
    }

    ResultActions start(String exam, Integer no) throws Exception { return call(post(PATH + exam + "/start"), learner, "LEARNER", no == null ? null : "{\"no\":" + no + "}"); }

    String attempt(String exam, int no) throws Exception { return read(start(exam, no).andExpect(status().isOk()).andExpect(jsonPath("$.no").value(no)), "$.attemptId"); }

    ResultActions submit(String exam, String attempt, int right) throws Exception {
        int questions = jdbc.sql("SELECT count(*) FROM exam_questions WHERE exam_id = ?::uuid AND type <> 'ESSAY'").param(exam).query(Integer.class).single();
        List<String> answers = new ArrayList<>();
        for (int i = 1; i <= questions; i++) answers.add("{\"position\":%d,\"choice\":\"%s\",\"version\":0}".formatted(i, i <= right ? "A" : "B"));
        return call(post(PATH + exam + "/attempts/" + attempt + "/submit"), learner, "LEARNER", "{\"answers\":[" + String.join(",", answers) + "]}");
    }

    String done(String exam, int no, int right) throws Exception {
        String attempt = attempt(exam, no);
        submit(exam, attempt, right).andExpect(status().isOk());
        return attempt;
    }

    ResultActions seen(String exam) throws Exception { return call(get(PATH + exam), learner, "LEARNER", null); }

    ResultActions result(String exam, String attempt) throws Exception { return call(get(PATH + exam + "/attempts/" + attempt + "/result"), learner, "LEARNER", null); }

    ResultActions tutor(String exam, String what, String json) throws Exception { return call(post(PATH + exam + "/" + what), tutor, "TUTOR", json); }

    void overdue(String exam, int seconds) { jdbc.sql("UPDATE exams SET due_at = app_now() - make_interval(secs => ?) WHERE id = ?::uuid").params(seconds, exam).update(); }

    void run(String job) { jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith(job)).forEach(DemoJob::runDue); }

    DemoJob releases() { return jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("ExamReleaseJob")).findFirst().orElseThrow(); }

    @Test
    void theBestAttemptCountsAndTheAnswersStayClosedUntilTheLast() throws Exception {
        use("RT1", "Đại số");
        String exam = given(4, "\"maxAttempts\":3");
        seen(exam).andExpect(jsonPath("$.right.kind").value("FIRST")).andExpect(jsonPath("$.right.left").value(3)).andExpect(jsonPath("$.exam.maxAttempts").value(3));
        String first = done(exam, 1, 3);
        seen(exam).andExpect(jsonPath("$.right.kind").value("AGAIN")).andExpect(jsonPath("$.used").value(1)).andExpect(jsonPath("$.official.score").value(7.5));
        result(exam, first).andExpect(jsonPath("$.attempt.score").value(7.5)).andExpect(jsonPath("$.answersVisible").value(false)).andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.attempt.correctCount").value(nullValue()));
        call(post(PATH + exam + "/attempts/" + first + "/questions/1/explain"), learner, "LEARNER", null).andExpect(jsonPath("$.code").value("ANSWERS_CLOSED"));
        call(get(PATH + exam + "/attempts/" + first + "/result"), tutor, "TUTOR", null).andExpect(jsonPath("$.items", hasSize(4)));

        // a page that only wanted to go on with the first attempt does not use up the second
        start(exam, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        start(exam, 3).andExpect(status().isConflict());
        String second = attempt(exam, 2);
        assertNotEquals(first, second);
        start(exam, null).andExpect(status().isOk()).andExpect(jsonPath("$.attemptId").value(second));
        seen(exam).andExpect(jsonPath("$.state").value("IN_PROGRESS")).andExpect(jsonPath("$.official.id").value(first));
        call(get(API + "/plans/" + plan + "/gradebook"), learner, "LEARNER", null).andExpect(jsonPath("$.exams[0].percent").value(75.0)).andExpect(jsonPath("$.exams[0].used").value(2));
        tutor(exam, "release", "{\"answers\":\"OPEN\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ATTEMPT_OPEN"));
        tutor(exam, "end", null).andExpect(status().isConflict());
        submit(exam, second, 1).andExpect(status().isOk());
        call(get(PATH + exam + "/attempts"), learner, "LEARNER", null).andExpect(jsonPath("$.attempts[*].score", contains(7.5, 2.5))).andExpect(jsonPath("$.officialId").value(first));

        done(exam, 3, 4);
        seen(exam).andExpect(jsonPath("$.right.kind").value("NONE")).andExpect(jsonPath("$.official.score").value(10.0)).andExpect(jsonPath("$.exam.answersOpen").value(true));
        result(exam, first).andExpect(jsonPath("$.items", hasSize(4))).andExpect(jsonPath("$.items[0].explanation").value("Vì vậy"));
        start(exam, 4).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        call(get(API + "/plans/" + plan + "/compare?examIds=" + exam + "," + done(0, plan, "Đại số 4")), tutor, "TUTOR", null).andExpect(jsonPath("$.exams[0].percent").value(100.0));
    }

    /** What a tab of the first attempt still sends when it is online again must not reach the second. */
    @Test
    void anOldTabCannotWriteIntoTheNextAttempt() throws Exception {
        use("RT2", "Đại số");
        revision = 0;
        String draft = draft(2, 1), exam = read(assign(draft, "\"maxAttempts\":2").andExpect(status().isCreated()), "$.examId");
        String first = done(exam, 1, 0), second = attempt(exam, 2);
        String late = "{\"answers\":[{\"position\":1,\"choice\":\"A\",\"version\":0}]}", old = PATH + exam + "/attempts/" + first;
        call(put(old + "/answers"), learner, "LEARNER", late).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        call(put(old + "/questions/3/files"), learner, "LEARNER", "{\"files\":[],\"version\":0}").andExpect(status().isConflict());
        call(post(old + "/submit"), learner, "LEARNER", late).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.id").value(first));
        // the paths that do not name the attempt
        call(put(PATH + exam + "/answers"), learner, "LEARNER", late).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RELOAD_NEEDED"));
        call(post(PATH + exam + "/submit"), learner, "LEARNER", late).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RELOAD_NEEDED"));
        call(get(PATH + exam + "/result"), learner, "LEARNER", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RELOAD_NEEDED"));
        call(post(PATH + exam + "/questions/1/explain"), learner, "LEARNER", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RELOAD_NEEDED"));
        assertEquals(List.of("0"), jdbc.sql("SELECT DISTINCT (answer_version + files_version)::text FROM attempt_items WHERE attempt_id = ?::uuid").param(second).query(String.class).list());
        assertEquals(List.of("true"), jdbc.sql("SELECT (submitted_at IS NULL)::text FROM attempts WHERE id = ?::uuid").param(second).query(String.class).list());
        // an attempt of this exam and nobody else's
        String other = given(1, "\"maxAttempts\":2");
        result(other, first).andExpect(status().isNotFound());
        call(get(PATH + exam + "/attempts/" + first + "/result"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        call(get(PATH + exam + "/attempts"), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isNotFound());
        call(post(PATH + exam + "/no-retake"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        call(post(PATH + exam + "/end"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
    }

    /** The first attempt counts, the second waits: the tutor marks the second and not the first. */
    @Test
    void anEssayIsGradedInTheAttemptItBelongsTo() throws Exception {
        use("RT3", "Đại số");
        String exam = read(assign(draft(1, 1), "\"maxAttempts\":3,\"retakeBelow\":6").andExpect(status().isCreated()), "$.examId");
        String first = attempt(exam, 1);
        submit(exam, first, 1).andExpect(status().isOk()); // the essay is empty: 0 points, graded
        double score = this.<Number>read(call(get(PATH + exam), learner, "LEARNER", null), "$.official.score").doubleValue();
        assertTrue(score < 6);
        String second = attempt(exam, 2);
        call(post(PATH + exam + "/attempts/" + second + "/submit"), learner, "LEARNER", "{\"answers\":[{\"position\":1,\"choice\":\"A\",\"version\":0},{\"position\":2,\"text\":\"bài\",\"version\":0}]}").andExpect(status().isOk());
        seen(exam).andExpect(jsonPath("$.right.kind").value("WAIT_GRADING")).andExpect(jsonPath("$.official.id").value(first)).andExpect(jsonPath("$.grading").value(true)).andExpect(jsonPath("$.state").value("GRADING"));
        start(exam, 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETAKE_WAIT"));
        call(get(PATH + "to-grade"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].attempt.id").value(second));
        mark(exam, 2, "\"points\":5").andExpect(status().isOk());
        seen(exam).andExpect(jsonPath("$.right.kind").value("WAIT_GRADING"));
        handBack(exam).andExpect(jsonPath("$.attempt.score").value(10.0));
        seen(exam).andExpect(jsonPath("$.right.kind").value("NONE")).andExpect(jsonPath("$.official.id").value(second)).andExpect(jsonPath("$.exam.answersOpen").value(true));
        call(get(PATH + exam + "/attempts"), tutor, "TUTOR", null).andExpect(jsonPath("$.attempts[0].score").value(score));
        // corrected to less than asked for, but the answers were open
        mark(exam, 2, "\"points\":0,\"reason\":\"Chấm nhầm\"").andExpect(status().isOk());
        seen(exam).andExpect(jsonPath("$.right.kind").value("NONE"));
    }

    @Test
    void everyAttemptHasTheNextCodeAndKeepsIt() throws Exception {
        use("RT4", "Đại số");
        String exam = given(8, "\"maxAttempts\":3,\"variants\":2");
        ResultActions started = start(exam, 1).andExpect(status().isOk());
        String code = read(started, "$.variantCode");
        List<String> order = read(started, "$.items[*].content");
        List<Integer> positions = read(started, "$.items[*].position");
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8), positions);
        assertEquals(order, read(start(exam, null), "$.items[*].content"));
        submit(exam, read(started, "$.attemptId"), 8).andExpect(jsonPath("$.attempt.score").value(10.0));
        ResultActions next = start(exam, 2).andExpect(status().isOk());
        assertEquals(java.util.Set.of("101", "102"), java.util.Set.of(code, this.<String>read(next, "$.variantCode")));
        assertNotEquals(order, this.<List<String>>read(next, "$.items[*].content"));
        submit(exam, read(next, "$.attemptId"), 0).andExpect(status().isOk());
        start(exam, 3).andExpect(jsonPath("$.variantCode").value(code));
    }

    /** Both tabs get the same attempt; opening the answers and starting once more exclude one another. */
    @Test
    void twoThingsAtOnce() throws Exception {
        use("RT5", "Đại số");
        String exam = given(1, "\"maxAttempts\":5");
        done(exam, 1, 0);
        List<ResultActions> both = together(() -> start(exam, 2), () -> start(exam, 2));
        assertEquals(this.<String>read(both.get(0).andExpect(status().isOk()), "$.attemptId"), this.<String>read(both.get(1).andExpect(status().isOk()), "$.attemptId"));
        submit(exam, read(both.get(0), "$.attemptId"), 0).andExpect(status().isOk());
        List<ResultActions> race = together(() -> tutor(exam, "release", "{\"answers\":\"OPEN\"}"), () -> start(exam, 3));
        assertEquals(List.of(200, 409), race.stream().map(r -> r.andReturn().getResponse().getStatus()).sorted().toList());
        boolean open = this.<Boolean>read(seen(exam), "$.exam.answersOpen"), running = this.<String>read(seen(exam), "$.state").equals("IN_PROGRESS");
        assertNotEquals(open, running);
    }

    private List<ResultActions> together(Callable<ResultActions> a, Callable<ResultActions> b) throws Exception {
        CyclicBarrier go = new CyclicBarrier(2);
        try (var threads = Executors.newFixedThreadPool(2)) {
            List<ResultActions> done = new ArrayList<>();
            for (Future<ResultActions> f : List.of(a, b).stream().map(c -> threads.submit(() -> { go.await(); return c.call(); })).toList()) done.add(f.get());
            return done;
        }
    }

    @Test
    void theDueTimeOpensWhatItsPolicySays() throws Exception {
        use("RT6", "Đại số");
        String due = "\"dueAt\":\"" + OffsetDateTime.now().plusDays(5) + "\"";
        // attempts left that nobody takes: the answers open when the time is over
        String left = given(1, due + ",\"maxAttempts\":3");
        done(left, 1, 1);
        Instant next = releases().nextDue().orElseThrow();
        assertTrue(next.isAfter(Instant.now()));
        seen(left).andExpect(jsonPath("$.exam.answersOpen").value(false));
        // everything after the due time
        String after = given(1, due + ",\"scorePolicy\":\"AFTER_DUE\",\"answerPolicy\":\"AFTER_DUE\"");
        String attempt = done(after, 1, 1);
        result(after, attempt).andExpect(jsonPath("$.attempt.score").value(nullValue())).andExpect(jsonPath("$.percent").value(nullValue()));
        seen(after).andExpect(jsonPath("$.official").value(nullValue())).andExpect(jsonPath("$.state").value("SUBMITTED"));
        // still running when the time is over
        String running = given(1, due + ",\"maxAttempts\":2");
        done(running, 1, 1);
        String second = attempt(running, 2);
        for (String exam : List.of(left, after, running)) overdue(exam, 61);
        jdbc.sql("UPDATE attempts SET deadline_at = app_now() - interval '61 seconds' WHERE id = ?::uuid").param(second).update();
        run("ExamReleaseJob");
        for (String exam : List.of(left, after)) seen(exam).andExpect(jsonPath("$.exam.answersOpen").value(true)).andExpect(jsonPath("$.exam.explanationsOpen").value(true)).andExpect(jsonPath("$.official.score").value(10.0));
        seen(running).andExpect(jsonPath("$.exam.answersOpen").value(false));
        run("AttemptJob");
        seen(running).andExpect(jsonPath("$.exam.answersOpen").value(true)).andExpect(jsonPath("$.attempt.submitKind").value("AUTO"));
        // one that waits for the tutor is in nobody's way
        String manual = given(1, due + ",\"scorePolicy\":\"WHEN_RELEASED\",\"answerPolicy\":\"WHEN_RELEASED\"");
        done(manual, 1, 1);
        overdue(manual, 61);
        run("ExamReleaseJob");
        seen(manual).andExpect(jsonPath("$.exam.answersOpen").value(false)).andExpect(jsonPath("$.attempt.score").value(nullValue()));
        assertTrue(releases().nextDue().stream().allMatch(t -> t.isAfter(Instant.now())));
    }

    @Test
    void eachOfTheThreeOpensOnItsOwn() throws Exception {
        use("RT7", "Đại số");
        String exam = given(2, "\"maxAttempts\":2,\"scorePolicy\":\"WHEN_RELEASED\",\"answerPolicy\":\"WHEN_RELEASED\"");
        String first = done(exam, 1, 1);
        tutor(exam, "release", "{\"score\":\"CLOSED\"}").andExpect(status().isBadRequest());
        tutor(exam, "release", "{\"score\":\"OPEN\"}").andExpect(status().isOk());
        result(exam, first).andExpect(jsonPath("$.attempt.score").value(5.0)).andExpect(jsonPath("$.answersVisible").value(false));
        seen(exam).andExpect(jsonPath("$.right.kind").value("AGAIN"));
        // the answers end the exam
        tutor(exam, "release", "{\"answers\":\"OPEN\"}").andExpect(status().isOk()).andExpect(jsonPath("$.right.kind").value("NONE"));
        result(exam, first).andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.explanationsVisible").value(false));
        tutor(exam, "release", "{\"explanations\":\"OPEN\"}").andExpect(status().isOk());
        result(exam, first).andExpect(jsonPath("$.items[0].explanation").value("Vì vậy"));
        tutor(exam, "release", "{\"explanations\":\"CLOSED\"}").andExpect(status().isOk());
        tutor(exam, "release", "{\"answers\":\"CLOSED\"}").andExpect(status().isOk());
        result(exam, first).andExpect(jsonPath("$.items", hasSize(0)));
        tutor(exam, "release", "{\"answers\":\"OPEN\"}").andExpect(status().isOk());
        result(exam, first).andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.explanationsVisible").value(false));
        start(exam, 2).andExpect(status().isConflict());
        call(patch(PATH + exam), tutor, "TUTOR", "{\"dueAt\":\"" + OffsetDateTime.now().plusDays(9) + "\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ENDED"));
    }

    @Test
    void whoStopsEndsTheExam() throws Exception {
        use("RT8", "Đại số");
        String exam = given(1, "\"maxAttempts\":4,\"retakeWaitMinutes\":30,\"dueAt\":\"" + OffsetDateTime.now().plusDays(2) + "\"");
        call(post(PATH + exam + "/no-retake"), learner, "LEARNER", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_STARTED"));
        done(exam, 1, 0);
        seen(exam).andExpect(jsonPath("$.right.kind").value("WAIT"));
        start(exam, 2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETAKE_WAIT"));
        call(patch(PATH + exam), tutor, "TUTOR", "{\"dueAt\":\"" + OffsetDateTime.now().plusDays(1) + "\"}").andExpect(status().isConflict());
        call(patch(PATH + exam), tutor, "TUTOR", "{\"dueAt\":\"" + OffsetDateTime.now().plusDays(3) + "\"}").andExpect(status().isOk());
        call(post(PATH + exam + "/no-retake"), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.right.kind").value("NONE")).andExpect(jsonPath("$.exam.answersOpen").value(true));
    }

    @Test
    void rulesThatCannotWorkAreRefused() throws Exception {
        use("RT9", "Đại số");
        String draft = draft(1, 0);
        assign(draft, "\"answerPolicy\":\"AFTER_DUE\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DUE_MISSING"));
        assign(draft, "\"maxAttempts\":2,\"retakeBelow\":5,\"scorePolicy\":\"WHEN_RELEASED\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SCORE_HIDDEN"));
        assign(draft, "\"maxAttempts\":11").andExpect(status().isBadRequest());
        assign(draft, "\"variants\":5").andExpect(status().isBadRequest());
        assertFalse(jdbc.sql("SELECT EXISTS (SELECT 1 FROM exams WHERE plan_id = ?)").param(plan).query(Boolean.class).single());
    }
}
