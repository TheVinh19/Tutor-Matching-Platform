package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.exams.Comparison.Line;
import vn.giasu.assessment.exams.Comparison.Trend;
import vn.giasu.assessment.exams.Exams.Graded;

/** The rules for saying "better" or "worse": thresholds of section 15.1 of the plan. */
class ComparisonTest {
    /** An exam from groups like "A 6/10" (topic A, 6 of 10 right, difficulty 1) or "A 6/10 2" (difficulty 2). */
    static List<Graded> exam(String... groups) {
        List<Graded> questions = new ArrayList<>();
        for (String g : groups) {
            String[] p = g.split("[ /]");
            for (int i = 0; i < Integer.parseInt(p[2]); i++) {
                questions.add(new Graded(UUID.nameUUIDFromBytes(p[0].getBytes()), p[0], null, p.length > 3 ? Integer.parseInt(p[3]) : 1, i < Integer.parseInt(p[1]),
                        i < Integer.parseInt(p[1]) ? 1 : 0, 1));
            }
        }
        return questions;
    }

    static Line topic(String name, Comparison c) {
        return c.topics().stream().filter(t -> t.topic().equals(name)).findFirst().orElseThrow();
    }

    static List<String> warnings(Comparison c) {
        return c.warnings().stream().map(w -> w.code() + (w.exam() == null ? "" : " " + w.exam())).toList();
    }

    @Test
    void aChangeCountsFromTwentyPoints() {
        Comparison c = Comparison.of(List.of(exam("A 5/10", "B 7/10", "C 12/20"), exam("A 6/10", "B 7/10", "C 11/20"), exam("A 7/10", "B 5/10", "C 10/20")));
        assertEquals(new Line(UUID.nameUUIDFromBytes("A".getBytes()), "A", null, topic("A", c).cells(), 20.0, Trend.IMPROVED), topic("A", c));
        assertEquals(-20.0, topic("B", c).change());
        assertEquals(Trend.DECLINED, topic("B", c).trend());
        assertEquals(List.of(60.0, 55.0, 50.0), topic("C", c).cells().stream().map(Comparison.Cell::percent).toList());
        assertEquals(-10.0, topic("C", c).change());
        assertEquals(Trend.UNCLEAR, topic("C", c).trend());
        assertEquals(Trend.UNCLEAR, c.overall().trend()); // 24/40, 24/40, 22/40
        assertEquals(-5.0, c.overall().change());
        assertEquals(List.of(), warnings(c));
    }

    /** Three choices of half a point, all right, and an essay with 2 of 6 points. */
    @Test
    void anEssayCountsByItsPoints() {
        UUID topic = UUID.nameUUIDFromBytes("A".getBytes());
        List<Graded> essay = new ArrayList<>(List.of(new Graded(topic, "A", null, 2, null, 2, 6)));
        for (int i = 0; i < 3; i++) essay.add(new Graded(topic, "A", null, 1, true, 0.5, 0.5));
        Comparison c = Comparison.of(List.of(essay, exam("A 9/10")));
        assertEquals(new Comparison.Cell(null, 4, 46.7), topic("A", c).cells().getFirst());
        assertEquals(43.3, topic("A", c).change());
        assertEquals(Trend.IMPROVED, c.overall().trend());
    }

    /** 57.1% and 77.1% on the page, but less than 20 points apart. */
    @Test
    void theThresholdsApplyToTheExactNumbers() {
        Comparison c = Comparison.of(List.of(exam("A 4/7"), exam("A 37/48")));
        assertEquals(List.of(57.1, 77.1), topic("A", c).cells().stream().map(Comparison.Cell::percent).toList());
        assertEquals(new Comparison.Change(19.9, Trend.UNCLEAR), c.overall());
        assertEquals(Trend.UNCLEAR, topic("A", c).trend());
        assertEquals(Trend.DECLINED, Comparison.of(List.of(exam("A 7/10"), exam("A 5/10"))).overall().trend());

        // 17 of 42 questions are one level harder: 0.405 above the first exam.
        assertEquals(List.of("HARDER 1"), warnings(Comparison.of(List.of(exam("A 5/10 1"), exam("A 9/25 1", "A 9/17 2")))));
    }

