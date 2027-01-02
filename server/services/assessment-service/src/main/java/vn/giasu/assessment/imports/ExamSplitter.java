package vn.giasu.assessment.imports;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import vn.giasu.assessment.imports.Block.Kind;
import vn.giasu.assessment.imports.Block.Style;
import vn.giasu.assessment.imports.Parsed.Key;
import vn.giasu.assessment.imports.Parsed.KeyTable;
import vn.giasu.assessment.imports.Parsed.Leftover;
import vn.giasu.assessment.imports.Parsed.Question;
import vn.giasu.assessment.imports.Parsed.Section;
import vn.giasu.assessment.imports.Parsed.Source;
import vn.giasu.assessment.imports.Parsed.Source.Where;
import vn.giasu.assessment.imports.Parsed.Stimulus;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.web.ApiException;

/**
 * Finds the parts of an exam by the way people set them: PHẦN I, Câu 1., A. B. C. D., a) b) c) d), Đáp án, Lời giải and a table of keys at the end.
 * An answer counts only where it is written; bold or coloured options are a suggestion, because whole exams are set with every option A in bold.
 */
public final class ExamSplitter {
    /** How the table of keys goes with the questions when its numbers do not fit. offset: so much more than the question; map: the place in the table, then the question. */
    public record Pairing(int offset, Map<Integer, String> map) {
        public Pairing { map = map == null ? Map.of() : Map.copyOf(map); }
    }

