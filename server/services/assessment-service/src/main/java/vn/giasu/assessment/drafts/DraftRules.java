package vn.giasu.assessment.drafts;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import vn.giasu.assessment.exams.Layout;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Paper;
import vn.giasu.assessment.exams.Points;
import vn.giasu.assessment.exams.Scoring;
import vn.giasu.assessment.imports.Parsed;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionBody.Rule;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.text.Formulas;

/** What is wrong with a draft. It checks form only; whether the content is right is for the tutor to judge. */
public final class DraftRules {
    enum Level { ERROR, WARNING }

    /** questionId and position are null when the problem is about the whole draft. */
    record Issue(UUID questionId, Integer position, Level level, String code, String message) {}

    public static final int MAX_QUESTIONS = 50;
    private static final int MAX_TEXT = 4000;
    private static final Map<String, String> PROBLEMS = Map.of(Parsed.MISSING, "không tìm thấy đáp án", Parsed.CONFLICT, "đáp án trong tệp mâu thuẫn", Parsed.UNCERTAIN, "đáp án chỉ thấy qua chữ nhấn mạnh",
            Parsed.INCOMPLETE, "thiếu đáp án của một số ý", Parsed.UNREADABLE, "có phần không đọc được", Parsed.HARD_TO_READ, "có chữ khó đọc");
    public static final double SIMILAR = 0.85;
    static final String LETTERS = "ABCD";
    /** The mock provider puts this before what it writes. */
    private static final String SAMPLE = "[Mock]";

    // Letters are matched in upper case only: "chọn a = 2" is algebra. "Chọn A" counts only at the end of a clause: "chọn A là gốc tọa độ" is geometry.
    private static final Pattern NAMES_A_LETTER = Pattern.compile(
            "(?U)(?:[Đđ]áp án|[Pp]hương án|\\b[Ýý])\\s+(?:đúng\\s+)?(?:là\\s+)?[A-J]\\b|[Cc]họn\\s+[A-J]\\s*(?:[.,;)!]|$)");
    private static final Pattern POINTS_AT_OPTIONS = Pattern.compile("(?Ui)(?:đáp án|phương án|\\bý|câu)\\s+(?:ở\\s+)?(?:trên|dưới)\\b");
    private static final Pattern LISTS_LETTERS = Pattern.compile("(?U)^Cả\\s+[A-J]\\b|^[A-J](?:\\s*,\\s*[A-J])*\\s+và\\s+[A-J]\\s+(?:đều\\s+)?(?:đúng|sai)\\b");

    private DraftRules() {}

    /** shuffle: the options will be shown in another order, so text that points at a letter becomes an error. */
    static List<Issue> check(List<DraftQuestion> questions, Layout layout, boolean shuffle) { return check(questions, layout, shuffle, Set.of(), null); }

    /** broken: files whose content is gone. paper: the pages the questions are on, if they are not typed. */
    static List<Issue> check(List<DraftQuestion> questions, Layout layout, boolean shuffle, Set<UUID> broken, Paper paper) {
        List<Issue> issues = new ArrayList<>();
        if (paper != null) paper(issues, questions, paper, broken);
        if (questions.isEmpty()) issues.add(new Issue(null, null, Level.ERROR, "EMPTY_DRAFT", "Đề chưa có câu nào"));
        if (questions.size() > MAX_QUESTIONS) {
            issues.add(new Issue(null, null, Level.ERROR, "TOO_MANY_QUESTIONS", "Đề có " + questions.size() + " câu, tối đa " + MAX_QUESTIONS));
        }
        for (int i = 0; i < questions.size(); i++) {
            issues.addAll(check(questions.get(i), shuffle, paper != null));
            pictures(issues, questions.get(i), broken);
            repeated(issues, questions.get(i), questions.subList(0, i));
        }
        sections(issues, questions, layout);
        texts(issues, questions, layout, broken);
        return issues;
    }

    /** What is wrong with a question by itself. */
    static List<Issue> check(DraftQuestion q, boolean shuffle) { return check(q, shuffle, false); }

    /** Why this question cannot stand in a library by itself; empty when it can. Its topic is for the caller to check. */
    public static List<String> unfinished(QuestionType type, String content, QuestionBody body, String explanation, String passage, Format passageFormat) {
        double sum = Scoring.score(body.rubric().stream().mapToDouble(QuestionBody.Criterion::points).sum());
        DraftQuestion q = new DraftQuestion(null, 0, type, type.essay() ? Double.valueOf(sum > 0 ? sum : 1) : null, new UUID(0, 0), null, 1, content, body, explanation, 0, false, true, null, null,
                null, null, false, null, null, false, null);
        List<String> found = new ArrayList<>(check(q, false).stream().filter(i -> i.level() == Level.ERROR).map(Issue::message).toList());
        String text = passageFormat == Format.RICH ? RichText.problem(passage) : Formulas.problem(passage);
        if (text != null) found.add("Ngữ liệu: " + text);
        return found;
    }

