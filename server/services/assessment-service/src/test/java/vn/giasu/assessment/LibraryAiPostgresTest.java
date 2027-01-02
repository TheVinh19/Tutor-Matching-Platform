package vn.giasu.assessment;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.ai.AiClient.Material;
import vn.giasu.assessment.ai.AiClient.MaterialRequest;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.common.web.ApiException;

/** TL-04: AI writes next to a template, never into it. */
class LibraryAiPostgresTest extends CourseworkPostgresTest {
    static final String SECRET = "GHICHURIENG";

    @Autowired AiTasks tasks;
    final UUID tutor = UUID.randomUUID();
    final List<MaterialRequest> asked = Collections.synchronizedList(new ArrayList<>());

    String template() throws Exception {
        return read(call(post(CW + "/library/items"), tutor, "TUTOR", "{\"id\":\"%s\",\"kind\":\"LESSON\",\"title\":\"Hàm số %s\",\"content\":{\"goals\":[\"%s\"],\"privateNotes\":\"%s\"}}"
                .formatted(UUID.randomUUID(), SECRET, SECRET, SECRET)).andExpect(status().isCreated()), "$.id");
    }

    ResultActions write(UUID who, String item, UUID request) throws Exception {
        return call(post(CW + "/library/items/" + item + "/ai"), who, "TUTOR",
                "{\"clientRequestId\":\"" + request + "\",\"kind\":\"SUMMARY\",\"subjectCode\":\"TOAN\",\"levelCode\":\"THCS\",\"sourceText\":\"Nguồn\"}");
    }

    ResultActions latest(String item) throws Exception { return call(get(CW + "/library/items/" + item + "/ai"), tutor, "TUTOR", null).andExpect(status().isOk()); }

    ResultActions over(String item) throws Exception {
        for (int i = 0; i < 200 && read(latest(item), "$.task.status").equals("RUNNING"); i++) Thread.sleep(25);
        return latest(item);
    }

    String content(String item) throws Exception { return body(call(get(CW + "/library/items/" + item), tutor, "TUTOR", null)); }

    void answers() {
        doAnswer(i -> {
            asked.add(i.getArgument(0));
            return new Material("Tóm tắt", List.of(), "", List.of(), "", "", "", List.of(), "MOCK", "mock");
        }).when(ai).material(any());
    }

    @Test
    void aDraftWaitsBesideTheTemplateAndNothingPrivateGoesOut() throws Exception {
        answers();
        String item = template(), before = content(item);
        latest(item).andExpect(jsonPath("$.task").value(nullValue()));
        UUID request = UUID.randomUUID();
        String task = read(write(tutor, item, request).andExpect(status().isAccepted()), "$.taskId");
        assertEquals(task, read(write(tutor, item, request).andExpect(status().isAccepted()), "$.taskId")); // sent twice
        over(item).andExpect(jsonPath("$.task.status").value("SUCCEEDED")).andExpect(jsonPath("$.task.simulated").value(true)).andExpect(jsonPath("$.task.result.kind").value("SUMMARY"))
                .andExpect(jsonPath("$.task.result.draft.text").value("Tóm tắt"));
        assertEquals(before, content(item));
        assertEquals(1, asked.size());
        assertFalse(asked.getFirst().toString().contains(SECRET) || asked.getFirst().toString().contains(item));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM ai_tasks WHERE id = ?::uuid AND request::text LIKE '%Nguồn%'").param(task).query(Integer.class).single());
    }

    @Test
    void anotherTutorSeesNothingAndAFileIsNoTemplate() throws Exception {
        answers();
        String item = template();
        String task = read(write(tutor, item, UUID.randomUUID()).andExpect(status().isAccepted()), "$.taskId");
        over(item);
        UUID other = UUID.randomUUID();
        write(other, item, UUID.randomUUID()).andExpect(status().isNotFound());
        call(get(CW + "/library/items/" + item + "/ai"), other, "TUTOR", null).andExpect(status().isNotFound());
        call(delete(CW + "/library/items/" + item + "/ai/" + task), other, "TUTOR", null).andExpect(status().isNotFound());
        call(get(CW + "/library/items/" + item + "/ai"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
        write(tutor, doc(tutor, "Tệp"), UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_A_TEMPLATE"));
        call(delete(CW + "/library/items/" + item), tutor, "TUTOR", null).andExpect(status().isNoContent());
        write(tutor, item, UUID.randomUUID()).andExpect(status().isNotFound()); // in the bin
    }

    @Test
    void whenAiFailsTheTemplateStaysAndCanStillBeSaved() throws Exception {
        String item = template(), before = content(item);
        for (var e : List.of(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_DISABLED", "AI đang tắt"), new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", "Hết lượt"),
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_BAD_FORMAT", "Không dùng được"))) {
            doThrow(e).when(ai).material(any());
            write(tutor, item, UUID.randomUUID()).andExpect(status().isAccepted());
            over(item).andExpect(jsonPath("$.task.status").value("FAILED")).andExpect(jsonPath("$.task.errorCode").value(e.code()));
        }
        assertEquals(before, content(item));
        call(patch(CW + "/library/items/" + item), tutor, "TUTOR", "{\"revision\":%d,\"content\":{\"goals\":[\"Tự soạn\"]}}".formatted((Integer) read(call(get(CW + "/library/items/" + item), tutor, "TUTOR", null), "$.revision")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.goals[0]").value("Tự soạn"));
    }

    @Test
    void oldDraftsAreForgotten() throws Exception {
        answers();
        String item = template();
        String task = read(write(tutor, item, UUID.randomUUID()).andExpect(status().isAccepted()), "$.taskId");
        over(item);
        jdbc.sql("UPDATE ai_tasks SET finished_at = clock_timestamp() - interval '91 days' WHERE id = ?::uuid").param(task).update();
        tasks.removeOldTexts();
        assertEquals("{}", jdbc.sql("SELECT result::text FROM ai_tasks WHERE id = ?::uuid").param(task).query(String.class).single());
    }
}
