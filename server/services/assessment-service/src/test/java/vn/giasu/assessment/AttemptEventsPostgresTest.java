package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.exams.AttemptTimes;

/** What the browser tells about an attempt: when the page was left, only if the tutor asked for it, and how long each question was looked at. */
class AttemptEventsPostgresTest extends TakenExamsPostgresTest {
    @Autowired AttemptTimes times;
    private String exam;
    private String attempt;

    /** An exam of three questions under way for ten minutes. */
    private void underWay(String subject, boolean watch) throws Exception {
        use(subject, "Đại số");
        exam = exam(plan, "Đại số 3");
        jdbc.sql("UPDATE exams SET watch = ? WHERE id = ?::uuid").params(watch, exam).update();
        attempt = read(call(post(API + "/exams/" + exam + "/start"), learner, "LEARNER", null).andExpect(status().isOk()), "$.attemptId");
        jdbc.sql("UPDATE attempts SET started_at = started_at - interval '10 minutes', deadline_at = app_now() + interval '20 minutes' WHERE id = ?::uuid").param(attempt).update();
    }

    private String path(String what) { return API + "/exams/" + exam + "/attempts/" + attempt + "/" + what; }

    private static String event(UUID id, String kind, String at) { return "{\"clientId\":\"%s\",\"kind\":\"%s\",\"at\":\"%s\"}".formatted(id, kind, at); }

    private ResultActions send(UUID who, String... events) throws Exception { return call(post(path("events")), who, "LEARNER", "{\"events\":[" + String.join(",", events) + "]}"); }

    private ResultActions timeline(UUID who, String role) throws Exception { return call(get(path("events")), who, role, null); }

    private ResultActions save(String answers, String tab, String seconds) throws Exception {
        return call(put(path("answers")), learner, "LEARNER", "{\"answers\":[%s],\"times\":{\"tabId\":\"%s\",\"seconds\":%s}}".formatted(answers, tab, seconds));
    }

    private Map<Integer, Integer> seconds() { return times.of(UUID.fromString(attempt)); }

    @Test
    void theTutorSeesWhenThePageWasLeftAndNothingElseChanges() throws Exception {
        underWay("AE1", true);
        UUID left = UUID.randomUUID();
        String now = OffsetDateTime.now().toString();
        send(learner, event(left, "HIDDEN", now)).andExpect(status().isNoContent());
        send(learner, event(left, "HIDDEN", now), event(UUID.randomUUID(), "SHOWN", "1970-01-01T00:00:00Z")).andExpect(status().isNoContent()); // the reply of the first was lost
        timeline(tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$[*].kind").value(contains("HIDDEN", "SHOWN"))).andExpect(jsonPath("$[1].deviceAt").value(nullValue()));
        send(learner, event(UUID.randomUUID(), "COPIED", now)).andExpect(status().isBadRequest());

        for (Object[] who : new Object[][] {{learner, "LEARNER"}, {UUID.randomUUID(), "TUTOR"}, {UUID.randomUUID(), "SUPPORT"}}) {
            int code = timeline((UUID) who[0], (String) who[1]).andReturn().getResponse().getStatus();
            assertEquals("TUTOR".equals(who[1]) ? 404 : 403, code, who[1].toString());
        }
        send(UUID.randomUUID(), event(UUID.randomUUID(), "HIDDEN", now)).andExpect(status().isNotFound());

        call(post(path("submit")), learner, "LEARNER", "{\"answers\":[{\"position\":1,\"choice\":\"A\",\"version\":0},{\"position\":2,\"choice\":\"A\",\"version\":0},{\"position\":3,\"choice\":\"A\",\"version\":0}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(10.0));
        send(learner, event(UUID.randomUUID(), "HIDDEN", now)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        assertEquals(List.of("EXAM_ASSIGNED", "EXAM_SUBMITTED"), jdbc.sql("SELECT body::jsonb ->> 'type' FROM outbox WHERE event_key = ? ORDER BY created_at, id").param(exam).query(String.class).list());
    }

    @Test
    void nothingIsKeptUnlessTheTutorAskedAndNeverTooMuch() throws Exception {
        underWay("AE2", false);
        String now = OffsetDateTime.now().toString();
        send(learner, event(UUID.randomUUID(), "HIDDEN", now)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WATCH_OFF"));
        timeline(tutor, "TUTOR").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        jdbc.sql("UPDATE exams SET watch = true WHERE id = ?::uuid").param(exam).update();
        for (int i = 0; i < 11; i++) {
            send(learner, IntStream.range(0, 50).mapToObj(x -> event(UUID.randomUUID(), "HIDDEN", now)).toArray(String[]::new)).andExpect(status().isNoContent());
        }
        assertEquals(500, jdbc.sql("SELECT count(*) FROM attempt_events WHERE attempt_id = ?::uuid").param(attempt).query(Integer.class).single());
    }

    @Test
    void timeCountsOnceHoweverOftenItIsSent() throws Exception {
        underWay("AE3", false);
        for (int i = 0; i < 3; i++) save("", "t1", "{\"1\":60,\"2\":30}").andExpect(status().isOk());
        save("", "t1", "{\"1\":20}").andExpect(status().isOk()); // an older packet that comes late
        assertEquals(Map.of(1, 60, 2, 30), seconds());
        assertEquals(0, jdbc.sql("SELECT count(last_saved_at) FROM attempts WHERE id = ?::uuid").param(attempt).query(Integer.class).single()); // no answer was saved
        save("{\"position\":1,\"choice\":\"A\",\"version\":0}", "t1", "{\"1\":90,\"9\":5}").andExpect(status().isOk()).andExpect(jsonPath("$.saved", hasSize(1)));
        save("", "t2", "{\"3\":10}").andExpect(status().isOk());
        assertEquals(Map.of(1, 90, 2, 30, 3, 10), seconds());
        call(put(path("answers")), learner, "LEARNER", "{\"answers\":[]}").andExpect(status().isBadRequest());
        save("", "t1", "{\"1\":-5}").andExpect(status().isBadRequest());
    }

    @Test
    void twoTabsNeverMakeMoreTimeThanThereWas() throws Exception {
        underWay("AE4", false);
        save("", "t1", "{\"1\":600,\"2\":99999}").andExpect(status().isOk());
        call(post(path("submit")), learner, "LEARNER", "{\"answers\":[],\"times\":{\"tabId\":\"t2\",\"seconds\":{\"1\":600}}}").andExpect(status().isOk());
        Map<Integer, Integer> seconds = seconds();
        int sum = seconds.values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(600, sum, 10);
        assertEquals(2.0, (double) seconds.get(1) / seconds.get(2), 0.05); // shared out as they were
    }
}