    private static void paper(List<Issue> issues, List<DraftQuestion> questions, Paper paper, Set<UUID> broken) {
        if (paper.checkedAt() == null) issues.add(new Issue(null, null, Level.ERROR, "PAPER_NOT_CHECKED", "Bạn chưa xem và xác nhận bản học sinh nhận"));
        if (paper.files().stream().anyMatch(broken::contains)) issues.add(new Issue(null, null, Level.ERROR, "IMAGE_BROKEN", "Có trang đề đã mất nội dung, hãy thay trang đó"));
        long open = questions.stream().filter(q -> q.content().isBlank()).count();
        if (open > 0) issues.add(new Issue(null, null, Level.WARNING, "REGION_MISSING", open + " câu chưa khoanh vùng, học sinh sẽ không luyện lại riêng được"));
    }

    private static List<Issue> check(DraftQuestion q, boolean shuffle, boolean onPaper) {
        List<Issue> issues = new ArrayList<>();
        if (q.essay() && q.maxPoints() == null) add(issues, q, Level.ERROR, "POINTS_MISSING", "Chưa đặt điểm tối đa cho bài viết");
        if (q.content().isBlank() && !onPaper) add(issues, q, Level.ERROR, "CONTENT_MISSING", "Chưa có nội dung câu hỏi");
        if (q.topicId() == null) add(issues, q, Level.ERROR, "TOPIC_MISSING", "Chưa chọn chủ đề");
        options(issues, q);
        answer(issues, q);
        if (!q.reviewed()) add(issues, q, Level.ERROR, "NOT_REVIEWED", "Bạn chưa đánh dấu đã xem câu này");
        if (!q.problems().isEmpty()) {
            add(issues, q, Level.ERROR, "UNRESOLVED", "Câu nhập từ tệp còn chỗ chưa rõ: " + q.problems().stream().map(p -> PROBLEMS.getOrDefault(p, p)).collect(Collectors.joining(", ")));
        }
        if (q.content().length() > MAX_TEXT) add(issues, q, Level.ERROR, "CONTENT_TOO_LONG", "Nội dung dài hơn " + MAX_TEXT + " ký tự. Chuyển phần đọc thành ngữ liệu hoặc rút gọn");
        if (sample(q)) add(issues, q, Level.WARNING, "MOCK", "Câu mô phỏng, chưa phải nội dung thật");
        formulas(issues, q);
        if (q.type() == QuestionType.TRUE_FALSE || q.body().fixedOrder()) return issues; // never shown in another order
        Level letters = shuffle ? Level.ERROR : Level.WARNING;
        if (NAMES_A_LETTER.matcher(nfc(q.explanation())).find()) {
            add(issues, q, letters, "LETTER_IN_EXPLANATION", "Lời giải nhắc chữ cái của phương án, sẽ sai khi đảo phương án");
        }
        for (int o = 0; o < q.options().size(); o++) {
            String option = nfc(q.options().get(o)).strip();
            if (POINTS_AT_OPTIONS.matcher(option).find() || LISTS_LETTERS.matcher(option).find()) {
                add(issues, q, letters, "OPTION_REFERS_TO_OTHERS", "Phương án " + letter(o) + " nhắc tới phương án khác, sẽ sai khi đảo phương án");
            }
        }
        return issues;
    }

