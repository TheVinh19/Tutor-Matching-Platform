package vn.giasu.assessment.imports;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vn.giasu.assessment.imports.Block.Style;

/** A line of a block. mask: the same text where formulas and pictures are blotted out, so that nothing in them looks like a letter or number of the exam. */
record Line(Block block, int from, int to, String text, String mask) {
    private static final Pattern DRAWN = Pattern.compile("\\\\.|\\$(?:[^$\\\\]|\\\\.)*\\$|!\\[(?:[^\\]\\\\]|\\\\.)*]\\(file:[^)]*\\)");
    private static final Pattern OPTION_CELL = Pattern.compile("[A-Ja-j]\\s*[.)].*", Pattern.DOTALL);

    private static Line of(Block b, String mask, int from, int to) {
        while (from < to && Character.isWhitespace(b.text().charAt(from))) from++;
        while (to > from && Character.isWhitespace(b.text().charAt(to - 1))) to--;
        return new Line(b, from, to, b.text().substring(from, to), mask.substring(from, to));
    }

    /** The lines that say something. A table is one line, unless it only sets the options side by side. */
    static List<Line> of(Block b) {
        StringBuilder masked = new StringBuilder(b.text());
        for (Matcher m = DRAWN.matcher(b.text()); m.find(); ) for (int i = m.start(); i < m.end(); i++) masked.setCharAt(i, '\uFFFC');
        String mask = masked.toString();
        List<Line> lines = new ArrayList<>();
        if (!b.text().startsWith("|")) {
            for (int from = 0, to; from <= mask.length(); from = to + 1) {
                to = mask.indexOf('\n', from) < 0 ? mask.length() : mask.indexOf('\n', from);
                lines.add(of(b, mask, from, to));
            }
        } else {
            Line all = of(b, mask, 0, mask.length());
            List<Line> cells = all.rows().stream().flatMap(List::stream).filter(c -> !c.text.isEmpty()).toList();
            if (cells.stream().allMatch(c -> OPTION_CELL.matcher(c.mask).matches())) lines.addAll(cells);
            else lines.add(all);
        }
        lines.removeIf(l -> l.text.isEmpty());
        return lines;
    }

    boolean table() { return block.text().startsWith("|") && from == 0; }

    List<List<Line>> rows() {
        List<List<Line>> rows = new ArrayList<>();
        for (int at = 0, end; at < mask.length(); at = end + 1) {
            end = mask.indexOf('\n', at) < 0 ? mask.length() : mask.indexOf('\n', at);
            List<Line> cells = new ArrayList<>();
            for (int i = at + 1, next; i < end && (next = mask.indexOf('|', i)) >= 0 && next < end; i = next + 1) cells.add(part(i, next));
            rows.add(cells);
        }
        return rows;
    }

    /** From here to there in this line, without the spaces at the ends. */
    Line part(int start, int end) {
        while (start < end && Character.isWhitespace(mask.charAt(start))) start++;
        while (end > start && Character.isWhitespace(mask.charAt(end - 1))) end--;
        return new Line(block, from + start, from + end, text.substring(start, end), mask.substring(start, end));
    }

    Line from(int start) { return part(start, mask.length()); }

    /** The parts that tabs or wide gaps keep apart. */
    List<Line> columns() {
        List<Line> parts = new ArrayList<>();
        int at = 0;
        for (Matcher m = Pattern.compile("\\s*\\t\\s*|\\s{2,}").matcher(mask); m.find(); at = m.end()) parts.add(part(at, m.start()));
        parts.add(from(at));
        return parts;
    }

    /** Whether all of it looks like this. */
    boolean covered(Style style) {
        boolean[] on = new boolean[to - from];
        block.marks().stream().filter(m -> m.style() == style).forEach(m -> {
            if (m.to() > from && m.from() < to) Arrays.fill(on, Math.max(m.from(), from) - from, Math.min(m.to(), to) - from, true);
        });
        for (int i = 0; i < on.length; i++) if (!on[i] && !Character.isWhitespace(text.charAt(i))) return false;
        return on.length > 0;
    }
}