    private static final int TOGETHER = 3; // so many suggestions of one letter say how the exam is set, not what is right
    private static final Pattern PART = Pattern.compile("(?iu)(?:phần|part)\\s+([ivx]{1,5}|\\d{1,2}|[a-h])(?:\\s*[.:)\\-–]\\s*(.*)|\\s*(\\(.*)|\\s+((?-i)[\\p{Lu}\\P{L}]*)|\\s*)");
    private static final Pattern ROMAN = Pattern.compile("([IVX]{1,5})\\s*[.\\-–]\\s*([\\p{Lu}][\\p{Lu}\\P{L}]{3,})(.*)");
    private static final Pattern NAMED = Pattern.compile("(?iu)(?:câu(?: hỏi)?|bài(?: tập)?|question)\\s*(\\d{1,3})(?:\\s*[.:)\\-–]\\s*(.*)|\\s*([(\\[].*)|\\s*)");
    private static final Pattern NUMBERED = Pattern.compile("(\\d{1,3})[.)]\\s+(\\S.*)");
    private static final Pattern REMARK = Pattern.compile("[(\\[]([^)\\]]{1,60})[)\\]]\\s*[.:]?\\s*");
    private static final Pattern POINTS = Pattern.compile("(?iu)(\\d{1,2}(?:[.,]\\d{1,3})?)\\s*(?:điểm|đ|points?|pts?)");
    private static final Pattern SHARED = Pattern.compile("(?iu)(?:đọc|dựa|căn cứ|quan sát|cho|sử dụng|xem|read|use|based on|look at|questions?)\\b.*?(?:câu(?: hỏi)?|questions?|bài)\\s*(?:từ\\s*)?(?:câu\\s*)?(\\d{1,3}(?:\\s*(?:,|;|và|and|&|đến|tới|–|-|to)\\s*(?:câu\\s*)?\\d{1,3})+).*", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern KEYS = Pattern.compile("(?iu)(?:bảng\\s+|phần\\s+)?(đáp án|answer keys?|answers|hướng dẫn chấm|hướng dẫn giải|lời giải)(?:\\s+(?:và|chi tiết|đề|phần|trắc nghiệm|hướng dẫn|lời giải|thang điểm|kiểm tra|tham khảo).*)?\\s*[:.]?");
    private static final Pattern ANSWER = Pattern.compile("(?iu)(?:đáp án(?: đúng)?|đ/?a|answer)\\s*(?:(?:là\\s*:?|[:.\\-–])\\s*(.*)|\\s((?-i)[A-J](?![\\p{L}\\p{N}]).*)|)");
    private static final Pattern SOLUTION = Pattern.compile("(?iu)(?:lời giải(?: chi tiết)?|hướng dẫn giải|giải thích|hdg|giải|hướng dẫn|explanation)\\s*(?:[:.]\\s*(.*)|)");
    private static final Pattern END = Pattern.compile("(?iu)[\\s\\-–—_=*.\uFFFC]*(?:hết|the end)[\\s\\-–—_=*.\uFFFC]*");
    private static final Pattern WIDE = Pattern.compile("(?:^|\\t\\s*|\\s{2,})([A-J])\\s*[.):]\\s*"), NARROW = Pattern.compile("(?:^|\\s)([A-J])\\s*[.)]\\s*"), SMALL = Pattern.compile("(?:^|\\t\\s*|\\s{2,})([a-j])\\s*[.)]\\s*");

    /** One question while it is read. */
    private static final class Draft {
        final String ref, section;
        final int run, no; // run: counts how often the numbers begin again
        final List<Line> body = new ArrayList<>(), solution = new ArrayList<>();
        final List<Line> answers = new ArrayList<>(); // lines that say what is right, without the words before
        final Set<String> blocks = new LinkedHashSet<>(), problems = new LinkedHashSet<>();
        final List<Source> sources = new ArrayList<>();
        boolean solving;
        QuestionType stated;
        Double points;
        // after options():
        QuestionType type;
        List<Line> content = List.of();
        List<List<Line>> options = List.of();
        String explanation;

        Draft(String ref, String section, int run, int no) {
            this.ref = ref;
            this.section = section;
            this.run = run;
            this.no = no;
        }

        String ids() { return "ABCDEFGHIJ".substring(0, options.size()); }
    }

    private record Head(int no, Line rest) {}
    private record Text(String ref, String section, int run, List<Integer> numbers, Line head, List<Line> lines) {}
    private record Part(Section section, int ordinal) {}

    private final List<Line> lines = new ArrayList<>();
    private final List<Head> heads = new ArrayList<>(); // beside lines; empty where no question begins
    private final List<Part> parts = new ArrayList<>();
    private final Map<Integer, Integer> ordinals = new HashMap<>(); // of a run: the number of its part
    private final Map<String, StringBuilder> instructions = new HashMap<>();
    private final List<Draft> questions = new ArrayList<>();
    private final List<Text> texts = new ArrayList<>();
    private final List<Line> leftovers = new ArrayList<>();
    private final Set<String> begun = new HashSet<>();
    private int keysAt;

    private ExamSplitter(List<Block> blocks) { blocks.forEach(b -> lines.addAll(Line.of(b))); }

    public static Parsed split(List<Block> blocks) { return split(blocks, null); }

    /** pairing: how the tutor put the table of keys and the questions together; empty: only if they fit by themselves. */
    public static Parsed split(List<Block> blocks, Pairing pairing) {
        ExamSplitter s = new ExamSplitter(blocks);
        s.findHeads();
        s.keysAt = s.findKeys();
        s.read();
        s.questions.forEach(s::understand);
        List<AnswerKeys.Entry> keys = AnswerKeys.table(s.lines.subList(s.keysAt, s.lines.size()), s.leftovers);
        KeyTable table = s.pair(keys, pairing);
        s.emphasis();
        return s.result(table);
    }

    /** These blocks as one question, whatever they look like; for the tutor who takes a question apart or puts two together. title: of its part, which may say the type. */
    static Question one(List<Block> blocks, String section, String title, int no) {
        ExamSplitter s = new ExamSplitter(blocks);
        s.parts.add(new Part(new Section(section, title, "", null), 0));
        Draft q = new Draft(blocks.getFirst().id(), section, 0, no);
        for (int i = 0; i < s.lines.size(); i++) {
            Line line = s.lines.get(i);
            Head head = i > 0 ? null : head(line, NAMED) != null ? head(line, NAMED) : head(line, NUMBERED);
            q.blocks.add(line.block().id());
            if (head == null) add(q, line);
            else if (!remarks(q, head.rest()).text().isEmpty()) q.body.add(remarks(q, head.rest()));
        }
        s.questions.add(q);
        s.understand(q);
        s.emphasis();
        return s.result(null).questions().getFirst();
    }

    /** The number of the part this line begins, 0 if it begins none. */
    static int part(Line line) {
        if (line.table() || line.text().length() > 300) return 0;
        Matcher m = PART.matcher(line.mask());
        if (!m.matches()) m = ROMAN.matcher(line.mask());
        if (!m.matches()) return 0;
        String n = m.group(1).toUpperCase();
        if (n.matches("\\d+")) return Math.max(1, Integer.parseInt(n));
        int roman = List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII").indexOf(n);
        return roman >= 0 ? roman + 1 : n.length() == 1 ? n.charAt(0) - 'A' + 1 : 0;
    }

    // ---- where things begin ----

    /** "1." begins a question only in a part that has no "Câu 1". */
    private void findHeads() {
        int start = 0;
        for (int i = 0; i <= lines.size(); i++) {
            if (i < lines.size() && (i == start || part(lines.get(i)) == 0)) continue;
            List<Line> part = lines.subList(start, i);
            boolean named = part.stream().anyMatch(l -> head(l, NAMED) != null);
            int last = 0;
            for (Line l : part) {
                Head h = head(l, named ? NAMED : NUMBERED);
                if (!named && h != null && h.no() != last + 1) h = null;
                if (h != null) last = h.no();
                heads.add(h);
            }
            start = i;
        }
    }

    private static Head head(Line line, Pattern pattern) {
        if (line.table()) return null;
        Matcher m = pattern.matcher(line.mask());
        if (!m.matches()) return null;
        int rest = m.start(2) >= 0 ? m.start(2) : m.groupCount() > 2 && m.start(3) >= 0 ? m.start(3) : line.mask().length();
        return new Head(Integer.parseInt(m.group(1)), line.from(rest));
    }

    /** The line after the heading of the table of keys; the end if there is none. */
    private int findKeys() {
        int last = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (heads.get(i) != null) last = heads.get(i).no();
            Matcher m = KEYS.matcher(lines.get(i).mask());
            if (last == 0 || lines.get(i).table() || !m.matches()) continue;
            int no = last;
            List<Integer> later = heads.subList(i, heads.size()).stream().filter(Objects::nonNull).map(Head::no).toList();
            boolean goesOn = later.stream().takeWhile(n -> n != 1).anyMatch(n -> n == no + 1); // a table begins with the first question again
            boolean solution = !m.group(1).toLowerCase().matches("đáp án|answer.*|hướng dẫn chấm");
            // "Đáp án" alone may also stand above the letter of the last question, and "Lời giải" above its solution.
            boolean own = solution ? later.isEmpty() : i + 1 < lines.size() && lines.get(i + 1).mask().matches("[A-J](?:\\s*,\\s*[A-J])*\\.?");
            if (!goesOn && !own) return i + 1;
        }
        return lines.size();
    }

