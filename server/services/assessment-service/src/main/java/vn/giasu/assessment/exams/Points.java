package vn.giasu.assessment.exams;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * What each question is worth, the one rule for every exam: a question keeps the points set for it, and the others of its section share what is
 * left equally. An exam without sections is one of 10 points. Nothing is rounded here.
 */
public final class Points {
    /** own: the points set for this question, if any. */
    public record Item(UUID id, UUID sectionId, Double own) {}

    private Points() {}

    public static Map<UUID, Double> max(Layout layout, List<Item> items) {
        Map<UUID, Double> max = new HashMap<>();
        for (int i = 0; i < layout.sections().size(); i++) {
            List<Item> here = of(layout, items, i);
            Double points = layout.sections().get(i).points();
            long open = here.stream().filter(q -> q.own() == null).count();
            double each = open == 0 || points == null ? 0 : Math.max(0, points - own(here)) / open;
            here.forEach(q -> max.put(q.id(), q.own() == null ? Double.valueOf(each) : q.own()));
        }
        return max;
    }

    /** What all sections are worth together; one without questions counts for nothing. */
    public static double total(Layout layout, List<Item> items) {
        return IntStream.range(0, layout.sections().size()).mapToDouble(i -> {
            List<Item> here = of(layout, items, i);
            Double points = layout.sections().get(i).points();
            return here.isEmpty() ? 0 : points == null ? own(here) : points;
        }).sum();
    }

    /** The questions of a section. */
    public static List<Item> of(Layout layout, List<Item> items, int section) { return items.stream().filter(q -> layout.indexOf(q.sectionId()) == section).toList(); }

    public static double own(List<Item> items) { return items.stream().map(Item::own).filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum(); }
}
