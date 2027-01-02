package vn.giasu.assessment.imports;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionType;

/** Answers as people write them, and the table of them at the end of an exam. */
final class AnswerKeys {
    /** part: counts the headings of parts in the table, or how often the numbers begin again. ordinal: the number in such a heading, or 0. */
    static final class Entry {
        final int part, ordinal, no;
        final String block;
        String value;
        final List<Line> solution = new ArrayList<>();

        private Entry(int part, int ordinal, int no, String value, String block) {
            this.part = part;
            this.ordinal = ordinal;
            this.no = no;
            this.value = value;
            this.block = block;
        }
    }

    private static final int SHORT = 40, WORDS = 5;
    private static final String CHOICE = "[A-J](?:\\s*(?:,|;|&|\\+|và)?\\s*[A-J](?![\\p{L}]))*", JUDGED = "(?iu:đúng|sai|đ|s|t|f)(?!\\p{L})", STEPS = "(?:[a-jA-J]\\s*[).:\\-–]?\\s*" + JUDGED + "[\\s,;.]*)+";
    private static final Pattern CHOICES = Pattern.compile("(" + CHOICE + ")(?![\\p{L}\\p{N}])"), STEP = Pattern.compile("([a-jA-J])\\s*[).:\\-–]?\\s*(" + JUDGED + ")"),
            DOUBT = Pattern.compile("(?iu)\\s*(?:\\?|[/|]\\s*[A-J](?!\\p{L})|(?:hoặc|hay|or)(?!\\p{L})|(?:là\\s+)?(?:sai|không đúng|chưa đúng)(?!\\p{L})).*"),
            ROW = Pattern.compile("(?:[ĐSTF][\\s,;\\-–]*){2,10}"),
            LISTED = Pattern.compile("\\G[\\s;,.|]*(?:[Cc]âu\\s*)?(\\d{1,3})\\s*[.:)\\-–]?\\s*(" + STEPS + "|" + CHOICE + ")(?![\\p{L}\\p{N}])"),
            NAMED = Pattern.compile("(?iu)(?:câu|bài|question)\\s*(\\d{1,3})\\s*[.:)\\-–]?\\s*(.*)"), NUMBERED = Pattern.compile("(\\d{1,3})\\s*[.:)]\\s*(\\S.*)"),
            CHOSEN = Pattern.compile("(?iu)(?:^|.*[\\s.,;:])(?:chọn|đáp án)\\s*(?:đáp án|phương án|câu|ý|là)?\\s*:?\\s*(?-i:([A-J](?:\\s*(?:,|và)\\s*[A-J])*))\\s*[.!]?$");

    private AnswerKeys() {}

    /** What was written as the answer of a question of this type, in the code of AnswerCode; null if it is no answer. ids: the letters of its options. */
    static String read(QuestionType type, String ids, String written) {
        String text = written.strip();
        switch (type) {
            case MULTIPLE_CHOICE, MULTI_SELECT -> {
                Matcher m = CHOICES.matcher(text);
                if (!m.lookingAt() || DOUBT.matcher(text.substring(m.end()).replace('\n', ' ')).matches()) return null;
                String letters = m.group(1).replaceAll("[^A-J]", "").chars().sorted().distinct().mapToObj(Character::toString).collect(Collectors.joining());
                return letters.chars().allMatch(c -> ids.indexOf(c) >= 0) ? letters : null;
            }
            case TRUE_FALSE -> {
                TreeMap<Character, String> found = new TreeMap<>();
                if (ROW.matcher(text + " ").matches()) {
                    String row = text.replaceAll("[^ĐSTF]", "");
                    for (int i = 0; i < row.length(); i++) found.put((char) ('A' + i), judged(row.substring(i, i + 1)));
                } else {
                    Matcher m = STEP.matcher(text);
                    while (m.find()) if (found.put(Character.toUpperCase(m.group(1).charAt(0)), judged(m.group(2))) != null) return null;
                }
                return found.isEmpty() || found.keySet().stream().anyMatch(c -> ids.indexOf(c) < 0) ? null : found.entrySet().stream().map(e -> e.getKey() + e.getValue()).collect(Collectors.joining());
            }
            case SHORT_ANSWER -> {
                // A letter is the key of another question, and a sentence is how it was worked out.
                String value = text.replaceAll("\\.$", "").strip();
                boolean formula = value.matches("\\$[^$]*\\$");
                if (formula) value = value.substring(1, value.length() - 1).strip();
                return value.isEmpty() || value.matches("[A-J]") || Marking.number(value).isEmpty() && (formula || value.length() > SHORT || value.split("\\s+").length > WORDS || value.matches("(?s).*[=\\n|$].*")) ? null : value;
            }
            default -> { return null; }
        }
    }

    private static String judged(String word) { return "ĐđTt".indexOf(word.charAt(0)) >= 0 ? "1" : "0"; }

    /** "Chọn B" at the end of a line. */
    static String chosen(Line line) {
        Matcher m = CHOSEN.matcher(line.mask());
        return m.matches() ? m.group(1) : null;
    }

