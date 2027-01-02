package vn.giasu.assessment;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.common.time.DemoJob;

/** Requests that name the attempt, every kind of answer, and photos of the working. */
class AnswerFilesPostgresTest extends CourseworkPostgresTest {
    @Autowired List<DemoJob> jobs;
    final UUID tutor = UUID.randomUUID();
    Course course;
    String exam, attempt;

    /** Question 1 is an essay of 4 points and the others, as given, share the rest of 10. Alone it is worth all. */
    void start(String subject, String... more) throws Exception {
        course = course(tutor, subject);
        plan(course.plan(), course.learner(), tutor, subject, "CONFIRMED", null);
        String topic = topic(subject, "Đại số"), draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + course.plan() + "\",\"title\":\"Bài\"}"), "$.draft.id");
        int revision = 0;
        List<String> questions = new ArrayList<>(List.of("\"type\":\"ESSAY\",\"maxPoints\":" + (more.length == 0 ? 10 : 4) + ",\"content\":\"Giải phương trình\",\"explanation\":\"KIN-LOI-GIAI\",\"body\":{\"rubric\":[{\"id\":\"r\",\"name\":\"KIN-TIEU-CHI\",\"points\":" + (more.length == 0 ? 10 : 4) + "}]}"));
        questions.addAll(Arrays.asList(more));
        for (String q : questions) {
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"" + topic + "\"," + q + "}}").andExpect(status().isCreated()), "$.draft.revision");
        }
        exam = read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false}"
                .formatted(UUID.randomUUID(), course.plan(), revision)).andExpect(status().isCreated()), "$.examId");
        attempt = read(begin(), "$.attemptId");
    }

    ResultActions begin() throws Exception { return call(post(API + "/exams/" + exam + "/start"), course.learner(), "LEARNER", null).andExpect(status().isOk()); }

    String path(String exam, String attempt) { return API + "/exams/" + exam + "/attempts/" + attempt; }

    ResultActions attach(int version, String... files) throws Exception { return attach(course.learner(), 1, version, files); }

    ResultActions attach(UUID who, int position, int version, String... files) throws Exception {
        return call(put(path(exam, attempt) + "/questions/" + position + "/files"), who, "LEARNER", "{\"version\":%d,\"files\":[%s]}".formatted(version,
                String.join(",", Arrays.stream(files).map(f -> "{\"fileId\":\"" + f + "\"}").toList())));
    }

    ResultActions submit(String answers) throws Exception { return call(post(path(exam, attempt) + "/submit"), course.learner(), "LEARNER", "{\"answers\":[" + answers + "]}"); }

    ResultActions open(String file, UUID who, String role) throws Exception { return call(get(CW + "/files/" + file), who, role, null); }

    String photo() throws Exception { return file(course.learner(), "LEARNER"); }

    @Test
    void photosAloneAreAnAnswerThatTheTutorReadsAndGrades() throws Exception {
        start("AF1");
        String first = photo(), second = photo();
        attach(0, second, first).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.files[*].id", contains(second, first)));
        begin().andExpect(jsonPath("$.items[0].files[*].id", contains(second, first))).andExpect(jsonPath("$.items[0].filesVersion").value(1));
        open(first, tutor, "TUTOR").andExpect(status().isNotFound());
        submit("").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(nullValue())).andExpect(jsonPath("$.items[0].outcome").value("WAITING"))
                .andExpect(jsonPath("$.items[0].files", hasSize(2)));
        open(first, tutor, "TUTOR").andExpect(status().isOk());
        open(first, UUID.randomUUID(), "TUTOR").andExpect(status().isNotFound());
        open(first, UUID.randomUUID(), "LEARNER").andExpect(status().isNotFound());
        attach(1, first).andExpect(status().isConflict());
        call(put(API + "/exams/" + exam + "/questions/1/grade"), tutor, "TUTOR", "{\"points\":10}").andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(10.0));
    }

    @Test
    void twoTabsKeepEachOthersPhotos() throws Exception {
        start("AF2", "\"type\":\"SHORT_ANSWER\",\"content\":\"2 + 2\",\"body\":{\"accepted\":[{\"kind\":\"NUMBER\",\"value\":\"4\"}]}");
        String mine = photo(), theirs = photo();
        attach(0, mine).andExpect(status().isOk());
        attach(0, theirs).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILES_CHANGED")).andExpect(jsonPath("$.details.files[0].id").value(mine))
                .andExpect(jsonPath("$.details.version").value(1));
        attach(1, mine, theirs).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        attach(1, mine, theirs).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2)); // the reply was lost
        attach(course.learner(), 2, 0, mine).andExpect(status().isBadRequest());
        attach(course.learner(), 9, 0, mine).andExpect(status().isBadRequest());
        attach(2, file(tutor, "TUTOR")).andExpect(status().isNotFound());
        attach(UUID.randomUUID(), 1, 2, mine).andExpect(status().isNotFound());
        attach(2, java.util.stream.Stream.generate(() -> UUID.randomUUID().toString()).limit(11).toArray(String[]::new)).andExpect(status().isBadRequest());
        attach(2).andExpect(status().isOk()).andExpect(jsonPath("$.files", hasSize(0)));
        submit("").andExpect(jsonPath("$.attempt.score").value(0.0)).andExpect(jsonPath("$.items[0].outcome").value("BLANK"));
    }

    @Test
    void aPhotoThatComesWithTheSubmissionIsInItOrRefused() throws Exception {
        start("AF3");
        String file = photo();
        CyclicBarrier together = new CyclicBarrier(2);
        CompletableFuture<Integer> attached = CompletableFuture.supplyAsync(() -> {
            try {
                together.await();
                return attach(0, file).andReturn().getResponse().getStatus();
            } catch (Exception e) { throw new IllegalStateException(e); }
        });
        together.await();
        submit("").andExpect(status().isOk());
        int files = this.<List<Object>>items("$.items[0].files").size();
        assertTrue(List.of(200, 409).contains(attached.join()), "it was " + attached.join());
        assertEquals(attached.join() == 200 ? 1 : 0, files);
        attach(files, file).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        // And with photos it waits for the tutor.
        assertEquals(files == 1, jdbc.sql("SELECT score IS NULL FROM attempts WHERE id = ?::uuid").param(attempt).query(Boolean.class).single());
    }

    /** Requests that would all do something for the learner whose attempt it is. */
    @Test
    void nobodyElseWritesToTheAttempt() throws Exception {
        start("AF9");
        String path = path(exam, attempt), file = photo();
        record Who(UUID id, String role, int status) {}
        for (Who who : List.of(new Who(UUID.randomUUID(), "LEARNER", 404), new Who(tutor, "TUTOR", 403), new Who(UUID.randomUUID(), "SUPPORT", 403), new Who(admin, "ADMIN", 403))) {
            call(put(path + "/answers"), who.id(), who.role(), "{\"answers\":[{\"position\":1,\"text\":\"Bài\",\"version\":0}]}").andExpect(status().is(who.status()));
            call(put(path + "/questions/1/files"), who.id(), who.role(), "{\"version\":0,\"files\":[{\"fileId\":\"" + file + "\"}]}").andExpect(status().is(who.status()));
            call(post(path + "/submit"), who.id(), who.role(), "{\"answers\":[]}").andExpect(status().is(who.status()));
        }
        begin().andExpect(jsonPath("$.attemptId").value(attempt)).andExpect(jsonPath("$.items[0].text").value(nullValue())).andExpect(jsonPath("$.items[0].files", hasSize(0)))
                .andExpect(jsonPath("$.items[0].version").value(0));
    }

    <T> T items(String path) throws Exception { return read(call(get(API + "/exams/" + exam + "/result"), course.learner(), "LEARNER", null), path); }

    @Test
    void everyRequestNamesItsOwnAttempt() throws Exception {
        start("AF4", "\"type\":\"MULTIPLE_CHOICE\",\"content\":\"Một\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"");
        String answer = "{\"answers\":[{\"position\":2,\"choice\":\"A\",\"version\":0}]}", exam1 = exam, attempt1 = attempt;
        UUID learner = course.learner();
        start("AF5");
        for (String path : List.of(path(exam, attempt1), path(exam1, attempt), path(exam1, UUID.randomUUID().toString()))) {
            call(put(path + "/answers"), learner, "LEARNER", answer).andExpect(status().isNotFound());
            call(post(path + "/submit"), learner, "LEARNER", answer).andExpect(status().isNotFound());
        }
        call(put(path(exam1, attempt1) + "/answers"), course.learner(), "LEARNER", answer).andExpect(status().isNotFound());
        call(put(path(exam1, attempt1) + "/answers"), learner, "LEARNER", answer).andExpect(status().isOk()).andExpect(jsonPath("$.saved[0].version").value(1));
        // A tab from before requests named the attempt.
        call(put(API + "/exams/" + exam1 + "/answers"), learner, "LEARNER", answer.replace("\"version\":0", "\"version\":1").replace("\"A\"", "\"B\"")).andExpect(status().isOk());
        call(post(API + "/exams/" + exam1 + "/submit"), learner, "LEARNER", "{\"answers\":[]}").andExpect(status().isOk()).andExpect(jsonPath("$.items[1].chosen").value("B"));
        call(put(path(exam1, attempt1) + "/answers"), learner, "LEARNER", answer).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        assertEquals("B", jdbc.sql("SELECT answer FROM attempt_items WHERE attempt_id = ?::uuid AND position = 2").param(attempt1).query(String.class).single());
    }

    /** Each kind is answered, marked by the machine, and tells nothing about the answer before. */
    @Test
    void everyKindOfQuestionIsAnswered() throws Exception {
        start("AF6", "\"type\":\"MULTI_SELECT\",\"content\":\"Chọn\",\"body\":{\"options\":[{\"id\":\"A\",\"text\":\"1\"},{\"id\":\"B\",\"text\":\"2\"},{\"id\":\"C\",\"text\":\"3\"}],\"correct\":\"AC\",\"rule\":\"PARTIAL\"}",
                "\"type\":\"TRUE_FALSE\",\"content\":\"Đúng sai\",\"explanation\":\"KIN-LOI-GIAI\",\"body\":{\"options\":[{\"id\":\"A\",\"text\":\"1\"},{\"id\":\"B\",\"text\":\"2\"},{\"id\":\"C\",\"text\":\"3\"},{\"id\":\"D\",\"text\":\"4\"}],\"correct\":\"A1B1C0D0\"}",
                "\"type\":\"SHORT_ANSWER\",\"content\":\"Thủ đô\",\"body\":{\"accepted\":[{\"kind\":\"TEXT\",\"value\":\"KIN-DAP-AN\"}]}");
        String seen = body(begin().andExpect(jsonPath("$.items[1].rule").value("PARTIAL")).andExpect(jsonPath("$.items[1].maxPoints").value(2.0)).andExpect(jsonPath("$.items[3].options", hasSize(0)))
                .andExpect(jsonPath("$.items[2].rule").value("STEPS")).andExpect(jsonPath("$.items[3].numeric").value(false)).andExpect(jsonPath("$.sections", hasSize(1))).andExpect(jsonPath("$.stimuli", hasSize(0))));
        String made = body(call(get(API + "/exams/" + exam), course.learner(), "LEARNER", null).andExpect(jsonPath("$.parts[0].points").value(10.0))
                .andExpect(jsonPath("$.parts[0].groups[*].type", contains("ESSAY", "MULTI_SELECT", "TRUE_FALSE", "SHORT_ANSWER")))
                .andExpect(jsonPath("$.parts[0].groups[1].rule").value("PARTIAL")).andExpect(jsonPath("$.parts[0].groups[1].points").value(2.0)));
        assertFalse(made.contains("KIN-") || seen.contains("KIN-") || seen.contains("correct") || seen.contains("rubric") || seen.contains("accepted"), seen);
        for (String wrong : List.of("{\"position\":2,\"choice\":\"D\",\"version\":0}", "{\"position\":3,\"choice\":\"A2\",\"version\":0}", "{\"position\":4,\"choice\":\"%s\",\"version\":0}".formatted("x".repeat(201)))) {
            call(put(path(exam, attempt) + "/answers"), course.learner(), "LEARNER", "{\"answers\":[" + wrong + "]}").andExpect(status().isBadRequest());
        }
        submit("{\"position\":2,\"choice\":\"CA\",\"version\":0},{\"position\":3,\"choice\":\"A1B1C0\",\"version\":0},{\"position\":4,\"choice\":\" kin-dap-an \",\"version\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].outcome", contains("BLANK", "RIGHT", "PARTIAL", "RIGHT"))).andExpect(jsonPath("$.items[1].chosen").value("AC"))
                .andExpect(jsonPath("$.items[2].points").value(1.0)).andExpect(jsonPath("$.attempt.score").value(5.0)).andExpect(jsonPath("$.attempt.correctCount").value(2))
                .andExpect(jsonPath("$.items[3].accepted[0].value").value("KIN-DAP-AN")).andExpect(jsonPath("$.sections", hasSize(1)));
    }

    @Test
    void photosGoAYearAfterTheClassOnceEverythingIsMarked() throws Exception {
        start("AF7");
        String work = photo();
        attach(0, work);
        submit("").andExpect(status().isOk());
        ended(course, OffsetDateTime.now().minusMonths(12).minusMinutes(1), false);
        told(course);
        DemoJob retention = jobs.stream().filter(j -> j.getClass().getSimpleName().equals("Retention")).findFirst().orElseThrow();
        ReflectionTestUtils.setField(retention, "enabled", true);
        try {
            retention.runDue();
            open(work, tutor, "TUTOR").andExpect(status().isOk());
            call(put(API + "/exams/" + exam + "/questions/1/grade"), tutor, "TUTOR", "{\"points\":2}").andExpect(status().isOk());
            retention.runDue();
        } finally {
            ReflectionTestUtils.setField(retention, "enabled", false);
        }
        open(work, tutor, "TUTOR").andExpect(status().isGone());
        call(get(API + "/exams/" + exam + "/result"), tutor, "TUTOR", null).andExpect(jsonPath("$.items[0].files[0].purged").value(true)).andExpect(jsonPath("$.attempt.score").value(2.0));
        assertTrue(jdbc.sql("SELECT files_expired_at IS NOT NULL FROM class_plans WHERE plan_id = ?").param(course.plan()).query(Boolean.class).single());
    }
}