    // ---- reading ----

    private void read() {
        String section = "";
        int run = 0;
        boolean ended = false;
        Draft q = null;
        Text text = null;
        parts.add(new Part(new Section("", "", "", null), 0));
        for (int i = 0; i < Math.max(0, keysAt == lines.size() ? keysAt : keysAt - 1); i++) {
            Line line = lines.get(i);
            int part = part(line);
            if (part > 0 && !(q != null && !q.solving && part == 9 && q.body.stream().anyMatch(l -> l.mask().startsWith("H.")))) {
                section = ref(line);
                run++;
                ordinals.put(run, part);
                parts.add(new Part(new Section(section, line.text().length() > 200 ? line.text().substring(0, 200) : line.text(), "", points(line.mask())), part));
                q = null;
                text = null;
                ended = false;
                continue;
            }
            Head head = heads.get(i);
            if (head != null && begins(i, head.no(), q)) {
                if (q != null && head.no() == 1 && q.no >= 1) run++;
                q = new Draft(ref(line), section, run, head.no());
                q.blocks.add(line.block().id());
                text = null;
                ended = false;
                questions.add(q);
                Line rest = remarks(q, head.rest());
                if (!rest.text().isEmpty()) q.body.add(rest);
                continue;
            }
            List<Integer> shared = shared(line, q);
            if (!shared.isEmpty()) {
                text = new Text(ref(line), section, q != null && shared.getFirst() == 1 && q.no >= 1 ? run + 1 : run, shared, line, new ArrayList<>());
                texts.add(text);
                continue;
            }
            if (END.matcher(line.mask()).matches()) {
                ended = true;
                leftovers.add(line);
            } else if (ended) leftovers.add(line);
            else if (text != null) text.lines().add(line);
            else if (q == null) {
                if (section.isEmpty()) leftovers.add(line);
                else instructions.merge(section, new StringBuilder(line.text()), (a, b) -> a.append('\n').append(b));
            } else {
                q.blocks.add(line.block().id());
                add(q, line);
            }
        }
    }

