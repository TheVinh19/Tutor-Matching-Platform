package vn.giasu.assessment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.time.DemoJob;

/** T-05: answers are saved one by one, an attempt closes exactly once, and nobody sees an answer before they may. */
class AttemptPostgresTest extends ApiPostgresTest {
    @Autowired List<DemoJob> jobs;
    @Autowired PlatformTransactionManager transactions;
    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();

    /** An exam of `n` questions, options not shuffled; the right answer is always C. extra: more fields of the assign request. */
    String exam(String subject, int n, String extra) throws Exception {
        plan(plan, learner, tutor, subject, "CONFIRMED", null);
        return assignOwn(topic(subject, "Đại số"), n, extra);
    }

    String assignOwn(String topic, int n, String extra) throws Exception {
        return read(tryAssign(topic, n, extra).andExpect(status().isCreated()), "$.examId");
    }

    ResultActions tryAssign(String topic, int n, String extra) throws Exception {
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Bài làm\",\"kind\":\"PERIODIC\"}"), "$.draft.id");
        int revision = 1;
        for (int i = 1; i <= n; i++) {
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", """
                    {"question":{"topicId":"%s","difficulty":1,"content":"Câu số %d","options":["một","hai","ba","bốn"],"correct":"C","explanation":"Lời giải %d"}}"""
                    .formatted(topic, i, i)), "$.draft.revision");
        }
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR",
                "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false%s}".formatted(plan, revision, extra));
    }

    ResultActions start(String exam) throws Exception { return call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null); }

    /** answers: "1C0" is question 1, choice C, version 0; "1-2" clears question 1; "1C0:x" is the choice with the id x. */
    ResultActions save(String exam, String... answers) throws Exception { return call(put(API + "/exams/" + exam + "/answers"), learner, "LEARNER", answers(answers)); }

    ResultActions submit(String exam, String... answers) throws Exception { return call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", answers(answers)); }

    static String answers(String... answers) {
        return "{\"answers\":[" + String.join(",", List.of(answers).stream().map(a -> "{\"position\":%c,\"choice\":%s,\"version\":%c,\"answerId\":%s}"
                .formatted(a.charAt(0), a.charAt(1) == '-' ? "null" : "\"" + a.charAt(1) + "\"", a.charAt(2), a.length() > 4 ? "\"" + a.substring(4) + "\"" : "null"))
                .toList()) + "]}";
    }

    /** Moves the deadline: negative seconds put it in the past. */
    void deadlineIn(String exam, int seconds) {
        jdbc.sql("UPDATE attempts SET started_at = now() - interval '2 hours', deadline_at = date_trunc('second', now()) + make_interval(secs => ?) WHERE exam_id = ?::uuid")
                .params(seconds, exam).update();
    }

    List<String> events(String exam, String type) {
        return jdbc.sql("SELECT body FROM outbox WHERE event_key = ? AND body::jsonb ->> 'type' = ?").params(exam, type).query(String.class).list();
    }

    void runJobs() { jobs.forEach(DemoJob::runDue); }

    static String in(int minutes) { return Instant.now().plus(minutes, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString(); }

    @Test
    void answersAreKeptOnTheServerAndTwoDevicesDoNotOverwriteEachOther() throws Exception {
        String exam = exam("AT1", 4, "");
        ResultActions first = start(exam).andExpect(jsonPath("$.items[0].chosen").isEmpty()).andExpect(jsonPath("$.items[0].version").value(0))
                .andExpect(jsonPath("$.now").exists());
        String deadline = read(first, "$.deadlineAt");
        save(exam, "1C0", "2A0").andExpect(status().isOk()).andExpect(jsonPath("$.saved", hasSize(2))).andExpect(jsonPath("$.saved[0].version").value(1))
                .andExpect(jsonPath("$.conflicts", hasSize(0)));

        // Another device: same questions, same deadline, the answers so far.
        start(exam).andExpect(jsonPath("$.deadlineAt").value(deadline)).andExpect(jsonPath("$.items[0].chosen").value("C"))
                .andExpect(jsonPath("$.items[0].version").value(1)).andExpect(jsonPath("$.items[2].chosen").isEmpty());
        save(exam, "3B0").andExpect(jsonPath("$.saved", hasSize(1))); // another question: both are kept
        // The first device changes question 1; the second one still has version 1 of it.
        save(exam, "1D1").andExpect(jsonPath("$.saved[0].version").value(2));
        save(exam, "1A1", "4C0").andExpect(jsonPath("$.saved[0].position").value(4)).andExpect(jsonPath("$.conflicts[0].position").value(1))
                .andExpect(jsonPath("$.conflicts[0].choice").value("D")).andExpect(jsonPath("$.conflicts[0].version").value(2));
        save(exam, "1D1").andExpect(jsonPath("$.saved[0].version").value(2)); // sent again after a lost reply
        save(exam, "1A2").andExpect(jsonPath("$.saved[0].version").value(3));
        save(exam, "2-1").andExpect(jsonPath("$.saved[0].version").value(2));
        start(exam).andExpect(jsonPath("$.items[0].chosen").value("A")).andExpect(jsonPath("$.items[1].chosen").isEmpty())
                .andExpect(jsonPath("$.items[3].chosen").value("C"));

        save(exam, "5A0").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_POSITION"));
        call(put(API + "/exams/" + exam + "/answers"), UUID.randomUUID(), "LEARNER", answers("1C3")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND")); // like an exam that does not exist

        submit(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(1)).andExpect(jsonPath("$.attempt.submitKind").value("LEARNER"));
        save(exam, "1C3").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        start(exam).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
    }

    @Test
    void savedAnswersComeBackInTheShuffledOrderTheyWereShownIn() throws Exception {
        plan(plan, learner, tutor, "AT2", "CONFIRMED", null);
        bank("AT2", 8);
        String exam = assign(plan, tutor, "PERIODIC", 8);
        ResultActions started = start(exam);
        List<String> options = read(started, "$.items[0].options");
        save(exam, "1B0").andExpect(status().isOk());
        start(exam).andExpect(jsonPath("$.items[0].chosen").value("B")).andExpect(jsonPath("$.items[0].options[1]").value(options.get(1)));
        String original = jdbc.sql("""
                SELECT jsonb_path_query_first(q.body, '$.options[*] ? (@.id == $id).text', jsonb_build_object('id', i.answer)) #>> '{}'
                FROM attempt_items i JOIN attempts a ON a.id = i.attempt_id JOIN exam_questions q ON q.id = i.exam_question_id
                WHERE a.exam_id = ?::uuid AND i.position = 1""").param(exam).query(String.class).single();
        assertEquals(options.get(1), original);
    }

    @Test
    void theLastAnswersMayArriveWithinAMinuteAfterTheDeadline() throws Exception {
        String exam = exam("AT3", 2, "");
        start(exam);
        deadlineIn(exam, -40);
        save(exam, "1C0").andExpect(status().isOk());
        runJobs();
        submit(exam, "2C0").andExpect(jsonPath("$.attempt.correctCount").value(2)).andExpect(jsonPath("$.attempt.submitKind").value("LEARNER"))
                .andExpect(jsonPath("$.attempt.late").value(false)).andExpect(jsonPath("$.attempt.score").value(10.0));
    }

    /** The last submission of a browser that has no reply yet: A went out as "first" on top of version 0, then the learner chose C. */
    static final String CORRECTED = "{\"answers\":[{\"position\":1,\"choice\":\"C\",\"version\":0,\"answerId\":\"second\",\"sent\":[\"first\"]}]}";

    ResultActions submitCorrected(String exam) throws Exception { return call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", CORRECTED); }

    @Test
    void theLastAnswerCountsEvenWhenTheReplyToTheOneBeforeWasLost() throws Exception {
        String exam = exam("AT11", 1, "");
        start(exam);
        save(exam, "1A0:first").andExpect(jsonPath("$.saved[0].version").value(1)); // the browser never hears of version 1
        deadlineIn(exam, -40);
        submitCorrected(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(1));
        save(exam, "1A0:first").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED")); // the older one arrives last
        submitCorrected(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(1)); // the reply to the submission was lost too
        assertEquals(1, events(exam, "EXAM_SUBMITTED").size());
    }

    @Test
    void theLastAnswerDoesNotReplaceTheOneOfAnotherDevice() throws Exception {
        plan(plan, learner, tutor, "AT12", "CONFIRMED", null);
        String topic = topic("AT12", "Đại số");
        // A of this browser never arrived. The other device chose something else, or the same letter; an answer from before V10 has no id.
        for (String theirs : List.of("1B0:theirs", "1A0:theirs", "1A0")) {
            String exam = assignOwn(topic, 1, "");
            start(exam);
            save(exam, theirs);
            submitCorrected(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(0))
                    .andExpect(jsonPath("$.items[0].chosen").value(theirs.substring(1, 2)));
        }

        String later = assignOwn(topic("AT12", "Hình học"), 1, "");
        start(later);
        save(later, "1A0:first"); // this browser's
        save(later, "1B1:theirs"); // changed on another device after that
        save(later, "1A2:theirs too"); // and back again
        submitCorrected(later).andExpect(jsonPath("$.attempt.correctCount").value(0)).andExpect(jsonPath("$.items[0].chosen").value("A"));
    }

    /** While the exam goes on the browser settles it, so only a submission may replace an answer by naming it. */
    @Test
    void savingDoesNotReplaceAnAnswerByNamingIt() throws Exception {
        String exam = exam("AT14", 1, "");
        start(exam);
        save(exam, "1A0:first");
        call(put(API + "/exams/" + exam + "/answers"), learner, "LEARNER", CORRECTED).andExpect(status().isOk()).andExpect(jsonPath("$.saved", hasSize(0)))
                .andExpect(jsonPath("$.conflicts[0].choice").value("A")).andExpect(jsonPath("$.conflicts[0].answerId").value("first"));
        start(exam).andExpect(jsonPath("$.items[0].chosen").value("A")).andExpect(jsonPath("$.items[0].answerId").value("first"));
        submit(exam).andExpect(jsonPath("$.items[0].chosen").value("A"));
    }

    @Test
    void anOlderAnswerThatArrivesLastDoesNotComeBack() throws Exception {
        String exam = exam("AT15", 2, "");
        start(exam);
        save(exam, "1C0:one");
        // B goes out and gets stuck. The learner goes back to C, and clears question 2 after the same with A.
        save(exam, "1C1:three", "2-0:four").andExpect(jsonPath("$.saved[0].version").value(2)).andExpect(jsonPath("$.saved[1].version").value(1));
        save(exam, "1C1:three").andExpect(jsonPath("$.saved[0].version").value(2)); // sent again after a lost reply: nothing new
        save(exam, "1B1:two", "2A0:five").andExpect(jsonPath("$.saved", hasSize(0))).andExpect(jsonPath("$.conflicts", hasSize(2)));
        submit(exam).andExpect(jsonPath("$.attempt.correctCount").value(1)).andExpect(jsonPath("$.items[0].chosen").value("C"))
                .andExpect(jsonPath("$.items[1].chosen").isEmpty());
    }

    @Test
    void afterTheCutOffTheLastAnswerComesTooLate() throws Exception {
        String exam = exam("AT13", 1, "");
        start(exam);
        save(exam, "1A0:first");
        deadlineIn(exam, -61);
        submitCorrected(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(0)).andExpect(jsonPath("$.attempt.submitKind").value("AUTO"));
    }

    @Test
    void afterThatOnlyTheSavedAnswersCount() throws Exception {
        String exam = exam("AT4", 2, "");
        start(exam);
        save(exam, "1C0");
        deadlineIn(exam, -70);
        // The job has not run yet; the cut-off holds all the same.
        save(exam, "2C0").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TIME_OVER"));
        start(exam).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TIME_OVER"));
        ResultActions closed = submit(exam, "2C0").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(1))
                .andExpect(jsonPath("$.attempt.submitKind").value("AUTO"));
        assertEquals(JsonPath.<String>read(body(closed), "$.attempt.deadlineAt"), JsonPath.<String>read(body(closed), "$.attempt.submittedAt"));
        runJobs();
        submit(exam, "2C0").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.correctCount").value(1)); // the old result again
        assertEquals(1, events(exam, "EXAM_SUBMITTED").size());
    }

    @Test
    void theJobClosesAnAttemptNobodyCameBackTo() throws Exception {
        String exam = exam("AT5", 3, "");
        start(exam);
        save(exam, "1C0", "2A0");
        runJobs();
        call(get(API + "/exams/" + exam), learner, "LEARNER", null).andExpect(jsonPath("$.state").value("IN_PROGRESS"));
        // The demo clock stops when an attempt is due, so the job runs at the right moment.
        Instant due = jdbc.sql("SELECT min(deadline_at) + interval '60 seconds' FROM attempts WHERE submitted_at IS NULL AND deadline_at > now()")
                .query(OffsetDateTime.class).single().toInstant();
        assertTrue(jobs.stream().map(DemoJob::nextDue).flatMap(java.util.Optional::stream).toList().contains(due)); // other jobs may have times from other tests

        deadlineIn(exam, -61);
        runJobs();
        runJobs();
        call(get(API + "/exams/" + exam), tutor, "TUTOR", null).andExpect(jsonPath("$.state").value("SUBMITTED"))
                .andExpect(jsonPath("$.attempt.submitKind").value("AUTO")).andExpect(jsonPath("$.attempt.correctCount").value(1))
                .andExpect(jsonPath("$.attempt.score").value(3.33)).andExpect(jsonPath("$.attempt.late").value(false));
        List<String> events = events(exam, "EXAM_SUBMITTED");
        assertEquals(1, events.size());
        assertEquals("AUTO", JsonPath.read(events.getFirst(), "$.payload.submitKind"));
    }

    @Test
    void submittingByHandAndByTheJobAtTheSameTimeGradesOnce() throws Exception {
        String exam = exam("AT6", 2, "");
        start(exam);
        save(exam, "1C0");
        deadlineIn(exam, -61);
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            List<Future<?>> all = new TransactionTemplate(transactions).execute(tx -> {
                jdbc.sql("SELECT id FROM attempts WHERE exam_id = ?::uuid FOR UPDATE").param(exam).query(UUID.class).single();
                List<Future<?>> waiting = List.of(pool.submit(this::runJobs), pool.submit(() -> submit(exam)), pool.submit(() -> submit(exam)));
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return waiting;
            });
            for (Future<?> f : all) f.get(10, SECONDS);
        }
        assertEquals(1, events(exam, "EXAM_SUBMITTED").size());
    }

    @Test
    void anExamOpensAndClosesOnTimeAndTheTutorMayOpenItAgain() throws Exception {
        plan(plan, learner, tutor, "AT7", "CONFIRMED", null);
        String topic = topic("AT7", "Đại số");
        tryAssign(topic, 1, ",\"openAt\":\"" + in(60) + "\",\"dueAt\":\"" + in(30) + "\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_WINDOW"));
        tryAssign(topic, 1, ",\"dueAt\":\"" + in(-5) + "\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_WINDOW"));

        String later = assignOwn(topic, 1, ",\"openAt\":\"" + in(60) + "\"");
        call(get(API + "/exams/" + later), learner, "LEARNER", null).andExpect(jsonPath("$.state").value("SCHEDULED"));
        start(later).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_NOT_OPEN"));
        assertEquals(1, events(later, "EXAM_ASSIGNED").stream().filter(e -> e.contains("openAt")).count());

        String exam = assignOwn(topic, 1, ",\"dueAt\":\"" + in(20) + "\"");
        call(get(API + "/exams/" + exam), learner, "LEARNER", null).andExpect(jsonPath("$.state").value("OPEN"));
        jdbc.sql("UPDATE exams SET due_at = now() - interval '1 minute' WHERE id = ?::uuid").param(exam).update();
        call(get(API + "/exams/" + exam), learner, "LEARNER", null).andExpect(jsonPath("$.state").value("MISSED"));
        start(exam).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CLOSED"));

        call(patch(API + "/exams/" + exam), UUID.randomUUID(), "TUTOR", "{\"dueAt\":\"" + in(20) + "\"}").andExpect(status().isNotFound());
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"dueAt\":\"" + in(-1) + "\"}").andExpect(status().isBadRequest());
        String due = in(20);
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"dueAt\":\"" + due + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("OPEN"));
        // 45 minutes to do it, but 20 to the due time; moving the due time later does not give a running attempt more time.
        start(exam).andExpect(jsonPath("$.deadlineAt").value(due));
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"dueAt\":\"" + in(600) + "\"}").andExpect(status().isConflict());
        start(exam).andExpect(jsonPath("$.deadlineAt").value(due));
    }

    @Test
    void theLearnerSeesNoAnswerBeforeTheTutorOpensThem() throws Exception {
        String exam = exam("AT8", 2, ",\"answerPolicy\":\"WHEN_RELEASED\"");
        start(exam).andExpect(content().string(not(containsString("Lời giải"))));
        call(get(API + "/exams/" + exam + "/result"), learner, "LEARNER", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_SUBMITTED"));
        for (ResultActions r : List.of(submit(exam, "1C0", "2A0"), submit(exam), call(get(API + "/exams/" + exam + "/result"), learner, "LEARNER", null))) {
            r.andExpect(status().isOk()).andExpect(jsonPath("$.percent").value(50.0)).andExpect(jsonPath("$.byTopic[0].percent").value(50.0))
                    .andExpect(jsonPath("$.answersVisible").value(false)).andExpect(jsonPath("$.items", hasSize(0)))
                    .andExpect(content().string(not(containsString("Lời giải"))));
        }
        for (ResultActions r : List.of(call(get(API + "/exams/" + exam + "/result"), tutor, "TUTOR", null), call(get(API + "/exams/" + exam + "/result"), admin, "ADMIN", null))) {
            r.andExpect(jsonPath("$.items[0].correctOption").value("C")).andExpect(jsonPath("$.items[0].explanation").value("Lời giải 1"));
        }
        call(patch(API + "/exams/" + exam), learner, "LEARNER", "{\"answersReleased\":true}").andExpect(status().isForbidden());
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"answersReleased\":true,\"tutorComment\":\"Ôn lại câu 2\"}").andExpect(status().isOk());
        call(get(API + "/exams/" + exam + "/result"), learner, "LEARNER", null).andExpect(jsonPath("$.answersVisible").value(true))
                .andExpect(jsonPath("$.items[1].correct").value(false)).andExpect(jsonPath("$.items[1].explanation").value("Lời giải 2"))
                .andExpect(jsonPath("$.exam.tutorComment").value("Ôn lại câu 2"));
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"tutorComment\":\"" + "x".repeat(2001) + "\"}").andExpect(status().isBadRequest());
    }

    @Test
    void onlyAnExamNobodyStartedCanBeTakenBack() throws Exception {
        plan(plan, learner, tutor, "AT9", "CONFIRMED", null);
        String topic = topic("AT9", "Đại số");
        String exam = assignOwn(topic, 1, "");
        call(post(API + "/exams/" + exam + "/cancel"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
        call(post(API + "/exams/" + exam + "/cancel"), tutor, "TUTOR", null).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CANCELLED"));
        call(post(API + "/exams/" + exam + "/cancel"), tutor, "TUTOR", null).andExpect(status().isOk());
        assertEquals(1, events(exam, "EXAM_CANCELLED").size());
        start(exam).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CLOSED"));

        String started = assignOwn(topic, 1, "");
        start(started).andExpect(status().isOk());
        call(post(API + "/exams/" + started + "/cancel"), tutor, "TUTOR", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_STARTED"));
        assertEquals(0, events(started, "EXAM_CANCELLED").size());
    }

    @Test
    void aLearnerListsTheExamsOfEveryPeriodAndSupportSeesNone() throws Exception {
        String one = exam("AT10", 1, "");
        UUID other = UUID.randomUUID();
        plan(other, learner, UUID.randomUUID(), "AT10", "CONFIRMED", null);
        jdbc.sql("""
                INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, question_count, duration_minutes, snapshot_at)
                VALUES (gen_random_uuid(), ?, gen_random_uuid(), ?, 'FINAL', 'AT10', 'THCS', 'Bài kỳ khác', 1, 30, now())""").params(other, learner).update();
        call(get(API + "/exams/me"), learner, "LEARNER", null).andExpect(jsonPath("$", hasSize(2)));
        call(get(API + "/exams/me"), tutor, "TUTOR", null).andExpect(status().isForbidden());
        call(get(API + "/exams/" + one), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        call(get(API + "/exams/" + one), admin, "ADMIN", null).andExpect(status().isOk());

        start(one);
        submit(one, "1C0").andExpect(status().isOk());
        UUID support = UUID.randomUUID();
        for (String path : List.of("/exams?planId=" + plan, "/exams/" + one + "/result", "/plans/" + plan + "/gradebook")) {
            call(get(API + path), support, "SUPPORT", null).andExpect(status().isForbidden());
        }
        call(get(API + "/exams/" + one), support, "SUPPORT", null).andExpect(status().isNotFound());
        assertTrue(call(get(API + "/internal/exams/" + one + "/result"), UUID.randomUUID(), "SERVICE", null).andReturn().getResponse().getStatus() == 404);
    }
}
