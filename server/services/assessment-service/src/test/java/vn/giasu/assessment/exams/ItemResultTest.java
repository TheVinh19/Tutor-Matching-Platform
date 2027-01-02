package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import vn.giasu.assessment.exams.ItemResult.Outcome;

class ItemResultTest {
    static void expect(Double earned, Outcome outcome, ItemResult r) {
        assertEquals(earned, r.earned());
        assertEquals(outcome, r.outcome());
    }

    @Test
    void theMaximumAsItIsShownIsAllOfIt() {
        double third = 1.0 / 3, sixth = 1.0 / 6;
        expect(third, Outcome.RIGHT, ItemResult.of(true, null, .33, null, third));
        assertEquals(.17, ItemResult.limit(sixth));
        expect(sixth, Outcome.RIGHT, ItemResult.of(true, null, .17, null, sixth));
        expect(.16, Outcome.PARTIAL, ItemResult.of(true, null, .16, null, sixth));
        expect(12.0, Outcome.RIGHT, ItemResult.of(true, null, 12.0, null, 12));
        expect(99.99, Outcome.PARTIAL, ItemResult.of(true, null, 99.99, null, 100));
        expect(0.0, Outcome.WRONG, ItemResult.of(true, null, 0.0, null, .004)); // its maximum shows as 0
    }

    @Test
    void everyOutcome() {
        expect(.5, Outcome.RIGHT, ItemResult.of(true, 1.0, null, null, .5));
        expect(.125, Outcome.PARTIAL, ItemResult.of(true, .25, null, null, .5));
        expect(0.0, Outcome.WRONG, ItemResult.of(true, 0.0, null, null, .5));
        expect(0.0, Outcome.BLANK, ItemResult.of(false, 0.0, null, null, .5));
        expect(0.0, Outcome.BLANK, ItemResult.of(false, null, 0.0, null, 4));
        expect(null, Outcome.WAITING, ItemResult.of(true, null, null, null, 4));
    }

    @Test
    void whatTheTutorSetsInsteadWins() {
        expect(0.0, Outcome.WRONG, ItemResult.of(true, 1.0, null, 0.0, .5));
        expect(.5, Outcome.RIGHT, ItemResult.of(true, 0.0, null, .5, .5));
        expect(1.0, Outcome.PARTIAL, ItemResult.of(true, null, 3.0, 1.0, 4));
    }

    @Test
    void aLearnerSeesNoEssayBeforeTheScore() {
        ItemResult marked = ItemResult.of(true, null, 3.0, null, 4);
        expect(null, Outcome.WAITING, ItemResult.shown(marked, true, false, true));
        expect(3.0, Outcome.PARTIAL, ItemResult.shown(marked, true, true, true));
        expect(3.0, Outcome.PARTIAL, ItemResult.shown(marked, true, false, false));
        expect(0.0, Outcome.WRONG, ItemResult.shown(ItemResult.of(true, 0.0, null, null, 1), false, false, true));
    }
}
