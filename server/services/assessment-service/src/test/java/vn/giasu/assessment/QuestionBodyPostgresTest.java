package vn.giasu.assessment;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** What the database keeps of a question, whatever its kind. */
class QuestionBodyPostgresTest extends ApiPostgresTest {
    static final Map<String, String> BODIES = Map.of(
            "MULTIPLE_CHOICE", options("ABCDEFGHIJ", "J"), "MULTI_SELECT", options("ABCDE", "AE"), "TRUE_FALSE", options("ABCD", "A1B0C1D0"),
            "SHORT_ANSWER", "{\"format\":\"PLAIN\",\"options\":[],\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"3.5\"}]}", "ESSAY", "{\"format\":\"RICH\",\"options\":[]}");

    private static String options(String ids, String correct) {
        return "{\"format\":\"PLAIN\",\"correct\":\"" + correct + "\",\"options\":["
                + String.join(",", ids.chars().mapToObj(c -> "{\"id\":\"%c\",\"text\":\"ý %c\"}".formatted(c, c)).toList()) + "]}";
    }

    String key(String type, String content, String body, String passage) {
        return jdbc.sql("SELECT question_key(?, ?, ?::jsonb, ?)").params(type, content, body, passage).query(String.class).single();
    }

    String keyOf(String type, String content, String... options) {
        StringBuilder b = new StringBuilder("{\"options\":[");
        for (int i = 0; i < options.length; i++) b.append(i == 0 ? "" : ",").append("{\"id\":\"").append((char) ('A' + i)).append("\",\"text\":\"").append(options[i]).append("\"}");
        return key(type, content, b.append("]}").toString(), "");
    }

    @Test
    void theSameQuestionHasTheSameKey() {
        String one = keyOf("MULTIPLE_CHOICE", "Công suất là", "5 mW", "6 mW");
        assertEquals(one, keyOf("MULTIPLE_CHOICE", "  Công  suất\nlà ", "6 mW", "5  mW"), "spaces and the order of options do not count");
        assertEquals(keyOf("MULTIPLE_CHOICE", "Hà", "1"), keyOf("MULTIPLE_CHOICE", "Ha\u0300", "1"), "letters typed in two ways");
        assertNotEquals(one, keyOf("MULTIPLE_CHOICE", "Công suất là", "5 MW", "6 mW"));
        assertNotEquals(one, keyOf("MULTI_SELECT", "Công suất là", "5 mW", "6 mW"));
        assertNotEquals(keyOf("TRUE_FALSE", "Xét", "một", "hai"), keyOf("TRUE_FALSE", "Xét", "hai", "một"));
        String fixed = "{\"fixedOrder\":true,\"options\":[{\"text\":\"%s\"},{\"text\":\"%s\"}]}";
        assertNotEquals(key("MULTIPLE_CHOICE", "Xét", fixed.formatted("1", "2"), ""), key("MULTIPLE_CHOICE", "Xét", fixed.formatted("2", "1"), ""));
        assertNotEquals(key("ESSAY", "Viết", "{\"options\":[]}", "Đoạn 1"), key("ESSAY", "Viết", "{\"options\":[]}", "Đoạn 2"));
    }

    @Test
    void aQuestionOnPaperIsKnownByItsPlace() {
        String paper = "{\"options\":[{\"text\":\"%s\"}],\"paper\":{\"fileId\":\"%s\",\"page\":2,\"no\":%d}}";
        String file = UUID.randomUUID().toString();
        String one = key("MULTIPLE_CHOICE", "Câu 7", paper.formatted("x", file, 7), "");
        assertEquals(one, key("MULTIPLE_CHOICE", "khác", paper.formatted("y", file, 7), ""));
        assertNotEquals(one, key("MULTIPLE_CHOICE", "Câu 7", paper.formatted("x", file, 8), ""));
        assertNotEquals(one, key("MULTIPLE_CHOICE", "Câu 7", paper.formatted("x", UUID.randomUUID(), 7), ""));
    }

