package vn.giasu.assessment.homework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.homework.Homework.DueMode;
import vn.giasu.assessment.homework.Homework.LatePolicy;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.SolutionPolicy;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.homework.HomeworkContent.Grading;
import vn.giasu.assessment.homework.Overview.Average;
import vn.giasu.assessment.homework.Overview.Row;
import vn.giasu.assessment.homework.Overview.Share;

class OverviewTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2027-01-10T08:00:00Z");

    private static Row row(Status status, OffsetDateTime due, Integer max, Tries tries, String score) { return row(status, due, false, max, tries, score); }

    private static Row row(Status status, OffsetDateTime due, boolean waiting, Integer max, Tries tries, String score) {
        Homework h = new Homework(UUID.randomUUID(), null, null, null, null, null, null, null, "x", 1, max == null ? Grading.COMMENT : Grading.OVERALL, max == null ? null : BigDecimal.valueOf(max),
                AnswerMode.BOTH, 1, due == null ? DueMode.NONE : DueMode.FIXED, null, waiting, due, NOW.minusDays(9), true, LatePolicy.ACCEPT, null, SolutionPolicy.MANUAL, null, status, null,
                NOW.minusDays(9), null, null, null, NOW.minusDays(9));
        return new Row(h, tries, false, score == null ? null : new BigDecimal(score));
    }

    private static Tries sent(SubmissionState state, boolean late, Redo redo) { return new Tries(1, 1, state, NOW.minusDays(1), late, NOW.minusDays(1), late, redo); }

    private static Overview of(Row... rows) { return Overview.of(List.of(rows), NOW); }

    @Test
    void nothingGivenIsNotZeroPercent() {
        for (Overview o : List.of(of(), of(row(Status.DRAFT, null, 10, Tries.NONE, null), row(Status.SCHEDULED, null, 10, Tries.NONE, null),
                row(Status.CANCELLED, NOW.minusDays(1), 10, sent(SubmissionState.RETURNED, false, null), "9")))) {
            assertEquals(0, o.assigned());
            assertEquals(new Share(0, 0), o.completion());
            assertEquals(new Share(0, 0), o.onTime());
            assertEquals(0, o.average().of());
            assertNull(o.average().score());
        }
    }

    @Test
    void withoutADeadlineItIsNeitherInTimeNorOverdue() {
        Overview o = of(row(Status.OPEN, null, 10, Tries.NONE, null), row(Status.OPEN, null, 10, sent(SubmissionState.SUBMITTED, false, null), null));
        assertEquals(new Share(0, 0), o.onTime());
        assertEquals(new Share(0, 0), of(row(Status.OPEN, NOW.minusDays(2), true, 10, sent(SubmissionState.SUBMITTED, false, null), null)).onTime()); // its lesson waits for a new time
        assertEquals(List.of(2, 1, 0, 1), List.of(o.assigned(), o.waiting(), o.overdue(), o.toGrade()));
    }

    @Test
    void lateWorkIsDoneButNotInTime() {
        Overview o = of(row(Status.OPEN, NOW.minusDays(2), 10, sent(SubmissionState.RETURNED, true, null), "8"), row(Status.OPEN, NOW.minusDays(2), 10, Tries.NONE, null),
                row(Status.OPEN, NOW.plusDays(2), 10, Tries.NONE, null), row(Status.CLOSED, NOW.plusDays(2), 10, sent(SubmissionState.RETURNED, false, null), "6"));
        assertEquals(new Share(2, 4), o.completion());
        assertEquals(new Share(1, 3), o.onTime()); // the one due in two days says nothing yet
        assertEquals(1, o.overdue());
        assertEquals(1, o.waiting());
    }

    @Test
    void workToCorrectIsNotDone() {
        Redo past = new Redo(UUID.randomUUID(), 1, List.of(), Map.of(), "", NOW.minusHours(1), NOW.minusDays(1));
        Overview o = of(row(Status.OPEN, null, 10, sent(SubmissionState.REDO, false, past), null));
        assertEquals(List.of(1, 1, 0), List.of(o.redo(), o.overdue(), o.completion().done()));
    }

    @Test
    void scoresAreTakenOutOfTen() {
        Overview o = of(row(Status.OPEN, null, 100, sent(SubmissionState.RETURNED, false, null), "75"), row(Status.ARCHIVED, null, 10, sent(SubmissionState.RETURNED, false, null), "9"),
                row(Status.OPEN, null, null, sent(SubmissionState.RETURNED, false, null), null));
        assertEquals(new Average(new BigDecimal("8.3"), 2), o.average());
        assertEquals(3, o.completion().done());
    }
}
