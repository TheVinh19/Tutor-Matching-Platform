package vn.giasu.assessment.imports;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import vn.giasu.assessment.imports.Ooxml.Node;

/** The numbers Word writes before paragraphs by itself: "Câu 1." and "A." are often nowhere in the text. */
final class DocxNumbers {
    private static final int LEVELS = 9, LONGEST = 200; // characters before a paragraph: a label can name its number thousands of times
    private final Map<String, String> abstractOf = new HashMap<>(); // of a list
    private final Map<String, Node[]> levels = new HashMap<>(); // of a list, with what it changes of the abstract one
    private final Map<String, Integer> restart = new HashMap<>(); // "list level": where this list begins again
    private final Map<String, int[]> counts = new HashMap<>(); // of an abstract list: lists made from the same one count on; 0: not begun
    private final Set<String> begun = new HashSet<>();

    DocxNumbers(Node numbering) {
        if (numbering == null) return;
        Map<String, Node[]> abstracts = new HashMap<>();
        numbering.all("w:abstractNum").forEach(a -> abstracts.put(a.attributes.get("abstractNumId"), levels(a)));
        numbering.all("w:num").forEach(num -> {
            String id = num.attributes.get("numId"), parent = num.val("w:abstractNumId");
            Node[] own = abstracts.getOrDefault(parent, new Node[LEVELS]).clone();
            num.all("w:lvlOverride").forEach(o -> {
                int level = level(o.attributes.get("ilvl"));
                if (o.child("w:lvl") != null) own[level] = o.child("w:lvl");
                if (o.val("w:startOverride") != null) restart.put(id + " " + level, number(o.val("w:startOverride"), 1));
            });
            abstractOf.put(id, parent);
            levels.put(id, own);
        });
    }

    private static Node[] levels(Node list) {
        Node[] levels = new Node[LEVELS];
        list.all("w:lvl").forEach(l -> levels[level(l.attributes.get("ilvl"))] = l);
        return levels;
    }

    static int level(String value) { return Math.clamp(number(value, 0), 0, LEVELS - 1); }

    private static int number(String value, int otherwise) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** The level of this list that belongs to a style, or 0. */
    int levelOf(String list, String style) {
        Node[] all = levels.getOrDefault(list, new Node[0]);
        for (int i = 0; i < all.length; i++) if (all[i] != null && style.equals(all[i].val("w:pStyle"))) return i;
        return 0;
    }

    /** What stands before the next paragraph of this list, with the space after it. Every paragraph of a list must ask, also an empty one. */
    String next(String list, int level) {
        Node[] own = levels.get(list);
        if (own == null || own[level] == null) return "";
        int[] count = counts.computeIfAbsent(abstractOf.get(list), k -> new int[LEVELS]);
        Integer again = begun.add(list + " " + level) ? restart.get(list + " " + level) : null;
        count[level] = again != null ? again : count[level] == 0 ? start(own[level]) : count[level] + 1;
        for (int i = level + 1; i < LEVELS; i++) if (own[i] == null || !"0".equals(own[i].val("w:lvlRestart"))) count[i] = 0;
        String format = own[level].val("w:numFmt"), text = own[level].val("w:lvlText");
        if ("bullet".equals(format)) return "- ";
        if (text == null || text.isBlank() || "none".equals(format)) return "";
        if (text.length() > LONGEST) text = text.substring(0, LONGEST);
        for (int i = 0; i <= level; i++) {
            if (own[i] != null) text = text.replace("%" + (i + 1), written(own[i].val("w:numFmt"), count[i] == 0 ? start(own[i]) : count[i]));
        }
        if (text.length() > LONGEST) text = text.substring(0, LONGEST);
        return text.strip() + ("nothing".equals(own[level].val("w:suff")) ? "" : " ");
    }

    private static int start(Node level) { return Math.max(1, number(level.val("w:start"), 1)); }

    static String written(String format, int n) {
        return switch (format == null ? "" : format) {
            case "upperLetter" -> letters(n);
            case "lowerLetter" -> letters(n).toLowerCase();
            case "upperRoman" -> roman(n);
            case "lowerRoman" -> roman(n).toLowerCase();
            case "decimalZero" -> n < 10 ? "0" + n : String.valueOf(n);
            default -> String.valueOf(n);
        };
    }

    /** A to Z, then AA, BB. */
    private static String letters(int n) { return String.valueOf((char) ('A' + (n - 1) % 26)).repeat(Math.min(4, (n - 1) / 26 + 1)); }

    private static String roman(int n) {
        if (n >= 400) return String.valueOf(n);
        int[] values = {100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] signs = {"C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < values.length; i++) for (; n >= values[i]; n -= values[i]) out.append(signs[i]);
        return out.toString();
    }
}
