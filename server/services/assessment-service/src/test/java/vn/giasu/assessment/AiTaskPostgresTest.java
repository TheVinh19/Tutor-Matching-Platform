package vn.giasu.assessment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.giasu.assessment.ai.AiClient.Cell;
import vn.giasu.assessment.ai.AiClient.GenerateRequest;
import vn.giasu.assessment.ai.AiClient.Plan;
import vn.giasu.assessment.ai.AiClient.PlanRequest;
import vn.giasu.assessment.ai.AiClient.Question;
import vn.giasu.assessment.ai.AiClient.Topic;
import vn.giasu.assessment.ai.AiClient.Weight;
import vn.giasu.assessment.ai.AiClient.Written;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.common.web.ApiException;

/** T-07: AI writes questions in the background. Tasks run one after another here, so a later one ends after an earlier one. */
class AiTaskPostgresTest extends ApiPostgresTest {
    static final AtomicInteger NUMBER = new AtomicInteger();

    @Autowired AiTasks tasks;
    final UUID tutor = UUID.randomUUID();
    final List<GenerateRequest> asked = Collections.synchronizedList(new ArrayList<>());
    final CountDownLatch asking = new CountDownLatch(1);
    final CountDownLatch mayAnswer = new CountDownLatch(1);

    /** What ai-service sends for this request, without the last `missing` questions. */
    static Written written(GenerateRequest r, int missing) {
        List<Question> all = new ArrayList<>();
        for (Cell c : r.spec().cells()) {
            for (int i = 0; i < c.count(); i++) {
                all.add(new Question("Câu AI " + NUMBER.incrementAndGet(), List.of("1", "2", "3", "4"), "B", "Vì vậy", c.topic(), c.difficulty()));
            }
        }
        Cell last = r.spec().cells().getLast();
        return new Written(all.subList(0, all.size() - missing), missing == 0 ? List.of() : List.of(new Cell(last.topic(), last.difficulty(), missing)), "MOCK", "mock");
    }

    void aiWrites(int missing) {
        doAnswer(i -> {
            asked.add(i.getArgument(0));
            return written(i.getArgument(0), missing);
        }).when(ai).generate(any());
    }

    /** The one thread of the pool is free for the next test, however this one ended. */
    @AfterEach
    void release() { mayAnswer.countDown(); }

    /** AI answers only once mayAnswer is opened. */
    void aiWaits() {
        doAnswer(i -> {
            asked.add(i.getArgument(0));
            asking.countDown();
            assertTrue(mayAnswer.await(20, SECONDS));
            return written(i.getArgument(0), 0);
        }).when(ai).generate(any());
    }