    private static void answer(List<Issue> issues, DraftQuestion q) {
        QuestionBody b = q.body();
        int right = b.correct() == null ? 0 : b.correct().length();
        switch (q.type()) {
            case MULTIPLE_CHOICE -> { if (right == 0) add(issues, q, Level.ERROR, "CORRECT_MISSING", "Chưa chọn đáp án đúng"); }
            case MULTI_SELECT -> {
                if (right == 0) add(issues, q, Level.ERROR, "CORRECT_MISSING", "Chưa chọn đáp án đúng");
                if (b.rule() == Rule.PARTIAL && right == b.options().size()) {
                    add(issues, q, Level.ERROR, "PARTIAL_NEEDS_WRONG", "Chấm từng phần cần ít nhất một phương án sai");
                }
            }
            case TRUE_FALSE -> {
                if (right < 2 * b.options().size()) add(issues, q, Level.ERROR, "CORRECT_MISSING", "Chưa chọn đúng hay sai cho mọi ý");
                if (b.rule() == Rule.STEPS && b.options().size() != 4) add(issues, q, Level.ERROR, "STEPS_NEEDS_FOUR", "Cách chấm 10%, 25%, 50%, 100% chỉ dùng cho câu đúng 4 ý");
            }
            case SHORT_ANSWER -> {
                if (b.accepted().isEmpty()) add(issues, q, Level.ERROR, "ACCEPTED_MISSING", "Chưa có đáp án được chấp nhận");
                for (Accepted a : b.accepted()) {
                    if (a.value().isBlank()) add(issues, q, Level.ERROR, "ACCEPTED_MISSING", "Có đáp án được chấp nhận đang trống");
                    else if (a.kind() == Accepted.Kind.NUMBER && Marking.number(a.value()).isEmpty()) add(issues, q, Level.ERROR, "ACCEPTED_MISSING", "Đáp án \"" + a.value() + "\" không đọc được thành số");
                }
            }
            case ESSAY -> {
                double sum = Scoring.score(b.rubric().stream().mapToDouble(QuestionBody.Criterion::points).sum());
                if (!b.rubric().isEmpty() && q.maxPoints() != null && sum != q.maxPoints()) {
                    add(issues, q, Level.ERROR, "RUBRIC_SUM", "Tổng điểm các tiêu chí là " + Scoring.text(sum) + ", khác điểm của câu là " + Scoring.text(q.maxPoints()));
                }
            }
        }
    }

    /** Every section needs questions, and points that its questions can share. */
    private static void sections(List<Issue> issues, List<DraftQuestion> questions, Layout layout) {
        List<Points.Item> items = questions.stream().map(q -> new Points.Item(q.id(), q.sectionId(), q.maxPoints())).toList();
        for (int i = 0; i < layout.sections().size(); i++) {
            List<Points.Item> here = Points.of(layout, items, i);
            String name = layout.sections().size() == 1 ? "Đề" : "Phần " + (i + 1);
            if (here.isEmpty()) {
                if (layout.sections().size() > 1) issues.add(new Issue(null, null, Level.ERROR, "SECTION_EMPTY", name + " chưa có câu nào"));
                continue;
            }
            Double points = layout.sections().get(i).points();
            double own = Scoring.score(Points.own(here));
            long open = here.stream().filter(q -> q.own() == null).count();
            int section = i;
            if (questions.stream().anyMatch(q -> q.essay() && q.maxPoints() == null && layout.indexOf(q.sectionId()) == section)) continue; // told already
            String problem = points == null ? open > 0 ? " chưa có tổng điểm, nên câu nào cũng phải có điểm riêng; còn " + open + " câu chưa có" : own == 0 ? " đang đáng 0 điểm" : null
                    : open == 0 ? own == Scoring.score(points) ? null : " đáng " + Scoring.text(points) + " điểm nhưng các câu cộng lại được " + Scoring.text(own)
                    : own < points ? null : " đáng " + Scoring.text(points) + " điểm, các câu có điểm riêng đã hết " + Scoring.text(own) + " nên không còn điểm cho " + open + " câu còn lại";
            if (problem != null) issues.add(new Issue(null, null, Level.ERROR, "SECTION_POINTS", name + problem));
        }
    }

    /** Whether the text stops being right when the options are shown in another order. */
    public static boolean tiedToOrder(String explanation, List<String> options) {
        return NAMES_A_LETTER.matcher(nfc(explanation)).find()
                || options.stream().map(o -> nfc(o).strip()).anyMatch(o -> POINTS_AT_OPTIONS.matcher(o).find() || LISTS_LETTERS.matcher(o).find());
    }

    /** Copies and earlier versions keep the mark; it goes away when the tutor writes the text anew. */
    static boolean sample(DraftQuestion q) {
        return q.content().contains(SAMPLE) || q.explanation().contains(SAMPLE) || q.options().stream().anyMatch(o -> o.contains(SAMPLE));
    }

    private static String letter(int option) { return String.valueOf((char) ('A' + option)); }

    static boolean ready(List<Issue> issues) { return issues.stream().noneMatch(i -> i.level() == Level.ERROR); }

    private static void options(List<Issue> issues, DraftQuestion q) {
        List<String> missing = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        String same = null;
        for (int o = 0; o < q.options().size(); o++) {
            String text = option(q.options().get(o));
            if (text.isEmpty()) {
                missing.add(letter(o));
                continue;
            }
            Integer first = seen.putIfAbsent(text, o);
            if (first != null && same == null) same = "Phương án " + letter(first) + " và " + letter(o) + " giống nhau";
        }
        if (q.type().lettered() && q.type() != QuestionType.TRUE_FALSE && q.options().size() < 2) add(issues, q, Level.ERROR, "OPTION_MISSING", "Cần ít nhất hai phương án");
        if (!missing.isEmpty() && q.body().paper() == null) add(issues, q, Level.ERROR, "OPTION_MISSING", "Phương án " + String.join(", ", missing) + " đang trống");
        if (same != null) add(issues, q, Level.ERROR, "OPTIONS_SAME", same);
    }

