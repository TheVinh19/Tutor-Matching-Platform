package vn.giasu.assessment.homework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.classes.SessionPhase;
import vn.giasu.assessment.homework.DueDates.Due;
import vn.giasu.assessment.homework.Homework.DueMode;
import vn.giasu.assessment.homework.Homework.LatePolicy;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.SolutionPolicy;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.homework.HomeworkContent.Grading;
import vn.giasu.assessment.homework.HomeworkContent.Question;
import vn.giasu.common.web.ApiException;

/** The rules that depend on nothing but the homework, what was handed in and the time. */
class HomeworkLifeTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2027-01-10T08:00:00Z");

    private static Homework homework(Status status, OffsetDateTime due, LatePolicy late, OffsetDateTime until, SolutionPolicy solution, OffsetDateTime released) {
        return new Homework(null, null, null, null, null, null, null, null, "x", 1, Grading.OVERALL, BigDecimal.TEN, AnswerMode.BOTH, 2, due == null ? DueMode.NONE : DueMode.FIXED, null, false, due,
                NOW.minusDays(1), true, late, until, solution, released, status, null, NOW.minusDays(1), null, null, null, NOW.minusDays(1));
    }

    private static Homework open(OffsetDateTime due) { return homework(Status.OPEN, due, LatePolicy.REFUSE, null, SolutionPolicy.WITH_RESULT, null); }

    private static Tries tries(int used, SubmissionState latest, Redo redo) { return new Tries(used, used, latest, NOW, false, NOW, false, redo); }

    private static Redo redo(OffsetDateTime due) { return new Redo(UUID.randomUUID(), 1, List.of(), Map.of(), "", due, NOW); }

    @Test
    void who_can_hand_in() {
        for (Status s : Status.values()) assertEquals(s == Status.OPEN ? SubmitRight.NORMAL : SubmitRight.NONE, SubmitRight.of(homework(s, null, LatePolicy.REFUSE, null, SolutionPolicy.MANUAL, null), Tries.NONE, NOW));
        assertEquals(SubmitRight.NONE, SubmitRight.of(homework(Status.OPEN, null, LatePolicy.REFUSE, null, SolutionPolicy.MANUAL, NOW), tries(1, SubmissionState.REDO, redo(null)), NOW));
        // At the deadline is in time, a moment later is not.
        assertEquals(SubmitRight.NORMAL, SubmitRight.of(open(NOW), Tries.NONE, NOW));
        assertEquals(SubmitRight.NONE, SubmitRight.of(open(NOW), Tries.NONE, NOW.plusNanos(1000)));
        assertEquals(SubmitRight.NORMAL, SubmitRight.of(homework(Status.OPEN, NOW, LatePolicy.ACCEPT, null, SolutionPolicy.MANUAL, null), Tries.NONE, NOW.plusYears(1)));
        assertEquals(SubmitRight.NONE, SubmitRight.of(homework(Status.OPEN, NOW, LatePolicy.ACCEPT, NOW.plusDays(1), SolutionPolicy.MANUAL, null), Tries.NONE, NOW.plusDays(2)));
        // A lesson that moved past the end for late work takes that along.
        assertEquals(SubmitRight.NORMAL, SubmitRight.of(homework(Status.OPEN, NOW.plusDays(3), LatePolicy.ACCEPT, NOW.plusDays(1), SolutionPolicy.MANUAL, null), Tries.NONE, NOW.plusDays(2)));
        assertEquals(SubmitRight.NONE, SubmitRight.of(open(null), tries(2, SubmissionState.RETURNED, null), NOW));
        assertEquals(SubmitRight.NORMAL, SubmitRight.of(open(null), tries(1, SubmissionState.RETURNED, null), NOW));
        assertEquals(SubmitRight.NONE, SubmitRight.of(open(null), tries(1, SubmissionState.GRADING, null), NOW));
        // Corrections: also closed, without tries and after the first deadline, until their own.
        Homework closed = homework(Status.CLOSED, NOW.minusDays(5), LatePolicy.REFUSE, null, SolutionPolicy.MANUAL, null);
        assertEquals(SubmitRight.REDO, SubmitRight.of(closed, tries(2, SubmissionState.REDO, redo(NOW)), NOW));
        assertEquals(SubmitRight.NONE, SubmitRight.of(closed, tries(2, SubmissionState.REDO, redo(NOW)), NOW.plusSeconds(1)));
        assertEquals(SubmitRight.REDO, SubmitRight.of(homework(Status.CLOSED, NOW, LatePolicy.ACCEPT, NOW, SolutionPolicy.MANUAL, null), tries(2, SubmissionState.REDO, redo(NOW)), NOW.plusSeconds(1)));
    }

    @Test
    void when_the_solution_is_shown() {
        Homework withResult = open(NOW.plusDays(1));
        assertFalse(Solutions.open(withResult, tries(1, SubmissionState.RETURNED, null), NOW)); // one more try
        assertTrue(Solutions.open(withResult, tries(2, SubmissionState.RETURNED, null), NOW));
        assertTrue(Solutions.open(withResult, tries(1, SubmissionState.RETURNED, null), NOW.plusDays(2)));
        assertFalse(Solutions.open(withResult, tries(2, SubmissionState.SUBMITTED, null), NOW));
        Homework afterDue = homework(Status.OPEN, NOW, LatePolicy.REFUSE, null, SolutionPolicy.AFTER_DUE, null);
        assertFalse(Solutions.open(afterDue, Tries.NONE, NOW));
        assertTrue(Solutions.open(afterDue, Tries.NONE, NOW.plusSeconds(1)));
        assertFalse(Solutions.open(afterDue, tries(1, SubmissionState.GRADING, null), NOW.plusSeconds(1)));
        assertFalse(Solutions.open(afterDue, tries(1, SubmissionState.REDO, redo(NOW.plusDays(1))), NOW.plusSeconds(1)));
        assertFalse(Solutions.open(homework(Status.OPEN, NOW, LatePolicy.ACCEPT, null, SolutionPolicy.AFTER_DUE, null), Tries.NONE, NOW.plusDays(9)));
        assertTrue(Solutions.open(homework(Status.CLOSED, NOW, LatePolicy.ACCEPT, null, SolutionPolicy.AFTER_DUE, null), Tries.NONE, NOW.plusDays(9)));
        assertFalse(Solutions.open(homework(Status.CLOSED, NOW, LatePolicy.REFUSE, null, SolutionPolicy.MANUAL, null), tries(2, SubmissionState.RETURNED, null), NOW.plusDays(9)));
        assertFalse(Solutions.open(homework(Status.CANCELLED, NOW, LatePolicy.REFUSE, null, SolutionPolicy.AFTER_DUE, null), Tries.NONE, NOW.plusDays(9)));
    }

    @Test
    void how_far_the_learner_is() {
        Homework h = open(null);
        assertEquals(Progress.NOT_STARTED, Progress.of(h, Tries.NONE, false, NOW));
        assertEquals(Progress.IN_PROGRESS, Progress.of(h, Tries.NONE, true, NOW));
        assertEquals(Progress.SUBMITTED, Progress.of(h, tries(1, SubmissionState.SUBMITTED, null), true, NOW));
        assertEquals(Progress.GRADING, Progress.of(h, tries(1, SubmissionState.GRADING, null), true, NOW));
        assertEquals(Progress.REDO, Progress.of(h, tries(1, SubmissionState.REDO, redo(null)), true, NOW));
        assertEquals(Progress.GRADED, Progress.of(h, tries(1, SubmissionState.RETURNED, null), true, NOW));
        assertEquals(Progress.DONE, Progress.of(h, tries(2, SubmissionState.RETURNED, null), true, NOW));
        assertEquals(Progress.CANCELLED, Progress.of(homework(Status.CANCELLED, null, LatePolicy.REFUSE, null, SolutionPolicy.MANUAL, null), tries(2, SubmissionState.RETURNED, null), true, NOW));
    }

    @Test
    void the_deadline_follows_its_lesson() {
        OffsetDateTime due = NOW.plusDays(3);
        assertEquals(new Due(NOW.plusDays(5), false, false), DueDates.next(due, false, NOW.plusDays(5), SessionPhase.AHEAD, NOW));
        assertEquals(new Due(NOW.plusDays(2), false, false), DueDates.next(due, false, NOW.plusDays(2), SessionPhase.AHEAD, NOW));
        // At least a day is left, but never more than there was. Asked again later it stays.
        assertEquals(new Due(NOW.plusDays(1), false, false), DueDates.next(due, false, NOW.plusHours(2), SessionPhase.AHEAD, NOW));
        assertEquals(new Due(NOW.plusDays(1), false, false), DueDates.next(NOW.plusDays(1), false, NOW.plusHours(2), SessionPhase.AHEAD, NOW.plusHours(1)));
        assertEquals(new Due(NOW.plusHours(5), false, false), DueDates.next(NOW.plusHours(5), false, NOW.plusHours(2), SessionPhase.AHEAD, NOW));
        assertEquals(new Due(due, true, false), DueDates.next(due, false, due, SessionPhase.PAUSED, NOW));
        assertEquals(new Due(NOW.plusHours(4), false, false), DueDates.next(due, true, NOW.plusHours(4), SessionPhase.AHEAD, NOW));
        assertEquals(new Due(due, false, true), DueDates.next(due, false, due, SessionPhase.STOPPED, NOW));
        assertEquals(new Due(NOW.plusDays(1), false, true), DueDates.next(NOW.plusHours(1), false, NOW.plusHours(1), SessionPhase.STOPPED, NOW));
        // Started five minutes early, and taught: still the time of the lesson.
        assertEquals(new Due(NOW.plusMinutes(5), false, false), DueDates.next(NOW.plusMinutes(5), false, NOW.plusMinutes(5), SessionPhase.RUNNING, NOW));
        assertEquals(new Due(NOW.minusHours(2), false, false), DueDates.next(NOW.minusHours(2), false, NOW.minusHours(2), SessionPhase.TAUGHT, NOW));
    }

    private static Question essay(String points) { return new Question(UUID.randomUUID(), "OPEN", "Viết", null, null, null, points == null ? null : new BigDecimal(points), null); }

    private static Question choice(String correct, String points) {
        return new Question(UUID.randomUUID(), "MULTIPLE_CHOICE", "Chọn", List.of("1", "2"), correct, "vì", points == null ? null : new BigDecimal(points), null);
    }

    private static HomeworkContent content(AnswerMode mode, Grading grading, String max, Question... questions) {
        return new HomeworkContent("Làm bài", mode, grading, max == null ? null : new BigDecimal(max), List.of(questions), null, null, null, null);
    }

    private static void refused(HomeworkContent c) { assertThrows(ApiException.class, () -> HomeworkRules.check(c)); }

    @Test
    void what_homework_must_look_like() {
        HomeworkRules.check(content(AnswerMode.BOTH, Grading.PER_QUESTION, "10", essay("7.5"), choice("B", "2.50")));
        refused(content(AnswerMode.BOTH, Grading.PER_QUESTION, "10", essay("7"), choice("B", "2.5")));
        refused(content(AnswerMode.BOTH, Grading.PER_QUESTION, "10"));
        refused(content(AnswerMode.BOTH, Grading.PER_QUESTION, "10", essay(null)));
        refused(content(AnswerMode.BOTH, Grading.OVERALL, null));
        refused(content(AnswerMode.BOTH, Grading.OVERALL, "10", choice(null, null)));
        refused(content(AnswerMode.BOTH, Grading.OVERALL, "10", choice("C", null)));
        refused(content(AnswerMode.CONFIRM, Grading.COMMENT, null, essay(null)));
        assertNull(HomeworkRules.check(content(AnswerMode.BOTH, Grading.OVERALL, "10", choice("A", "3"))).questions().getFirst().points());
        HomeworkContent confirm = HomeworkRules.check(content(AnswerMode.CONFIRM, Grading.OVERALL, "10"));
        assertEquals(Grading.COMMENT, confirm.grading());
        assertNull(confirm.maxPoints());
        refused(new HomeworkContent(" ", AnswerMode.TEXT, Grading.COMMENT, null, null, null, null, null, null));
    }

    @Test
    void marks_add_up() {
        Question essay = essay("7.5");
        Question right = choice("B", "1.25");
        Question empty = choice("A", "1.25");
        HomeworkContent c = content(AnswerMode.BOTH, Grading.PER_QUESTION, "10", essay, right, empty);
        AutoMarks auto = AutoMarks.of(c, Map.of(right.id(), "B"));
        assertEquals(Map.of(right.id(), true, empty.id(), false), auto.right());
        assertThrows(ApiException.class, () -> Marks.NONE.score(c, auto, false)); // the essay waits
        assertEquals(new BigDecimal("6.50"), new Marks(null, Map.of(essay.id(), new BigDecimal("5.25")), null, null).score(c, auto, false));
        // The key was wrong: the tutor overrules it.
        assertEquals(new BigDecimal("7.75"), new Marks(null, Map.of(essay.id(), new BigDecimal("5.25"), empty.id(), new BigDecimal("1.25")), null, null).score(c, auto, false));
        assertThrows(ApiException.class, () -> new Marks(null, Map.of(essay.id(), new BigDecimal("7.51")), null, null).requireFits(c));
        assertThrows(ApiException.class, () -> new Marks(BigDecimal.ONE, null, null, null).requireFits(c));
        HomeworkContent whole = content(AnswerMode.FILE, Grading.OVERALL, "10");
        assertThrows(ApiException.class, () -> Marks.NONE.score(whole, null, true));
        assertEquals(BigDecimal.TEN, new Marks(BigDecimal.TEN, null, null, null).score(whole, null, false));
        HomeworkContent remarks = content(AnswerMode.FILE, Grading.COMMENT, null);
        assertThrows(ApiException.class, () -> Marks.NONE.score(remarks, null, false));
        assertNull(new Marks(null, null, null, "Tốt").score(remarks, null, false));
    }
}