    @Test
    void everyKindFitsIntoEveryTable() throws Exception {
        String topic = topic("QB1", "Đại số");
        UUID tutor = UUID.randomUUID(), learner = UUID.randomUUID(), draft = UUID.randomUUID(), exam = UUID.randomUUID(), session = UUID.randomUUID();
        jdbc.sql("INSERT INTO exam_drafts (id, tutor_id, title, kind, subject_code, level_code, duration_minutes) VALUES (?, ?, 'Đề', 'PERIODIC', 'QB1', 'THCS', 45)")
                .params(draft, tutor).update();
        jdbc.sql("INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, question_count, duration_minutes, snapshot_at)"
                + " VALUES (?, gen_random_uuid(), ?, ?, 'PERIODIC', 'QB1', 'THCS', 'Đề', 5, 45, app_now())").params(exam, tutor, learner).update();
        jdbc.sql("INSERT INTO practice_sessions (id, learner_id, mode, subject_code, level_code, config, status) VALUES (?, ?, 'PRACTICE', 'QB1', 'THCS', '{}', 'DONE')")
                .params(session, learner).update();
        int position = 0;
        for (var q : BODIES.entrySet()) {
            position++;
            jdbc.sql("INSERT INTO questions (id, subject_code, level_code, topic_id, topic, difficulty, type, content, body, origin, status, owner_tutor_id, created_by)"
                    + " VALUES (gen_random_uuid(), 'QB1', 'THCS', ?::uuid, 'Đại số', 1, ?, 'Câu thử', ?::jsonb, 'TUTOR', 'APPROVED', ?, ?)")
                    .params(topic, q.getKey(), q.getValue(), tutor, tutor).update();
            jdbc.sql("INSERT INTO draft_questions (id, draft_id, position, type, topic_id, content, body, version, origin, last_changed_by)"
                    + " VALUES (gen_random_uuid(), ?, ?, ?, ?::uuid, 'Câu thử', ?::jsonb, 1, 'MANUAL', 'TUTOR')").params(draft, position, q.getKey(), topic, q.getValue()).update();
            jdbc.sql("INSERT INTO exam_questions (id, exam_id, position, topic_id, topic, difficulty, type, content, body) VALUES (gen_random_uuid(), ?, ?, ?::uuid, 'Đại số', 1, ?, 'Câu thử', ?::jsonb)")
                    .params(exam, position, topic, q.getKey(), q.getValue()).update();
            jdbc.sql("INSERT INTO practice_questions (id, session_id, source, topic_id, topic, difficulty, type, content, body, option_order, answer)"
                    + " VALUES (gen_random_uuid(), ?, 'BANK', ?::uuid, 'Đại số', 1, ?, 'Câu thử', ?::jsonb, 'JABCDEFGHI', 'A1B0')").params(session, topic, q.getKey(), q.getValue()).update();
        }
        assertEquals(5, jdbc.sql("SELECT count(DISTINCT text_key) FROM exam_questions WHERE exam_id = ?").param(exam).query(Integer.class).single());
        call(get(API + "/drafts/" + draft), tutor, "TUTOR", null).andExpect(status().isOk()).andExpect(jsonPath("$.questions", hasSize(5)))
                .andExpect(jsonPath("$.questions[?(@.type == 'MULTIPLE_CHOICE')].body.options[9].id").value("J"));
        call(get(API + "/questions/mine"), tutor, "TUTOR", null).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)));
    }

    /** Homework knows four plain options only. */
    @Test
    void homeworkTakesNoOtherKindFromTheBank() throws Exception {
        String topic = topic("QB2", "Đại số");
        UUID tutor = UUID.randomUUID();
        for (String body : List.of(options("ABCD", "B"), options("ABCDE", "B"), options("ABCD", "AB"))) {
            UUID id = UUID.randomUUID();
            jdbc.sql("INSERT INTO questions (id, subject_code, level_code, topic_id, topic, difficulty, type, content, body, origin, status, created_by)"
                    + " VALUES (?, 'QB2', 'THCS', ?::uuid, 'Đại số', 1, ?, 'Câu thử', ?::jsonb, 'MANUAL', 'APPROVED', ?)")
                    .params(id, topic, body.contains("\"AB\"") ? "MULTI_SELECT" : "MULTIPLE_CHOICE", body, tutor).update();
            String content = "{\"id\":\"%s\",\"kind\":\"HOMEWORK\",\"title\":\"Bài\",\"content\":{\"mode\":\"TEXT\",\"grading\":\"OVERALL\",\"maxPoints\":10,\"questions\":[{\"id\":\"%s\",\"type\":\"MULTIPLE_CHOICE\",\"content\":\"giả\",\"bankId\":\"%s\"}]}}"
                    .formatted(UUID.randomUUID(), UUID.randomUUID(), id);
            var r = call(post("/api/v1/coursework/library/items"), tutor, "TUTOR", content);
            if (body.equals(options("ABCD", "B"))) {
                r.andExpect(status().isCreated()).andExpect(jsonPath("$.content.questions[0].options", hasSize(4))).andExpect(jsonPath("$.content.questions[0].correct").value("B"));
            } else {
                r.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_NOT_USABLE"));
            }
        }
        call(get(API + "/questions/bank?subject=QB2&level=THCS"), tutor, "TUTOR", null).andExpect(jsonPath("$.total").value(3));
        call(get(API + "/questions/bank?subject=QB2&level=THCS&classic=true"), tutor, "TUTOR", null).andExpect(jsonPath("$.total").value(1));
    }

    /** The old columns are kept for reference only. */
    @Test
    void noCodeReadsTheOldColumns() throws IOException {
        Pattern old = Pattern.compile("option_[a-d]\\b");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            assertEquals(List.of(), files.filter(f -> f.toString().endsWith(".java")).filter(f -> {
                try {
                    return old.matcher(Files.readString(f)).find();
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }).map(Path::toString).toList());
        }
    }
}
