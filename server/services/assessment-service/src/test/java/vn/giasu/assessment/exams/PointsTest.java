package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.exams.Layout.Place;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Points.Item;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;

class PointsTest {
    static final UUID ONE = UUID.randomUUID(), TWO = UUID.randomUUID(), THREE = UUID.randomUUID();

    static Section section(UUID id, Double points) { return new Section(id, "", "", points, true); }

    static List<Item> items(int count, UUID section, Double own) {
        List<Item> all = new ArrayList<>();
        for (int i = 0; i < count; i++) all.add(new Item(UUID.randomUUID(), section, own));
        return all;
    }

    static double score(Layout layout, List<Item> items, double... credits) {
        Map<UUID, Double> max = Points.max(layout, items);
        double sum = 0;
        for (int i = 0; i < credits.length; i++) sum += credits[i] * max.get(items.get(i).id());
        return Scoring.score(Scoring.FULL * sum / Points.total(layout, items));
    }

    /** The maths paper of the national exam: 12 questions for 3 points, 4 with four statements for 4, 6 short answers for 3. */
    @Test
    void theMathsPaper() {
        Layout layout = new Layout(List.of(section(ONE, 3.0), section(TWO, 4.0), section(THREE, 3.0)), List.of());
        List<Item> all = items(12, ONE, null);
        all.addAll(items(4, TWO, null));
        all.addAll(items(6, THREE, null));
        Map<UUID, Double> max = Points.max(layout, all);
        assertEquals(.25, max.get(all.get(0).id()));
        assertEquals(1, max.get(all.get(12).id()));
        assertEquals(.5, max.get(all.get(16).id()));

        double[] credits = new double[22];
        assertEquals(0, score(layout, all, credits));
        for (int i = 0; i < 9; i++) credits[i] = 1;
        QuestionBody statements = QuestionBody.plain(List.of("a", "b", "c", "d"), "A1B1C1D1");
        int at = 12;
        for (String answer : List.of("A1B1C1D1", "A1B1C1D0", "A1B1C0D0", "A1B0C0D0")) credits[at++] = Marking.credit(QuestionType.TRUE_FALSE, statements, answer);
        for (int i = 16; i < 20; i++) credits[i] = 1;
        assertEquals(6.10, score(layout, all, credits));
        java.util.Arrays.fill(credits, 1);
        assertEquals(10, score(layout, all, credits));
    }

    @Test
    void anyTotalBecomesTenPoints() {
        Layout twenty = new Layout(List.of(section(ONE, 20.0)), List.of());
        List<Item> all = items(1, ONE, 12.0);
        all.addAll(items(4, ONE, null));
        assertEquals(2, Points.max(twenty, all).get(all.get(1).id()));
        assertEquals(10, score(twenty, all, 1, 1, 1, 1, 1));
        assertEquals(6, score(twenty, all, 1));
        Layout open = new Layout(List.of(section(ONE, null)), List.of()); // worth what its questions are worth
        assertEquals(5, score(open, items(4, ONE, 1.5), 1, 1));
    }

    @Test
    void equalSharesAddUpExactly() {
        for (int count = 1; count <= 50; count++) {
            double[] all = new double[count];
            java.util.Arrays.fill(all, 1);
            assertEquals(10, score(Layout.DEFAULT, items(count, null, null), all), count + " questions");
        }
    }

    /** Exams from before sections: the questions marked by themselves share what the essays leave. */
    @Test
    void anOldLiteraturePaperKeepsItsPoints() {
        List<Item> all = items(1, null, 4.0);
        all.addAll(items(12, null, null));
        assertEquals(.5, Points.max(Layout.DEFAULT, all).get(all.get(1).id()));
        assertEquals(5.5, score(Layout.DEFAULT, all, 2.5 / 4, 1, 1, 1, 1, 1, 1));
    }

    @Test
    void tidyKeepsSectionsAndSharedTextsTogether() {
        Layout layout = new Layout(List.of(section(ONE, 5.0), section(TWO, 5.0)), List.of());
        UUID text = UUID.randomUUID();
        Place a = new Place(UUID.randomUUID(), TWO, null), b = new Place(UUID.randomUUID(), ONE, text), c = new Place(UUID.randomUUID(), null, null),
                d = new Place(UUID.randomUUID(), ONE, text);
        assertEquals(List.of(b, d, c, a), layout.tidy(List.of(a, b, c, d)));
    }
}
