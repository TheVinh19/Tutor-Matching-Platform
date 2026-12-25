package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ScoringTest {
    @Test
    void multipleChoiceKeepsTheOldPercentForEveryPossibleResult() {
        for (int total = 1; total <= 50; total++) {
            for (int right = 0; right <= total; right++) {
                double each = Scoring.pointsPerChoice(total, 0);
                assertEquals(Math.round(right * 1000.0 / total) / 10.0, Scoring.percent(right * each, total * each), right + "/" + total);
            }
        }
    }

    @Test
    void onlyTheTotalIsRounded() {
        assertEquals(10.0, Scoring.score(30 * Scoring.pointsPerChoice(30, 0)));
        assertEquals(3.33, Scoring.score(Scoring.pointsPerChoice(3, 0)));
    }

    @Test
    void choicesShareWhatTheEssaysLeave() {
        assertEquals(0.5, Scoring.pointsPerChoice(8, 6)); // the example in QĐ-11
        assertEquals(0.0, Scoring.pointsPerChoice(0, 10));
    }
}
