package vn.giasu.assessment.mistakes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.mistakes.Mastery.Answered;
import vn.giasu.assessment.mistakes.Mastery.Status;

class MasteryTest {
    private final List<Answered> history = new ArrayList<>();

    private Mastery then(Outcome outcome, String at) {
        history.add(new Answered(OffsetDateTime.parse(at), outcome));
        return Mastery.of(history, null);
    }

    @Test
    void threeRightAnswersOnTwoDaysMasterIt() {
        then(Outcome.WRONG, "2027-01-01T09:00+07:00");
        then(Outcome.RIGHT, "2027-01-02T09:00+07:00");
        then(Outcome.RIGHT, "2027-01-02T10:00+07:00");
        assertEquals(Status.PRACTISING, then(Outcome.RIGHT, "2027-01-02T11:00+07:00").status());
        Mastery m = then(Outcome.RIGHT, "2027-01-03T09:00+07:00");
        assertEquals(Status.MASTERED, m.status());
        assertEquals(4, m.streak());
        Mastery again = then(Outcome.WRONG, "2027-01-10T09:00+07:00");
        assertEquals(new Mastery(Status.UNFIXED, 0, OffsetDateTime.parse("2027-01-11T09:00+07:00")), again);
    }

    @Test
    void twoRightAnswersOnTwoDaysAreNotEnough() {
        then(Outcome.BLANK, "2027-01-01T09:00+07:00");
        then(Outcome.RIGHT, "2027-01-02T09:00+07:00");
        assertEquals(Status.PRACTISING, then(Outcome.RIGHT, "2027-01-04T09:00+07:00").status());
    }

    @Test
    void aDayIsOneInVietnam() {
        then(Outcome.RIGHT, "2027-01-02T16:20Z");
        then(Outcome.RIGHT, "2027-01-02T16:30Z"); // 23:30
        assertEquals(Status.MASTERED, then(Outcome.RIGHT, "2027-01-02T17:30Z").status()); // 00:30
        history.clear();
        then(Outcome.RIGHT, "2027-01-02T17:10Z");
        then(Outcome.RIGHT, "2027-01-02T23:30Z");
        assertEquals(Status.PRACTISING, then(Outcome.RIGHT, "2027-01-03T01:30Z").status()); // another day in UTC only
    }

    @Test
    void partOfThePointsIsStillAMistake() {
        then(Outcome.RIGHT, "2027-01-01T09:00+07:00");
        assertEquals(Status.UNFIXED, then(Outcome.PARTIAL, "2027-01-02T09:00+07:00").status());
    }

    @Test
    void theNextReviewMovesAwayWithEveryRightAnswer() {
        int[] days = {1, 3, 7, 14, 30};
        OffsetDateTime at = OffsetDateTime.parse("2027-01-01T09:00+07:00");
        then(Outcome.WRONG, at.toString());
        for (int i = 0; i < days.length; i++) {
            assertEquals(at.plusDays(days[i]), Mastery.of(history, null).nextReview());
            at = at.plusDays(days[i]);
            then(Outcome.RIGHT, at.toString());
        }
        assertNull(Mastery.of(history, null).nextReview());
    }

    @Test
    void sayingItWentWellOnlyMovesTheReview() {
        then(Outcome.WRONG, "2027-01-01T09:00+07:00");
        Mastery m = Mastery.of(history, OffsetDateTime.parse("2027-01-05T09:00+07:00"));
        assertEquals(new Mastery(Status.UNFIXED, 0, OffsetDateTime.parse("2027-01-06T09:00+07:00")), m);
        assertEquals(OffsetDateTime.parse("2027-01-02T09:00+07:00"), Mastery.of(history, OffsetDateTime.parse("2026-12-05T09:00+07:00")).nextReview());
    }

    @Test
    void anAnswerNobodyHasMarkedCountsForNothing() {
        assertEquals(new Mastery(Status.WAITING, 0, null), then(Outcome.WAITING, "2027-01-01T09:00+07:00"));
        then(Outcome.RIGHT, "2027-01-02T09:00+07:00");
        assertEquals(1, then(Outcome.WAITING, "2027-01-03T09:00+07:00").streak());
    }
}
