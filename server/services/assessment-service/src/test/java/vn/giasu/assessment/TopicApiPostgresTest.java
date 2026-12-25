package vn.giasu.assessment;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-01: the topic catalogue, and questions and CSV files that must use it. */
class TopicApiPostgresTest extends ApiPostgresTest {
    @Test
    void adminManagesTopicsAndEveryoneReadsTheActiveOnes() throws Exception {
        String id = topic("TP1", "Hình học");
        call(post(API + "/admin/topics"), admin, "ADMIN", "{\"subjectCode\":\"TP1\",\"levelCode\":\"THCS\",\"name\":\"  hình   HỌC \"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOPIC_EXISTS"));
        call(post(API + "/admin/topics"), admin, "ADMIN", "{\"subjectCode\":\"TP1\",\"levelCode\":\"THCS\",\"grade\":9,\"name\":\"Hình học\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.grade").value(9));
        call(post(API + "/admin/topics"), admin, "ADMIN", "{\"subjectCode\":\"TP1\",\"levelCode\":\"THCS\",\"grade\":13,\"name\":\"Khác\"}")
                .andExpect(status().isBadRequest());
        call(post(API + "/admin/topics"), UUID.randomUUID(), "TUTOR", "{\"subjectCode\":\"TP1\",\"levelCode\":\"THCS\",\"name\":\"Đại số\"}")
                .andExpect(status().isForbidden());

        call(get(API + "/topics?subject=TP1&level=THCS"), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$", hasSize(2)));
        // A topic without a grade fits every grade.
        call(get(API + "/topics?subject=TP1&level=THCS&grade=8"), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(id));

        call(patch(API + "/admin/topics/" + id), admin, "ADMIN", "{\"status\":\"HIDDEN\"}").andExpect(jsonPath("$.status").value("HIDDEN"));
        call(get(API + "/topics?subject=TP1&level=THCS"), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$", hasSize(1)));
        call(get(API + "/admin/topics?subject=TP1&level=THCS"), admin, "ADMIN", null).andExpect(jsonPath("$", hasSize(2)));
        call(get(API + "/admin/topics?subject=TP1&level=THCS"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());
    }

    @Test
    void renamingUpdatesTheQuestionsAndKeepsWaitingExamsStartable() throws Exception {
        bank("TP2", 10);
        UUID planId = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID tutor = UUID.randomUUID();
        // Assigned the old way: only the name of the topic, and the questions are picked when the learner starts.
        UUID exam = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, topics, question_count, duration_minutes)
                VALUES (?, ?, ?, ?, 'PERIODIC', 'TP2', 'THCS', 'Bài', 'đại số', 5, 30)""").params(exam, planId, tutor, learner).update();

        String algebra = jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'TP2' AND name = 'Đại số'").query(String.class).single();
        call(patch(API + "/admin/topics/" + algebra), admin, "ADMIN", "{\"name\":\"Đại số 9\"}").andExpect(jsonPath("$.name").value("Đại số 9"))
                .andExpect(jsonPath("$.questionCount").value(5));
        assertEquals(5, jdbc.sql("SELECT count(*) FROM questions WHERE subject_code = 'TP2' AND topic = 'Đại số 9'").query(Integer.class).single());
        call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)));
    }

    @Test
    void mergingMovesQuestionsAndTheOldNameStillImports() throws Exception {
        bank("TP3", 6);
        String from = topic("TP3", "Hình học phẳng");
        String into = jdbc.sql("SELECT id::text FROM topics WHERE subject_code = 'TP3' AND name = 'Hình học'").query(String.class).single();
        String other = topic("TP3B", "Hình học");
        importCsv(csv("TP3", 2).replace("Hình học", "Hình học phẳng")).andExpect(status().isOk());

        call(post(API + "/admin/topics/" + from + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + from + "\"}").andExpect(status().isBadRequest());
        call(post(API + "/admin/topics/" + from + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + other + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOPIC"));
        call(post(API + "/admin/topics/" + from + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + into + "\"}")
                .andExpect(jsonPath("$.id").value(into)).andExpect(jsonPath("$.questionCount").value(4));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM questions WHERE topic = 'Hình học phẳng'").query(Integer.class).single());

        // An old file with the merged name goes to the topic that replaced it.
        importCsv(csv("TP3", 2).replace("Hình học", "Hình học phẳng")).andExpect(status().isOk());
        call(get(API + "/topics?subject=TP3&level=THCS"), admin, "ADMIN", null).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.id == '" + into + "')].questionCount", hasItem(5)));
        call(patch(API + "/admin/topics/" + from), admin, "ADMIN", "{\"status\":\"ACTIVE\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TOPIC_MERGED"));
    }

    String topic(String subject, int grade, String name) throws Exception {
        return read(call(post(API + "/admin/topics"), admin, "ADMIN", "{\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"grade\":%d,\"name\":\"%s\"}"
                .formatted(subject, grade, name)).andExpect(status().isCreated()), "$.id");
    }

    /** A file has no column for the grade, so such a line must not end up under whichever topic comes first. */
    @Test
    void aNameThatSeveralGradesShareIsAnErrorOfTheLine() throws Exception {
        String eighth = topic("TP6", 8, "Đại số");
        String ninth = topic("TP6", 9, "Đại số");
        importCsv(csv("TP6", 1)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CSV")).andExpect(jsonPath("$.details", hasSize(1)))
                .andExpect(jsonPath("$.details[0].line").value(2)).andExpect(jsonPath("$.details[0].message", containsString("lớp 8, lớp 9")));
        // Once merged, both names mean the same topic.
        call(post(API + "/admin/topics/" + eighth + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + ninth + "\"}").andExpect(status().isOk());
        importCsv(csv("TP6", 1)).andExpect(status().isOk());
        assertEquals(ninth, jdbc.sql("SELECT topic_id::text FROM questions WHERE subject_code = 'TP6'").query(String.class).single());
    }

    @Test
    void questionsTakeTheGradeOfTheTopicTheyAreMergedInto() throws Exception {
        String eighth = topic("TP7", 8, "Đại số");
        importCsv(csv("TP7", 1)).andExpect(status().isOk());
        String ninth = topic("TP7", 9, "Đại số 9");
        assertEquals(8, jdbc.sql("SELECT grade FROM questions WHERE subject_code = 'TP7'").query(Integer.class).single());
        call(post(API + "/admin/topics/" + eighth + "/merge"), admin, "ADMIN", "{\"intoId\":\"" + ninth + "\"}").andExpect(status().isOk());
        assertEquals(9, jdbc.sql("SELECT grade FROM questions WHERE subject_code = 'TP7'").query(Integer.class).single());
    }

    @Test
    void questionsUseTheCatalogue() throws Exception {
        String mine = topic("TP4", "Từ vựng");
        String foreign = topic("TP5", "Từ vựng");
        String request = """
                {"subjectCode":"TP4","levelCode":"THCS","topicId":"%s","difficulty":1,"content":"Nghĩa của book?",
                 "options":["quyển sách","cái bàn","con mèo","ngôi nhà"],"correct":"A"}""";
        UUID tutor = UUID.randomUUID();
        call(post(API + "/questions"), tutor, "TUTOR", request.formatted(mine)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.topic").value("Từ vựng")).andExpect(jsonPath("$.topicId").value(mine));
        call(post(API + "/questions"), tutor, "TUTOR", request.formatted(foreign)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TOPIC"));

        importCsv(csv("TP4", 1)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CSV"))
                .andExpect(jsonPath("$.details[0].line").value(2)).andExpect(jsonPath("$.details[0].message", containsString("Đại số")));
    }
}
