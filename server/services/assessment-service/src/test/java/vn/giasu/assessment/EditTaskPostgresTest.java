package vn.giasu.assessment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.assessment.ai.AiClient.EditRequest;
import vn.giasu.assessment.ai.AiClient.Edited;
import vn.giasu.assessment.ai.AiClient.Intent;
import vn.giasu.assessment.ai.AiClient.IntentRequest;
import vn.giasu.assessment.ai.AiClient.Item;
import vn.giasu.assessment.ai.AiClient.Remark;
import vn.giasu.assessment.ai.AiClient.ReviewRequest;
import vn.giasu.assessment.ai.AiClient.Reviewed;
import vn.giasu.assessment.ai.AiClient.Target;
import vn.giasu.assessment.ai.AiClient.Topic;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.questions.QuestionBank;
import vn.giasu.common.web.ApiException;

/** T-08: AI changes only what the tutor named, and only after the tutor accepted it. ai-service is played by one that sends more than it may. */
class EditTaskPostgresTest extends ApiPostgresTest {
    @Autowired AiTasks aiTasks;
    final UUID tutor = UUID.randomUUID();
    final List<EditRequest> asked = Collections.synchronizedList(new ArrayList<>());
    final CountDownLatch asking = new CountDownLatch(1);
    final CountDownLatch mayAnswer = new CountDownLatch(1);

    @AfterEach
    void release() { mayAnswer.countDown(); }

    /** Everything about the question changed, whatever was allowed. */
    static Target all(String ref) {
        return new Target(ref, "Mới " + ref, List.of("m1 " + ref, "m2", "m3", "m4"), "C", "Giải mới " + ref, "t1", 3);
    }

    /** Changes to the questions asked for, and to some nobody asked for. */
    void aiChanges(Function<EditRequest, List<Target>> changes) {
        doAnswer(i -> {
            EditRequest r = i.getArgument(0);
            asked.add(r);
            return new Edited(changes.apply(r), List.of(), "MOCK", "mock");
        }).when(ai).edit(any());
    }

    void aiChangesEverything() {
        aiChanges(r -> Stream.concat(r.targets().stream().map(t -> all(t.ref())), Stream.of(all("q1"), all("q2"), all("q49"), all("t1"))).toList());
    }