    private String ref(Line line) {
        String id = line.block().id();
        for (int i = 2; !begun.add(id); i++) id = line.block().id() + "~" + i;
        return id;
    }

    /** A solution may name other questions: there a number counts only if it is the next one, or the next one never comes. */
    private boolean begins(int at, int no, Draft q) {
        if (q == null || !q.solving || no == q.no + 1) return true;
        for (int i = at + 1; i < keysAt && i < lines.size() && part(lines.get(i)) == 0; i++) if (heads.get(i) != null && heads.get(i).no() == q.no + 1) return false;
        return no > q.no || no == 1;
    }

    /** The numbers of the questions this text is for. They come after it. */
    private static List<Integer> shared(Line line, Draft q) {
        Matcher m = SHARED.matcher(line.mask());
        if (line.table() || !m.matches()) return List.of();
        List<Integer> numbers = new ArrayList<>();
        Matcher n = Pattern.compile("(?iu)(đến|tới|–|-|to)?\\s*(?:câu\\s*)?(\\d{1,3})").matcher(m.group(1));
        while (n.find()) {
            int no = Integer.parseInt(n.group(2));
            if (n.group(1) != null && !numbers.isEmpty()) for (int i = numbers.getLast() + 1; i < no && numbers.size() < 100; i++) numbers.add(i);
            numbers.add(no);
        }
        return q == null || numbers.getFirst() > q.no || numbers.getFirst() == 1 ? numbers : List.of();
    }

    /** "(Chọn nhiều đáp án)" and "(0,5 điểm)" after the number of a question. */
    private static Line remarks(Draft q, Line rest) {
        for (Matcher m; (m = REMARK.matcher(rest.mask())).lookingAt(); rest = rest.from(m.end())) {
            QuestionType type = stated(m.group(1));
            Double points = POINTS.matcher(m.group(1).strip()).matches() ? points("(" + m.group(1) + ")") : null;
            if (type == null && points == null) break;
            if (type != null) q.stated = type;
            if (points != null) q.points = points;
        }
        return rest;
    }

    private static QuestionType stated(String text) {
        String t = text.toLowerCase();
        return t.matches(".*(nhiều (đáp án|phương án|ý) ?(đúng)?|nhiều hơn một).*") && !t.contains("nhiều lựa chọn") && !t.matches(".*nhiều (phương án|đáp án) lựa chọn.*") ? QuestionType.MULTI_SELECT
                : t.matches(".*(đúng\\s*[/\\-–,]?\\s*(hoặc|hay)?\\s*sai|true\\s*/?\\s*false).*") ? QuestionType.TRUE_FALSE : t.matches(".*(trả lời ngắn|điền (đáp )?số|điền khuyết|short answer).*") ? QuestionType.SHORT_ANSWER
                : t.matches(".*(tự luận|essay).*") ? QuestionType.ESSAY : null;
    }

