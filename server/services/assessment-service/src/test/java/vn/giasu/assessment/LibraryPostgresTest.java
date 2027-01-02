package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.time.DemoJob;

class LibraryPostgresTest extends CourseworkPostgresTest {
    private static final String LIB = CW + "/library";
    @Autowired List<DemoJob> jobs;
    @Autowired TransactionTemplate tx;
    private final UUID tutor = UUID.randomUUID();

    private ResultActions as(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, tutor, "TUTOR", json); }

    private String folder(String name, String parent) throws Exception {
        return read(as(post(LIB + "/folders"), "{\"id\":\"%s\",\"name\":\"%s\",\"parentId\":%s}".formatted(UUID.randomUUID(), name, parent == null ? "null" : "\"" + parent + "\""))
                .andExpect(status().isCreated()), "$.id");
    }

    private ResultActions place(String path, String id, String folder) throws Exception { return as(post(LIB + path + id + "/move"), "{\"folderId\":\"" + folder + "\"}"); }

    @Test
    void a_folder_cannot_move_into_itself() throws Exception {
        String a = folder("A", null);
        String b = folder("B", a);
        String c = folder("C", b);
        place("/folders/", a, c).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FOLDER_LOOP"));
        place("/folders/", a, a).andExpect(status().isBadRequest());
        String deep = folder("E", folder("D", c));
        as(post(LIB + "/folders"), "{\"id\":\"%s\",\"name\":\"F\",\"parentId\":\"%s\"}".formatted(UUID.randomUUID(), deep)).andExpect(jsonPath("$.code").value("FOLDER_TOO_DEEP"));
        place("/folders/", folder("X", null), deep).andExpect(jsonPath("$.code").value("FOLDER_TOO_DEEP"));
        place("/folders/", c, a).andExpect(status().isOk()).andExpect(jsonPath("$.parentId").value(a));
    }

    @Test
    void restore_brings_the_whole_branch_back() throws Exception {
        String a = folder("A", null);
        String b = folder("B", a);
        String inside = doc(tutor, "Trong B");
        String before = doc(tutor, "Xóa trước");
        place("/items/", inside, b).andExpect(status().isOk());
        place("/items/", before, b).andExpect(status().isOk());
        as(delete(LIB + "/items/" + before), null).andExpect(status().isNoContent());
        as(delete(LIB + "/folders/" + a), null).andExpect(status().isNoContent());
        as(get(LIB + "/folders"), null).andExpect(jsonPath("$.length()").value(0));
        as(get(LIB + "/folders?trash=true"), null).andExpect(jsonPath("$.length()").value(1));
        as(get(LIB + "?trash=true"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].title").value("Xóa trước"));
        as(post(LIB + "/folders/" + a + "/restore"), null).andExpect(status().isOk());
        as(get(LIB + "/folders"), null).andExpect(jsonPath("$.length()").value(2));
        as(get(LIB + "?folder=" + b), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].title").value("Trong B"));
        // Its own place is gone by then.
        as(delete(LIB + "/folders/" + b), null).andExpect(status().isNoContent());
        as(post(LIB + "/items/" + before + "/restore"), null).andExpect(status().isOk()).andExpect(jsonPath("$.folderId").isEmpty());
    }

    @Test
    void trash_is_emptied_after_30_days() throws Exception {
        String young = doc(tutor, "Mới");
        String file = file(tutor, "TUTOR");
        String old = doc(tutor, "Cũ", file);
        as(delete(LIB + "/items/" + young), null);
        as(delete(LIB + "/items/" + old), null);
        jdbc.sql("UPDATE library_items SET deleted_at = app_now() - interval '30 days' + interval '1 hour' WHERE id = ?::uuid").param(young).update();
        jdbc.sql("UPDATE library_items SET deleted_at = app_now() - interval '30 days' WHERE id = ?::uuid").param(old).update();
        jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("LibraryJobs")).forEach(DemoJob::runDue);
        as(get(LIB + "/items/" + young), null).andExpect(status().isOk());
        as(get(LIB + "/items/" + old), null).andExpect(status().isNotFound());
        as(get(CW + "/files/" + file), null).andExpect(status().isGone());
    }

    @Test
    void an_old_revision_gets_a_conflict() throws Exception {
        String id = doc(tutor, "Một");
        as(patch(LIB + "/items/" + id), "{\"revision\":1,\"title\":\"Hai\",\"tags\":[\"Ôn tập\",\"ôn tập\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.tags.length()").value(1));
        as(patch(LIB + "/items/" + id), "{\"revision\":1,\"title\":\"Ba\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_CHANGED"));
    }

    @Test
    void another_tutor_gets_404() throws Exception {
        String item = doc(tutor, "Riêng");
        String folder = folder("Riêng", null);
        UUID other = UUID.randomUUID();
        for (MockHttpServletRequestBuilder r : List.of(get(LIB + "/items/" + item), delete(LIB + "/items/" + item), get(LIB + "/items/" + item + "/uses"), post(LIB + "/items/" + item + "/restore"),
                post(LIB + "/items/" + item + "/purge"), delete(LIB + "/folders/" + folder), post(LIB + "/folders/" + folder + "/restore"), post(LIB + "/folders/" + folder + "/purge"))) {
            call(r, other, "TUTOR", null).andExpect(status().isNotFound());
        }
        call(patch(LIB + "/items/" + item), other, "TUTOR", "{\"revision\":1,\"title\":\"x\"}").andExpect(status().isNotFound());
        call(post(LIB + "/items/" + item + "/copy"), other, "TUTOR", "{\"id\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isNotFound());
        call(patch(LIB + "/folders/" + folder), other, "TUTOR", "{\"name\":\"x\"}").andExpect(status().isNotFound());
        call(post(LIB + "/folders"), other, "TUTOR", "{\"id\":\"%s\",\"name\":\"x\",\"parentId\":\"%s\"}".formatted(UUID.randomUUID(), folder)).andExpect(status().isNotFound());
        call(get(LIB), other, "TUTOR", null).andExpect(jsonPath("$.total").value(0));
        call(get(LIB), other, "LEARNER", null).andExpect(status().isForbidden());
    }

    @Test
    void a_copy_survives_the_original() throws Exception {
        String file = file(tutor, "TUTOR");
        String id = doc(tutor, "Gốc", file);
        String copy = read(as(post(LIB + "/items/" + id + "/copy"), "{\"id\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isCreated()), "$.id");
        as(post(LIB + "/items/" + id + "/purge"), null).andExpect(status().isConflict());
        as(delete(LIB + "/items/" + id), null).andExpect(status().isNoContent());
        as(post(LIB + "/items/" + id + "/purge"), null).andExpect(status().isNoContent());
        as(get(LIB + "/items/" + copy), null).andExpect(jsonPath("$.version.file.id").value(file));
        as(get(CW + "/files/" + file), null).andExpect(status().isOk());
        as(get(CW + "/storage"), null).andExpect(jsonPath("$.usedBytes").value(PDF.length));
    }

    @Test
    void a_topic_of_another_subject_is_refused() throws Exception {
        String topic = topic("LIB_A", "Hàm số");
        String file = file(tutor, "TUTOR");
        String body = "{\"id\":\"%s\",\"kind\":\"DOC\",\"title\":\"x\",\"fileId\":\"%s\",\"subjectCode\":\"%s\",\"levelCode\":\"THCS\",\"topicId\":\"%s\"}";
        as(post(LIB + "/items"), body.formatted(UUID.randomUUID(), file, "LIB_B", topic)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOPIC"));
        String id = read(as(post(LIB + "/items"), body.formatted(UUID.randomUUID(), file, "LIB_A", topic)).andExpect(status().isCreated()), "$.id");
        as(patch(LIB + "/items/" + id), "{\"revision\":1,\"subjectCode\":\"\",\"levelCode\":\"\"}").andExpect(status().isOk()).andExpect(jsonPath("$.subjectCode").isEmpty())
                .andExpect(jsonPath("$.topicId").isEmpty());
    }

    @Test
    void links_are_https_only_and_versions_follow() throws Exception {
        String body = "{\"id\":\"%s\",\"kind\":\"LINK\",\"title\":\"Video\",\"url\":\"%s\"}";
        for (String bad : List.of("http://a.vn", "javascript:alert(1)", "https://", "https://a b.vn", "https://user:pw@a.vn")) {
            as(post(LIB + "/items"), body.formatted(UUID.randomUUID(), bad)).andExpect(status().isBadRequest());
        }
        String id = read(as(post(LIB + "/items"), body.formatted(UUID.randomUUID(), "https://youtu.be/abc")).andExpect(status().isCreated()), "$.id");
        as(post(LIB + "/items/" + id + "/versions"), "{\"url\":\"https://youtu.be/def\"}").andExpect(status().isOk()).andExpect(jsonPath("$.version.no").value(2));
        as(post(LIB + "/items/" + id + "/versions"), "{}").andExpect(status().isBadRequest());
    }

    @Test
    void finds_sorts_and_pages() throws Exception {
        for (int i = 0; i < 41; i++) doc(tutor, "Bài " + (char) ('A' + i % 26) + i);
        String star = doc(tutor, "Ôn thi");
        as(patch(LIB + "/items/" + star), "{\"revision\":1,\"starred\":true,\"tags\":[\"Học kỳ 1\"]}").andExpect(status().isOk());
        as(get(LIB), null).andExpect(jsonPath("$.total").value(42)).andExpect(jsonPath("$.items.length()").value(40));
        as(get(LIB + "?page=1"), null).andExpect(jsonPath("$.items.length()").value(2));
        as(get(LIB).param("q", "ôn THI"), null).andExpect(jsonPath("$.total").value(1));
        as(get(LIB).param("tag", "học kỳ 1").param("starred", "true"), null).andExpect(jsonPath("$.total").value(1));
        as(get(LIB + "?sort=name"), null).andExpect(jsonPath("$.items[0].title").value("Bài A0"));
        as(get(LIB + "?kind=LINK"), null).andExpect(jsonPath("$.total").value(0));
        assertEquals(42, (int) read(as(get(LIB + "?folder=top"), null), "$.total"));
    }

    /** Ids come from the browser: a folder may have the id of somebody else's item. */
    @Test
    void a_folder_with_the_id_of_anothers_item_does_not_touch_it() throws Exception {
        UUID other = UUID.randomUUID();
        String theirs = doc(other, "Của người khác");
        call(delete(LIB + "/items/" + theirs), other, "TUTOR", null).andExpect(status().isNoContent());
        as(post(LIB + "/folders"), "{\"id\":\"" + theirs + "\",\"name\":\"x\"}").andExpect(status().isCreated());
        as(delete(LIB + "/folders/" + theirs), null).andExpect(status().isNoContent());
        as(post(LIB + "/folders/" + theirs + "/restore"), null).andExpect(status().isOk());
        call(get(LIB + "?trash=true"), other, "TUTOR", null).andExpect(jsonPath("$.total").value(1));
        as(delete(LIB + "/folders/" + theirs), null).andExpect(status().isNoContent());
        as(post(LIB + "/folders/" + theirs + "/purge"), null).andExpect(status().isNoContent());
        call(post(LIB + "/items/" + theirs + "/restore"), other, "TUTOR", null).andExpect(status().isOk());
    }

    @Test
    void what_is_taken_out_of_the_bin_while_it_is_emptied_stays() throws Exception {
        String item = doc(tutor, "Lấy lại kịp");
        as(delete(LIB + "/items/" + item), null).andExpect(status().isNoContent());
        jdbc.sql("UPDATE library_items SET deleted_at = app_now() - interval '31 days' WHERE id = ?::uuid").param(item).update();
        Thread[] emptying = new Thread[1];
        tx.executeWithoutResult(t -> {
            jdbc.sql("UPDATE library_items SET deleted_at = NULL, deleted_with = NULL WHERE id = ?::uuid").param(item).update();
            emptying[0] = new Thread(() -> jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("LibraryJobs")).forEach(DemoJob::runDue));
            emptying[0].start();
            try {
                Thread.sleep(700); // it found the item and now waits for this transaction
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        emptying[0].join();
        as(get(LIB + "/items/" + item), null).andExpect(status().isOk());
    }

    @Test
    void a_file_for_one_class_that_no_class_got_goes_after_a_day() throws Exception {
        String file = file(tutor, "TUTOR");
        as(post(LIB + "/items"), "{\"id\":\"%s\",\"kind\":\"DOC\",\"title\":\"x\",\"fileId\":\"%s\",\"inLibrary\":false}".formatted(file, file)).andExpect(status().isCreated());
        jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("LibraryJobs")).forEach(DemoJob::runDue);
        as(get(CW + "/files/" + file), null).andExpect(status().isOk());
        jdbc.sql("UPDATE library_items SET created_at = app_now() - interval '25 hours' WHERE id = ?::uuid").param(file).update();
        jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("LibraryJobs")).forEach(DemoJob::runDue);
        as(get(CW + "/files/" + file), null).andExpect(status().isGone());
    }
}
