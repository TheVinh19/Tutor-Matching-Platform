package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoClock;
import vn.giasu.common.time.DemoJob;

/** One notice a day at 18:00 in Vietnam for a learner who asked for it, as the demo clock moves. */
class ReviewPostgresTest extends CourseworkPostgresTest {
    private static final String M = API + "/mistakes", R = M + "/reminders";
    private static final LocalDateTime DAY0 = LocalDateTime.parse("2031-03-03T00:00:00");
    @Autowired List<DemoJob> jobs;
    private final UUID tutor = UUID.randomUUID();
    private DemoClock clock;

    @BeforeEach
    void start() {
        jdbc.sql("DELETE FROM review_settings").update();
        clock = new DemoClock(jdbc);
        at(0, 10);
    }

    @AfterEach
    void stop() {
        clock.set(Duration.ZERO);
        clock.destroy();
    }

    // ---- Words of the tests ----

    private void set(Instant now) { clock.set(Duration.between(Instant.now(), now)); }
    private void at(int day, int hour) { set(DAY0.plusDays(day).plusHours(hour).atZone(AppTime.VN).toInstant()); }
    private DemoJob job() { return jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("ReviewJob")).findFirst().orElseThrow(); }

    /** As a jump of the demo clock: it stops wherever the job has work. */
    private void jump(int day, int hour) {
        Instant to = DAY0.plusDays(day).plusHours(hour).atZone(AppTime.VN).toInstant();
        for (Instant next = job().nextDue().orElse(to); next.isBefore(to); next = job().nextDue().orElse(to)) {
            assertTrue(next.isAfter(AppTime.instant()));
            set(next);
            job().runDue();
        }
        set(to);
        job().runDue();
    }

    /** day:count of every notice. */
    private List<String> sentOn(Course c) {
        return jdbc.sql("""
                SELECT (((body::jsonb ->> 'occurredAt')::timestamptz AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - ?) || ':' || (body::jsonb -> 'payload' ->> 'count') FROM outbox
                WHERE topic = 'assessment.events' AND event_key = ? AND body::jsonb ->> 'type' = 'MISTAKES_DUE' ORDER BY body::jsonb ->> 'occurredAt'""")
                .params(DAY0.toLocalDate(), c.learner().toString()).query(String.class).list();
    }

    private ResultActions by(Course c, MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, c.learner(), "LEARNER", json); }
    private void remind(Course c, boolean on) throws Exception { by(c, put(R), "{\"enabled\":" + on + "}").andExpect(status().isNoContent()); }

    /** A learner who got every question wrong just now. */
    private Course wrong(String subject, String... questions) throws Exception {
        Course c = course(tutor, subject);
        plan(c.plan(), c.learner(), tutor, subject, "CONFIRMED", null);
        String topic = topic(subject, "Đại số"), draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + c.plan() + "\",\"title\":\"Bài\"}"), "$.draft.id");
        int revision = 0;
        for (String q : questions) {
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"" + topic + "\",\"content\":\"" + q
                    + "\",\"difficulty\":1,\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\",\"explanation\":\"\"}}").andExpect(status().isCreated()), "$.draft.revision");
        }
        String exam = exam(c, draft, revision), attempt = read(by(c, post(API + "/exams/" + exam + "/start"), "{\"no\":1}").andExpect(status().isOk()), "$.attemptId");
        by(c, post(API + "/exams/" + exam + "/attempts/" + attempt + "/submit"), "{\"answers\":[]}").andExpect(status().isOk());
        return c;
    }

    private String exam(Course c, String draft, int revision) throws Exception {
        return read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}".formatted(UUID.randomUUID(), c.plan(), revision))
                .andExpect(status().isCreated()), "$.examId");
    }

    private void right(Course c, String question) throws Exception {
        String key = read(by(c, get(M), null), "$.items[?(@.content == '" + question + "')].key").toString().replaceAll("[\\[\\]\"]", "");
        String session = read(by(c, post(M + "/practice"), "{\"keys\":[\"" + key + "\"]}").andExpect(status().isOk()), "$.sessionId");
        var q = jdbc.sql("SELECT id::text, option_order FROM practice_questions WHERE session_id = ?::uuid").param(session).query().singleRow();
        by(c, post(API + "/practice/" + session + "/questions/" + q.get("id") + "/answer"), "{\"choice\":\"" + "ABCD".charAt(q.get("option_order").toString().indexOf('A')) + "\"}").andExpect(status().isOk());
    }

    // ---- When ----

    @Test
    void aLongJumpTellsOnceEveryDay() throws Exception {
        Course c = wrong("RV1", "Một", "Hai"), silent = wrong("RV2", "Một");
        remind(c, true);
        jump(30, 20);
        assertEquals(IntStream.rangeClosed(1, 30).mapToObj(d -> d + ":2").toList(), sentOn(c));
        assertEquals(List.of(), sentOn(silent));
    }

    /** The gaps after a mistake and after each right answer in a row: 1, 3, 7, 14, 30 days, then never again. Answers come after 18:00, so the notice is there the day after. */
    @Test
    void theGapsGrow() throws Exception {
        Course c = wrong("RV3", "Một");
        remind(c, true);
        List<Integer> days = new ArrayList<>();
        for (int day = 0; day < 100; day++) {
            int before = sentOn(c).size();
            jump(day, 19);
            if (sentOn(c).size() > before) {
                days.add(day);
                right(c, "Một");
            }
        }
        assertEquals(List.of(1, 5, 13, 28, 59), days);
    }

    @Test
    void theCountIsOfThatDay() throws Exception {
        Course c = wrong("RV4", "Một", "Hai");
        remind(c, true);
        jump(1, 19);
        right(c, "Một");
        jump(5, 19);
        assertEquals(List.of("1:2", "2:1", "3:1", "4:1", "5:2"), sentOn(c));
    }

    @Test
    void onceADayAlsoWhenItIsTurnedOffAndOn() throws Exception {
        Course c = wrong("RV5", "Một");
        remind(c, true);
        at(1, 18);
        job().runDue();
        job().runDue();
        remind(c, false);
        remind(c, true);
        job().runDue();
        assertEquals(List.of("1:1"), sentOn(c));
        remind(c, false);
        jump(3, 20);
        assertEquals(List.of("1:1"), sentOn(c));
        // Turned on in the evening: the first one comes tomorrow.
        remind(c, true);
        job().runDue();
        assertEquals(List.of("1:1"), sentOn(c));
        jump(4, 20);
        assertEquals(List.of("1:1", "4:1"), sentOn(c));
    }

    /** What is due at 18:00 counts, not what falls due later that evening. */
    @Test
    void nothingIsSentBeforeOrAfterSix() throws Exception {
        at(0, 20);
        Course c = wrong("RV6", "Một");
        at(1, 9);
        remind(c, true);
        job().runDue();
        at(1, 18);
        job().runDue();
        at(1, 21);
        job().runDue();
        assertEquals(List.of(), sentOn(c));
        jump(2, 19);
        assertEquals(List.of("2:1"), sentOn(c));
    }

    @Test
    void closedAnswersAreNotCounted() throws Exception {
        Course c = wrong("RV7", "Một");
        remind(c, true);
        at(1, 12);
        by(c, get(R), null).andExpect(jsonPath("$.due").value(1));
        String exam = jdbc.sql("SELECT id::text FROM exams WHERE learner_id = ?").param(c.learner()).query(String.class).single();
        call(patch(API + "/exams/" + exam), tutor, "TUTOR", "{\"answersReleased\":false}").andExpect(status().isOk());
        by(c, get(R), null).andExpect(jsonPath("$.due").value(0)).andExpect(jsonPath("$.enabled").value(true));
        jump(1, 20);
        assertEquals(List.of(), sentOn(c));
    }

    // ---- For whom ----

    @Test
    void oneWhoFailsDoesNotHoldUpTheOthers() throws Exception {
        Course a = wrong("RV8", "Một"), broken = wrong("RV9", "Một"), b = wrong("RVA", "Một");
        for (Course c : List.of(a, broken, b)) remind(c, true);
        jdbc.sql("CREATE OR REPLACE FUNCTION refuse() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'broken'; END $$").update();
        jdbc.sql("CREATE TRIGGER refuse BEFORE UPDATE ON review_settings FOR EACH ROW WHEN (OLD.learner_id = '" + broken.learner() + "') EXECUTE FUNCTION refuse()").update();
        at(1, 18);
        job().runDue();
        assertEquals(List.of("1:1"), sentOn(a));
        assertEquals(List.of("1:1"), sentOn(b));
        assertEquals(List.of(), sentOn(broken));
        jdbc.sql("DROP TRIGGER refuse ON review_settings").update();
        job().runDue();
        assertEquals(List.of("1:1"), sentOn(broken)); // tried again, the others are not told twice
        assertEquals(List.of("1:1"), sentOn(a));
    }

    @Test
    void everybodyIsLookedAtInManyBatches() throws Exception {
        for (int i = 0; i < 120; i++) jdbc.sql("INSERT INTO review_settings (learner_id, enabled) VALUES (?, true)").param(UUID.randomUUID()).update();
        Course c = wrong("RVB", "Một");
        remind(c, true);
        jump(1, 18);
        assertEquals(List.of("1:1"), sentOn(c));
        assertEquals(121, jdbc.sql("SELECT count(*)::int FROM review_settings WHERE last_sent_on = ?").param(DAY0.plusDays(1).toLocalDate()).query(Integer.class).single());
    }

    @Test
    void theSettingIsTheLearnersOwn() throws Exception {
        Course c = wrong("RVC", "Một");
        assertTrue(job().nextDue().isEmpty());
        by(c, get(R), null).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.due").value(0));
        remind(c, true);
        assertEquals(DAY0.plusHours(18).atZone(AppTime.VN).toInstant(), job().nextDue().orElseThrow());
        by(c, get(R), null).andExpect(jsonPath("$.enabled").value(true));
        call(get(R), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$.enabled").value(false));
        for (String role : List.of("TUTOR", "SUPPORT", "ADMIN")) {
            call(get(R), UUID.randomUUID(), role, null).andExpect(status().isForbidden());
            call(put(R), UUID.randomUUID(), role, "{\"enabled\":true}").andExpect(status().isForbidden());
        }
        by(c, put(R), "{}").andExpect(status().isBadRequest());
    }

    @Test
    void theNotebookShowsOnlyWhatIsDue() throws Exception {
        Course c = wrong("RVD", "Một", "Hai");
        by(c, get(M + "?due=true"), null).andExpect(jsonPath("$.total").value(0));
        at(1, 19);
        right(c, "Một");
        by(c, get(M + "?due=true"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].content").value("Hai"));
        by(c, get(M), null).andExpect(jsonPath("$.total").value(2));
    }
}