    private static Double points(String text) {
        Matcher m = Pattern.compile("[(\\[]\\s*" + POINTS.pattern() + "\\s*[)\\]]").matcher(text);
        return m.find() ? Double.valueOf(m.group(1).replace(',', '.')) : null;
    }

    private static void add(Draft q, Line line) {
        Matcher answer = ANSWER.matcher(line.mask()), solution = SOLUTION.matcher(line.mask());
        if (!line.table() && answer.matches()) {
            int at = answer.start(1) >= 0 ? answer.start(1) : answer.start(2);
            q.answers.add(at < 0 ? line.from(line.mask().length()) : line.from(at));
            return;
        }
        if (!q.answers.isEmpty() && q.answers.getLast().text().isEmpty()) { // "Đáp án:" and the letter on the next line
            q.answers.set(q.answers.size() - 1, line);
            return;
        }
        String chosen = AnswerKeys.chosen(line);
        if (chosen != null && (q.solving || line.mask().matches("(?iu)chọn.*"))) {
            int at = line.mask().lastIndexOf(chosen);
            q.answers.add(line.part(at, at + chosen.length()));
            if (!q.solving) return;
        }
        if (!line.table() && solution.matches()) {
            q.solving = true;
            line = solution.start(1) < 0 ? line.from(line.mask().length()) : line.from(solution.start(1));
            if (line.text().isEmpty()) return;
        }
        (q.solving ? q.solution : q.body).add(line);
    }

    // ---- one question ----

    private record Label(int line, int at, int text, char letter) {}

    private void understand(Draft q) {
        String title = parts.stream().filter(p -> p.section().ref().equals(q.section)).findFirst().orElseThrow().section().title();
        QuestionType wanted = q.stated != null ? q.stated : stated(title);
        boolean open = wanted == QuestionType.SHORT_ANSWER || wanted == QuestionType.ESSAY;
        List<Label> big = open ? List.of() : labels(q.body, WIDE, true), small = open ? List.of() : labels(q.body, SMALL, false);
        if (big.size() > 1 && !(wanted == QuestionType.TRUE_FALSE && small.size() > 1)) {
            cut(q, big);
            q.type = wanted == null ? QuestionType.MULTIPLE_CHOICE : wanted;
        } else if (small.size() > 1 && wanted != QuestionType.MULTI_SELECT) {
            cut(q, small);
            q.type = QuestionType.TRUE_FALSE;
        } else {
            q.content = q.body;
            q.type = wanted == QuestionType.SHORT_ANSWER ? wanted : QuestionType.ESSAY;
        }
        // The line with the answers may name several of them, and then there are several.
        if (q.type == QuestionType.MULTIPLE_CHOICE && wanted == null && q.answers.stream().map(a -> AnswerKeys.read(q.type, q.ids(), a.text())).anyMatch(a -> a != null && a.length() > 1)) q.type = QuestionType.MULTI_SELECT;
        List<Line> unused = new ArrayList<>();
        for (Line a : q.answers) {
            String value = AnswerKeys.read(q.type, q.ids(), a.text());
            if (value != null) q.sources.add(new Source(Where.LINE, value, a.block().id()));
            else if (!a.text().isEmpty()) unused.add(a);
        }
        unused.addAll(q.solution);
        q.explanation = joined(unused);
        for (Block b : blocks(q)) {
            if (b.kind() == Kind.UNREADABLE) q.problems.add(Parsed.UNREADABLE);
            else if (b.note() != null) q.problems.add(Parsed.HARD_TO_READ);
        }
    }

