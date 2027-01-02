package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Variants.Item;
import vn.giasu.assessment.exams.Variants.Place;
import vn.giasu.assessment.exams.Variants.Variant;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;

class VariantsTest {
    static final UUID A = new UUID(9, 1), B = new UUID(9, 2), TEXT = new UUID(8, 1), OTHER = new UUID(8, 2);

    static UUID id(int n) { return new UUID(0, n); }

    static Item item(int n, UUID section, UUID text, boolean pinned) {
        return new Item(id(n), section, text, pinned, QuestionType.MULTIPLE_CHOICE, QuestionBody.plain(List.of("1", "2", "3", "4"), "B"));
    }

    static List<UUID> order(Variant v) { return v.places().stream().map(Place::questionId).toList(); }

    @Test
    void sectionsStayApartAndOnlyThoseThatMayAreMixed() {
        Layout layout = new Layout(List.of(new Section(A, "I", "", 5.0, false), new Section(B, "II", "", 5.0, true)), List.of());
        List<Item> items = new ArrayList<>(IntStream.rangeClosed(1, 5).mapToObj(n -> item(n, A, null, false)).toList());
        items.addAll(IntStream.rangeClosed(6, 15).mapToObj(n -> item(n, B, null, false)).toList());
        List<Variant> made = Variants.make(layout, items, 4, true, new Random(1));
        assertEquals(List.of("101", "102", "103", "104"), made.stream().map(Variant::code).toList());
        for (Variant v : made) {
            assertEquals(List.of(id(1), id(2), id(3), id(4), id(5)), order(v).subList(0, 5));
            assertEquals(IntStream.rangeClosed(6, 15).mapToObj(VariantsTest::id).collect(java.util.stream.Collectors.toSet()), java.util.Set.copyOf(order(v).subList(5, 15)));
            assertTrue(v.places().stream().allMatch(p -> p.optionOrder().chars().sorted().mapToObj(c -> "" + (char) c).collect(java.util.stream.Collectors.joining()).equals("ABCD")));
        }
        assertEquals(4, made.stream().map(VariantsTest::order).distinct().count());
    }

    /** Questions of one text stay together and in order; a pinned one stays where it is, whatever lies around it. */
    @Test
    void textsMoveAsAWholeAndPinnedQuestionsDoNot() {
        List<Item> items = List.of(item(1, null, null, false), item(2, null, TEXT, false), item(3, null, TEXT, false), item(4, null, TEXT, false), item(5, null, null, true),
                item(6, null, null, false), item(7, null, OTHER, false), item(8, null, OTHER, false), item(9, null, null, false));
        java.util.Set<List<UUID>> seen = new java.util.HashSet<>();
        for (int seed = 0; seed < 200; seed++) {
            List<UUID> order = order(Variants.make(Layout.DEFAULT, items, 1, false, new Random(seed)).getFirst());
            assertEquals(9, java.util.Set.copyOf(order).size());
            assertEquals(4, order.indexOf(id(5)), "pinned");
            assertEquals(List.of(id(2), id(3), id(4)), order.subList(order.indexOf(id(2)), order.indexOf(id(2)) + 3));
            assertEquals(order.indexOf(id(7)) + 1, order.indexOf(id(8)));
            seen.add(order);
        }
        assertTrue(seen.size() > 10);
        assertTrue(seen.stream().anyMatch(o -> o.indexOf(id(2)) > 4), "over the pinned one too");
    }

    @Test
    void optionsAreOnlyMixedWhenAsked() {
        List<Item> items = IntStream.rangeClosed(1, 8).mapToObj(n -> item(n, null, null, false)).toList();
        assertTrue(Variants.make(Layout.DEFAULT, items, 2, false, new Random(3)).stream().flatMap(v -> v.places().stream()).allMatch(p -> p.optionOrder().equals("ABCD")));
        assertNotEquals(1, Variants.make(Layout.DEFAULT, items, 1, true, new Random(3)).getFirst().places().stream().map(Place::optionOrder).distinct().count());
    }

    @Test
    void oneQuestionHasOneOrder() {
        assertEquals(3, Variants.make(Layout.DEFAULT, List.of(item(1, null, null, false)), 3, false, new Random(1)).size());
    }
}