    private static void formulas(List<Issue> issues, DraftQuestion q) {
        formula(issues, q, "nội dung", q.content());
        for (int o = 0; o < q.options().size(); o++) formula(issues, q, "phương án " + letter(o), q.options().get(o));
        formula(issues, q, "lời giải", q.explanation());
    }

    private static void formula(List<Issue> issues, DraftQuestion q, String where, String text) {
        boolean rich = q.body().format() == Format.RICH;
        String problem = rich ? RichText.problem(text) : Formulas.problem(text);
        if (problem != null) add(issues, q, Level.ERROR, "FORMULA", (rich ? "Lỗi ở " : "Công thức ở ") + where + ": " + problem);
    }

    private static void pictures(List<Issue> issues, DraftQuestion q, Set<UUID> broken) {
        if (q.body().format() != Format.RICH) return;
        List<String> texts = Stream.concat(Stream.of(q.content(), q.explanation()), q.options().stream()).toList();
        if (texts.stream().anyMatch(t -> RichText.files(t).stream().anyMatch(broken::contains))) add(issues, q, Level.ERROR, "IMAGE_BROKEN", "Có ảnh đã mất nội dung, hãy chèn lại ảnh");
        if (texts.stream().anyMatch(RichText::pictureWithoutText)) add(issues, q, Level.WARNING, "ALT_MISSING", "Có ảnh chưa mô tả, học sinh dùng trình đọc màn hình sẽ không biết trong ảnh có gì");
    }

    /** The texts questions share. One nobody uses is not given to the learner. */
    private static void texts(List<Issue> issues, List<DraftQuestion> questions, Layout layout, Set<UUID> broken) {
        for (Stimulus s : layout.stimuli()) {
            Integer first = questions.stream().filter(q -> s.id().equals(q.stimulusId())).map(DraftQuestion::position).findFirst().orElse(null);
            if (first == null) continue;
            String where = "Ngữ liệu của câu " + first, problem = s.format() == Format.RICH ? RichText.problem(s.content()) : Formulas.problem(s.content());
            if (s.content().isBlank()) issues.add(new Issue(null, null, Level.ERROR, "STIMULUS_EMPTY", where + " đang trống"));
            if (problem != null) issues.add(new Issue(null, null, Level.ERROR, "FORMULA", where + ": " + problem));
            if (s.format() != Format.RICH) continue;
            if (RichText.files(s.content()).stream().anyMatch(broken::contains)) issues.add(new Issue(null, null, Level.ERROR, "IMAGE_BROKEN", where + " có ảnh đã mất nội dung, hãy chèn lại ảnh"));
            if (RichText.pictureWithoutText(s.content())) issues.add(new Issue(null, null, Level.WARNING, "ALT_MISSING", where + " có ảnh chưa mô tả"));
        }
    }

    private static void repeated(List<Issue> issues, DraftQuestion q, List<DraftQuestion> earlier) {
        if (q.content().isBlank()) return;
        for (DraftQuestion e : earlier) {
            if (words(e.content()).equals(words(q.content()))) {
                add(issues, q, Level.WARNING, "DUPLICATE", "Trùng nội dung với câu " + e.position());
                return;
            }
            if (similarity(e.content(), q.content()) >= SIMILAR) {
                add(issues, q, Level.WARNING, "SIMILAR", "Gần giống câu " + e.position());
                return;
            }
        }
    }

    /** Share of common words, 0 to 1. */
    public static double similarity(String a, String b) {
        List<String> left = words(a);
        List<String> right = new ArrayList<>(words(b));
        int size = left.size() + right.size();
        int common = 0;
        for (String word : left) if (right.remove(word)) common++;
        return size == 0 ? 0 : 2.0 * common / size;
    }

    /** Two options are the same when they read the same. Upper and lower case stay different: 5 mW is not 5 MW. */
    static String option(String text) { return nfc(text).replace("$", "").strip().replaceAll("\\s+", " "); }

    private static List<String> words(String text) {
        return Arrays.stream(option(text).toLowerCase(Locale.ROOT).split(" ")).map(w -> w.replaceAll("[.,;:!?]+$", "")).filter(w -> !w.isEmpty()).toList();
    }

    private static String nfc(String text) { return Normalizer.normalize(text, Normalizer.Form.NFC); }

    private static void add(List<Issue> issues, DraftQuestion q, Level level, String code, String message) {
        issues.add(new Issue(q.id(), q.position(), level, code, message));
    }
}
