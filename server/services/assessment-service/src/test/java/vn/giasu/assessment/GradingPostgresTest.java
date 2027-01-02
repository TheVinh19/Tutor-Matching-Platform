package vn.giasu.assessment;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Marking in private, handing back once, and what may still change after that. */
class GradingPostgresTest extends CourseworkPostgresTest {
    static final String PATH = API + "/exams/", SECRET = "KIN-NHAN-XET";
    final UUID tutor = UUID.randomUUID();
    Course course;

    /** Two choices of 1 point (A is right) and an essay of 8 with two criteria. more: fields of the request to give the exam. */
    String given(String subject, String more) throws Exception {
        course = course(tutor, subject);
        plan(course.plan(), course.learner(), tutor, subject, "CONFIRMED", null);
        String topic = topic(subject, "Đại số"), draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"" + course.plan() + "\",\"title\":\"Bài chấm\"}"), "$.draft.id");
        int revision = 0;
        for (String q : List.of("\"difficulty\":1,\"content\":\"Một\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"", "\"difficulty\":1,\"content\":\"Hai\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"A\"",
                "\"type\":\"ESSAY\",\"maxPoints\":8,\"content\":\"Giải\",\"body\":{\"rubric\":[{\"id\":\"x\",\"name\":\"Lập luận\",\"points\":5},{\"id\":\"y\",\"name\":\"Trình bày\",\"points\":3}]}")) {
            revision = read(call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", "{\"question\":{\"topicId\":\"" + topic + "\"," + q + "}}").andExpect(status().isCreated()), "$.draft.revision");
        }
        return read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR", "{\"clientRequestId\":\"%s\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":false%s}"
                .formatted(UUID.randomUUID(), course.plan(), revision, more)).andExpect(status().isCreated()), "$.examId");
    }

    /** One choice right and the other wrong, the essay written. */
    String taken(String exam, int no) throws Exception {
        String attempt = read(learner(post(PATH + exam + "/start"), "{\"no\":" + no + "}").andExpect(status().isOk()), "$.attemptId");
        learner(post(PATH + exam + "/attempts/" + attempt + "/submit"), "{\"answers\":[{\"position\":1,\"choice\":\"A\",\"version\":0},{\"position\":2,\"choice\":\"B\",\"version\":0},{\"position\":3,\"text\":\"bài\",\"version\":0}]}")
                .andExpect(status().isOk());
        return attempt;
    }

    ResultActions learner(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, course.learner(), "LEARNER", json); }

    ResultActions result(String exam, String attempt) throws Exception { return learner(get(PATH + exam + "/attempts/" + attempt + "/result"), null); }

    ResultActions ask(String exam, String attempt, int position) throws Exception {
        return learner(post(PATH + exam + "/attempts/" + attempt + "/questions/" + position + "/review"), "{\"reason\":\"Em nghĩ mình đúng\"}");
    }

    ResultActions decide(String review, String json) throws Exception { return call(put(API + "/score-reviews/" + review), tutor, "TUTOR", json); }

    List<String> events(String exam) { return jdbc.sql("SELECT body::jsonb ->> 'type' FROM outbox WHERE event_key = ? ORDER BY created_at, id").param(exam).query(String.class).list(); }

    @Test
    void nothingOfTheTutorsWorkIsSeenBeforeItIsHandedBack() throws Exception {
        String exam = given("GR1", ""), attempt = taken(exam, 1), marked = file(tutor, "TUTOR");
        result(exam, attempt).andExpect(jsonPath("$.answersVisible").value(true)); // the answers are open already
        mark(exam, 3, "\"points\":6,\"criteria\":{\"x\":4,\"y\":1}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CRITERIA"));
        mark(exam, 3, "\"points\":6,\"criteria\":{\"x\":2,\"y\":4}").andExpect(status().isBadRequest());
        mark(exam, 3, "\"points\":6,\"criteria\":{\"x\":4,\"y\":2},\"comment\":\"" + SECRET + "\",\"fileIds\":[\"" + marked + "\"]").andExpect(status().isOk());
        mark(exam, 2, "\"points\":0.5,\"comment\":\"" + SECRET + "\"").andExpect(status().isOk()); // one that marks itself
        String seen = body(result(exam, attempt).andExpect(jsonPath("$.attempt.score").value(nullValue())).andExpect(jsonPath("$.attempt.waiting").value(true)).andExpect(jsonPath("$.items[2].outcome").value("WAITING"))
                .andExpect(jsonPath("$.items[2].points").value(nullValue())).andExpect(jsonPath("$.items[2].criteria").value(nullValue())).andExpect(jsonPath("$.items[2].gradeVersion").value(0))
                .andExpect(jsonPath("$.items[1].points").value(0.0)).andExpect(jsonPath("$.items[1].outcome").value("WRONG")).andExpect(jsonPath("$.attempt.correctCount").value(1)));
        assertFalse(seen.contains(SECRET) || seen.contains(marked) || seen.contains("Lập luận"), seen);
        learner(get(CW + "/files/" + marked), null).andExpect(status().isNotFound());
        assertEquals(List.of("EXAM_ASSIGNED", "EXAM_SUBMITTED"), events(exam));
        ask(exam, attempt, 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCORE_CLOSED"));

        handBack(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.score").value(7.5));
        handBack(exam).andExpect(status().isOk());
        result(exam, attempt).andExpect(jsonPath("$.attempt.score").value(7.5)).andExpect(jsonPath("$.items[2].comment").value(SECRET)).andExpect(jsonPath("$.items[2].criteria.x").value(4.0))
                .andExpect(jsonPath("$.items[2].rubric[0].name").value("Lập luận")).andExpect(jsonPath("$.items[2].marked[0].id").value(marked)).andExpect(jsonPath("$.items[1].outcome").value("PARTIAL"));
        learner(get(CW + "/files/" + marked), null).andExpect(status().isOk());
        call(get(CW + "/files/" + marked), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        assertEquals(List.of("EXAM_ASSIGNED", "EXAM_SUBMITTED", "EXAM_GRADED"), events(exam));
    }

    @Test
    void aMarkedFileWaitsForTheAnswers() throws Exception {
        String exam = given("GR2", ",\"answerPolicy\":\"WHEN_RELEASED\""), attempt = taken(exam, 1), marked = file(tutor, "TUTOR");
        mark(exam, 3, "\"points\":8,\"fileIds\":[\"" + marked + "\"]").andExpect(status().isOk());
        handBack(exam).andExpect(status().isOk());
        result(exam, attempt).andExpect(jsonPath("$.attempt.score").value(9.0)).andExpect(jsonPath("$.items", hasSize(0)));
        learner(get(CW + "/files/" + marked), null).andExpect(status().isNotFound());
        call(post(PATH + exam + "/release"), tutor, "TUTOR", "{\"answers\":\"OPEN\"}").andExpect(status().isOk());
        learner(get(CW + "/files/" + marked), null).andExpect(status().isOk());
    }

    /** Points by topic would tell the score of an essay. */
    @Test
    void openAnswersDoNotTellAClosedScore() throws Exception {
        String exam = given("GR3", ",\"scorePolicy\":\"WHEN_RELEASED\""), attempt = taken(exam, 1);
        mark(exam, 3, "\"points\":7,\"comment\":\"" + SECRET + "\"").andExpect(status().isOk());
        handBack(exam).andExpect(status().isOk());
        String seen = body(result(exam, attempt).andExpect(jsonPath("$.answersVisible").value(true)).andExpect(jsonPath("$.attempt.score").value(nullValue())).andExpect(jsonPath("$.attempt.waiting").value(false))
                .andExpect(jsonPath("$.items[2].points").value(nullValue())).andExpect(jsonPath("$.byTopic[0].points").value(nullValue())));
        assertFalse(seen.contains(SECRET), seen);
        ask(exam, attempt, 3).andExpect(status().isConflict());
    }

    /** Points are typed by the id of a criterion. */
    @Test
    void everyCriterionHasItsOwnId() throws Exception {
        String topic = topic("GRA", "Đại số"), draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"subjectCode\":\"GRA\",\"levelCode\":\"THCS\",\"title\":\"Tiêu chí\"}").andExpect(status().isCreated()), "$.draft.id");
        for (String second : List.of("x", "y")) {
            call(post(API + "/drafts/" + draft + "/questions"), tutor, "TUTOR", ("{\"question\":{\"topicId\":\"%s\",\"difficulty\":1,\"type\":\"ESSAY\",\"maxPoints\":2,\"content\":\"Giải\",\"body\":{\"rubric\":["
                    + "{\"id\":\"x\",\"name\":\"Một\",\"points\":1},{\"id\":\"%s\",\"name\":\"Hai\",\"points\":1}]}}}").formatted(topic, second)).andExpect(status().is(second.equals("x") ? 400 : 201));
        }
    }

    @Test
    void theSecondTabIsToldAndKeepsWhatItTyped() throws Exception {
        String exam = given("GR4", ""), attempt = taken(exam, 1), path = PATH + exam + "/attempts/" + attempt + "/questions/3/grade";
        call(put(path), tutor, "TUTOR", "{\"version\":0,\"points\":5,\"comment\":\"Một\"}").andExpect(jsonPath("$.version").value(1));
        call(put(path), tutor, "TUTOR", "{\"version\":0,\"points\":5,\"comment\":\"Một\"}").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1)); // the reply was lost
        call(put(path), tutor, "TUTOR", "{\"version\":0,\"points\":6,\"comment\":\"Hai\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRADE_CHANGED"));
        for (UUID other : List.of(course.learner(), UUID.randomUUID())) call(put(path), other, "TUTOR", "{\"version\":1,\"points\":6}").andExpect(status().isNotFound());
        call(post(PATH + exam + "/attempts/" + attempt + "/return"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
    }

    @Test
    void aChangeAfterwardsNeedsAReasonAndCountsEverywhere() throws Exception {
        String exam = given("GR5", ",\"maxAttempts\":3"), first = taken(exam, 1);
        mark(exam, 3, "\"points\":4").andExpect(status().isOk());
        handBack(exam).andExpect(jsonPath("$.attempt.score").value(5.0));
        String second = taken(exam, 2);
        mark(exam, 3, "\"points\":5").andExpect(status().isOk());
        handBack(exam).andExpect(jsonPath("$.attempt.score").value(6.0));
        learner(get(PATH + exam + "/attempts"), null).andExpect(jsonPath("$.officialId").value(second));
        String report = read(call(post(API + "/plans/" + course.plan() + "/reports"), tutor, "TUTOR", "{\"examIds\":[\"" + exam + "\"],\"useAi\":false}").andExpect(status().isCreated()), "$.id");
        call(patch(API + "/reports/" + report), tutor, "TUTOR", "{\"tutorContent\":{\"SUMMARY\":\"Tốt\"}}").andExpect(status().isOk());
        call(post(API + "/reports/" + report + "/publish"), tutor, "TUTOR", null).andExpect(jsonPath("$.scoresChanged").value(false));

        // the first attempt overtakes the second
        String path = PATH + exam + "/attempts/" + first + "/questions/";
        call(put(path + "2/grade"), tutor, "TUTOR", "{\"version\":0,\"points\":1}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_MISSING"));
        call(put(path + "2/grade"), tutor, "TUTOR", "{\"version\":0,\"points\":1,\"reason\":\"Đề in lỗi\"}").andExpect(status().isOk());
        call(put(path + "3/grade"), tutor, "TUTOR", "{\"version\":1,\"points\":8,\"reason\":\"Cộng nhầm\"}").andExpect(status().isOk());
        learner(get(PATH + exam + "/attempts"), null).andExpect(jsonPath("$.officialId").value(first)).andExpect(jsonPath("$.attempts[0].score").value(10.0));
        call(get(PATH + exam + "/attempts/" + first + "/result"), tutor, "TUTOR", null).andExpect(jsonPath("$.attempt.correctCount").value(2)).andExpect(jsonPath("$.items[1].outcome").value("RIGHT"))
                .andExpect(jsonPath("$.items[2].changes[0].before").value(4.0)).andExpect(jsonPath("$.items[2].changes[0].after").value(8.0)).andExpect(jsonPath("$.items[2].changes[0].reason").value("Cộng nhầm"));
        learner(get(API + "/plans/" + course.plan() + "/gradebook"), null).andExpect(jsonPath("$.exams[0].percent").value(100.0));
        assertEquals(List.of("RIGHT", "RIGHT", "RIGHT"), jdbc.sql("SELECT outcome FROM attempt_items WHERE attempt_id = ?::uuid ORDER BY position").param(first).query(String.class).list());

        // the published report stays as it was until the tutor brings it up to date
        call(get(API + "/reports/" + report), tutor, "TUTOR", null).andExpect(jsonPath("$.scoresChanged").value(true)).andExpect(jsonPath("$.metrics.exams[0].percent").value(60.0));
        learner(get(API + "/reports/" + report), null).andExpect(jsonPath("$.scoresChanged").doesNotExist()).andExpect(jsonPath("$.metrics.exams[0].percent").value(60.0));
        call(post(API + "/reports/" + report + "/refresh"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
        call(post(API + "/reports/" + report + "/refresh"), tutor, "TUTOR", null).andExpect(jsonPath("$.scoresChanged").value(false)).andExpect(jsonPath("$.status").value("PUBLISHED"));
        learner(get(API + "/reports/" + report), null).andExpect(jsonPath("$.metrics.exams[0].percent").value(100.0)).andExpect(jsonPath("$.content.SUMMARY").value("Tốt"));

        // down again: the second counts
        call(put(path + "3/grade"), tutor, "TUTOR", "{\"version\":2,\"points\":1,\"reason\":\"Nhìn lại\"}").andExpect(status().isOk());
        learner(get(PATH + exam + "/attempts"), null).andExpect(jsonPath("$.officialId").value(second));
        assertEquals(3, events(exam).stream().filter("EXAM_SCORE_CHANGED"::equals).count());
    }

    /** The first attempt counts and still waits: the second has a score that is not the one of the exam. */
    @Test
    void theGradebookHasNoScoreWhileTheOneThatCountsWaits() throws Exception {
        String exam = given("GR7", ",\"maxAttempts\":2,\"officialRule\":\"FIRST\""), first = taken(exam, 1), second = taken(exam, 2);
        mark(exam, 3, "\"points\":8").andExpect(status().isOk()); // of the second
        handBack(exam).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.id").value(second));
        for (boolean learner : new boolean[] {true, false}) {
            call(get(API + "/plans/" + course.plan() + "/gradebook"), learner ? course.learner() : tutor, learner ? "LEARNER" : "TUTOR", null).andExpect(jsonPath("$.exams[0].grading").value(true))
                    .andExpect(jsonPath("$.exams[0].percent").value(nullValue()));
        }
        String path = PATH + exam + "/attempts/" + first;
        call(put(path + "/questions/3/grade"), tutor, "TUTOR", "{\"version\":0,\"points\":1}").andExpect(status().isOk());
        call(post(path + "/return"), tutor, "TUTOR", null).andExpect(status().isOk());
        learner(get(API + "/plans/" + course.plan() + "/gradebook"), null).andExpect(jsonPath("$.exams[0].percent").value(20.0));
    }

    /** Points by topic tell the score of an essay, also in a report. */
    @Test
    void aReportDoesNotTellAClosedScore() throws Exception {
        String exam = given("GR8", ",\"scorePolicy\":\"WHEN_RELEASED\""), attempt = taken(exam, 1);
        mark(exam, 3, "\"points\":7").andExpect(status().isOk());
        handBack(exam).andExpect(status().isOk());
        String report = read(call(post(API + "/plans/" + course.plan() + "/reports"), tutor, "TUTOR", "{\"examIds\":[\"" + exam + "\"],\"useAi\":false}").andExpect(status().isCreated()), "$.id");
        call(patch(API + "/reports/" + report), tutor, "TUTOR", "{\"tutorContent\":{\"SUMMARY\":\"Tốt\"}}").andExpect(status().isOk());
        call(post(API + "/reports/" + report + "/publish"), tutor, "TUTOR", null).andExpect(status().isOk());
        result(exam, attempt).andExpect(jsonPath("$.answersVisible").value(true)).andExpect(jsonPath("$.attempt.score").value(nullValue()));
        learner(get(API + "/reports/" + report), null).andExpect(jsonPath("$.metrics.exams[0].percent").value(nullValue())).andExpect(jsonPath("$.metrics.topics", hasSize(0)));
        call(post(PATH + exam + "/release"), tutor, "TUTOR", "{\"score\":\"OPEN\"}").andExpect(status().isOk());
        learner(get(API + "/reports/" + report), null).andExpect(jsonPath("$.metrics.topics", hasSize(1)));
    }

    /** The tutor answers what they see: points changed in another tab meanwhile are not written over. */
    @Test
    void aDecisionIsAboutThePointsThatWereSeen() throws Exception {
        String exam = given("GR9", ""), attempt = taken(exam, 1), path = PATH + exam + "/attempts/" + attempt + "/questions/3/grade";
        mark(exam, 3, "\"points\":4").andExpect(status().isOk());
        handBack(exam).andExpect(status().isOk());
        String review = read(ask(exam, attempt, 3).andExpect(status().isCreated()), "$.id");
        call(put(path), tutor, "TUTOR", "{\"version\":1,\"points\":6,\"reason\":\"Tab kia\"}").andExpect(status().isOk());
        for (String decision : List.of("\"decision\":\"CHANGE\",\"points\":5", "\"decision\":\"KEEP\"")) {
            decide(review, "{\"version\":1,\"answer\":\"x\"," + decision + "}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRADE_CHANGED"));
        }
        call(get(API + "/score-reviews?status=OPEN"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(1)));
        decide(review, "{\"answer\":\"x\",\"decision\":\"KEEP\"}").andExpect(status().isBadRequest());
        decide(review, "{\"version\":2,\"answer\":\"Đã cộng\",\"decision\":\"KEEP\"}").andExpect(jsonPath("$.status").value("KEPT"));
    }

    @Test
    void aLearnerAsksOnceForAQuestionWithinSevenDaysOfThatAttempt() throws Exception {
        String exam = given("GR6", ",\"maxAttempts\":2"), first = taken(exam, 1);
        mark(exam, 3, "\"points\":4,\"comment\":\"Thiếu ý\"").andExpect(status().isOk());
        handBack(exam).andExpect(status().isOk());
        String second = taken(exam, 2);
        jdbc.sql("UPDATE attempts SET score_visible_at = score_visible_at - interval '10 days' WHERE id = ?::uuid").param(first).update();
        mark(exam, 3, "\"points\":4").andExpect(status().isOk());
        handBack(exam).andExpect(status().isOk());
        ask(exam, first, 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_OVER"));
        ask(exam, second, 9).andExpect(status().isNotFound());
        call(post(PATH + exam + "/attempts/" + second + "/questions/3/review"), UUID.randomUUID(), "LEARNER", "{\"reason\":\"x\"}").andExpect(status().isNotFound());
        String keep = read(ask(exam, second, 2).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("OPEN")), "$.id"), change = read(ask(exam, second, 3).andExpect(status().isCreated()), "$.id");
        ask(exam, second, 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_ASKED"));
        call(get(API + "/score-reviews?status=OPEN"), tutor, "TUTOR", null).andExpect(jsonPath("$", hasSize(2))).andExpect(jsonPath("$[0].id").value(keep)).andExpect(jsonPath("$[0].attemptNo").value(2));
        call(get(API + "/score-reviews"), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$", hasSize(0)));
        call(get(API + "/score-reviews"), course.learner(), "LEARNER", null).andExpect(status().isForbidden());

        decide(keep, "{\"version\":0,\"decision\":\"KEEP\"}").andExpect(status().isBadRequest());
        call(put(API + "/score-reviews/" + keep), UUID.randomUUID(), "TUTOR", "{\"version\":0,\"decision\":\"KEEP\",\"answer\":\"x\"}").andExpect(status().isNotFound());
        decide(keep, "{\"version\":0,\"decision\":\"KEEP\",\"answer\":\"B chưa đúng\"}").andExpect(jsonPath("$.status").value("KEPT"));
        decide(change, "{\"version\":1,\"decision\":\"CHANGE\",\"points\":4,\"answer\":\"x\"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_POINTS"));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM score_changes WHERE attempt_id = ?::uuid").param(second).query(Integer.class).single());

        // two tabs decide at once
        CyclicBarrier together = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var both = Stream.of(5, 6).map(points -> pool.submit(() -> {
                together.await();
                return decide(change, "{\"version\":1,\"decision\":\"CHANGE\",\"points\":" + points + ",\"answer\":\"Cộng thêm\"}").andReturn().getResponse().getStatus();
            })).toList();
            assertEquals(List.of(200, 409), Stream.of(both.get(0).get(), both.get(1).get()).sorted().toList());
        }
        assertEquals(1, jdbc.sql("SELECT count(*) FROM score_changes WHERE review_id = ?::uuid").param(change).query(Integer.class).single());
        result(exam, second).andExpect(jsonPath("$.items[1].review.status").value("KEPT")).andExpect(jsonPath("$.items[1].review.answer").value("B chưa đúng"))
                .andExpect(jsonPath("$.items[2].review.status").value("CHANGED")).andExpect(jsonPath("$.items[2].changes", hasSize(1)));
        assertEquals(List.of("EXAM_REVIEW_ASKED", "EXAM_REVIEW_ASKED", "EXAM_REVIEW_KEPT", "EXAM_SCORE_CHANGED"), events(exam).subList(events(exam).size() - 4, events(exam).size()));
    }
}