    private static Set<Block> blocks(Draft q) { return Stream.of(q.body, q.solution).flatMap(Collection::stream).map(Line::block).collect(Collectors.toCollection(LinkedHashSet::new)); }

    /** A, B, C... each after the one before. Letters after a single space count only when the letter is nowhere at a better place. */
    private static List<Label> labels(List<Line> body, Pattern pattern, boolean narrow) {
        List<Label> wide = new ArrayList<>(), found = new ArrayList<>();
        for (int i = 0; i < body.size(); i++) if (!body.get(i).table()) for (Matcher m = pattern.matcher(body.get(i).mask()); m.find(); ) wide.add(new Label(i, m.start(1), m.end(), m.group(1).charAt(0)));
        char next = pattern == SMALL ? 'a' : 'A';
        for (int i = 0; i < body.size(); i++) {
            if (body.get(i).table()) continue;
            int at = 0;
            while (true) {
                char letter = next;
                int line = i, from = at;
                Label label = wide.stream().filter(l -> l.letter() == letter && (l.line() == line && l.at() >= from)).findFirst().orElse(null);
                if (label == null && narrow && wide.stream().noneMatch(l -> l.letter() == letter && (l.line() > line || l.line() == line && l.at() >= from))) {
                    for (Matcher m = NARROW.matcher(body.get(i).mask()); label == null && m.find(); ) if (m.start(1) >= at && m.group(1).charAt(0) == letter) label = new Label(i, m.start(1), m.end(), letter);
                }
                if (label == null || letter > 'J' && letter < 'a' || letter > 'j') break;
                found.add(label);
                at = label.text();
                next++;
            }
        }
        return found;
    }