    /** A draft with `n` read questions of the bank, right answer A. */
    String draft(String subject, int n) throws Exception {
        bank(subject, n);
        String id = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"" + subject + "\",\"levelCode\":\"THCS\",\"grade\":9}")
                .andExpect(status().isCreated()), "$.draft.id");
        call(post(API + "/drafts/" + id + "/pick-from-bank"), tutor, "TUTOR", "{\"count\":" + n + "}").andExpect(status().isOk());
        return id;
    }

    ResultActions view(String draft) throws Exception { return call(get(API + "/drafts/" + draft), tutor, "TUTOR", null); }

    int revision(String draft) throws Exception { return read(view(draft), "$.draft.revision"); }

    List<String> ids(String draft) throws Exception { return read(view(draft), "$.questions[*].id"); }

    /** Each question as it is stored, to the last byte. */
    Map<String, String> rows(String draft) {
        return jdbc.sql("SELECT id::text AS id, to_jsonb(q)::text AS row FROM draft_questions q WHERE draft_id = ?::uuid").param(draft)
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getString(2))).list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** One question with what the tutor sees of it. */
    ResultActions question(String draft, String id, String fields) throws Exception {
        int version = this.<List<Integer>>value(draft, "$.questions[?(@.id=='" + id + "')].version").getFirst();
        return call(patch(API + "/drafts/" + draft + "/questions/" + id), tutor, "TUTOR", "{\"version\":" + version + "," + fields + "}").andExpect(status().isOk());
    }

    <T> T value(String draft, String path) throws Exception { return read(view(draft), path); }

    String text(String draft, String id, String field) throws Exception { return String.valueOf(this.<List<Object>>value(draft, "$.questions[?(@.id=='" + id + "')]." + field).getFirst()); }

    void bulk(String draft, String action, List<String> ids) throws Exception {
        call(post(API + "/drafts/" + draft + "/questions/bulk"), tutor, "TUTOR", "{\"revision\":%d,\"action\":\"%s\",\"ids\":[%s]}"
                .formatted(revision(draft), action, DraftApiPostgresTest.quoted(ids))).andExpect(status().isOk());
    }

    ResultActions send(String draft, String action, List<String> ids, String more) throws Exception {
        return call(post(API + "/drafts/" + draft + "/ai-tasks"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"action\":\"%s\",\"questionIds\":[%s]%s}"
                .formatted(UUID.randomUUID(), action, DraftApiPostgresTest.quoted(ids), more));
    }

    ResultActions task(String id) throws Exception { return call(get(API + "/ai-tasks/" + id), tutor, "TUTOR", null).andExpect(status().isOk()); }

    /** Starts the task and waits until it is over; returns its id. */
    String done(String draft, String action, List<String> ids) throws Exception {
        String id = read(send(draft, action, ids, ",\"instruction\":\"đổi số\"").andExpect(status().isAccepted()), "$.taskId");
        for (int i = 0; i < 200 && read(task(id), "$.task.status").equals("RUNNING"); i++) Thread.sleep(25);
        return id;
    }

    ResultActions work(String draft) throws Exception { return call(get(API + "/drafts/" + draft + "/ai-tasks"), tutor, "TUTOR", null).andExpect(status().isOk()); }

    ResultActions decide(String task, List<String> accept, List<String> reject, String more) throws Exception {
        return call(post(API + "/ai-tasks/" + task + "/proposals/decide"), tutor, "TUTOR",
                "{\"accept\":[%s],\"reject\":[%s]%s}".formatted(DraftApiPostgresTest.quoted(accept), DraftApiPostgresTest.quoted(reject), more));
    }

    List<String> proposals(String task) throws Exception { return read(task(task), "$.proposals[*].id"); }

    @Test
    void tenOfThirtyAreReplacedAndTheOthersStayToTheLastByte() throws Exception {
        String draft = draft("ED1", 30);
        List<String> ids = ids(draft), chosen = ids.subList(10, 20);
        Map<String, String> before = rows(draft);
        aiChangesEverything();
        String task = done(draft, "REPLACE", chosen);
        task(task).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.task.kind").value("REPLACE"))
                .andExpect(jsonPath("$.task.requested").value(10)).andExpect(jsonPath("$.task.produced").value(10))
                .andExpect(jsonPath("$.proposals[*].questionId", is(chosen))).andExpect(jsonPath("$.proposals[*].op", everyItem(is("UPDATE"))))
                .andExpect(jsonPath("$.proposals[0].action").value("REPLACE")).andExpect(jsonPath("$.proposals[0].instruction").value("đổi số"))
                .andExpect(jsonPath("$.proposals[0].before").doesNotExist());
        assertEquals(before, rows(draft), "nothing changes before the tutor accepts");

        int revision = revision(draft);
        decide(task, proposals(task), List.of(), "").andExpect(status().isOk()).andExpect(jsonPath("$.results[*].status", everyItem(is("ACCEPTED"))))
                .andExpect(jsonPath("$.questions", hasSize(30))).andExpect(jsonPath("$.draft.revision").value(revision + 1));
        Map<String, String> after = rows(draft);
        assertEquals(ids, ids(draft));
        for (String id : ids) assertEquals(!chosen.contains(id), before.get(id).equals(after.get(id)), id);
        view(draft).andExpect(jsonPath("$.questions[10].content").value("Mới q11")).andExpect(jsonPath("$.questions[10].correct").value("C"))
                .andExpect(jsonPath("$.questions[10].version").value(revision + 1)).andExpect(jsonPath("$.questions[10].lastChangedBy").value("AI"))
                .andExpect(jsonPath("$.questions[10].aiTaskId").value(task)).andExpect(jsonPath("$.questions[10].origin").value("AI"))
                .andExpect(jsonPath("$.questions[10].sourceQuestionId").value(nullValue()));

        EditRequest r = asked.getFirst();
        assertEquals(chosen.size(), r.targets().size());
        assertEquals(List.of("q11", "q12"), r.targets().stream().map(Target::ref).limit(2).toList());
        assertEquals(20, r.avoid().size(), "the others only as texts to avoid");
        assertEquals(List.of(tutor, "TUTOR", "ED1", "THCS", 9, "REPLACE", "đổi số"),
                List.of(r.userId(), r.role(), r.subject(), r.level(), r.grade(), r.action(), r.instruction()));
        assertFalse(ids.stream().anyMatch(r.toString()::contains) || r.toString().contains(draft), "ai-service gets no ids of ours");
    }

    @Test
    void lockedQuestionsAreOutOfReach() throws Exception {
        String draft = draft("ED2", 30);
        List<String> ids = ids(draft);
        bulk(draft, "LOCK", ids.subList(0, 20));
        Map<String, String> before = rows(draft);
        aiChangesEverything();
        send(draft, "REPLACE", ids, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUESTION_LOCKED"));
        send(draft, "EXPLANATION", ids.subList(19, 22), "").andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("Câu 20 đang khóa")));
        verify(ai, never()).edit(any());

        String task = done(draft, "REPLACE", ids.subList(20, 30));
        assertEquals(10, asked.getFirst().targets().size());
        // Locked after AI was asked: accepting does not get past it, not even by force, and the proposal waits for the lock to go.
        bulk(draft, "LOCK", ids.subList(20, 21));
        List<String> proposals = proposals(task);
        decide(task, proposals, List.of(), overwrite(draft, ids.subList(20, 30))).andExpect(status().isOk()).andExpect(jsonPath("$.results[0].status").value("PENDING"))
                .andExpect(jsonPath("$.results[1].status").value("ACCEPTED"));
        Map<String, String> after = rows(draft);
        ids.subList(0, 20).forEach(id -> assertEquals(before.get(id), after.get(id)));
        assertNotEquals("Mới q21", text(draft, ids.get(20), "content"));
        bulk(draft, "UNLOCK", ids.subList(20, 21));
        decide(task, proposals.subList(0, 1), List.of(), "").andExpect(jsonPath("$.results[0].status").value("ACCEPTED"));
        assertEquals("Mới q21", text(draft, ids.get(20), "content"));
    }

    @Test
    void newWrongOptionsKeepTheQuestionAndTheRightOptionToTheLetter() throws Exception {
        String draft = draft("ED3", 3);
        String id = ids(draft).get(1);
        question(draft, id, "\"content\":\"Tính $2+3$\",\"options\":[\"$4$\",\" $5$ \",\"$6$\",\"$7$\"],\"correct\":\"B\",\"explanation\":\"Cộng được $5$, ai trừ thì ra $4$\"");
        aiChangesEverything();
        String task = done(draft, "DISTRACTORS", List.of(id));
        task(task).andExpect(jsonPath("$.proposals[0].fields", contains("OPTIONS"))).andExpect(jsonPath("$.proposals[0].after.content").value("Tính $2+3$"))
                .andExpect(jsonPath("$.proposals[0].after.options", contains("m1 q2", " $5$ ", "m3", "m4"))).andExpect(jsonPath("$.proposals[0].after.correct").value("B"))
                .andExpect(jsonPath("$.proposals[0].after.difficulty").value(Integer.parseInt(text(draft, id, "difficulty"))))
                .andExpect(jsonPath("$.proposals[0].warning", containsString("nhắc tới")));
        assertEquals(List.of("OPTIONS"), asked.getFirst().allowedFields());
        decide(task, proposals(task), List.of(), "").andExpect(jsonPath("$.questions[1].options", contains("m1 q2", " $5$ ", "m3", "m4")))
                .andExpect(jsonPath("$.questions[1].correct").value("B")).andExpect(jsonPath("$.questions[1].content").value("Tính $2+3$"))
                .andExpect(jsonPath("$.questions[1].explanation").value("Cộng được $5$, ai trừ thì ra $4$")).andExpect(jsonPath("$.questions[1].origin").value("BANK"));

        // "4" within "14" or "4x" is no mention of the option.
        question(draft, id, "\"options\":[\"$4$\",\"$5$\",\"$6$\",\"$7$\"],\"explanation\":\"Vì $14 - 9 = 5$ và $4x$\"");
        task(done(draft, "DISTRACTORS", List.of(id))).andExpect(jsonPath("$.proposals[0].warning").value(nullValue()));
        // Another action names no option at all.
        question(draft, id, "\"explanation\":\"Không phải $4$\"");
        task(done(draft, "EXPLANATION", List.of(id))).andExpect(jsonPath("$.proposals[0].warning").value(nullValue()));
        // And here the explanation that names it goes as well.
        task(done(draft, "ADJUST", List.of(id))).andExpect(jsonPath("$.proposals[0].after.explanation").value("Giải mới q2")).andExpect(jsonPath("$.proposals[0].warning").value(nullValue()));
    }

    @Test
    void everyActionChangesItsOwnFieldsOnly() throws Exception {
        String draft = draft("ED4", 2);
        String id = ids(draft).getFirst();
        Map<String, List<String>> allowed = Map.of("REPLACE", List.of("CONTENT", "OPTIONS", "CORRECT", "EXPLANATION", "TOPIC", "DIFFICULTY"),
                "ADJUST", List.of("CONTENT", "OPTIONS", "CORRECT", "EXPLANATION", "DIFFICULTY"), "EXPLANATION", List.of("EXPLANATION"), "METADATA", List.of("TOPIC", "DIFFICULTY"));
        String own = text(draft, id, "topic");
        String other = own.equals("Đại số") ? "Hình học" : "Đại số";
        aiChanges(r -> List.of(new Target("q1", "Mới", List.of("1", "2", "3", "4"), "C", "Giải mới", r.topics().stream().filter(t -> t.name().equals(other)).map(Topic::code)
                .findFirst().orElse("t1"), Integer.parseInt(difficultyOtherThan(r.targets().getFirst().difficulty())))));
        for (String action : allowed.keySet()) {
            Map<String, String> before = Map.of("CONTENT", text(draft, id, "content"), "OPTIONS", text(draft, id, "options"), "CORRECT", text(draft, id, "correct"),
                    "EXPLANATION", text(draft, id, "explanation"), "TOPIC", own, "DIFFICULTY", text(draft, id, "difficulty"));
            String task = done(draft, action, List.of(id));
            task(task).andExpect(jsonPath("$.proposals[0].fields", containsInAnyOrder(allowed.get(action).toArray())));
            assertEquals(allowed.get(action), asked.getLast().allowedFields());
            decide(task, proposals(task), List.of(), "").andExpect(jsonPath("$.results[0].status").value("ACCEPTED"));
            for (String field : before.keySet()) {
                assertEquals(allowed.get(action).contains(field), !before.get(field).equals(text(draft, id, field.toLowerCase())), action + " " + field);
            }
            call(post(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
            question(draft, id, "\"content\":\"Câu cũ\",\"options\":[\"a\",\"b\",\"c\",\"d\"],\"correct\":\"A\",\"explanation\":\"Giải cũ\",\"difficulty\":1,\"topicId\":\""
                    + this.<List<String>>value(draft, "$.questions[?(@.topic=='" + own + "')].topicId").stream().findFirst().orElseGet(() -> topicId("ED4", own)) + "\"");
        }
        // Topics to choose from only where the topic may change; otherwise the one the question has.
        assertEquals(List.of(own), asked.stream().filter(r -> r.action().equals("EXPLANATION")).findFirst().orElseThrow().topics().stream().map(Topic::name).toList());
        assertEquals(List.of("Hình học", "Đại số"), asked.stream().filter(r -> r.action().equals("METADATA")).findFirst().orElseThrow().topics().stream().map(Topic::name).sorted().toList());
    }

    /** For decide: take AI's version of these questions over what the tutor sees now. */
    String overwrite(String draft, List<String> ids) throws Exception {
        List<String> seen = new ArrayList<>();
        for (String id : ids) seen.add("\"" + id + "\":" + text(draft, id, "version"));
        return ",\"overwrite\":{" + String.join(",", seen) + "}";
    }

    /** AI writes four options and nothing else, so taking its version would throw away what the question has become. */
    @Test
    void aQuestionThatIsNoLongerForAiCannotBeOverwritten() throws Exception {
        String draft = draft("ED25", 1), id = ids(draft).getFirst();
        aiChangesEverything();
        String task = read(send(draft, "EXPLANATION", List.of(id), "").andExpect(status().isAccepted()), "$.taskId");
        for (int i = 0; i < 200 && read(task(task), "$.task.status").equals("RUNNING"); i++) Thread.sleep(25);
        String proposal = jdbc.sql("SELECT id::text FROM ai_proposals WHERE task_id = ?::uuid").param(task).query(String.class).single();
        question(draft, id, "\"type\":\"SHORT_ANSWER\",\"body\":{\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"4\"}]}");
        String row = rows(draft).get(id);
        decide(task, List.of(proposal), List.of(), overwrite(draft, List.of(id))).andExpect(status().isOk()).andExpect(jsonPath("$.results[0].status").value("STALE"));
        assertEquals(row, rows(draft).get(id));
    }

    static String difficultyOtherThan(int d) { return String.valueOf(d % 3 + 1); }

    String topicId(String subject, String name) {
        return jdbc.sql("SELECT id::text FROM topics WHERE subject_code = ? AND name = ?").params(subject, name).query(String.class).single();
    }

    @Test
    void aQuestionEditedWhileAiWorkedKeepsTheHandEdit() throws Exception {
        String draft = draft("ED5", 3);
        List<String> ids = ids(draft);
        doAnswer(i -> {
            asked.add(i.getArgument(0));
            asking.countDown();
            assertTrue(mayAnswer.await(20, SECONDS));
            return new Edited(((EditRequest) i.getArgument(0)).targets().stream().map(t -> all(t.ref())).toList(), List.of(), "MOCK", "mock");
        }).when(ai).edit(any());
        String task = read(send(draft, "EXPLANATION", ids, "").andExpect(status().isAccepted()), "$.taskId");
        assertTrue(asking.await(20, SECONDS));
        question(draft, ids.getFirst(), "\"content\":\"Tôi sửa tay\"");
        bulk(draft, "DELETE", ids.subList(2, 3));
        mayAnswer.countDown();
        for (int i = 0; i < 200 && read(task(task), "$.task.status").equals("RUNNING"); i++) Thread.sleep(25);
        // The deleted question has no card to show a proposal on.
        task(task).andExpect(jsonPath("$.proposals[*].status", contains("STALE", "PENDING"))).andExpect(jsonPath("$.task.produced").value(3));
        work(draft).andExpect(jsonPath("$.proposals[*].status", contains("STALE", "PENDING")));

        String row = rows(draft).get(ids.getFirst());
        List<String> all = jdbc.sql("SELECT id::text FROM ai_proposals WHERE task_id = ?::uuid ORDER BY no").param(task).query(String.class).list();
        decide(task, all, List.of(), "").andExpect(status().isOk()).andExpect(jsonPath("$.results[*].status", contains("STALE", "ACCEPTED", "STALE")));
        assertEquals(row, rows(draft).get(ids.getFirst()), "the hand edit is untouched");
        assertEquals("Giải mới q2", text(draft, ids.get(1), "explanation"));
        // Only one was really taken, so it was read where it was accepted and needs no version to go back to.
        assertEquals("true", text(draft, ids.get(1), "reviewed"));
        call(get(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", null).andExpect(jsonPath("$[*]", hasSize(0)));

        // The tutor wants AI's version after all: the question it was written for comes back with it, or the two would not fit.
        String old = asked.getFirst().targets().getFirst().content();
        String seen = overwrite(draft, ids.subList(0, 1));
        question(draft, ids.getFirst(), "\"content\":\"Sửa tiếp ở tab khác\"");
        row = rows(draft).get(ids.getFirst());
        for (String notSeen : List.of(seen, "", ",\"overwrite\":{}")) {
            decide(task, all.subList(0, 1), List.of(), notSeen).andExpect(status().isOk()).andExpect(jsonPath("$.results[0].status").value("STALE"));
        }
        assertEquals(row, rows(draft).get(ids.getFirst()), "nobody agreed to lose this text");
        decide(task, all.subList(0, 1), List.of(), overwrite(draft, ids.subList(0, 1))).andExpect(jsonPath("$.results[0].status").value("ACCEPTED"));
        call(get(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", null).andExpect(jsonPath("$[*].reason", contains("BEFORE_AI"))); // what was given up
        assertEquals(List.of(old, "Giải mới q1", "AI"), List.of(text(draft, ids.getFirst(), "content"), text(draft, ids.getFirst(), "explanation"), text(draft, ids.getFirst(), "lastChangedBy")));
        decide(task, all.subList(2, 3), List.of(), ",\"overwrite\":{\"" + ids.get(2) + "\":1}").andExpect(jsonPath("$.results[0].status").value("STALE")).andExpect(jsonPath("$.questions", hasSize(2)));
    }

    @Test
    void whatDoesNotTouchTheProposalDoesNotSpoilIt() throws Exception {
        String draft = draft("ED6", 3);
        List<String> ids = ids(draft);
        call(post(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        aiChangesEverything();
        String task = done(draft, "EXPLANATION", ids.subList(0, 1));
        call(put(API + "/drafts/" + draft + "/order"), tutor, "TUTOR", "{\"revision\":%d,\"questionIds\":[%s]}".formatted(revision(draft),
                DraftApiPostgresTest.quoted(List.of(ids.get(2), ids.get(1), ids.get(0))))).andExpect(status().isOk());
        String difficulty = difficultyOtherThan(Integer.parseInt(text(draft, ids.getFirst(), "difficulty")));
        question(draft, ids.getFirst(), "\"difficulty\":" + difficulty);
        jdbc.sql("UPDATE topics SET name = name || ' mới' WHERE subject_code = 'ED6'").update();
        task(task).andExpect(jsonPath("$.proposals[0].status").value("PENDING"));

        // Each part of the question the explanation rests on, and the explanation itself.
        for (String change : List.of("\"content\":\"Khác\"", "\"options\":[\"x\",\"y\",\"z\",\"t\"]", "\"correct\":\"D\"", "\"explanation\":\"Tôi giải\"")) {
            question(draft, ids.getFirst(), change);
            task(task).andExpect(jsonPath("$.proposals[0].status").value("STALE"));
            call(post(API + "/drafts/" + draft + "/versions/1/restore"), tutor, "TUTOR", "{\"revision\":" + revision(draft) + "}").andExpect(status().isOk());
            task(task).andExpect(jsonPath("$.proposals[0].status").value("PENDING"));
        }
        question(draft, ids.getFirst(), "\"difficulty\":" + difficulty);
        decide(task, proposals(task), List.of(), "").andExpect(jsonPath("$.results[0].status").value("ACCEPTED"));
        assertEquals(difficulty, text(draft, ids.getFirst(), "difficulty"), "the tutor's own change of another field stays");
        assertEquals("true", text(draft, ids.getFirst(), "reviewed"));

        // Going back to a version from before is a change like any other.
        task = done(draft, "EXPLANATION", ids.subList(0, 1));
        task(task).andExpect(jsonPath("$.task.produced").value(0)).andExpect(jsonPath("$.task.result.untouched", contains(ids.getFirst())));
        question(draft, ids.getFirst(), "\"explanation\":\"Tôi giải\"");
        task = done(draft, "EXPLANATION", ids.subList(0, 1));
        call(post(API + "/drafts/" + draft + "/versions/1/restore"), tutor, "TUTOR", "{\"revision\":" + revision(draft) + "}").andExpect(status().isOk());
        task(task).andExpect(jsonPath("$.proposals[0].status").value("STALE"));
    }

    @Test
    void onlyWhatWasAcceptedChangesAndSeveralAtOnceMustBeRead() throws Exception {
        String draft = draft("ED7", 5);
        List<String> ids = ids(draft);
        Map<String, String> before = rows(draft);
        aiChangesEverything();
        String task = done(draft, "ADJUST", ids.subList(0, 4));
        List<String> p = proposals(task);
        decide(task, List.of(p.get(0), p.get(2)), List.of(p.get(1)), "").andExpect(jsonPath("$.results[*].status", contains("ACCEPTED", "REJECTED", "ACCEPTED")));
        Map<String, String> after = rows(draft);
        assertEquals(List.of(false, true, false, true, true), ids.stream().map(id -> before.get(id).equals(after.get(id))).toList());
        assertEquals(List.of("false", "false"), List.of(text(draft, ids.get(0), "reviewed"), text(draft, ids.get(2), "reviewed")));
        call(get(API + "/drafts/" + draft + "/versions"), tutor, "TUTOR", null).andExpect(jsonPath("$[*].reason", contains("BEFORE_AI")));
        work(draft).andExpect(jsonPath("$.proposals[*].id", contains(p.get(3))));

        // The same decision again changes nothing, and a rejected proposal cannot be taken afterwards.
        int revision = revision(draft);
        decide(task, List.of(p.get(0), p.get(1)), List.of(), overwrite(draft, ids.subList(0, 2))).andExpect(jsonPath("$.results[*].status", contains("ACCEPTED", "REJECTED")));
        assertEquals(revision, revision(draft));
        assertEquals(after, rows(draft));

        decide(task, List.of(p.get(3)), List.of(), "").andExpect(jsonPath("$.results[0].status").value("ACCEPTED"));
        assertEquals("true", text(draft, ids.get(3), "reviewed"));
    }

    @Test
    void aNewRequestForAQuestionReplacesTheProposalThatWaited() throws Exception {
        String draft = draft("ED8", 3);
        List<String> ids = ids(draft);
        aiChangesEverything();
        String first = done(draft, "EXPLANATION", ids.subList(0, 2));
        String second = done(draft, "ADJUST", ids.subList(1, 3));
        task(first).andExpect(jsonPath("$.proposals[*].status", contains("PENDING", "REJECTED")));
        work(draft).andExpect(jsonPath("$.proposals[*].action", contains("EXPLANATION", "ADJUST", "ADJUST")))
                .andExpect(jsonPath("$.proposals[*].taskId", contains(first, second, second)));
        assertEquals(1, asked.getLast().avoid().size(), "the question that is not to be changed; its waiting proposal says the same");
    }

    @Test
    void whatCannotBeDoneIsRefusedBeforeAiIsAsked() throws Exception {
        String draft = draft("ED9", 3);
        List<String> ids = ids(draft);
        aiChangesEverything();
        send(draft, "REPLACE", List.of(), "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTIONS_REQUIRED"));
        send(draft, "REPLACE", List.of(UUID.randomUUID().toString()), "").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("QUESTION_NOT_FOUND"));
        send(draft, "REPLACE", ids, ",\"instruction\":\"" + "x".repeat(1001) + "\"").andExpect(status().isBadRequest());
        question(draft, ids.get(1), "\"options\":[\"1\",\"\",\"3\",\"4\"]");
        send(draft, "EXPLANATION", ids, "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_INCOMPLETE"))
                .andExpect(jsonPath("$.message", containsString("Câu 2")));
        UUID stranger = UUID.randomUUID();
        call(post(API + "/drafts/" + draft + "/ai-tasks"), stranger, "TUTOR", "{\"clientRequestId\":\"%s\",\"action\":\"REPLACE\",\"questionIds\":[\"%s\"]}"
                .formatted(UUID.randomUUID(), ids.getFirst())).andExpect(status().isNotFound());
        call(post(API + "/drafts/" + draft + "/ai-intent"), stranger, "TUTOR", "{\"message\":\"sửa câu 1\"}").andExpect(status().isNotFound());
        call(post(API + "/drafts/" + draft + "/ai-intent"), tutor, "LEARNER", "{\"message\":\"sửa câu 1\"}").andExpect(status().isForbidden());
        verify(ai, never()).edit(any());

        // Three wrong options may still be missing when they are what is asked for, and a question to be replaced may be empty.
        String task = done(draft, "DISTRACTORS", ids.subList(1, 2));
        task(task).andExpect(jsonPath("$.proposals[0].after.options", contains("1", "m2", "m3", "m4")));
        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        send(draft, "DISTRACTORS", ids(draft).subList(3, 4), "").andExpect(jsonPath("$.code").value("QUESTION_INCOMPLETE"));
        task(done(draft, "REPLACE", ids(draft).subList(3, 4))).andExpect(jsonPath("$.proposals[0].after.content").value("Mới q4"));
        assertEquals("", asked.getLast().targets().getFirst().content());
    }

    @Test
    void aFailureLeavesTheDraftAsItIs() throws Exception {
        String draft = draft("ED10", 2);
        Map<String, String> before = rows(draft);
        doThrow(new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Yêu cầu không phải là sửa câu hỏi của môn học này.")).when(ai).edit(any());
        String task = done(draft, "ADJUST", ids(draft));
        task(task).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value("OUT_OF_SCOPE"))
                .andExpect(jsonPath("$.task.message", containsString("không phải"))).andExpect(jsonPath("$.proposals", hasSize(0)));
        assertEquals(before, rows(draft));

        // One question AI did not manage: the others are proposed, and the page can say which one is missing.
        aiChanges(r -> List.of(all("q2")));
        task = done(draft, "ADJUST", ids(draft));
        task(task).andExpect(jsonPath("$.task.status").value("PARTIAL")).andExpect(jsonPath("$.task.produced").value(1))
                .andExpect(jsonPath("$.task.result.untouched", contains(ids(draft).getFirst()))).andExpect(jsonPath("$.proposals", hasSize(1)));
    }

    ResultActions intent(String draft, String message, List<String> ids) throws Exception {
        return call(post(API + "/drafts/" + draft + "/ai-intent"), tutor, "TUTOR", "{\"message\":\"%s\",\"questionIds\":[%s]}"
                .formatted(message, DraftApiPostgresTest.quoted(ids))).andExpect(status().isOk());
    }

    @Test
    void aSentenceIsUnderstoodButNothingHappensYet() throws Exception {
        String draft = draft("ED11", 4);
        List<String> ids = ids(draft);
        bulk(draft, "LOCK", ids.subList(3, 4));
        List<IntentRequest> read = new ArrayList<>();
        doAnswer(i -> {
            read.add(i.getArgument(0));
            return new Intent("EXPLANATION", List.of("q3", "q4"), true);
        }).when(ai).intent(any());
        ResultActions r = intent(draft, " viết lại lời giải các câu hình học ", List.of()).andExpect(jsonPath("$.action").value("EXPLANATION"))
                .andExpect(jsonPath("$.questionIds", contains(ids.get(2), ids.get(3)))).andExpect(jsonPath("$.simulated").value(true));
        IntentRequest sent = read.getFirst();
        assertEquals("viết lại lời giải các câu hình học", sent.message());
        assertEquals(new Item("q1", text(draft, ids.getFirst(), "topic"), Integer.parseInt(text(draft, ids.getFirst(), "difficulty"))), sent.questions().getFirst());
        assertEquals(4, sent.questions().size());
        assertFalse(sent.toString().contains(ids.getFirst()));
        // What the tutor chose counts, whatever AI makes of the sentence.
        intent(draft, "viết lại lời giải", ids.subList(0, 1)).andExpect(jsonPath("$.questionIds", contains(ids.getFirst())));

        // The edit that follows is the same use.
        aiChangesEverything();
        String operation = read(r, "$.operationId");
        assertEquals(operation, sent.operationId().toString());
        send(draft, "EXPLANATION", ids.subList(2, 3), ",\"operationId\":\"" + operation + "\"").andExpect(status().isAccepted());
        for (int i = 0; i < 200 && asked.isEmpty(); i++) Thread.sleep(25);
        assertEquals(operation, asked.getFirst().operationId().toString());

        for (String other : List.of("GENERATE", "REVIEW")) {
            doReturn(new Intent(other, List.of(), false)).when(ai).intent(any());
            intent(draft, "thêm 5 câu", List.of()).andExpect(jsonPath("$.action").value(other)).andExpect(jsonPath("$.operationId").value(nullValue()))
                    .andExpect(jsonPath("$.questionIds", hasSize(0)));
        }
        String empty = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"ED11\",\"levelCode\":\"THCS\"}"), "$.draft.id");
        call(post(API + "/drafts/" + empty + "/ai-intent"), tutor, "TUTOR", "{\"message\":\"sửa câu 1\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_DRAFT"));
        call(post(API + "/drafts/" + draft + "/ai-intent"), tutor, "TUTOR", "{\"message\":\" \"}").andExpect(status().isBadRequest());
    }

    @Test
    void aReviewRemarksOnQuestionsAndProposesNothing() throws Exception {
        String draft = draft("ED12", 4);
        List<String> ids = ids(draft);
        bulk(draft, "LOCK", ids.subList(0, 1));
        call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        List<ReviewRequest> read = new ArrayList<>();
        doAnswer(i -> {
            read.add(i.getArgument(0));
            return new Reviewed(List.of(new Remark("q1", "Đáp án sai"), new Remark("q3", "Thiếu bước"), new Remark("q77", "lạ")), List.of("q5"), "OPENAI", "gpt");
        }).when(ai).review(any());
        Map<String, String> before = rows(draft);
        String task = done(draft, "REVIEW", ids(draft));
        task(task).andExpect(jsonPath("$.task.status").value("PARTIAL")).andExpect(jsonPath("$.task.kind").value("REVIEW")).andExpect(jsonPath("$.task.requested").value(5))
                .andExpect(jsonPath("$.task.produced").value(4)).andExpect(jsonPath("$.task.simulated").value(false))
                .andExpect(jsonPath("$.task.result.remarks[*].questionId", contains(ids.get(0), ids.get(2))))
                .andExpect(jsonPath("$.task.result.remarks[0].text").value("Đáp án sai"))
                .andExpect(jsonPath("$.task.result.untouched", contains(ids(draft).get(4)))).andExpect(jsonPath("$.proposals", hasSize(0)));
        assertEquals(before, rows(draft));
        assertEquals("đổi số", read.getFirst().instruction());
        assertEquals(5, read.getFirst().questions().size());
        assertEquals("A", read.getFirst().questions().getFirst().correct());

        // The remarks stay at hand while the tutor lets AI work on them one by one, until there is a newer review.
        aiChangesEverything();
        String edited = done(draft, "EXPLANATION", ids.subList(1, 2));
        work(draft).andExpect(jsonPath("$.task.id").value(edited)).andExpect(jsonPath("$.review.id").value(task))
                .andExpect(jsonPath("$.review.result.remarks", hasSize(2))).andExpect(jsonPath("$.proposals", hasSize(1)));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "x")).when(ai).review(any());
        String failed = done(draft, "REVIEW", ids);
        work(draft).andExpect(jsonPath("$.task.id").value(failed)).andExpect(jsonPath("$.review.id").value(task));
        doAnswer(i -> new Reviewed(List.of(), List.of(), "OPENAI", "gpt")).when(ai).review(any());
        String again = done(draft, "REVIEW", ids);
        work(draft).andExpect(jsonPath("$.review.id").value(again)).andExpect(jsonPath("$.review.result.remarks", hasSize(0)));
    }

    @Test
    void aFullDraftCanStillBeChanged() throws Exception {
        String draft = draft("ED13", 50);
        aiChangesEverything();
        String task = done(draft, "EXPLANATION", ids(draft).subList(0, 2));
        decide(task, proposals(task), List.of(), "").andExpect(jsonPath("$.results[*].status", contains("ACCEPTED", "ACCEPTED"))).andExpect(jsonPath("$.questions", hasSize(50)));
    }

    /** Two drafts are two locks, so the bank itself has to let one in at a time. */
    @Test
    void theSameQuestionOfTwoDraftsReachesTheBankOnce(@Autowired PlatformTransactionManager tx,
                                                      @Autowired QuestionBank bank) throws Exception {
        String one = draft("ED30", 1), question = ids(one).getFirst();
        question(one, question, "\"content\":\"Câu có ở hai đề\"");
        String two = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromDraftId\":\"" + one + "\"}").andExpect(status().isCreated()), "$.draft.id");
        String copy = ids(two).getFirst();
        var second = new TransactionTemplate(tx).execute(t -> {
            assertNotNull(bank.suggest(UUID.fromString(question), tutor));
            var other = CompletableFuture.supplyAsync(() -> {
                try { return suggest(two, copy).andReturn().getResponse().getStatus(); } catch (Exception e) { throw new IllegalStateException(e); }
            });
            try { Thread.sleep(500); } catch (InterruptedException e) { throw new IllegalStateException(e); } // the other one is on its way by now
            return other;
        });
        assertEquals(409, second.get());
    }

    ResultActions suggest(String draft, String question) throws Exception {
        return call(post(API + "/drafts/" + draft + "/questions/" + question + "/suggest-to-bank"), tutor, "TUTOR", null);
    }

    @Test
    void aSuggestedQuestionWaitsForAnAdminBeforeOthersCanUseIt() throws Exception {
        String draft = draft("ED20", 2);
        List<String> ids = ids(draft);
        suggest(draft, ids.getFirst()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_IN_BANK")); // it came from there
        question(draft, ids.getFirst(), "\"content\":\"Câu do gia sư viết lại\"");
        String suggested = read(suggest(draft, ids.getFirst()).andExpect(status().isCreated()), "$.questionId");
        suggest(draft, ids.getFirst()).andExpect(status().isConflict());
        String bank = API + "/questions/bank?subject=ED20&level=THCS";
        call(get(bank), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$.total").value(2));
        call(get(API + "/admin/questions?status=PENDING&subject=ED20"), admin, "ADMIN", null).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(suggested)).andExpect(jsonPath("$[0].content").value("Câu do gia sư viết lại"))
                .andExpect(jsonPath("$[0].createdBy").value(tutor.toString())).andExpect(jsonPath("$[0].ownerTutorId").value(nullValue()));
        call(post(API + "/admin/questions/" + suggested + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        call(get(bank), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$.total").value(3));

        question(draft, ids.getLast(), "\"clear\":[\"CORRECT\"]");
        suggest(draft, ids.getLast()).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.message", containsString("Chưa chọn đáp án đúng")));
        question(draft, ids.getLast(), "\"correct\":\"A\",\"content\":\"[Mock] Câu mẫu của AI\"");
        suggest(draft, ids.getLast()).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("QUESTION_NOT_READY"));
        call(post(API + "/drafts/" + draft + "/questions/" + ids.getLast() + "/suggest-to-bank"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
    }

    @Test
    void theAdminSeesHowManyProposalsAreKeptAndOldTextsGo() throws Exception {
        String draft = draft("ED21", 4);
        List<String> ids = ids(draft);
        aiChangesEverything();
        String decided = done(draft, "EXPLANATION", ids.subList(0, 3)), waiting = done(draft, "REPLACE", ids.subList(3, 4));
        List<String> p = proposals(decided);
        decide(decided, p.subList(0, 1), p.subList(1, 3), "").andExpect(status().isOk());
        jdbc.sql("UPDATE ai_tasks SET created_at = '2020-03-05T10:00:00+07', finished_at = '2020-03-05T10:01:00+07' WHERE draft_id = ?::uuid").param(draft).update();

        String stats = API + "/admin/ai-stats?from=2020-03-05&to=2020-03-05";
        call(get(stats), admin, "ADMIN", null).andExpect(status().isOk()).andExpect(jsonPath("$.total.tasks").value(2)).andExpect(jsonPath("$.total.accepted").value(1))
                .andExpect(jsonPath("$.total.rejected").value(2)).andExpect(jsonPath("$.total.pending").value(1))
                .andExpect(jsonPath("$.total.acceptedPercent", closeTo(33.3, 0.1))).andExpect(jsonPath("$.byKind[*].kind", contains("EXPLANATION", "REPLACE")))
                .andExpect(jsonPath("$.byKind[1].acceptedPercent").value(nullValue()));
        call(get(API + "/admin/ai-stats?from=2020-03-04&to=2020-03-04"), admin, "ADMIN", null).andExpect(jsonPath("$.total.tasks").value(0)).andExpect(jsonPath("$.byKind", hasSize(0)));
        call(get(API + "/admin/ai-stats?from=2020-01-01&to=2020-12-31"), admin, "ADMIN", null).andExpect(status().isBadRequest());
        call(get(API + "/admin/ai-stats"), tutor, "TUTOR", null).andExpect(status().isForbidden());

        aiTasks.removeOldTexts();
        assertEquals(3, proposals(decided).size(), "decided a moment ago");
        jdbc.sql("UPDATE ai_proposals SET decided_at = decided_at - interval '91 days' WHERE task_id = ?::uuid").param(decided).update();
        aiTasks.removeOldTexts();
        assertEquals(List.of("{}", "đổi số"), jdbc.sql("SELECT coalesce(request ->> 'instruction', request::text) FROM ai_tasks WHERE id IN (?::uuid, ?::uuid) ORDER BY kind")
                .params(decided, waiting).query(String.class).list());
        task(decided).andExpect(jsonPath("$.proposals", hasSize(0))).andExpect(jsonPath("$.task.produced").value(3));
        task(waiting).andExpect(jsonPath("$.proposals[0].status").value("PENDING"));
    }
}