    /** Everything after the heading of the table. Lines that say nothing about a number go to the leftovers. */
    static List<Entry> table(List<Line> lines, List<Line> leftovers) {
        List<Entry> entries = new ArrayList<>();
        int part = 0, ordinal = 0;
        for (Line line : lines) {
            Entry last = entries.isEmpty() ? null : entries.getLast();
            int heading = ExamSplitter.part(line);
            if (heading > 0) {
                part++;
                ordinal = heading;
                continue;
            }
            List<String[]> found = line.table() ? cells(line) : listed(line);
            if (found.isEmpty() && !line.table()) {
                Matcher m = NAMED.matcher(line.mask());
                boolean named = m.matches();
                if (!named) m = NUMBERED.matcher(line.mask());
                // A number inside a solution counts its steps, unless it goes on from the question before.
                if ((named || m.matches()) && (named || last == null || last.solution.isEmpty() || Integer.parseInt(m.group(1)) == last.no + 1)) {
                    Line rest = line.from(m.start(2));
                    found = List.<String[]>of(new String[] {m.group(1), rest.text()});
                    if (!plain(rest.text())) {
                        Entry e = entry(part, ordinal, Integer.parseInt(m.group(1)), null, line, last);
                        part = e.part;
                        e.solution.add(rest);
                        e.value = chosen(rest);
                        entries.add(e);
                        continue;
                    }
                }
            }
            for (String[] f : found) {
                Entry e = entry(part, ordinal, Integer.parseInt(f[0]), f[1], line, entries.isEmpty() ? null : entries.getLast());
                part = e.part;
                entries.add(e);
            }
            if (!found.isEmpty()) continue;
            if (last == null || line.table() && last.solution.isEmpty()) leftovers.add(line);
            else {
                last.solution.add(line);
                if (last.value == null) last.value = chosen(line);
            }
        }
        return entries;
    }

    private static Entry entry(int part, int ordinal, int no, String value, Line line, Entry last) {
        boolean again = no == 1 && last != null && last.part == part && last.no >= 1; // the numbers begin again without a heading
        return new Entry(again ? part + 1 : part, ordinal, no, value, line.block().id());
    }

    /** An answer and not a sentence. */
    private static boolean plain(String text) {
        return read(QuestionType.SHORT_ANSWER, "", text) != null && !CHOSEN.matcher(text).matches() || CHOICES.matcher(text).matches() || Pattern.matches(STEPS, text) || ROW.matcher(text + " ").matches();
    }

    /** "1.A 2.B", "4. a)Đ b)S" or "1. 3,5   2. 12": pairs of a number and an answer; none if the line says anything else. */
    private static List<String[]> listed(Line line) {
        List<String[]> found = new ArrayList<>();
        Matcher m = LISTED.matcher(line.mask());
        int end = 0;
        while (m.find()) {
            found.add(new String[] {m.group(1), m.group(2)});
            end = m.end();
        }
        if (!found.isEmpty() && line.mask().substring(end).matches("[\\s;,.|]*")) return found;
        found.clear();
        List<Line> columns = line.columns();
        for (Line c : columns) {
            Matcher one = NUMBERED.matcher(c.mask());
            if (columns.size() < 2 || !one.matches() || !plain(c.text().substring(one.start(2)))) return List.of();
            found.add(new String[] {one.group(1), c.text().substring(one.start(2))});
        }
        return found;
    }

    /** A table has its numbers in rows above the answers, in columns beside them, or both in one cell. */
    private static List<String[]> cells(Line table) {
        List<List<Line>> rows = table.rows();
        List<String[]> found = new ArrayList<>();
        List<String> head = rows.getFirst().stream().map(c -> c.mask().toLowerCase()).toList();
        boolean steps = head.size() > 2 && head.subList(1, head.size()).stream().allMatch(h -> h.matches("(?:ý\\s*)?[a-j]\\s*[).]?"));
        for (int r = 0; r < rows.size(); r++) {
            List<Line> row = rows.get(r);
            List<Line> numbers = row.stream().filter(c -> c.mask().matches("(?iu)(?:câu\\s*)?\\d{1,3}")).toList();
            if (steps) {
                if (r == 0 || numbers.isEmpty() || row.getFirst() != numbers.getFirst()) continue;
                StringBuilder value = new StringBuilder();
                for (int c = 1; c < Math.min(row.size(), head.size()); c++) {
                    if (!row.get(c).mask().isEmpty()) value.append(head.get(c).replaceAll("ý|[^a-j]", "")).append(") ").append(row.get(c).text()).append(' ');
                }
                found.add(new String[] {digits(row.getFirst()), value.toString()});
                continue;
            }
            int labels = row.size() > 1 && row.getFirst().mask().matches("(?iu)[\\p{L} ]+") ? 1 : 0;
            boolean above = !numbers.isEmpty() && r + 1 < rows.size() && numbers.size() >= row.stream().skip(labels).filter(c -> !c.mask().isEmpty()).count() && consecutive(numbers)
                    && !(head.size() == 2 && head.get(1).contains("đáp án"));
            if (above) {
                List<Line> answers = rows.get(++r);
                for (int c = labels; c < row.size(); c++) {
                    if (!row.get(c).mask().isEmpty()) found.add(new String[] {digits(row.get(c)), c < answers.size() ? answers.get(c).text() : ""});
                }
                continue;
            }
            for (int c = 0; c < row.size(); c++) {
                List<String[]> own = listed(row.get(c));
                if (!own.isEmpty()) found.addAll(own);
                else if (c + 1 < row.size() && row.get(c).mask().matches("(?iu)(?:câu\\s*)?\\d{1,3}\\s*[.:)]?") && !row.get(c + 1).mask().isEmpty()) found.add(new String[] {digits(row.get(c)), row.get(++c).text()});
            }
        }
        return found;
    }

    private static boolean consecutive(List<Line> numbers) {
        for (int i = 1; i < numbers.size(); i++) if (Integer.parseInt(digits(numbers.get(i))) != Integer.parseInt(digits(numbers.get(i - 1))) + 1) return false;
        return true;
    }

    private static String digits(Line cell) { return cell.mask().replaceAll("\\D", ""); }
}
