package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.common.time.DemoJob;

/** The files of a class go a year after it ended; everything else of it stays. */
class RetentionPostgresTest extends CourseworkPostgresTest {
    static final String HW = CW + "/homework";

    @Autowired List<DemoJob> jobs;
    final UUID tutor = UUID.randomUUID();

    @BeforeEach
    void on() { enabled(true); }

    @AfterEach
    void off() { enabled(false); }

    DemoJob job() { return jobs.stream().filter(j -> j.getClass().getSimpleName().equals("Retention")).findFirst().orElseThrow(); }

    void enabled(boolean on) { ReflectionTestUtils.setField(job(), "enabled", on); }

    /** A bit more, or less, than a year ago. */
    static OffsetDateTime year(int seconds) { return OffsetDateTime.now().minusMonths(12).plusSeconds(seconds); }

    String give(String file, Course... to) throws Exception {
        StringBuilder targets = new StringBuilder();
        for (Course c : to) {
            targets.append(targets.isEmpty() ? "" : ",").append("""
                    {"planId":"%s","title":"Bài","content":{"instructions":"Làm","mode":"BOTH","grading":"COMMENT","files":[{"fileId":"%s"}]},"settings":{"due":{"mode":"NONE"},"maxSubmissions":1,"solution":"MANUAL"}}"""
                    .formatted(c.plan(), file));
        }
        return read(call(post(HW + "/batches"), tutor, "TUTOR", "{\"batchId\":\"%s\",\"start\":\"NOW\",\"targets\":[%s]}".formatted(UUID.randomUUID(), targets)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").isEmpty()), "$[0].homeworkId");
    }

    /** The learner hands in this file. */
    void handIn(Course c, String homework, String file) throws Exception {
        call(put(HW + "/" + homework + "/draft"), c.learner(), "LEARNER", "{\"revision\":0,\"answers\":{},\"text\":\"Bài\",\"files\":[{\"fileId\":\"" + file + "\"}]}").andExpect(status().isOk());
        call(post(HW + "/" + homework + "/submissions"), c.learner(), "LEARNER", "{\"clientId\":\"%s\",\"draftRevision\":1,\"homeworkVersion\":1}".formatted(UUID.randomUUID()))
                .andExpect(status().is2xxSuccessful());
    }

    ResultActions open(String file, UUID who, String role) throws Exception { return call(get(CW + "/files/" + file), who, role, null); }

    boolean gone(String file) { return jdbc.sql("SELECT data IS NULL AND purged_at IS NOT NULL FROM files WHERE id = ?::uuid").param(file).query(Boolean.class).single(); }

    @Test
    void filesGoAYearAfterTheClassEndedAndTheRestStays() throws Exception {
        Course c = course(tutor);
        String question = file(tutor, "TUTOR"), work = file(c.learner(), "LEARNER");
        String homework = give(question, c);
        handIn(c, homework, work);
        ended(c, year(60), false);
        told(c);
        job().runDue();
        assertFalse(gone(question) || gone(work));

        ended(c, year(-1), false);
        told(c);
        job().runDue();
        assertFalse(gone(question) || gone(work)); // handed in and not marked yet
        jdbc.sql("UPDATE submissions SET state = 'RETURNED', returned_at = now() WHERE homework_id = ?::uuid").param(homework).update();

        enabled(false);
        job().runDue();
        assertFalse(gone(question) || gone(work));
        enabled(true);
        job().runDue();
        assertTrue(gone(question) && gone(work));
        open(work, c.learner(), "LEARNER").andExpect(status().isGone()).andExpect(jsonPath("$.code").value("FILE_PURGED"));
        call(get(HW + "/" + homework), c.learner(), "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.homework.status").value("CLOSED"))
                .andExpect(r -> assertTrue(r.getResponse().getContentAsString().contains("bai.pdf")));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM class_plans WHERE plan_id = ? AND files_expired_at IS NOT NULL").param(c.plan()).query(Integer.class).single());
    }

    @Test
    void whatTheLibraryOrAnotherClassUsesStays() throws Exception {
        Course over = course(tutor), runs = course(tutor);
        String shared = file(tutor, "TUTOR"), inLibrary = file(tutor, "TUTOR"), only = file(tutor, "TUTOR");
        give(shared, over, runs);
        doc(tutor, "Trong kho", inLibrary);
        give(inLibrary, over);
        give(only, over);
        ended(over, year(-60), false);
        told(over);
        job().runDue();
        assertTrue(gone(only));
        assertFalse(gone(shared) || gone(inLibrary));
        ended(runs, year(-60), false);
        told(runs);
        job().runDue();
        assertTrue(gone(shared));
        assertFalse(gone(inLibrary));
    }

    @Test
    void aFileGivenToAClassOnlyGoesWithTheLastClassThatHasIt() throws Exception {
        Course a = course(tutor), b = course(tutor);
        String file = file(tutor, "TUTOR");
        String item = doc(tutor, "Riêng", file);
        for (Course c : List.of(a, b)) {
            told(c);
            call(post(CW + "/shares"), tutor, "TUTOR", """
                    {"batchId":"%s","itemIds":["%s"],"scope":"PLAN","mode":"NOW","canDownload":true,"targets":[{"planId":"%s"}]}""".formatted(UUID.randomUUID(), item, c.plan()))
                    .andExpect(status().is2xxSuccessful());
        }
        call(delete(CW + "/library/items/" + item), tutor, "TUTOR", null).andExpect(status().isNoContent());
        call(post(CW + "/library/items/" + item + "/purge"), tutor, "TUTOR", null).andExpect(status().isNoContent());
        ended(a, year(-60), false);
        told(a);
        job().runDue();
        assertFalse(gone(file));
        ended(b, year(-60), false);
        told(b);
        job().runDue();
        assertTrue(gone(file));
    }

    /** What this service knows may be old, so booking is asked once more before anything goes. */
    @Test
    void aDisputeARenewalOrASilentBookingKeepsTheFiles() throws Exception {
        Course disputed = course(tutor), renewed = course(tutor), unknown = course(tutor);
        String one = file(tutor, "TUTOR"), two = file(tutor, "TUTOR"), three = file(tutor, "TUTOR");
        give(one, disputed);
        give(two, renewed);
        give(three, unknown);
        for (Course c : List.of(disputed, renewed, unknown)) {
            ended(c, year(-60), false);
            told(c);
        }
        ended(disputed, year(-60), true);
        course(tutor, renewed.learner(), renewed.course()); // its event never came
        isDown(unknown);
        job().runDue();
        assertFalse(gone(one) || gone(two) || gone(three));
        ended(disputed, year(-60), false);
        ended(unknown, year(-60), false);
        job().runDue();
        assertTrue(gone(one) && gone(three));
        assertFalse(gone(two));
    }
}
