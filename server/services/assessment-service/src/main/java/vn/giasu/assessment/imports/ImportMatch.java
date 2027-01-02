package vn.giasu.assessment.imports;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import vn.giasu.assessment.imports.Parsed.Question;

/** Which question of a new reading is which of the one before. Numbers say nothing: a second reading may find a question that the first one missed. */
final class ImportMatch {
    private static final double OVERLAP = 0.5;

    private ImportMatch() {}

    /** The new ref, then the old one. Whatever is not sure is left out: then the one is new and the other gone. */
    static Map<String, String> of(List<Question> old, Map<String, Block> oldBlocks, List<Question> now, Map<String, Block> nowBlocks) {
        Map<String, String> found = new HashMap<>();
        Map<String, Integer> touched = new HashMap<>();
        for (Question n : now) {
            List<String> same = old.stream().filter(o -> same(o.ref(), oldBlocks, n.ref(), nowBlocks)).map(Question::ref).toList();
            same.forEach(o -> touched.merge(o, 1, Integer::sum));
            if (same.size() == 1) found.put(n.ref(), same.getFirst());
        }
        found.values().removeIf(o -> touched.get(o) > 1);
        return found;
    }

    static Map<String, Block> byId(List<Block> blocks) { return blocks.stream().collect(Collectors.toMap(Block::id, Function.identity(), (a, b) -> a)); }

    /** In a Word file the place says it. On a page the blocks where both begin must lie over each other, in the measures of the page as it was uploaded. */
    private static boolean same(String a, Map<String, Block> as, String b, Map<String, Block> bs) {
        Block x = as.get(block(a)), y = bs.get(block(b));
        if (x == null || y == null || x.page() == null || y.page() == null || x.box() == null || y.box() == null) return a.equals(b);
        if (!Objects.equals(x.page(), y.page()) || !a.substring(block(a).length()).equals(b.substring(block(b).length()))) return false;
        double w = Math.min(x.box().get(0) + x.box().get(2), y.box().get(0) + y.box().get(2)) - Math.max(x.box().get(0), y.box().get(0));
        double h = Math.min(x.box().get(1) + x.box().get(3), y.box().get(1) + y.box().get(3)) - Math.max(x.box().get(1), y.box().get(1));
        double smaller = Math.min(x.box().get(2) * x.box().get(3), y.box().get(2) * y.box().get(3));
        return w > 0 && h > 0 && w * h >= OVERLAP * smaller;
    }

    /** Two questions in one block have "~2" after its id. */
    private static String block(String ref) { return ref.replaceAll("~\\d+$", ""); }
}
