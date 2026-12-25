package vn.giasu.assessment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.web.ApiException;

/** T-04: a draft becomes an exam. The server checks it again, keeps a copy of its own and writes one event. */
class AssignPostgresTest extends ApiPostgresTest {
    @Autowired PlatformTransactionManager transactions;
    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final UUID plan = UUID.randomUUID();

    /** A midterm for the period with `questions` finished questions; the right answer is always C. */
    String draft(String topic, int questions) throws Exception {
        String id = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\",\"title\":\"Giữa kỳ\",\"kind\":\"MIDTERM\"}")
                .andExpect(status().isCreated()), "$.draft.id");
        for (int i = 1; i <= questions; i++) {
            call(post(API + "/drafts/" + id + "/questions"), tutor, "TUTOR", """
                    {"question":{"topicId":"%s","difficulty":2,"content":"Câu số %d","options":["một","hai","ba","bốn"],"correct":"C","explanation":"Vì vậy"}}"""
                    .formatted(topic, i)).andExpect(status().isCreated());
        }
        return id;
    }

    int revision(String draft) throws Exception { return read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.draft.revision"); }

    void settings(String draft, String fields) throws Exception {
        call(patch(API + "/drafts/" + draft), tutor, "TUTOR", "{\"revision\":" + revision(draft) + "," + fields + "}").andExpect(status().isOk());
    }

    ResultActions send(String draft, UUID to, int revision, boolean shuffle) throws Exception {
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR",
                "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":%b}".formatted(to, revision, shuffle));
    }

    @Test
    void theExamIsACopyThatLaterEditsDoNotChange() throws Exception {
        UUID first = UUID.randomUUID();
        plan(first, learner, tutor, "AS1", "HOAN_TAT_NGHIA_VU", null);
        plan(plan, learner, tutor, "AS1", "CONFIRMED", first);
        String draft = draft(topic("AS1", "Đại số"), 3);
        settings(draft, "\"durationMinutes\":60,\"instructions\":\"Không dùng máy tính\"");
        String exam = read(send(draft, plan, revision(draft), false).andExpect(status().isCreated()), "$.examId");

        call(get(API + "/exams?planId=" + plan), learner, "LEARNER", null).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].exam.id").value(exam)).andExpect(jsonPath("$[0].exam.kind").value("MIDTERM"))
                .andExpect(jsonPath("$[0].exam.questionCount").value(3)).andExpect(jsonPath("$[0].exam.durationMinutes").value(60))
                .andExpect(jsonPath("$[0].exam.instructions").value("Không dùng máy tính"));
        assertEquals(first, jdbc.sql("SELECT chain_id FROM exams WHERE id = ?::uuid").param(exam).query(UUID.class).single());
        assertEquals("ASSIGNED", jdbc.sql("SELECT reason FROM draft_versions v JOIN exams e ON e.draft_version_id = v.id WHERE e.id = ?::uuid").param(exam)
                .query(String.class).single());

        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].content").value("Câu số 1")).andExpect(jsonPath("$.items[0].options", contains("một", "hai", "ba", "bốn")));
        List<String> questions = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.questions[*].id");
        int version = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.questions[0].version");
        call(patch(API + "/drafts/" + draft + "/questions/" + questions.get(0)), tutor, "TUTOR",
                "{\"version\":" + version + ",\"content\":\"Câu đã sửa\",\"correct\":\"A\"}").andExpect(status().isOk());
        call(post(API + "/drafts/" + draft + "/questions/bulk"), tutor, "TUTOR",
                "{\"revision\":%d,\"action\":\"DELETE\",\"ids\":[\"%s\"]}".formatted(revision(draft), questions.get(2))).andExpect(status().isOk());

        call(post(API + "/exams/" + exam + "/submit"), learner, "LEARNER", """
                {"answers":[{"position":1,"choice":"C"},{"position":2,"choice":"C"},{"position":3,"choice":"A"}]}""")
                .andExpect(jsonPath("$.items", hasSize(3))).andExpect(jsonPath("$.items[0].content").value("Câu số 1"))
                .andExpect(jsonPath("$.items[0].correctOption").value("C")).andExpect(jsonPath("$.percent").value(66.7));

        List<String> events = jdbc.sql("SELECT body FROM outbox WHERE topic = 'assessment.events' AND event_key = ? ORDER BY created_at").param(exam)
                .query(String.class).list();
        assertEquals(List.of("EXAM_ASSIGNED", "EXAM_SUBMITTED"), events.stream().map(e -> JsonPath.<String>read(e, "$.type")).toList());
        for (String event : events) {
            assertEquals(List.of(exam, "Giữa kỳ", learner.toString(), tutor.toString()), List.of(JsonPath.<String>read(event, "$.payload.examId"),
                    JsonPath.<String>read(event, "$.payload.title"), JsonPath.<String>read(event, "$.payload.learnerId"),
                    JsonPath.<String>read(event, "$.payload.tutorId")));
        }
        assertEquals(List.of(2, 3), List.of(JsonPath.<Integer>read(events.get(1), "$.payload.correctCount"), JsonPath.<Integer>read(events.get(1), "$.payload.total")));
    }

    @Test
    void refusesAWrongPeriodAnOldRevisionAndAnUnfinishedDraft() throws Exception {
        plan(plan, learner, tutor, "AS2", "CONFIRMED", null);
        String draft = draft(topic("AS2", "Đại số"), 1);
        long events = jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single();
        int now = revision(draft);

        UUID foreign = UUID.randomUUID();
        plan(foreign, learner, UUID.randomUUID(), "AS2", "CONFIRMED", null);
        send(draft, foreign, now, true).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));
        UUID other = UUID.randomUUID();
        plan(other, learner, tutor, "AS2B", "CONFIRMED", null);
        send(draft, other, now, true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PLAN_MISMATCH"));
        send(draft, plan, now - 1, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));

        plan(plan, learner, tutor, "AS2", "HOAN_TAT_NGHIA_VU", null);
        send(draft, plan, now, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_NOT_ACTIVE"));
        settings(draft, "\"kind\":\"FINAL\""); // a final exam may come after the last session

        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{}}").andExpect(status().isCreated());
        send(draft, plan, revision(draft), true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DRAFT_INVALID"))
                .andExpect(jsonPath("$.details[*].code", hasItem("CONTENT_MISSING"))).andExpect(jsonPath("$.details[0].position").value(2));

        call(get(API + "/exams?planId=" + plan), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
        assertEquals(events, jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single());
        List<String> questions = read(call(get(API + "/drafts/" + draft), tutor, "TUTOR", null), "$.questions[*].id");
        call(post(API + "/drafts/" + draft + "/questions/bulk"), tutor, "TUTOR",
                "{\"revision\":%d,\"action\":\"DELETE\",\"ids\":[\"%s\"]}".formatted(revision(draft), questions.get(1))).andExpect(status().isOk());
        send(draft, plan, revision(draft), true).andExpect(status().isCreated());
    }

    ResultActions send(String draft, int revision, UUID request) throws Exception {
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR",
                "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":true}".formatted(request, plan, revision));
    }

    /** The answer may get lost on the way to the browser, and the tutor presses the button again. */
    @Test
    void theSameRequestSentAgainIsOneExam() throws Exception {
        plan(plan, learner, tutor, "AS4", "CONFIRMED", null);
        String draft = draft(topic("AS4", "Đại số"), 1);
        int revision = revision(draft);
        UUID request = UUID.randomUUID();
        List<Future<String>> answers = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) answers.add(pool.submit(() -> read(send(draft, revision, request).andExpect(status().isCreated()), "$.examId")));
        }
        String exam = answers.getFirst().get();
        for (Future<String> answer : answers) assertEquals(exam, answer.get());
        settings(draft, "\"title\":\"Đổi tên\"");
        send(draft, revision, request).andExpect(status().isCreated()).andExpect(jsonPath("$.examId").value(exam)); // the draft has moved on since

        call(get(API + "/exams?planId=" + plan), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(1)));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM outbox WHERE event_key = ?").param(exam).query(Integer.class).single());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM draft_versions WHERE draft_id = ?::uuid").param(draft).query(Integer.class).single());

        // Giving the same draft again on purpose is another request.
        send(draft, revision(draft), UUID.randomUUID()).andExpect(status().isCreated());
        call(get(API + "/exams?planId=" + plan), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(2)));
        send(draft, revision(draft), null).andExpect(status().isBadRequest());
    }

    /** Everything the learner notices about the exam is in `more`. */
    ResultActions send(String draft, int revision, UUID request, UUID to, String more) throws Exception {
        return call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR",
                "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d%s}".formatted(request, to, revision, more));
    }

    /** The browser asks again after the due time, with booking down and the draft put away: the exam was assigned all the same. */
    @Test
    void aRequestThatWasDoneIsAnsweredWhateverHappenedSince() throws Exception {
        plan(plan, learner, tutor, "AS5", "CONFIRMED", null);
        String draft = draft(topic("AS5", "Đại số"), 1);
        int revision = revision(draft);
        UUID request = UUID.randomUUID();
        String due = Instant.now().plusSeconds(3).toString();
        String more = ",\"shuffleOptions\":true,\"dueAt\":\"" + due + "\"";
        String exam = read(send(draft, revision, request, plan, more).andExpect(status().isCreated()), "$.examId");
        settings(draft, "\"status\":\"ARCHIVED\"");
        when(booking.plan(any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x"));
        when(booking.chain(any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x"));
        Thread.sleep(Math.max(0, Instant.parse(due).toEpochMilli() - System.currentTimeMillis() + 50));

        send(draft, revision, request, plan, more).andExpect(status().isCreated()).andExpect(jsonPath("$.examId").value(exam));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM exams WHERE tutor_id = ?").param(tutor).query(Integer.class).single());

        // Still only for the tutor whose draft it is, and a new request is checked as before.
        call(post(API + "/drafts/" + draft + "/assign"), UUID.randomUUID(), "TUTOR",
                "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d%s}".formatted(request, plan, revision, more)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DRAFT_NOT_FOUND"));
        send(draft, revision, UUID.randomUUID(), plan, more).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_ARCHIVED"));
        settings(draft, "\"status\":\"ACTIVE\"");
        send(draft, revision(draft), UUID.randomUUID(), plan, ",\"shuffleOptions\":true").andExpect(status().isServiceUnavailable());
    }

    @Test
    void anIdUsedForOtherContentIsRefusedInsteadOfAnsweredWithTheOldExam() throws Exception {
        plan(plan, learner, tutor, "AS6", "CONFIRMED", null);
        UUID other = UUID.randomUUID();
        plan(other, UUID.randomUUID(), tutor, "AS6", "CONFIRMED", null);
        String topic = topic("AS6", "Đại số");
        String draft = draft(topic, 1);
        int revision = revision(draft);
        UUID request = UUID.randomUUID();
        Instant open = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS);
        String times = ",\"openAt\":\"" + open + "\",\"dueAt\":\"" + open.plusSeconds(3600) + "\"";
        String same = ",\"shuffleOptions\":true" + times;
        String exam = read(send(draft, revision, request, plan, same).andExpect(status().isCreated()), "$.examId");

        // The same content in another form: the offset of Vietnam, the default written out.
        send(draft, revision, request, plan, ",\"shuffleOptions\":true,\"answerPolicy\":\"AFTER_SUBMIT\",\"openAt\":\"" + open.atOffset(ZoneOffset.ofHours(7))
                + "\",\"dueAt\":\"" + open.plusSeconds(3600) + "\"").andExpect(status().isCreated()).andExpect(jsonPath("$.examId").value(exam));
        // The due time of the exam may move afterwards; the request stays what it was.
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"dueAt\":\"" + open.plusSeconds(7200) + "\"}").andExpect(status().isOk());
        send(draft, revision, request, plan, same).andExpect(status().isCreated()).andExpect(jsonPath("$.examId").value(exam));

        String another = draft(topic, 1);
        List<ResultActions> different = List.of(
                send(another, revision(another), request, plan, same),
                send(draft, revision, request, other, same),
                send(draft, revision + 1, request, plan, same),
                send(draft, revision, request, plan, ",\"shuffleOptions\":false" + times),
                send(draft, revision, request, plan, ",\"shuffleOptions\":true"),
                send(draft, revision, request, plan, same.replace(open.plusSeconds(3600).toString(), open.plusSeconds(3660).toString())),
                send(draft, revision, request, plan, same + ",\"answerPolicy\":\"WHEN_RELEASED\""));
        for (ResultActions r : different) r.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_ID_REUSED"));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM exams WHERE tutor_id = ?").param(tutor).query(Integer.class).single());
    }

    /** Two drafts have two locks, so only the unique index stands between these requests. */
    @Test
    void theSameIdForTwoDraftsAtOnceIsOneExamAndOneRefusal() throws Exception {
        plan(plan, learner, tutor, "AS7", "CONFIRMED", null);
        String topic = topic("AS7", "Đại số");
        List<String> drafts = List.of(draft(topic, 1), draft(topic, 1));
        int revision = revision(drafts.get(0));
        assertEquals(revision, revision(drafts.get(1)));
        CyclicBarrier together = new CyclicBarrier(2);
        when(booking.chain(plan)).thenAnswer(i -> {
            together.await(10, SECONDS); // both have looked for the id and found nothing
            return List.of(booking.plan(plan));
        });
        UUID request = UUID.randomUUID();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> answers = drafts.stream().map(d -> pool.submit(() -> send(d, revision, request).andReturn().getResponse().getStatus())).toList();
            assertEquals(List.of(201, 409), List.of(answers.get(0).get(), answers.get(1).get()).stream().sorted().toList());
        }
        assertEquals(1, jdbc.sql("SELECT count(*) FROM exams WHERE tutor_id = ?").param(tutor).query(Integer.class).single());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM draft_versions v JOIN exam_drafts d ON d.id = v.draft_id WHERE d.tutor_id = ?").param(tutor)
                .query(Integer.class).single()); // the refused one left nothing behind
    }

    @Test
    void assigningWaitsForAChangeInProgressAndRefusesTheOldRevision() throws Exception {
        plan(plan, learner, tutor, "AS3", "CONFIRMED", null);
        String draft = draft(topic("AS3", "Đại số"), 1);
        int before = revision(draft);
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            // What an autosave or a restore does: lock the draft, change a question, count the change.
            Future<Integer> assigned = new TransactionTemplate(transactions).execute(tx -> {
                jdbc.sql("SELECT id FROM exam_drafts WHERE id = ?::uuid FOR UPDATE").param(draft).query(UUID.class).single();
                Future<Integer> waiting = pool.submit(() -> send(draft, plan, before, true).andReturn().getResponse().getStatus());
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                assertFalse(waiting.isDone());
                jdbc.sql("UPDATE draft_questions SET content = 'Câu vừa sửa' WHERE draft_id = ?::uuid").param(draft).update();
                jdbc.sql("UPDATE exam_drafts SET revision = revision + 1 WHERE id = ?::uuid").param(draft).update();
                return waiting;
            });
            assertEquals(409, assigned.get(10, SECONDS));
        }
        String exam = read(send(draft, plan, revision(draft), true).andExpect(status().isCreated()), "$.examId");
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(jsonPath("$.items[0].content").value("Câu vừa sửa"));
    }
}
