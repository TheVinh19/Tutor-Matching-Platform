package vn.giasu.assessment.drafts;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import vn.giasu.assessment.exams.Scoring;

/** What is wrong with a draft. It checks form only; whether the content is right is for the tutor to judge. */
public final class DraftRules {
    enum Level { ERROR, WARNING }

    /** questionId and position are null when the problem is about the whole draft. */
    record Issue(UUID questionId, Integer position, Level level, String code, String message) {}

    static final int MAX_QUESTIONS = 50;
    static final double SIMILAR = 0.85;
    static final String LETTERS = "ABCD";
    /** The mock provider puts this before what it writes. */
    private static final String SAMPLE = "[Mock]";

    // Letters are matched in upper case only: "chọn a = 2" is algebra. "Chọn A" counts only at the end of a clause: "chọn A là gốc tọa độ" is geometry.
    private static final Pattern NAMES_A_LETTER = Pattern.compile(
            "(?U)(?:[Đđ]áp án|[Pp]hương án|\\b[Ýý])\\s+(?:đúng\\s+)?(?:là\\s+)?[ABCD]\\b|[Cc]họn\\s+[ABCD]\\s*(?:[.,;)!]|$)");
    private static final Pattern POINTS_AT_OPTIONS = Pattern.compile("(?Ui)(?:đáp án|phương án|\\bý|câu)\\s+(?:ở\\s+)?(?:trên|dưới)\\b");
    private static final Pattern LISTS_LETTERS = Pattern.compile("(?U)^Cả\\s+[ABCD]\\b|^[ABCD](?:\\s*,\\s*[ABCD])*\\s+và\\s+[ABCD]\\s+(?:đều\\s+)?(?:đúng|sai)\\b");

    private DraftRules() {}

    /** shuffle: the options will be shown in another order, so text that points at a letter becomes an error. */
    static List<Issue> check(List<DraftQuestion> questions, boolean shuffle) {
        List<Issue> issues = new ArrayList<>();
        if (questions.isEmpty()) issues.add(new Issue(null, null, Level.ERROR, "EMPTY_DRAFT", "Đề chưa có câu nào"));
        if (questions.size() > MAX_QUESTIONS) {
            issues.add(new Issue(null, null, Level.ERROR, "TOO_MANY_QUESTIONS", "Đề có " + questions.size() + " câu, tối đa " + MAX_QUESTIONS));
        }
        for (int i = 0; i < questions.size(); i++) {
            DraftQuestion q = questions.get(i);
            if (q.essay() && q.maxPoints() == null) add(issues, q, Level.ERROR, "POINTS_MISSING", "Chưa đặt điểm tối đa cho bài viết");
            if (q.content().isBlank()) add(issues, q, Level.ERROR, "CONTENT_MISSING", "Chưa có nội dung câu hỏi");
            if (q.topicId() == null) add(issues, q, Level.ERROR, "TOPIC_MISSING", "Chưa chọn chủ đề");
            options(issues, q);
            if (!q.essay() && q.correct() == null) add(issues, q, Level.ERROR, "CORRECT_MISSING", "Chưa chọn đáp án đúng");
            if (!q.reviewed()) add(issues, q, Level.ERROR, "NOT_REVIEWED", "Câu do AI soạn, bạn chưa đánh dấu đã xem");
            if (sample(q)) add(issues, q, Level.WARNING, "MOCK", "Câu mô phỏng, chưa phải nội dung thật");
            formulas(issues, q);
            Level letters = shuffle ? Level.ERROR : Level.WARNING;
            if (NAMES_A_LETTER.matcher(nfc(q.explanation())).find()) {
                add(issues, q, letters, "LETTER_IN_EXPLANATION", "Lời giải nhắc chữ cái của phương án, sẽ sai khi đảo phương án");
            }
            for (int o = 0; o < q.options().size(); o++) {
                String option = nfc(q.options().get(o)).strip();
                if (POINTS_AT_OPTIONS.matcher(option).find() || LISTS_LETTERS.matcher(option).find()) {
                    add(issues, q, letters, "OPTION_REFERS_TO_OTHERS", "Phương án " + LETTERS.charAt(o) + " nhắc tới phương án khác, sẽ sai khi đảo phương án");
                }
            }
            repeated(issues, q, questions.subList(0, i));
        }
        essayPoints(issues, questions);
        return issues;
    }

    /** The multiple-choice questions share what the essays leave of the 10 points, so something must be left for them. */
    private static void essayPoints(List<Issue> issues, List<DraftQuestion> questions) {
        List<DraftQuestion> essays = questions.stream().filter(DraftQuestion::essay).toList();
        if (essays.isEmpty() || essays.stream().anyMatch(q -> q.maxPoints() == null)) return;
        double sum = Scoring.score(essays.stream().mapToDouble(DraftQuestion::maxPoints).sum());
        boolean only = essays.size() == questions.size();
        if (only ? sum == Scoring.FULL : sum < Scoring.FULL) return;
        issues.add(new Issue(null, null, Level.ERROR, "ESSAY_POINTS", (only ? "Đề chỉ có bài viết thì tổng điểm phải đúng 10"
                : "Tổng điểm bài viết phải nhỏ hơn 10 để còn điểm cho câu trắc nghiệm") + ", hiện là " + Scoring.text(sum)));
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

    static boolean ready(List<Issue> issues) { return issues.stream().noneMatch(i -> i.level() == Level.ERROR); }

    private static void options(List<Issue> issues, DraftQuestion q) {
        List<String> missing = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        String same = null;
        for (int o = 0; o < q.options().size(); o++) {
            String text = option(q.options().get(o));
            if (text.isEmpty()) {
                missing.add(String.valueOf(LETTERS.charAt(o)));
                continue;
            }
            Integer first = seen.putIfAbsent(text, o);
            if (first != null && same == null) same = "Phương án " + LETTERS.charAt(first) + " và " + LETTERS.charAt(o) + " giống nhau";
        }
        if (!missing.isEmpty()) add(issues, q, Level.ERROR, "OPTION_MISSING", "Phương án " + String.join(", ", missing) + " đang trống");
        if (same != null) add(issues, q, Level.ERROR, "OPTIONS_SAME", same);
    }

    private static void formulas(List<Issue> issues, DraftQuestion q) {
        formula(issues, q, "nội dung", q.content());
        for (int o = 0; o < q.options().size(); o++) formula(issues, q, "phương án " + LETTERS.charAt(o), q.options().get(o));
        formula(issues, q, "lời giải", q.explanation());
    }

    private static void formula(List<Issue> issues, DraftQuestion q, String where, String text) {
        String problem = formulaProblem(text);
        if (problem != null) add(issues, q, Level.ERROR, "FORMULA", "Công thức ở " + where + ": " + problem);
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

    /**
     * Why the text cannot be drawn, or null. Formulas stand between two dollar signs; a backslash makes the next character plain,
     * so \$ is a price and \{ a set. The web draws text by the same rule (lib/math.ts).
     */
    static String formulaProblem(String text) {
        if (text.chars().anyMatch(c -> c < ' ' && c != '\n' && c != '\r' && c != '\t')) return "có ký tự lạ";
        boolean inside = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') i++;
            else if (c == '$') {
                if (depth != 0) return "ngoặc nhọn không khớp";
                inside = !inside;
            } else if (inside && c == '{') depth++;
            else if (inside && c == '}' && --depth < 0) return "ngoặc nhọn không khớp";
        }
        return inside ? "thiếu dấu $" : null;
    }

    /** Share of common words, 0 to 1. */
    static double similarity(String a, String b) {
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