    /** The number shown never says 20 when the conclusion says less than 20. */
    @Test
    void aChangeJustBelowTheThresholdIsNotShownAsTheThreshold() {
        Comparison.Change up = Comparison.of(List.of(exam("A 5/9"), exam("A 37/49"))).overall(); // 19.9546 points
        assertEquals(new Comparison.Change(19.9, Trend.UNCLEAR), up);
        Comparison down = Comparison.of(List.of(exam("A 37/49"), exam("A 5/9")));
        assertEquals(new Comparison.Change(-19.9, Trend.UNCLEAR), down.overall());
        assertEquals(-19.9, topic("A", down).change());

        // Exactly on it, and just above.
        assertEquals(new Comparison.Change(20.0, Trend.IMPROVED), Comparison.of(List.of(exam("A 1/5"), exam("A 2/5"))).overall());
        assertEquals(new Comparison.Change(-20.0, Trend.DECLINED), Comparison.of(List.of(exam("A 2/5"), exam("A 1/5"))).overall());
        assertEquals(new Comparison.Change(20.0, Trend.IMPROVED), Comparison.of(List.of(exam("A 3/46"), exam("A 13/49"))).overall()); // 20.009
    }

    @Test
    void aTopicNeedsFourQuestionsInEveryExam() {
        Comparison c = Comparison.of(List.of(exam("A 0/4", "B 0/3"), exam("A 4/4", "B 3/3")));
        assertEquals(Trend.IMPROVED, topic("A", c).trend());
        assertEquals(Trend.NOT_ENOUGH_DATA, topic("B", c).trend());
        assertNull(topic("B", c).change());

        Comparison middle = Comparison.of(List.of(exam("A 1/5"), exam("A 1/3", "B 1/5"), exam("A 5/5")));
        assertEquals(Trend.NOT_ENOUGH_DATA, topic("A", middle).trend());

        Comparison tiny = Comparison.of(List.of(exam("A 0/3"), exam("A 3/3")));
        assertEquals(Trend.NOT_ENOUGH_DATA, tiny.overall().trend());
        assertNull(tiny.overall().change());
    }

    @Test
    void examsWithOtherTopicsAreComparedOnTheSharedOnesOnly() {
        Comparison c = Comparison.of(List.of(exam("B 4/4", "A 2/6"), exam("A 5/5", "C 0/5")));
        assertEquals(Trend.IMPROVED, topic("A", c).trend());
        assertEquals(Trend.NOT_ENOUGH_DATA, topic("B", c).trend());
        assertNull(topic("B", c).cells().get(1));
        assertNull(topic("C", c).cells().get(0));
        assertEquals(Trend.NOT_COMPARABLE, c.overall().trend()); // A is 60% of the first exam but 50% of the second
        assertNull(c.overall().change());
        assertEquals(List.of("DIFFERENT_TOPICS"), warnings(c));
        assertEquals(List.of("A", "B", "C"), c.topics().stream().map(Line::topic).toList()); // the shared one first

        assertEquals(Trend.IMPROVED, Comparison.of(List.of(exam("A 2/6", "B 0/4"), exam("A 6/6", "C 4/4"))).overall().trend()); // 60% of both is enough
    }

    @Test
    void anExamThatIsHarderOrEasierGetsAWarning() {
        // The second exam lies exactly 0.4 above the first, which is still fine.
        Comparison c = Comparison.of(List.of(exam("A 6/6 1", "A 4/4 2"), exam("A 2/2 1", "A 3/8 2"), exam("A 1/1 1", "A 4/9 2"), exam("A 9/10 1")));
        assertEquals(List.of(1.4, 1.8, 1.9, 1.0), c.averageDifficulty());
        assertEquals(List.of("HARDER 2"), warnings(c));
        assertEquals(Trend.UNCLEAR, c.overall().trend()); // still compared, the warning says how far to trust it
        assertEquals(List.of("EASIER 1"), warnings(Comparison.of(List.of(exam("A 5/10 2"), exam("A 5/10 1")))));
    }
}