    /** What stands before the first label is the question, a table or picture on a line of its own after the last option too. */
    private static void cut(Draft q, List<Label> labels) {
        List<Line> content = new ArrayList<>(q.body.subList(0, labels.getFirst().line()));
        Line first = q.body.get(labels.getFirst().line()).part(0, labels.getFirst().at());
        if (!first.text().isEmpty()) content.add(first);
        List<List<Line>> options = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            Label a = labels.get(i), b = i + 1 < labels.size() ? labels.get(i + 1) : null;
            List<Line> option = new ArrayList<>();
            for (int l = a.line(); l <= (b == null ? q.body.size() - 1 : b.line()); l++) {
                Line line = q.body.get(l);
                Line part = line.part(l == a.line() ? a.text() : 0, b != null && l == b.line() ? b.at() : line.mask().length());
                if (part.text().isEmpty()) continue;
                boolean drawn = l > a.line() && !option.isEmpty() && (line.table() || line.mask().matches("[\\s\uFFFC]+"));
                (drawn && b == null ? content : option).add(part);
            }
            options.add(option);
        }
        q.content = content;
        q.options = options;
    }

    private static String joined(List<Line> lines) { return lines.stream().map(Line::text).collect(Collectors.joining("\n")); }

    // ---- answers ----

    private KeyTable pair(List<AnswerKeys.Entry> entries, Pairing pairing) {
        if (entries.isEmpty()) return null;
        Map<Integer, Draft> found = new LinkedHashMap<>();
        boolean matched = true;
        if (pairing != null && !pairing.map().isEmpty()) {
            pairing.map().forEach((at, ref) -> found.put(at, questions.stream().filter(q -> q.ref.equals(ref) && at >= 0 && at < entries.size()).findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_KEY_MAPPING", "Cách ghép không khớp bảng đáp án. Tải lại trang rồi ghép lại"))));
        } else {
            Map<Integer, Integer> runs = runs(entries);
            matched = runs != null;
            for (int i = 0; matched && i < entries.size(); i++) {
                AnswerKeys.Entry e = entries.get(i);
                Integer run = runs.get(e.part);
                int no = e.no - (pairing == null ? 0 : pairing.offset());
                List<Draft> same = questions.stream().filter(q -> q.no == no && (run == null || q.run == run)).toList();
                if (same.size() == 1) found.put(i, same.getFirst());
            }
            if (pairing == null) {
                Set<Draft> once = new HashSet<>(found.values());
                matched &= found.size() == entries.size() && once.size() == found.size() && once.containsAll(questions.stream().filter(q -> q.type != QuestionType.ESSAY).toList())
                        && found.entrySet().stream().allMatch(f -> f.getValue().type == QuestionType.ESSAY || entries.get(f.getKey()).value == null
                        || AnswerKeys.read(f.getValue().type, f.getValue().ids(), entries.get(f.getKey()).value) != null);
            }
        }
        if (matched) {
            found.forEach((at, q) -> {
                AnswerKeys.Entry e = entries.get(at);
                if (q.type == QuestionType.MULTIPLE_CHOICE && q.stated == null && e.value != null && q.sources.isEmpty()) {
                    String several = AnswerKeys.read(QuestionType.MULTI_SELECT, q.ids(), e.value);
                    if (several != null && several.length() > 1) q.type = QuestionType.MULTI_SELECT;
                }
                String value = e.value == null ? null : AnswerKeys.read(q.type, q.ids(), e.value);
                if (value != null) q.sources.add(new Source(Where.TABLE, value, e.block));
                String told = e.solution.isEmpty() && q.type == QuestionType.ESSAY && e.value != null ? e.value : joined(e.solution);
                if (q.explanation.isEmpty()) q.explanation = told;
            });
        }
        boolean fits = matched;
        return new KeyTable(IntStream.range(0, entries.size()).mapToObj(i -> {
            AnswerKeys.Entry e = entries.get(i);
            return new Key(e.part, e.no, e.value, e.block, fits && found.containsKey(i) ? found.get(i).ref : null);
        }).toList(), matched);
    }

    /** Which run of numbers each part of the table is for; an empty one when the number alone says it, null when nobody can tell. */
    private Map<Integer, Integer> runs(List<AnswerKeys.Entry> entries) {
        Set<Integer> numbers = new HashSet<>();
        Map<Integer, Integer> found = new HashMap<>();
        if (questions.stream().allMatch(q -> numbers.add(q.no))) return found;
        List<Integer> keyParts = entries.stream().map(e -> e.part).distinct().toList();
        List<Integer> all = questions.stream().map(q -> q.run).distinct().toList(), marked = questions.stream().filter(q -> q.type != QuestionType.ESSAY).map(q -> q.run).distinct().toList();
        for (int i = 0; i < keyParts.size(); i++) {
            int part = keyParts.get(i), ordinal = entries.stream().filter(e -> e.part == part).findFirst().orElseThrow().ordinal;
            List<Integer> named = ordinal == 0 ? List.of() : all.stream().filter(r -> ordinals.getOrDefault(r, 0) == ordinal).toList();
            if (named.size() == 1) found.put(part, named.getFirst());
            else if (keyParts.size() == all.size()) found.put(part, all.get(i));
            else if (keyParts.size() == marked.size()) found.put(part, marked.get(i));
            else return null;
        }
        return new HashSet<>(found.values()).size() == found.size() ? found : null;
    }

    /** Options that look different as a whole. */
    private void emphasis() {
        Map<Draft, Source> found = new LinkedHashMap<>();
        for (Draft q : questions) {
            if (q.type != QuestionType.MULTIPLE_CHOICE && q.type != QuestionType.MULTI_SELECT) continue;
            Set<String> sets = new LinkedHashSet<>();
            for (Style style : Style.values()) {
                String set = IntStream.range(0, q.options.size()).filter(i -> !q.options.get(i).isEmpty() && q.options.get(i).stream().allMatch(l -> l.covered(style)))
                        .mapToObj(i -> q.ids().substring(i, i + 1)).collect(Collectors.joining());
                if (!set.isEmpty() && (q.type == QuestionType.MULTI_SELECT ? set.length() < q.options.size() : set.length() == 1)) sets.add(set);
            }
            if (sets.size() == 1) found.put(q, new Source(Where.EMPHASIS, sets.iterator().next(), q.options.get(q.ids().indexOf(sets.iterator().next().charAt(0))).getFirst().block().id()));
        }
        if (found.size() >= TOGETHER && found.values().stream().map(Source::value).distinct().count() == 1) return;
        found.forEach((q, source) -> q.sources.add(source));
    }

    private static boolean same(QuestionType type, String a, String b) {
        return a.equals(b) || type == QuestionType.SHORT_ANSWER && (a.equalsIgnoreCase(b) || Marking.sameNumber(a, b));
    }

    // ---- the result ----

    private Parsed result(KeyTable table) {
        Map<Draft, String> shared = new HashMap<>();
        List<Stimulus> stimuli = new ArrayList<>();
        for (Text t : texts) {
            List<Draft> own = questions.stream().filter(q -> q.run == t.run() && t.numbers().contains(q.no)).toList();
            List<Line> all = new ArrayList<>(t.lines());
            if (all.isEmpty() || t.head().text().length() > 200) all.addFirst(t.head()); // else it only says for which numbers the text is, and those may change
            if (own.isEmpty()) {
                leftovers.add(t.head());
                leftovers.addAll(t.lines());
                continue;
            }
            own.forEach(q -> shared.put(q, t.ref()));
            Set<String> blocks = new LinkedHashSet<>(List.of(t.head().block().id()));
            t.lines().forEach(l -> blocks.add(l.block().id()));
            stimuli.add(new Stimulus(t.ref(), t.section(), joined(all), List.copyOf(blocks)));
            if (all.stream().anyMatch(l -> l.block().kind() == Kind.UNREADABLE)) own.forEach(q -> q.problems.add(Parsed.UNREADABLE));
        }
        List<Question> done = questions.stream().map(q -> {
            String correct = null, suggested = null;
            List<String> values = q.sources.stream().map(Source::value).toList();
            if (q.type != QuestionType.ESSAY) {
                if (values.isEmpty()) q.problems.add(Parsed.MISSING);
                else if (values.stream().anyMatch(v -> !same(q.type, values.getFirst(), v))) q.problems.add(Parsed.CONFLICT);
                else if (q.type == QuestionType.MULTIPLE_CHOICE && values.getFirst().length() > 1) q.problems.add(Parsed.CONFLICT); // the exam says there is one
                else if (q.sources.stream().allMatch(s -> s.where() == Where.EMPHASIS)) {
                    suggested = values.getFirst();
                    q.problems.add(Parsed.UNCERTAIN);
                } else if (q.type == QuestionType.TRUE_FALSE && values.getFirst().length() < 2 * q.options.size()) {
                    suggested = values.getFirst();
                    q.problems.add(Parsed.INCOMPLETE);
                } else correct = values.getFirst();
            }
            return new Question(q.ref, q.section, shared.get(q), q.no, q.type, joined(q.content), q.options.stream().map(ExamSplitter::joined).toList(), correct, suggested, q.explanation, q.points,
                    List.copyOf(q.blocks), List.copyOf(q.sources), List.copyOf(q.problems));
        }).toList();
        Set<String> used = questions.stream().map(q -> q.section).collect(Collectors.toSet());
        List<Section> sections = parts.stream().map(Part::section).filter(s -> used.contains(s.ref()))
                .map(s -> new Section(s.ref(), s.title(), instructions.getOrDefault(s.ref(), new StringBuilder()).toString(), s.points())).toList();
        parts.stream().map(Part::section).filter(s -> !used.contains(s.ref()) && !s.ref().isEmpty())
                .forEach(s -> leftovers.addAll(lines.stream().filter(l -> l.block().id().equals(s.ref())).toList()));
        return new Parsed(sections, stimuli, done, leftovers.stream().map(l -> new Leftover(l.block().id(), l.text())).toList(), table);
    }
}
