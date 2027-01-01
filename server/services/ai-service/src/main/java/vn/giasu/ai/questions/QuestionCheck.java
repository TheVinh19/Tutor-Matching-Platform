package vn.giasu.ai.questions;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import vn.giasu.ai.questions.QuestionWriter.Cell;
import vn.giasu.ai.questions.QuestionWriter.Question;

/**
 * Collects what a model wrote against what was asked for. A question that cannot be used is dropped and stays missing. Only the form is
 * checked: a formula that cannot be drawn, a near copy or an explanation naming a letter is shown to the tutor by the draft's own checks.
 */
public final class QuestionCheck {
    /** As the model sends it; correct counts from 0. */
    record Raw(String content, List<String> options, Integer correct, String explanation, String topic, Integer difficulty) {}
    private record Place(String topic, int difficulty) {}

    // The lengths a draft question may have.
    private static final int MAX_TEXT = 4000;
    private static final int MAX_OPTION = 1000;

    /** What is left of \ne, \neq, \notin… when JSON has read "\n" as a line break. */
    private static final Pattern LOST_N = Pattern.compile("\n(?=(?:e|eq|eg|u|i|ot|otin|mid|abla|leq|geq|parallel)(?![a-zA-Z]))");

    private final Map<Place, Integer> wanted = new LinkedHashMap<>();
    private final Map<Place, List<Question>> kept = new LinkedHashMap<>();
    private final Set<String> seen = new HashSet<>();

    QuestionCheck(List<Cell> cells, List<String> avoid) {
        for (Cell c : cells) wanted.merge(new Place(c.topic(), c.difficulty()), c.count(), Integer::sum);
        wanted.keySet().forEach(p -> kept.put(p, new ArrayList<>()));
        avoid.forEach(a -> seen.add(words(a)));
    }

    void add(Raw q) {
        if (q == null || q.topic() == null || q.difficulty() == null) return;
        String content = text(q.content()), correct = letter(q.correct()), explanation = text(q.explanation());
        List<String> options = options(q.options());
        if (content == null || options == null || correct == null || explanation == null) return;
        Place place = new Place(q.topic(), q.difficulty());
        List<Question> there = kept.get(place);
        if (there == null || there.size() >= wanted.get(place) || !seen.add(words(content))) return;
        there.add(new Question(content, options, correct, explanation, q.topic(), q.difficulty()));
    }

    /** In the order of the cells asked for. */
    List<Question> items() { return kept.values().stream().flatMap(List::stream).toList(); }

    List<Cell> missing() {
        return wanted.entrySet().stream().map(e -> new Cell(e.getKey().topic(), e.getKey().difficulty(), e.getValue() - kept.get(e.getKey()).size()))
                .filter(c -> c.count() > 0).toList();
    }

    /** The content or the explanation of a question; null when it cannot be used. */
    static String text(String s) { return clean(s, MAX_TEXT); }

    /** A text of a model that is no question, cut where it gets too long; null when there is none. */
    public static String prose(String s, int max) {
        String text = text(s);
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }

    /** Null unless there are four that differ. */
    public static List<String> options(List<String> given) {
        if (given == null || given.size() != 4) return null;
        List<String> options = given.stream().map(o -> clean(o, MAX_OPTION)).filter(Objects::nonNull).toList();
        return options.stream().map(QuestionCheck::plain).distinct().count() < 4 ? null : options;
    }

    public static String letter(Integer correct) { return correct == null || correct < 0 || correct > 3 ? null : String.valueOf("ABCD".charAt(correct)); }

    /**
     * Puts back the backslash of a formula written as "\frac" instead of "\\frac": JSON reads \f, \b, \t and \r as control characters without
     * an error. A line break is real more often than not, so only known commands inside a formula are put back.
     */
    public static String repair(String s) {
        s = s.replaceAll("\f(?=[a-zA-Z])", "\\\\f").replaceAll("\\x08(?=[a-zA-Z])", "\\\\b").replaceAll("\t(?=[a-zA-Z])", "\\\\t")
                .replaceAll("\r(?=[a-zA-Z])", "\\\\r");
        String[] parts = s.split("\\$", -1);
        for (int i = 1; i < parts.length; i += 2) parts[i] = LOST_N.matcher(parts[i]).replaceAll("\\\\n");
        return String.join("$", parts).replaceAll("[\\p{Cntrl}&&[^\n\t]]", "");
    }

    private static String clean(String s, int max) {
        if (s == null || s.length() > max) return null;
        String text = repair(s).strip();
        return text.isEmpty() ? null : text;
    }

    /** Two options are the same when they read the same. Capitals matter: 5 mW is not 5 MW. */
    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFC).replace("$", "").strip().replaceAll("\\s+", " "); }

    /** Two questions are the same when their words are. */
    static String words(String s) {
        return Stream.of(plain(s).toLowerCase(Locale.ROOT).split(" ")).map(w -> w.replaceAll("[.,;:!?]+$", "")).filter(w -> !w.isEmpty())
                .collect(Collectors.joining(" "));
    }
}
