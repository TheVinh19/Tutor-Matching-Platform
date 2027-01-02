package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** T-02: a tutor writes a draft by hand, question by question, with versions. */
class DraftApiPostgresTest extends ApiPostgresTest {
    final UUID tutor = UUID.randomUUID();

    String draft(String subject) throws Exception {
        return read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"" + subject + "\",\"levelCode\":\"THCS\",\"title\":\"Đề thử\"}")
                .andExpect(status().isCreated()), "$.draft.id");
    }

    ResultActions add(String draft, String content) throws Exception {
        return call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", """
                {"question":{"content":"%s","options":["1","2","3","4"],"correct":"A"}}""".formatted(content)).andExpect(status().isCreated());
    }

    ResultActions view(String draft) throws Exception { return call(get(API + "/drafts/" + draft), tutor, "TUTOR", null); }

    List<String> ids(String draft) throws Exception { return read(view(draft), "$.questions[*].id"); }

    int revision(String draft) throws Exception { return read(view(draft), "$.draft.revision"); }

    ResultActions edit(String draft, String question, int version, String fields) throws Exception {
        return call(patch(API + "/drafts/" + draft + "/questions/" + question), tutor, "TUTOR", "{\"version\":" + version + "," + fields + "}");
    }

    ResultActions bulk(String draft, int revision, String action, String value, List<String> ids) throws Exception {
        return call(post(API + "/drafts/" + draft + "/questions/bulk"), tutor, "TUTOR", "{\"revision\":%d,\"action\":\"%s\",\"ids\":[%s]%s}"
                .formatted(revision, action, quoted(ids), value == null ? "" : ",\"value\":\"" + value + "\""));
    }

    static String quoted(List<String> ids) { return ids.isEmpty() ? "" : "\"" + String.join("\",\"", ids) + "\""; }

    @Test
    void questionsAreSavedOneByOneAndAStaleSaveIsRefused() throws Exception {
        String algebra = topic("DR1", "Đại số");
        String id = draft("DR1");
        call(post(API + "/drafts/" + id + "/questions"), tutor, "TUTOR", "{\"question\":{}}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.questions", hasSize(1))).andExpect(jsonPath("$.questions[0].content").value(""))
                .andExpect(jsonPath("$.questions[0].origin").value("MANUAL")).andExpect(jsonPath("$.questions[0].reviewed").value(true));
        String q = ids(id).get(0);
        int v1 = read(view(id), "$.questions[0].version");
        int v2 = read(edit(id, q, v1, "\"content\":\"Tính 1 + 1\",\"topicId\":\"" + algebra + "\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.question.topic").value("Đại số")).andExpect(jsonPath("$.question.version", greaterThan(v1)))
                .andExpect(jsonPath("$.revision").value(revision(id))), "$.question.version");

        // Another tab still has the first version: refused, with the current question to compare.
        edit(id, q, v1, "\"content\":\"Tính 2 + 2\"").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUESTION_CHANGED"))
                .andExpect(jsonPath("$.details.content").value("Tính 1 + 1")).andExpect(jsonPath("$.details.version").value(v2));
        // The reply was lost and the browser sends the same change again: nothing to do.
        edit(id, q, v1, "\"content\":\"Tính 1 + 1\"").andExpect(status().isOk()).andExpect(jsonPath("$.question.version").value(v2));
        // Fields that are not sent stay as they are.
        edit(id, q, v2, "\"options\":[\"2\",\"3\",\"4\",\"5\"],\"correct\":\"A\",\"difficulty\":3").andExpect(status().isOk())
                .andExpect(jsonPath("$.question.content").value("Tính 1 + 1")).andExpect(jsonPath("$.question.options", contains("2", "3", "4", "5")))
                .andExpect(jsonPath("$.question.difficulty").value(3));
        int v3 = read(view(id), "$.questions[0].version");
        edit(id, q, v3, "\"topicId\":\"" + topic("DR1B", "Đại số") + "\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOPIC"));
        edit(id, q, v3, "\"options\":[\"2\"]").andExpect(status().isBadRequest());
        edit(id, UUID.randomUUID().toString(), v3, "\"content\":\"x\"").andExpect(status().isNotFound());
    }

    /** Taking back the first choice of a topic or a right answer; null alone means "not sent". */
    @Test
    void aTopicAndARightAnswerCanBeEmptiedAgain() throws Exception {
        String topic = topic("DR10", "Đại số");
        String id = draft("DR10");
        call(post(API + "/drafts/" + id + "/questions"), tutor, "TUTOR", "{\"question\":{}}").andExpect(status().isCreated());
        String q = ids(id).getFirst();
        int version = read(edit(id, q, read(view(id), "$.questions[0].version"), "\"topicId\":\"" + topic + "\",\"correct\":\"B\",\"content\":\"Tính\""), "$.question.version");
        version = read(edit(id, q, version, "\"topicId\":null,\"correct\":null,\"content\":\"Tính 1\"").andExpect(jsonPath("$.question.topicId").value(topic))
                .andExpect(jsonPath("$.question.correct").value("B")), "$.question.version");
        version = read(edit(id, q, version, "\"clear\":[\"CORRECT\"]").andExpect(status().isOk()).andExpect(jsonPath("$.question.correct").isEmpty())
                .andExpect(jsonPath("$.question.topicId").value(topic)), "$.question.version");
        edit(id, q, version, "\"clear\":[\"TOPIC\",\"CORRECT\"],\"difficulty\":3").andExpect(status().isOk()).andExpect(jsonPath("$.question.topicId").isEmpty())
                .andExpect(jsonPath("$.question.topic").isEmpty()).andExpect(jsonPath("$.question.difficulty").value(3)).andExpect(jsonPath("$.question.content").value("Tính 1"));
        edit(id, q, version, "\"clear\":[\"TOPIC\"]").andExpect(status().isOk()); // sent again after a lost reply: nothing left to do
        edit(id, q, version + 1, "\"clear\":[\"CONTENT\"]").andExpect(status().isBadRequest());
        view(id).andExpect(jsonPath("$.questions[0].topicId").isEmpty()).andExpect(jsonPath("$.questions[0].content").value("Tính 1"));
    }

    @Test
    void anotherTutorCannotTellThatTheDraftExists() throws Exception {
        String id = draft("DR2");
        add(id, "Câu 1");
        UUID other = UUID.randomUUID();
        for (ResultActions r : List.of(call(get(API + "/drafts/" + id), other, "TUTOR", null),
                call(patch(API + "/drafts/" + id), other, "TUTOR", "{\"revision\":1,\"title\":\"x\"}"),
                call(post(API + "/drafts/" + id + "/questions"), other, "TUTOR", "{\"question\":{}}"),
                call(patch(API + "/drafts/" + id + "/questions/" + ids(id).get(0)), other, "TUTOR", "{\"version\":1,\"content\":\"x\"}"),
                call(post(API + "/drafts/" + id + "/pick-from-bank"), other, "TUTOR", "{\"count\":1}"),
                call(get(API + "/drafts/" + id + "/validation"), other, "TUTOR", null),
                call(get(API + "/drafts/" + id + "/versions"), other, "TUTOR", null),
                call(post(API + "/drafts/" + id + "/versions/1/restore"), other, "TUTOR", "{\"revision\":1}"),
                call(post(API + "/drafts"), other, "TUTOR", "{\"fromDraftId\":\"" + id + "\"}"))) {
            r.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DRAFT_NOT_FOUND"));
        }
        call(get(API + "/drafts"), other, "TUTOR", null).andExpect(jsonPath("$.items", hasSize(0)));
        call(get(API + "/drafts/" + id), tutor, "LEARNER", null).andExpect(status().isForbidden());
        UUID plan = UUID.randomUUID();
        plan(plan, UUID.randomUUID(), other, "DR2", "CONFIRMED", null);
        call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + plan + "\"}").andExpect(status().isNotFound());
    }

    @Test
    void bulkActionsChangeOnlyTheChosenQuestionsAndNeedTheCurrentRevision() throws Exception {
        String algebra = topic("DR3", "Đại số");
        String id = draft("DR3");
        for (int i = 1; i <= 4; i++) add(id, "Câu " + i);
        List<String> q = ids(id);
        List<Integer> before = read(view(id), "$.questions[*].version");
        int stale = revision(id);

        bulk(id, stale, "SET_DIFFICULTY", "3", q.subList(0, 2)).andExpect(status().isOk()).andExpect(jsonPath("$.questions[*].difficulty", contains(3, 3, 2, 2)));
        List<Integer> after = read(view(id), "$.questions[*].version");
        assertEquals(before.subList(2, 4), after.subList(2, 4));
        assertTrue(after.get(0) > before.get(0));
        bulk(id, stale, "DELETE", null, q.subList(0, 1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"))
                .andExpect(jsonPath("$.details.revision").value(revision(id)));
        bulk(id, revision(id), "SET_TOPIC", algebra, q.subList(1, 2)).andExpect(jsonPath("$.questions[1].topic").value("Đại số"))
                .andExpect(jsonPath("$.questions[0].topic").isEmpty());
        bulk(id, revision(id), "SET_POINTS", "1.25", q.subList(0, 2)).andExpect(jsonPath("$.questions[*].maxPoints", contains(1.25, 1.25, null, null)));
        bulk(id, revision(id), "SET_POINTS", null, q.subList(0, 2)).andExpect(jsonPath("$.questions[0].maxPoints").isEmpty());
        for (String wrong : List.of("0", "1.255", "101", "x")) bulk(id, revision(id), "SET_POINTS", wrong, q.subList(0, 1)).andExpect(status().isBadRequest());
        jdbc.sql("UPDATE draft_questions SET reviewed = false WHERE draft_id = ?::uuid").param(id).update();
        bulk(id, revision(id), "MARK_READ", null, q.subList(1, 3)).andExpect(jsonPath("$.questions[*].reviewed", contains(false, true, true, false)));
        before.set(3, read(view(id), "$.questions[3].version"));
        // Locking protects from AI only. It is not a change of the text, so the version stays.
        bulk(id, revision(id), "LOCK", null, q.subList(3, 4)).andExpect(jsonPath("$.questions[3].locked").value(true))
                .andExpect(jsonPath("$.questions[3].version").value(before.get(3)));
        bulk(id, revision(id), "UNLOCK", null, q.subList(3, 4)).andExpect(jsonPath("$.questions[3].locked").value(false));

        bulk(id, revision(id), "DUPLICATE", null, List.of(q.get(0), q.get(2)))
                .andExpect(jsonPath("$.questions[*].content", contains("Câu 1", "Câu 1", "Câu 2", "Câu 3", "Câu 3", "Câu 4")))
                .andExpect(jsonPath("$.questions[*].position", contains(1, 2, 3, 4, 5, 6)));
        bulk(id, revision(id), "DELETE", null, q.subList(0, 3)).andExpect(jsonPath("$.questions[*].content", contains("Câu 1", "Câu 3", "Câu 4")))
                .andExpect(jsonPath("$.questions[*].position", contains(1, 2, 3)));
        bulk(id, revision(id), "DELETE", null, List.of(q.get(0))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("QUESTION_NOT_FOUND"));
        bulk(id, revision(id), "SET_DIFFICULTY", "4", List.of(q.get(3))).andExpect(status().isBadRequest());

        List<String> now = ids(id);
        List<String> wanted = List.of(now.get(2), now.get(0), now.get(1));
        String order = "{\"revision\":%d,\"questionIds\":[%s]}";
        call(put(API + "/drafts/" + id + "/order"), tutor, "TUTOR", order.formatted(revision(id), quoted(now.subList(0, 2)))).andExpect(status().isBadRequest());
        call(put(API + "/drafts/" + id + "/order"), tutor, "TUTOR", order.formatted(revision(id), quoted(wanted))).andExpect(status().isOk());
        assertEquals(wanted, ids(id));
        call(put(API + "/drafts/" + id + "/order"), tutor, "TUTOR", order.formatted(stale, quoted(wanted))).andExpect(status().isConflict());
    }

    @Test
    void aNewQuestionGoesWhereItWasAskedFor() throws Exception {
        String id = draft("DR4");
        add(id, "Câu 1");
        add(id, "Câu 2");
        call(post(API + "/drafts/" + id + "/questions"), tutor, "TUTOR", "{\"position\":2,\"question\":{\"content\":\"Chen giữa\",\"reviewed\":false}}")
                .andExpect(jsonPath("$.questions[*].content", contains("Câu 1", "Chen giữa", "Câu 2")))
                // Bringing back a deleted AI question must not pass it off as read.
                .andExpect(jsonPath("$.questions[1].reviewed").value(false)).andExpect(jsonPath("$.questions[1].origin").value("AI"));
        // Reading it does not make it the tutor's text.
        edit(id, ids(id).get(1), revision(id), "\"reviewed\":true").andExpect(jsonPath("$.question.reviewed").value(true))
                .andExpect(jsonPath("$.question.lastChangedBy").value("AI")).andExpect(jsonPath("$.question.editedByTutor").value(false));
        for (int i = 0; i < 47; i++) add(id, "Thêm " + i);
        call(post(API + "/drafts/" + id + "/questions"), tutor, "TUTOR", "{\"question\":{}}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_FULL"));
    }

    /** TH-08 */
    @Test
    void restoringAVersionBringsBackTextAndIds() throws Exception {
        String old = topic("DR5", "Chủ đề cũ");
        String kept = topic("DR5", "Chủ đề còn dùng");
        String id = draft("DR5");
        for (int i = 1; i <= 3; i++) add(id, "Câu " + i);
        List<String> q = ids(id);
        bulk(id, revision(id), "SET_TOPIC", old, q).andExpect(status().isOk());
        jdbc.sql("UPDATE draft_questions SET origin = 'AI', last_changed_by = 'AI', edited_by_tutor = false WHERE id IN (?::uuid, ?::uuid)")
                .params(q.get(0), q.get(1)).update();
        call(post(API + "/drafts/" + id + "/versions"), tutor, "TUTOR", "{\"note\":\"Bản tốt\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.no").value(1)).andExpect(jsonPath("$.reason").value("MANUAL")).andExpect(jsonPath("$.questionCount").value(3));

        int seen = read(view(id), "$.questions[0].version");
        edit(id, q.get(0), seen, "\"content\":\"Câu 1 đã sửa\"").andExpect(status().isOk());
        int typing = read(view(id), "$.questions[0].version");
        bulk(id, revision(id), "DELETE", null, List.of(q.get(2))).andExpect(status().isOk());
        add(id, "Câu mới");
        call(patch(API + "/drafts/" + id), tutor, "TUTOR", "{\"revision\":" + revision(id) + ",\"title\":\"Tên mới\",\"durationMinutes\":60}").andExpect(status().isOk());
        call(post(API + "/admin/topics/" + old + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + kept + "\"}").andExpect(status().isOk());
        view(id).andExpect(jsonPath("$.questions[0].topicId").value(kept));

        String restore = API + "/drafts/" + id + "/versions/1/restore";
        call(post(restore), tutor, "TUTOR", "{\"revision\":1}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));
        int revision = revision(id);
        call(post(restore), tutor, "TUTOR", "{\"revision\":" + revision + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[*].id", contains(q.toArray()))).andExpect(jsonPath("$.questions[*].content", contains("Câu 1", "Câu 2", "Câu 3")))
                .andExpect(jsonPath("$.questions[*].topicId", everyItem(is(kept)))).andExpect(jsonPath("$.draft.title").value("Đề thử"))
                .andExpect(jsonPath("$.draft.revision", greaterThan(revision)))
                // Question 1 (by AI) changed its text, so it must be read again; question 2 (by AI) did not.
                .andExpect(jsonPath("$.questions[*].reviewed", contains(false, true, true)));
        // A save that was on its way when the version was restored is refused, whichever text it started from.
        for (int from : List.of(seen, typing)) edit(id, q.get(0), from, "\"content\":\"Câu 1 đang gõ\"").andExpect(status().isConflict());
        call(get(API + "/drafts/" + id + "/versions"), tutor, "TUTOR", null).andExpect(jsonPath("$[*].reason", contains("BEFORE_RESTORE", "MANUAL")));

        // The state before the restore was saved first, so it can be brought back too.
        call(post(API + "/drafts/" + id + "/versions/2/restore"), tutor, "TUTOR", "{\"revision\":" + revision(id) + "}")
                .andExpect(jsonPath("$.questions[*].content", contains("Câu 1 đã sửa", "Câu 2", "Câu mới"))).andExpect(jsonPath("$.draft.title").value("Tên mới"));
        call(post(API + "/drafts/" + id + "/versions/99/restore"), tutor, "TUTOR", "{\"revision\":" + revision(id) + "}").andExpect(status().isNotFound());
    }

    @Test
    void thirtyVersionsAreKeptAndAssignedOnesAreNeverRemoved() throws Exception {
        String id = draft("DR6");
        String save = API + "/drafts/" + id + "/versions";
        call(post(save), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        jdbc.sql("UPDATE draft_versions SET reason = 'ASSIGNED' WHERE draft_id = ?::uuid").param(id).update();
        for (int i = 0; i < 32; i++) call(post(save), tutor, "TUTOR", "{}").andExpect(status().isCreated());
        List<Integer> kept = read(call(get(save), tutor, "TUTOR", null), "$[*].no");
        assertEquals(31, kept.size());
        assertEquals(List.of(33, 32), kept.subList(0, 2));
        assertEquals(1, kept.get(30));
    }

    @Test
    void questionsComeFromTheBankOnceEach() throws Exception {
        bank("DR7", 12);
        String algebra = jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'DR7' AND name = 'Đại số'").query(String.class).single();
        String request = """
                {"subjectCode":"DR7","levelCode":"THCS","topicId":"%s","difficulty":1,"content":"%s","options":["1","2","3","4"],"correct":"A"}""";
        String mine = read(call(post(API + "/questions"), tutor, "TUTOR", request.formatted(algebra, "Câu riêng của tôi")), "$.id");
        String foreign = read(call(post(API + "/questions"), UUID.randomUUID(), "TUTOR", request.formatted(algebra, "Câu riêng người khác")), "$.id");

        String id = draft("DR7");
        String pick = API + "/drafts/" + id + "/pick-from-bank";
        call(post(pick), tutor, "TUTOR", "{\"count\":4,\"topicIds\":[\"" + algebra + "\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(4)))
                .andExpect(jsonPath("$.questions[*].topic", everyItem(is("Đại số")))).andExpect(jsonPath("$.questions[*].origin", everyItem(is("BANK"))));
        call(post(pick), tutor, "TUTOR", "{\"count\":20}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_QUESTIONS"))
                .andExpect(jsonPath("$.details.available").value(9));
        call(post(pick), tutor, "TUTOR", "{\"count\":9}").andExpect(jsonPath("$.questions", hasSize(13)))
                .andExpect(jsonPath("$.questions[*].content", hasItem("Câu riêng của tôi")));
        assertEquals(13, jdbc.sql("SELECT count(DISTINCT source_question_id) FROM draft_questions WHERE draft_id = ?::uuid").param(id).query(Integer.class).single());

        String second = draft("DR7");
        String chosen = "{\"fromQuestionIds\":[\"%s\"]}";
        call(post(API + "/drafts/" + second + "/questions"), tutor, "TUTOR", chosen.formatted(mine)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.questions[0].content").value("Câu riêng của tôi")).andExpect(jsonPath("$.questions[0].sourceQuestionId").value(mine));
        call(post(API + "/drafts/" + second + "/questions"), tutor, "TUTOR", chosen.formatted(foreign)).andExpect(status().isNotFound());
        // Undoing a delete adds the text back. The link to the bank stays, or the question could be picked twice; one that is not mine gets no link.
        String again = "{\"question\":{\"content\":\"%s\"},\"sourceQuestionId\":\"%s\"}";
        String third = draft("DR7");
        call(post(API + "/drafts/" + third + "/questions"), tutor, "TUTOR", again.formatted("Câu riêng của tôi, đã sửa", mine)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.questions[0].sourceQuestionId").value(mine)).andExpect(jsonPath("$.questions[0].origin").value("BANK"));
        call(post(API + "/drafts/" + third + "/questions"), tutor, "TUTOR", again.formatted("Câu lạ", foreign)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.questions[1].sourceQuestionId").isEmpty()).andExpect(jsonPath("$.questions[1].origin").value("MANUAL"));
        // A question of another draft of mine can be used again, one of somebody else's draft cannot.
        String used = ids(id).get(0);
        call(post(API + "/drafts/" + second + "/questions"), tutor, "TUTOR", chosen.formatted(used)).andExpect(jsonPath("$.questions[1].origin").value("REUSED"));
        String theirs = read(call(post(API + "/drafts"), UUID.randomUUID(), "TUTOR", "{\"subjectCode\":\"DR7\",\"levelCode\":\"THCS\"}"), "$.draft.id");
        String hidden = UUID.randomUUID().toString();
        jdbc.sql("INSERT INTO draft_questions (id, draft_id, position, content, body, version, origin, last_changed_by) VALUES (?::uuid, ?::uuid, 1, 'x', '{}', 1, 'MANUAL', 'TUTOR')")
                .params(hidden, theirs).update();
        call(post(API + "/drafts/" + second + "/questions"), tutor, "TUTOR", chosen.formatted(hidden)).andExpect(status().isNotFound());

        // What a tutor can choose from: the shared bank and their own questions, by topic and difficulty.
        call(get(API + "/questions/bank?subject=DR7&level=THCS&topicId=" + algebra), tutor, "TUTOR", null).andExpect(jsonPath("$.total").value(7))
                .andExpect(jsonPath("$.items[*].content", hasItem("Câu riêng của tôi")));
        call(get(API + "/questions/bank?subject=DR7&level=THCS&q=RIÊNG"), tutor, "TUTOR", null).andExpect(jsonPath("$.items", hasSize(1)));
        call(get(API + "/questions/bank?subject=DR7&level=THCS"), tutor, "LEARNER", null).andExpect(status().isForbidden());
    }

    @Test
    void aDraftCanStartFromAPeriodADraftOrAnExam() throws Exception {
        bank("DR8", 6);
        UUID planId = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        plan(planId, learner, tutor, "DR8", "CONFIRMED", null);
        String id = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + planId + "\",\"kind\":\"MIDTERM\",\"title\":\"Giữa kỳ\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.draft.subjectCode").value("DR8")).andExpect(jsonPath("$.draft.kind").value("MIDTERM")), "$.draft.id");
        call(post(API + "/drafts/" + id + "/pick-from-bank"), tutor, "TUTOR", "{\"count\":5}").andExpect(status().isOk());
        jdbc.sql("UPDATE draft_questions SET reviewed = false, last_changed_by = 'AI', origin = 'AI' WHERE draft_id = ?::uuid AND position = 1").param(id).update();

        call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromDraftId\":\"" + id + "\"}").andExpect(status().isCreated()).andExpect(jsonPath("$.questions", hasSize(5)))
                .andExpect(jsonPath("$.draft.title").value("Giữa kỳ (bản sao)")).andExpect(jsonPath("$.questions[0].reviewed").value(false))
                .andExpect(jsonPath("$.questions[1].origin").value("REUSED"));

        String exam = UUID.randomUUID().toString();
        jdbc.sql("""
                INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, question_count, duration_minutes, snapshot_at)
                VALUES (?::uuid, ?, ?, ?, 'FINAL', 'DR8', 'THCS', 'Cuối kỳ', 1, 40, app_now())""").params(exam, planId, tutor, learner).update();
        jdbc.sql("""
                INSERT INTO exam_questions (id, exam_id, position, topic_id, topic, difficulty, content, body)
                SELECT gen_random_uuid(), ?::uuid, 1, id, name, 3, 'Câu đã giao', classic_body('1', '2', '3', '4', 'C') FROM topics
                WHERE subject_code = 'DR8' AND name = 'Đại số'""").param(exam).update();
        call(post(API + "/drafts"), tutor, "TUTOR", "{\"fromExamId\":\"" + exam + "\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.draft.durationMinutes").value(40)).andExpect(jsonPath("$.questions[0].content").value("Câu đã giao"))
                .andExpect(jsonPath("$.questions[0].correct").value("C")).andExpect(jsonPath("$.questions[0].reviewed").value(true));
        call(post(API + "/drafts"), UUID.randomUUID(), "TUTOR", "{\"fromExamId\":\"" + exam + "\"}").andExpect(status().isNotFound());
        call(post(API + "/drafts"), tutor, "TUTOR", "{}").andExpect(status().isBadRequest());
    }

    @Test
    void settingsAndArchive() throws Exception {
        String algebra = topic("DR9", "Đại số");
        String id = draft("DR9");
        String path = API + "/drafts/" + id;
        call(patch(path), tutor, "TUTOR", """
                {"revision":%d,"title":"Kiểm tra","kind":"FINAL","durationMinutes":90,"grade":9,"instructions":"Không dùng máy tính",
                 "config":{"questionCount":30,"easy":30,"medium":50,"hard":20,"topics":[{"topicId":"%s","weight":100}],"note":"Bài thực tế"}}"""
                .formatted(revision(id), algebra)).andExpect(status().isOk()).andExpect(jsonPath("$.draft.config.topics[0].weight").value(100))
                .andExpect(jsonPath("$.draft.grade").value(9)).andExpect(jsonPath("$.draft.instructions").value("Không dùng máy tính"));
        call(patch(path), tutor, "TUTOR", "{\"revision\":0,\"title\":\"Cũ\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));
        call(patch(path), tutor, "TUTOR", "{\"revision\":" + revision(id) + ",\"config\":{\"easy\":50,\"medium\":50,\"hard\":50}}").andExpect(status().isBadRequest());
        call(patch(path), tutor, "TUTOR", "{\"revision\":" + revision(id) + ",\"durationMinutes\":3}").andExpect(status().isBadRequest());
        call(patch(path), tutor, "TUTOR", "{\"revision\":" + revision(id) + ",\"title\":\"  \"}").andExpect(status().isBadRequest());

        call(patch(path), tutor, "TUTOR", "{\"revision\":" + revision(id) + ",\"status\":\"ARCHIVED\"}").andExpect(jsonPath("$.draft.status").value("ARCHIVED"));
        call(post(path + "/questions"), tutor, "TUTOR", "{\"question\":{}}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_ARCHIVED"));
        call(get(API + "/drafts"), tutor, "TUTOR", null).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.total").value(0));
        call(get(API + "/drafts?status=ARCHIVED"), tutor, "TUTOR", null).andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].revision").value(revision(id)))
                .andExpect(jsonPath("$.items[0].questionCount").value(0));
        call(patch(path), tutor, "TUTOR", "{\"revision\":" + revision(id) + ",\"status\":\"ACTIVE\"}").andExpect(status().isOk());
        call(post(path + "/questions"), tutor, "TUTOR", "{\"question\":{}}").andExpect(status().isCreated());
        call(get(path + "/validation"), tutor, "TUTOR", null).andExpect(jsonPath("$.ready").value(false))
                .andExpect(jsonPath("$.issues[*].code", hasItem("CONTENT_MISSING")));
    }
}
