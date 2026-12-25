package vn.giasu.assessment.exams;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import vn.giasu.assessment.exams.Exams.Graded;

/**
 * What may be said about the results of one learner in several exams, the oldest first. Numbers only; every threshold is here.
 * A change always runs from the first exam to the last.
 */
public record Comparison(List<Double> averageDifficulty, Change overall, List<Line> topics, List<Warning> warnings) {
    /** With fewer questions a percentage says nothing about a topic. */
    public static final int MIN_QUESTIONS = 4;
    /** Percentage points from which a difference is called progress or decline. */
    static final double MIN_CHANGE = 20;
    /** Below this share of right answers a topic counts as weak. */
    public static final double WEAK_PERCENT = 60;
    /** Totals are compared only if the topics found in every exam make up this share of each of them, in percent. */
    static final int SHARED_PERCENT = 60;
    /** How far the average difficulty (1 easy to 3 hard) may lie from that of the first exam before a warning. */
    static final double DIFFICULTY_GAP = 0.4;
    /** Exact numbers meet the thresholds, not rounded ones. This keeps 70% - 50% from falling below 20 in binary. */
    private static final double EPSILON = 1e-9;

    public enum Trend { IMPROVED, DECLINED, UNCLEAR, NOT_ENOUGH_DATA, NOT_COMPARABLE }
    /** change: percentage points, empty when the exams cannot be compared. */
    record Change(Double change, Trend trend) {}
    record Cell(int correct, int total, double percent) {}
    /** One cell per exam, null where the exam has no question of the topic. */
    record Line(UUID topicId, String topic, Integer grade, List<Cell> cells, Double change, Trend trend) {}
    /** Where a learner stands in a topic: the last exam with enough questions of it, and the change since the first such exam. */
    public record Standing(UUID topicId, String topic, double percent, Trend trend, boolean weak) {}
    /** exam: index of the exam the warning is about, empty when it is about all of them. */
    record Warning(String code, Integer exam) {}

    static Comparison of(List<List<Graded>> exams) {
        Map<UUID, Graded> topics = new LinkedHashMap<>();
        exams.forEach(e -> e.forEach(q -> topics.putIfAbsent(q.topicId(), q)));
        List<Line> lines = topics.values().stream().map(t -> {
            List<Cell> cells = exams.stream().map(e -> cell(e.stream().filter(q -> Objects.equals(q.topicId(), t.topicId())).toList())).toList();
            Change c = change(cells);
            return new Line(t.topicId(), t.topic(), t.grade(), cells, c.change(), c.trend());
        }).sorted(Comparator.comparing(l -> l.trend() == Trend.NOT_ENOUGH_DATA)).toList(); // comparable ones first, else in the order of the exams

        List<Warning> warnings = new ArrayList<>();
        Change overall = change(exams.stream().map(Comparison::cell).toList());
        if (!sameScope(exams, lines)) {
            overall = new Change(null, Trend.NOT_COMPARABLE);
            warnings.add(new Warning("DIFFERENT_TOPICS", null));
        }
        List<Double> difficulty = exams.stream().map(e -> e.stream().mapToInt(Graded::difficulty).average().orElse(0)).toList();
        for (int i = 1; i < exams.size(); i++) {
            double gap = difficulty.get(i) - difficulty.getFirst();
            if (Math.abs(gap) > DIFFICULTY_GAP + EPSILON) warnings.add(new Warning(gap > 0 ? "HARDER" : "EASIER", i));
        }
        return new Comparison(difficulty.stream().map(d -> Scoring.round(d, 10)).toList(), overall, lines, warnings);
    }

    /** Topics with too few questions in every exam are left out. */
    static List<Standing> standings(List<List<Graded>> exams) {
        if (exams.isEmpty()) return List.of();
        return of(exams).topics().stream().map(l -> {
            List<Cell> cells = l.cells().stream().filter(c -> c != null && c.total() >= MIN_QUESTIONS).toList();
            return cells.isEmpty() ? null : new Standing(l.topicId(), l.topic(), cells.getLast().percent(), change(cells).trend(), share(cells.getLast()) < WEAK_PERCENT);
        }).filter(Objects::nonNull).toList();
    }

    private static Cell cell(List<Graded> questions) {
        int correct = (int) questions.stream().filter(Graded::correct).count();
        return questions.isEmpty() ? null : new Cell(correct, questions.size(), Scoring.percent(correct, questions.size()));
    }

    private static Change change(List<Cell> cells) {
        if (cells.stream().anyMatch(c -> c == null || c.total() < MIN_QUESTIONS)) return new Change(null, Trend.NOT_ENOUGH_DATA);
        if (cells.size() == 1) return new Change(null, Trend.NOT_COMPARABLE); // one exam shows no progress
        double change = share(cells.getLast()) - share(cells.getFirst());
        Trend trend = Math.abs(change) < MIN_CHANGE - EPSILON ? Trend.UNCLEAR : change > 0 ? Trend.IMPROVED : Trend.DECLINED;
        double shown = Scoring.round(change, 10);
        // 19.95 is below the threshold, so the page must not say 20.
        if (trend == Trend.UNCLEAR && Math.abs(shown) >= MIN_CHANGE) shown = Math.copySign(MIN_CHANGE - 0.1, change);
        return new Change(shown, trend);
    }

    private static double share(Cell c) { return 100.0 * c.correct() / c.total(); }

    private static boolean sameScope(List<List<Graded>> exams, List<Line> lines) {
        List<List<Cell>> shared = lines.stream().map(Line::cells).filter(cells -> !cells.contains(null)).toList();
        for (int i = 0; i < exams.size(); i++) {
            int exam = i;
            if (shared.stream().mapToInt(cells -> cells.get(exam).total()).sum() * 100 < SHARED_PERCENT * exams.get(i).size()) return false;
        }
        return true;
    }
}