    /** A draft of four questions to write, half easy, about the topics named. */
    String draft(String subject, String... topics) throws Exception {
        String id = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"" + subject + "\",\"levelCode\":\"THCS\",\"grade\":9}")
                .andExpect(status().isCreated()), "$.draft.id");
        List<String> chosen = new ArrayList<>();
        for (String t : topics) chosen.add("{\"topicId\":\"" + topic(subject, t) + "\",\"weight\":1}");
        settings(id, "\"config\":{\"questionCount\":4,\"easy\":50,\"medium\":25,\"hard\":25,\"topics\":[" + String.join(",", chosen) + "],\"note\":\"Bài thực tế\"}");
        return id;
    }

    void settings(String draft, String fields) throws Exception {
        call(patch(API + "/drafts/" + draft), tutor, "TUTOR", "{\"revision\":" + revision(draft) + "," + fields + "}").andExpect(status().isOk());
    }

    ResultActions view(String draft) throws Exception { return call(get(API + "/drafts/" + draft), tutor, "TUTOR", null); }

    int revision(String draft) throws Exception { return read(view(draft), "$.draft.revision"); }

    void write(String draft, String content) throws Exception {
        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"content\":\"" + content + "\"}}").andExpect(status().isCreated());
    }

    ResultActions send(String draft, UUID request, String more) throws Exception {
        return call(post(API + "/drafts/" + draft + "/ai-tasks"), tutor, "TUTOR", "{\"clientRequestId\":\"" + request + "\",\"action\":\"GENERATE\"" + more + "}");
    }

    String start(String draft) throws Exception { return read(send(draft, UUID.randomUUID(), "").andExpect(status().isAccepted()), "$.taskId"); }

    ResultActions task(String id) throws Exception { return call(get(API + "/ai-tasks/" + id), tutor, "TUTOR", null).andExpect(status().isOk()); }

    /** The task once it is over. */
    ResultActions over(String id) throws Exception {
        for (int i = 0; i < 200 && read(task(id), "$.task.status").equals("RUNNING"); i++) Thread.sleep(25);
        return task(id);
    }

    ResultActions work(String draft) throws Exception { return call(get(API + "/drafts/" + draft + "/ai-tasks"), tutor, "TUTOR", null).andExpect(status().isOk()); }

    ResultActions cancel(String id) throws Exception { return call(post(API + "/ai-tasks/" + id + "/cancel"), tutor, "TUTOR", null); }

    ResultActions decide(String task, List<String> accept, List<String> reject) throws Exception {
        return call(post(API + "/ai-tasks/" + task + "/proposals/decide"), tutor, "TUTOR",
                "{\"accept\":[%s],\"reject\":[%s]}".formatted(DraftApiPostgresTest.quoted(accept), DraftApiPostgresTest.quoted(reject)));
    }

    /** A draft with one question of the tutor and four proposals; returns the task. */
    String proposed(String draft) throws Exception {
        write(draft, "Câu của tôi");
        aiWrites(0);
        String task = start(draft);
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.proposals", hasSize(4)));
        return task;
    }

    @Test
    void anEmptyDraftGetsTheQuestionsAtOnceAndTheyMustBeRead() throws Exception {
        String draft = draft("AI1", "Đại số", "Hình học");
        int before = revision(draft);
        List<Object> seenFromAi = new ArrayList<>();
        doAnswer(i -> {
            asked.add(i.getArgument(0));
            // Outside a transaction, or a connection would be held for minutes; and only after the task was committed.
            seenFromAi.add(TransactionSynchronizationManager.isActualTransactionActive());
            seenFromAi.add(jdbc.sql("SELECT status FROM ai_tasks WHERE draft_id = ?::uuid").param(draft).query(String.class).single());
            return written(i.getArgument(0), 0);
        }).when(ai).generate(any());
        String task = start(draft);
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.task.requested").value(4))
                .andExpect(jsonPath("$.task.produced").value(4)).andExpect(jsonPath("$.task.simulated").value(true)).andExpect(jsonPath("$.proposals", hasSize(0)));
        assertEquals(List.of(false, "RUNNING"), seenFromAi);
        view(draft).andExpect(jsonPath("$.questions", hasSize(4))).andExpect(jsonPath("$.draft.revision").value(before + 1))
                .andExpect(jsonPath("$.questions[*].reviewed", everyItem(is(false)))).andExpect(jsonPath("$.questions[*].origin", everyItem(is("AI"))))
                .andExpect(jsonPath("$.questions[*].lastChangedBy", everyItem(is("AI")))).andExpect(jsonPath("$.questions[*].aiTaskId", everyItem(is(task))))
                .andExpect(jsonPath("$.questions[*].position", contains(1, 2, 3, 4))).andExpect(jsonPath("$.questions[0].topic").value("Đại số"))
                .andExpect(jsonPath("$.questions[0].correct").value("B")).andExpect(jsonPath("$.questions[3].topic").value("Hình học"));
        call(get(API + "/drafts/" + draft + "/validation"), tutor, "TUTOR", null).andExpect(jsonPath("$.issues[*].code", hasItem("NOT_REVIEWED")));

        GenerateRequest r = asked.getFirst();
        assertEquals(List.of(tutor, "TUTOR", "AI1", "THCS", 9, "Bài thực tế"),
                List.of(r.userId(), r.role(), r.spec().subject(), r.spec().level(), r.spec().grade(), r.spec().message()));
        assertEquals(List.of("Đại số", "Hình học"), r.spec().topics().stream().map(Topic::name).toList());
        assertEquals(4, r.spec().cells().stream().mapToInt(Cell::count).sum());
        assertEquals(2, r.spec().cells().stream().filter(c -> c.difficulty() == 1).mapToInt(Cell::count).sum());
        assertFalse(r.toString().contains(draft), "ai-service gets no ids of ours");
    }

    @Test
    void aDraftThatHasQuestionsGetsProposalsAndStaysAsItIs() throws Exception {
        String draft = draft("AI2", "Đại số");
        write(draft, "Câu của tôi");
        int before = revision(draft);
        aiWrites(0);
        String task = start(draft);
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.proposals", hasSize(4)))
                .andExpect(jsonPath("$.proposals[*].status", everyItem(is("PENDING")))).andExpect(jsonPath("$.proposals[*].op", everyItem(is("ADD"))))
                .andExpect(jsonPath("$.proposals[0].after.topic").value("Đại số")).andExpect(jsonPath("$.proposals[0].after.options", contains("1", "2", "3", "4")));
        view(draft).andExpect(jsonPath("$.questions", hasSize(1))).andExpect(jsonPath("$.draft.revision").value(before));
        assertEquals(List.of("Câu của tôi"), asked.getFirst().avoid());

        // After a reload the page finds what still waits. More questions must differ from those too.
        work(draft).andExpect(jsonPath("$.task.id").value(task)).andExpect(jsonPath("$.proposals", hasSize(4)));
        over(start(draft));
        assertEquals(5, asked.getLast().avoid().size());
        work(draft).andExpect(jsonPath("$.proposals", hasSize(8)));
    }

    @Test
    void whetherTheDraftIsEmptyIsDecidedWhenTheAnswerComes() throws Exception {
        String draft = draft("AI3", "Đại số");
        aiWaits();
        String task = start(draft);
        assertTrue(asking.await(10, SECONDS));
        write(draft, "Viết trong lúc chờ"); // the tutor can go on working
        mayAnswer.countDown();
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.proposals", hasSize(4)));
        view(draft).andExpect(jsonPath("$.questions[*].content", contains("Viết trong lúc chờ")));
    }

    @Test
    void aProposalAcceptedByItselfCountsAsReadSeveralAtOnceDoNot() throws Exception {
        String draft = draft("AI4", "Đại số");
        String task = proposed(draft);
        List<String> ids = read(task(task), "$.proposals[*].id");
        List<String> texts = read(task(task), "$.proposals[*].after.content");
        int before = revision(draft);

        decide(task, ids.subList(1, 2), List.of()).andExpect(status().isOk()).andExpect(jsonPath("$.draft.revision").value(before + 1))
                .andExpect(jsonPath("$.questions[*].content", contains("Câu của tôi", texts.get(1)))).andExpect(jsonPath("$.questions[1].reviewed").value(true))
                .andExpect(jsonPath("$.questions[1].origin").value("AI")).andExpect(jsonPath("$.questions[1].aiTaskId").value(task))
                .andExpect(jsonPath("$.results", hasSize(1))).andExpect(jsonPath("$.results[0].status").value("ACCEPTED"));
        call(get(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));

        decide(task, List.of(ids.get(3), ids.get(0)), List.of(ids.get(2))).andExpect(jsonPath("$.questions[*].content", contains("Câu của tôi", texts.get(1), texts.get(0), texts.get(3))))
                .andExpect(jsonPath("$.questions[*].reviewed", contains(true, true, false, false)))
                .andExpect(jsonPath("$.results[*].status", contains("ACCEPTED", "REJECTED", "ACCEPTED")));
        call(get(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", null).andExpect(jsonPath("$[*].reason", contains("BEFORE_AI")))
                .andExpect(jsonPath("$[0].questionCount").value(2));
        task(task).andExpect(jsonPath("$.proposals[*].status", contains("ACCEPTED", "ACCEPTED", "REJECTED", "ACCEPTED")));
        work(draft).andExpect(jsonPath("$.proposals", hasSize(0)));

        // Sent again, or from another tab: what was decided stays.
        int now = revision(draft);
        decide(task, ids, List.of()).andExpect(status().isOk()).andExpect(jsonPath("$.draft.revision").value(now)).andExpect(jsonPath("$.questions", hasSize(4)))
                .andExpect(jsonPath("$.results[*].status", contains("ACCEPTED", "ACCEPTED", "REJECTED", "ACCEPTED")));
        decide(task, List.of(), ids).andExpect(jsonPath("$.questions", hasSize(4))).andExpect(jsonPath("$.results[*].status", contains("ACCEPTED", "ACCEPTED", "REJECTED", "ACCEPTED")));
        decide(task, List.of(UUID.randomUUID().toString()), List.of()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROPOSAL_NOT_FOUND"));
        decide(task, ids.subList(0, 1), ids.subList(0, 1)).andExpect(status().isBadRequest());
        decide(task, List.of(), List.of()).andExpect(status().isBadRequest());
    }

    @Test
    void acceptingMoreThanTheDraftCanHoldDecidesNothing() throws Exception {
        String draft = draft("AI5", "Đại số");
        String task = proposed(draft);
        for (int i = 0; i < 46; i++) write(draft, "Thêm " + i);
        List<String> ids = read(task(task), "$.proposals[*].id");
        decide(task, ids, List.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_FULL"));
        task(task).andExpect(jsonPath("$.proposals[*].status", everyItem(is("PENDING"))));
        decide(task, ids.subList(0, 3), List.of()).andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(50)));
    }

    /** TH-05 */
    @Test
    void missingQuestionsAreNamedAndCanBeAskedForAgain() throws Exception {
        String draft = draft("AI6", "Đại số", "Hình học");
        String geometry = jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'AI6' AND name = 'Hình học'").query(String.class).single();
        aiWrites(1);
        String task = start(draft);
        over(task).andExpect(jsonPath("$.task.status").value("PARTIAL")).andExpect(jsonPath("$.task.requested").value(4)).andExpect(jsonPath("$.task.produced").value(3))
                .andExpect(jsonPath("$.task.result.missing", hasSize(1))).andExpect(jsonPath("$.task.result.missing[0].topicId").value(geometry))
                .andExpect(jsonPath("$.task.result.missing[0].count").value(1));
        view(draft).andExpect(jsonPath("$.questions", hasSize(3)));
        int difficulty = read(task(task), "$.task.result.missing[0].difficulty");

        settings(draft, "\"config\":{\"questionCount\":30}"); // the settings may have changed since
        aiWrites(0);
        String more = read(send(draft, UUID.randomUUID(), ",\"missingOf\":\"" + task + "\"").andExpect(status().isAccepted()), "$.taskId");
        over(more).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.task.requested").value(1)).andExpect(jsonPath("$.proposals", hasSize(1)));
        GenerateRequest r = asked.getLast();
        assertEquals(List.of(new Cell("t1", difficulty, 1)), r.spec().cells());
        assertEquals("Hình học", r.spec().topics().getFirst().name());
        assertEquals("Bài thực tế", r.spec().message());
        assertNotEquals(asked.getFirst().operationId(), r.operationId(), "asking again is another use");
        send(draft, UUID.randomUUID(), ",\"missingOf\":\"" + more + "\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOTHING_MISSING"));
        String other = draft("AI6B", "Đại số");
        send(other, UUID.randomUUID(), ",\"missingOf\":\"" + task + "\"").andExpect(status().isNotFound());
    }

    /** TH-09, TH-10 */
    @Test
    void aFailureLeavesTheDraftAloneAndSaysWhy() throws Exception {
        String draft = draft("AI7", "Đại số");
        int before = revision(draft);
        doThrow(new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", "Bạn đã dùng hết 10 lượt hôm nay",
                Map.of("resetAt", "2026-12-26T00:00:00+07:00"))).when(ai).generate(any());
        over(start(draft)).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("DAILY_LIMIT"))
                .andExpect(jsonPath("$.task.message").value("Bạn đã dùng hết 10 lượt hôm nay")).andExpect(jsonPath("$.task.produced").value(0))
                .andExpect(jsonPath("$.task.result.resetAt").value("2026-12-26T00:00:00+07:00"));
        doThrow(new IllegalStateException("không ai được thấy câu này")).when(ai).generate(any());
        over(start(draft)).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.task.message").value(org.hamcrest.Matchers.not(containsString("không ai được thấy"))));
        view(draft).andExpect(jsonPath("$.questions", hasSize(0))).andExpect(jsonPath("$.draft.revision").value(before));

        // Writing by hand and assigning go on without AI.
        UUID plan = UUID.randomUUID();
        plan(plan, UUID.randomUUID(), tutor, "AI7", "CONFIRMED", null);
        String topic = jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'AI7'").query(String.class).single();
        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", """
                {"question":{"topicId":"%s","difficulty":1,"content":"Tự viết","options":["1","2","3","4"],"correct":"A"}}""".formatted(topic)).andExpect(status().isCreated());
        call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":true}".formatted(plan, revision(draft)))
                .andExpect(status().isCreated());
    }

    @Test
    void oneTaskAtATimeForADraftAndADoubleClickIsOneTask() throws Exception {
        String draft = draft("AI8", "Đại số");
        aiWaits();
        UUID request = UUID.randomUUID();
        String task = read(send(draft, request, "").andExpect(status().isAccepted()), "$.taskId");
        send(draft, request, "").andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").value(task));
        send(draft, UUID.randomUUID(), "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_RUNNING"));
        work(draft).andExpect(jsonPath("$.task.id").value(task)).andExpect(jsonPath("$.task.status").value("RUNNING"));
        mayAnswer.countDown();
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        send(draft, request, "").andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").value(task));
        over(start(draft)).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        verify(ai, times(2)).generate(any());
    }

    @Test
    void whatComesAfterATaskWasCancelledIsDropped() throws Exception {
        String draft = draft("AI9", "Đại số");
        String waiting = draft("AI9B", "Đại số");
        int before = revision(draft);
        aiWaits();
        String task = start(draft);
        assertTrue(asking.await(10, SECONDS));
        String behind = start(waiting); // its turn has not come, so AI has not been asked
        cancel(behind).andExpect(status().isOk()).andExpect(jsonPath("$.task.status").value("CANCELLED"));
        cancel(task).andExpect(status().isOk()).andExpect(jsonPath("$.task.status").value("CANCELLED"));
        mayAnswer.countDown();
        String next = start(waiting);
        over(next).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        task(task).andExpect(jsonPath("$.task.status").value("CANCELLED")).andExpect(jsonPath("$.task.produced").value(0)).andExpect(jsonPath("$.proposals", hasSize(0)));
        view(draft).andExpect(jsonPath("$.questions", hasSize(0))).andExpect(jsonPath("$.draft.revision").value(before));
        verify(ai, times(2)).generate(any()); // not for the one cancelled in the queue
        cancel(next).andExpect(status().isOk()).andExpect(jsonPath("$.task.status").value("SUCCEEDED")); // too late to cancel
    }

    @Test
    void aFailureAfterATaskWasCancelledDoesNotShow() throws Exception {
        String draft = draft("AI17", "Đại số");
        doAnswer(i -> {
            asking.countDown();
            assertTrue(mayAnswer.await(20, SECONDS));
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI không phản hồi");
        }).when(ai).generate(any());
        String task = start(draft);
        assertTrue(asking.await(10, SECONDS));
        cancel(task).andExpect(jsonPath("$.task.status").value("CANCELLED"));
        mayAnswer.countDown();
        over(start(draft)).andExpect(jsonPath("$.task.status").value("FAILED"));
        task(task).andExpect(jsonPath("$.task.status").value("CANCELLED")).andExpect(jsonPath("$.task.errorCode").isEmpty());
    }

    @Test
    void aTaskWithoutAnEndFailsAfterFiveMinutesAndItsLateAnswerIsDropped() throws Exception {
        String draft = draft("AI10", "Đại số");
        String other = draft("AI10B", "Đại số");
        aiWaits();
        String task = start(draft);
        assertTrue(asking.await(10, SECONDS));
        jdbc.sql("UPDATE ai_tasks SET created_at = clock_timestamp() - interval '4 minutes 50 seconds' WHERE id = ?::uuid").param(task).update();
        tasks.failOverdue();
        task(task).andExpect(jsonPath("$.task.status").value("RUNNING"));
        jdbc.sql("UPDATE ai_tasks SET created_at = clock_timestamp() - interval '5 minutes 1 second' WHERE id = ?::uuid").param(task).update();
        tasks.failOverdue(); // the service may have been restarted: nobody is working on it any more
        task(task).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("AI_TIMEOUT"))
                .andExpect(jsonPath("$.task.finishedAt").isNotEmpty());
        mayAnswer.countDown();
        over(start(other)).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        task(task).andExpect(jsonPath("$.task.status").value("FAILED"));
        view(draft).andExpect(jsonPath("$.questions", hasSize(0)));
        over(start(draft)).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
    }

    void startedAgo(String task, String interval) {
        jdbc.sql("UPDATE ai_tasks SET created_at = clock_timestamp() - ?::interval WHERE id = ?::uuid").params(interval, task).update();
    }

    /** failOverdue runs once a minute; nothing here waits for it. */
    @Test
    void anAnswerAfterFiveMinutesIsDroppedBeforeTheJobHasRun() throws Exception {
        for (boolean empty : List.of(true, false)) {
            String draft = draft(empty ? "AI18" : "AI18B", "Đại số");
            if (!empty) write(draft, "Câu của tôi");
            int before = revision(draft);
            CountDownLatch sent = new CountDownLatch(1), answer = new CountDownLatch(1);
            doAnswer(i -> {
                sent.countDown();
                assertTrue(answer.await(20, SECONDS));
                return written(i.getArgument(0), 0);
            }).when(ai).generate(any());
            String task = start(draft);
            assertTrue(sent.await(10, SECONDS));
            startedAgo(task, "5 minutes 1 second");
            answer.countDown();
            over(task).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("AI_TIMEOUT"))
                    .andExpect(jsonPath("$.task.message").isNotEmpty()).andExpect(jsonPath("$.task.finishedAt").isNotEmpty())
                    .andExpect(jsonPath("$.task.produced").value(0)).andExpect(jsonPath("$.proposals", hasSize(0)));
            view(draft).andExpect(jsonPath("$.questions", hasSize(empty ? 0 : 1))).andExpect(jsonPath("$.draft.revision").value(before));
        }
    }

    /** The tutor hears that it took too long, whatever AI had to say after that. */
    @Test
    void aFailureAfterFiveMinutesIsATimeoutToo() throws Exception {
        for (RuntimeException failure : List.of(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI đang bận"), new IllegalStateException("broken"))) {
            String draft = draft(failure instanceof ApiException ? "AI21" : "AI21B", "Đại số");
            CountDownLatch sent = new CountDownLatch(1), answer = new CountDownLatch(1);
            doAnswer(i -> {
                sent.countDown();
                assertTrue(answer.await(20, SECONDS));
                throw failure;
            }).when(ai).generate(any());
            String task = start(draft);
            assertTrue(sent.await(10, SECONDS));
            startedAgo(task, "5 minutes 1 second");
            answer.countDown();
            over(task).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("AI_TIMEOUT"));
        }
    }

    @Test
    void anAnswerJustInTimeIsWritten() throws Exception {
        String draft = draft("AI19", "Đại số");
        aiWaits();
        String task = start(draft);
        assertTrue(asking.await(10, SECONDS));
        startedAgo(task, "4 minutes 50 seconds");
        mayAnswer.countDown();
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        view(draft).andExpect(jsonPath("$.questions", hasSize(4)));
    }

    @Test
    void aTaskThatWaitedFiveMinutesForItsTurnCostsNothing() throws Exception {
        String draft = draft("AI20", "Đại số");
        String waiting = draft("AI20B", "Đại số");
        aiWaits();
        String first = start(draft);
        assertTrue(asking.await(10, SECONDS));
        String behind = start(waiting);
        startedAgo(behind, "5 minutes 1 second");
        mayAnswer.countDown();
        over(behind).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("AI_TIMEOUT"));
        task(first).andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        verify(ai, times(1)).generate(any()); // so ai-service took no use for it
    }

    @Test
    void anArchivedDraftIsNeverWrittenTo() throws Exception {
        String draft = draft("AI11", "Đại số");
        aiWaits();
        String task = start(draft);
        assertTrue(asking.await(10, SECONDS));
        settings(draft, "\"status\":\"ARCHIVED\"");
        mayAnswer.countDown();
        over(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.proposals", hasSize(4)));
        view(draft).andExpect(jsonPath("$.questions", hasSize(0)));
        List<String> ids = read(task(task), "$.proposals[*].id");
        decide(task, ids, List.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_ARCHIVED"));
        send(draft, UUID.randomUUID(), "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_ARCHIVED"));
        settings(draft, "\"status\":\"ACTIVE\"");
        decide(task, ids, List.of()).andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(4)));
    }

    /** The mock's sample text must not reach a learner by accident. */
    @Test
    void sampleQuestionsAreAssignedOnlyWhenTheTutorSaysSo() throws Exception {
        UUID plan = UUID.randomUUID();
        plan(plan, UUID.randomUUID(), tutor, "AI15", "CONFIRMED", null);
        String draft = draft("AI15", "Đại số");
        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", """
                {"question":{"topicId":"%s","difficulty":1,"content":"[Mock] Tính 2 + 3","options":["5","6","7","8"],"correct":"A"}}"""
                .formatted(jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'AI15'").query(String.class).single())).andExpect(status().isCreated());
        String url = API + "/drafts/" + draft + "/assign";
        String body = "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"" + plan + "\",\"revision\":" + revision(draft) + ",\"shuffleOptions\":true";
        for (String more : List.of("}", ",\"acceptMock\":false}")) {
            call(post(url), tutor, "TUTOR", body + more).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MOCK_QUESTIONS"));
        }
        assertEquals(0, jdbc.sql("SELECT count(*) FROM exams WHERE plan_id = ?").param(plan).query(Integer.class).single());
        call(post(url), tutor, "TUTOR", body + ",\"acceptMock\":true}").andExpect(status().isCreated());
    }

    @Test
    void aTopicMergedOrHiddenSinceItWasChosen() throws Exception {
        String draft = draft("AI16", "Đại số");
        String old = jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'AI16'").query(String.class).single();
        String into = topic("AI16", "Đại số và giải tích");
        call(post(API + "/admin/topics/" + old + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + into + "\"}").andExpect(status().isOk());
        aiWrites(1);
        over(start(draft)).andExpect(jsonPath("$.task.status").value("PARTIAL")).andExpect(jsonPath("$.task.result.missing[0].topicId").value(into));
        assertEquals("Đại số và giải tích", asked.getFirst().spec().topics().getFirst().name());
        view(draft).andExpect(jsonPath("$.questions[*].topicId", everyItem(is(into))));
        call(patch(API + "/admin/topics/" + into), admin, "ADMIN", "{\"status\":\"HIDDEN\"}").andExpect(status().isOk());
        send(draft, UUID.randomUUID(), "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOPIC"));
    }

    @Test
    void needsANumberOfQuestionsAndATopic() throws Exception {
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"AI12\",\"levelCode\":\"THCS\"}"), "$.draft.id");
        String topic = topic("AI12", "Đại số");
        for (String config : List.of("{}", "{\"questionCount\":10}", "{\"questionCount\":10,\"topics\":[]}", "{\"topics\":[{\"topicId\":\"" + topic + "\",\"weight\":1}]}")) {
            settings(draft, "\"config\":" + config);
            send(draft, UUID.randomUUID(), "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONFIG_INCOMPLETE"));
        }
        send(draft, UUID.randomUUID(), ",\"action\":\"ERASE\"").andExpect(status().isBadRequest());
        verify(ai, never()).generate(any());
    }

    @Test
    void aSentenceFillsTheFormAndTheTaskGoesOnWithTheSameUse() throws Exception {
        String draft = draft("AI13", "Đại số");
        String geometry = topic("AI13", "Hình học");
        call(post(API + "/admin/topics"), admin, "ADMIN", "{\"subjectCode\":\"AI13\",\"levelCode\":\"THCS\",\"grade\":6,\"name\":\"Số tự nhiên\"}").andExpect(status().isCreated());
        int before = revision(draft);
        List<PlanRequest> plans = new ArrayList<>();
        doAnswer(i -> {
            PlanRequest r = i.getArgument(0);
            plans.add(r);
            String code = r.topics().stream().filter(t -> t.name().equals("Hình học")).findFirst().orElseThrow().code();
            return new Plan(12, 30, 40, 40, 20, List.of(new Weight(code, 3)), "Hình vẽ đơn giản", true);
        }).when(ai).plan(any());
        String url = API + "/drafts/" + draft + "/ai-plan";
        String operation = read(call(post(url), tutor, "TUTOR", "{\"message\":\"12 câu hình học\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMinutes").value(30)).andExpect(jsonPath("$.config.questionCount").value(12)).andExpect(jsonPath("$.config.easy").value(40))
                .andExpect(jsonPath("$.config.topics", hasSize(1))).andExpect(jsonPath("$.config.topics[0].topicId").value(geometry))
                .andExpect(jsonPath("$.config.topics[0].weight").value(3)).andExpect(jsonPath("$.config.note").value("Hình vẽ đơn giản")), "$.operationId");
        PlanRequest p = plans.getFirst();
        assertEquals(List.of(operation, tutor.toString(), "TUTOR", "AI13", 9, "12 câu hình học"),
                List.of(p.operationId().toString(), p.userId().toString(), p.role(), p.subject(), p.grade(), p.message()));
        assertEquals(List.of("Hình học", "Đại số"), p.topics().stream().map(Topic::name).sorted().toList(), "not those of another grade");
        assertEquals(before, revision(draft));

        aiWrites(0);
        over(read(send(draft, UUID.randomUUID(), ",\"operationId\":\"" + operation + "\"").andExpect(status().isAccepted()), "$.taskId"))
                .andExpect(jsonPath("$.task.status").value("SUCCEEDED"));
        assertEquals(operation, asked.getFirst().operationId().toString());

        doThrow(new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", "Hết lượt", Map.of("resetAt", "2026-12-26T00:00:00+07:00"))).when(ai).plan(any());
        call(post(url), tutor, "TUTOR", "{\"message\":\"12 câu\"}").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.details.resetAt").exists());
        call(post(url), tutor, "TUTOR", "{\"message\":\" \"}").andExpect(status().isBadRequest());
        call(post(url), tutor, "TUTOR", "{\"message\":\"" + "x".repeat(1001) + "\"}").andExpect(status().isBadRequest());
        String bare = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"AI13C\",\"levelCode\":\"THCS\"}"), "$.draft.id");
        call(post(API + "/drafts/" + bare + "/ai-plan"), tutor, "TUTOR", "{\"message\":\"12 câu\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_TOPICS"));
    }

    /** TH-18 */
    @Test
    void anotherTutorSeesNothing() throws Exception {
        String draft = draft("AI14", "Đại số");
        String task = proposed(draft);
        String proposal = read(task(task), "$.proposals[0].id");
        UUID other = UUID.randomUUID();
        for (ResultActions r : List.of(call(post(API + "/drafts/" + draft + "/ai-plan"), other, "TUTOR", "{\"message\":\"10 câu\"}"),
                call(post(API + "/drafts/" + draft + "/ai-tasks"), other, "TUTOR", "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"action\":\"GENERATE\"}"),
                call(get(API + "/drafts/" + draft + "/ai-tasks"), other, "TUTOR", null))) {
            r.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DRAFT_NOT_FOUND"));
        }
        for (ResultActions r : List.of(call(get(API + "/ai-tasks/" + task), other, "TUTOR", null), call(post(API + "/ai-tasks/" + task + "/cancel"), other, "TUTOR", null),
                call(post(API + "/ai-tasks/" + task + "/proposals/decide"), other, "TUTOR", "{\"accept\":[\"" + proposal + "\"]}"))) {
            r.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
        }
        call(get(API + "/ai-tasks/" + task), tutor, "LEARNER", null).andExpect(status().isForbidden());
        call(get(API + "/ai-tasks/" + task), null, null, null).andExpect(status().isUnauthorized());
        view(draft).andExpect(jsonPath("$.questions", hasSize(1)));
    }
}
