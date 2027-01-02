package vn.giasu.assessment.questions;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vn.giasu.common.text.Formulas;

/**
 * Text with a little formatting: **bold**, *italic*, __underlined__, lists, tables, $formulas$, pictures and charts. The web draws it
 * (lib/rich.ts) and splits it into the same blocks; here it is only checked.
 */
public final class RichText {
    private static final String UUID_TEXT = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
    private static final Pattern FILE = Pattern.compile("\\(file:(" + UUID_TEXT + ")\\)");
    private static final Pattern PICTURE_WITHOUT_TEXT = Pattern.compile("(?<!\\\\)!\\[\\s*]\\(file:" + UUID_TEXT + "\\)");
    private static final Pattern PICTURE = Pattern.compile("(?<!\\\\)!\\[((?:[^\\]\\\\]|\\\\.)*)]\\(file:" + UUID_TEXT + "\\)");
    private static final Pattern SIGN = Pattern.compile("\\\\[*_|`!.]|\\*\\S|__\\S");
    private static final Pattern CHART = Pattern.compile("```chart (?:bar|line|pie)\\s*");
    private static final Pattern ITEM = Pattern.compile("(?:- |\\d{1,3}\\. ).*");
    private static final Pattern POINT = Pattern.compile("[^|]*\\S[^|]*\\|\\s*-?\\d{1,12}(?:[.,]\\d{1,6})?\\s*");

    private RichText() {}

    /** The files of every picture, each once. Also of one that would not be drawn, so nobody gets to a file by a text that looks harmless. */
    public static List<UUID> files(String text) {
        LinkedHashSet<UUID> found = new LinkedHashSet<>();
        Matcher m = FILE.matcher(text);
        while (m.find()) found.add(UUID.fromString(m.group(1)));
        return List.copyOf(found);
    }

    public static boolean pictureWithoutText(String text) { return PICTURE_WITHOUT_TEXT.matcher(text).find(); }

    /** For one who sees no pictures, such as AI: what each is called stands where it was, and nothing says which file it is. */
    public static String spoken(String text) { return PICTURE.matcher(text).replaceAll("[Hình: $1]"); }

    public static boolean onlyPictures(String text) { return PICTURE.matcher(text).replaceAll("").isBlank(); }

    /** One sign of a plain text so that it stands for itself. A number with a point or a dash at the beginning of a line is a list in both. */
    public static String escaped(char c) { return "\\*_$|`".indexOf(c) >= 0 ? "\\" + c : String.valueOf(c); }

    /** Whether the text would say something else, or show a sign too many, if it was read as plain text. */
    public static boolean needed(String text) {
        return !files(text).isEmpty() || SIGN.matcher(text).find() || text.lines().anyMatch(l -> l.startsWith("|") || CHART.matcher(l).matches());
    }

    /** What cannot be drawn and where, or null. */
    public static String problem(String text) {
        String[] lines = text.split("\\r?\\n", -1);
        StringBuilder run = new StringBuilder(); // a formula may go over several lines of a paragraph
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            boolean chart = CHART.matcher(line).matches(), table = line.startsWith("|"), item = ITEM.matcher(line).matches();
            if (!chart && !table && !item) {
                run.append(line).append('\n');
                continue;
            }
            String before = Formulas.problem(run.toString());
            if (before != null) return before;
            run.setLength(0);
            if (item) {
                String problem = Formulas.problem(line);
                if (problem != null) return "dòng " + (i + 1) + ": " + problem;
            } else if (table) {
                for (int row = 1; i < lines.length && lines[i].startsWith("|"); i++, row++) {
                    List<String> cells = cells(lines[i]);
                    for (int c = 0; c < cells.size(); c++) {
                        String problem = Formulas.problem(cells.get(c));
                        if (problem != null) return "bảng, hàng " + row + ", cột " + (c + 1) + ": " + problem;
                    }
                    if (row == 1 && i + 1 < lines.length && rule(lines[i + 1])) i++;
                }
                i--;
            } else {
                int first = i + 1;
                double sum = 0;
                for (i++; i < lines.length && !lines[i].strip().equals("```"); i++) {
                    if (!lines[i].isBlank() && !POINT.matcher(lines[i]).matches()) return "biểu đồ, dòng " + (i - first + 1) + ": cần viết nhãn | số";
                    if (lines[i].isBlank()) continue;
                    double value = Double.parseDouble(lines[i].substring(lines[i].indexOf('|') + 1).strip().replace(',', '.'));
                    if (line.contains("pie") && value < 0) return "biểu đồ tròn, dòng " + (i - first + 1) + ": cần số không âm";
                    sum += value;
                }
                if (i >= lines.length) return "biểu đồ thiếu dòng ``` ở cuối";
                if (i == first) return "biểu đồ chưa có số liệu";
                if (line.contains("pie") && sum == 0) return "biểu đồ tròn cần ít nhất một số lớn hơn 0";
            }
        }
        return Formulas.problem(run.toString());
    }

    /** The line between the heading of a table and the rest. */
    private static boolean rule(String line) { return line.matches("\\|(?:\\s*:?-{3,}:?\\s*\\|)+\\s*"); }

    /** A bar inside a formula, or after a backslash, does not end the cell. */
    static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean formula = false;
        for (int i = 1; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length()) cell.append(c).append(line.charAt(++i));
            else if (c == '|' && !(formula && line.indexOf('$', i) > 0)) {
                cells.add(cell.toString().strip());
                cell.setLength(0);
                formula = false;
            } else {
                if (c == '$') formula = !formula;
                cell.append(c);
            }
        }
        if (!cell.toString().isBlank()) cells.add(cell.toString().strip());
        return cells;
    }
}
