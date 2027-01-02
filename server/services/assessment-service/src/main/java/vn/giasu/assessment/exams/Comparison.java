package vn.giasu.assessment.exams;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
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
    /** correct: empty unless every question is right or wrong and worth the same. percent: of the points. */
    record Cell(Integer correct, int total, double percent) {}
    /** Points earned and available, exact. */
    private record Sum(Integer correct, int total, double points, double max) {
        static Sum of(List<Graded> questions) {
            if (questions.isEmpty()) return null;
            boolean alike = questions.stream().allMatch(q -> q.correct() != null && q.maxPoints() == questions.getFirst().maxPoints());
            Integer correct = !alike ? null : (int) questions.stream().filter(Graded::correct).count();
            return new Sum(correct, questions.size(), questions.stream().mapToDouble(Graded::points).sum(), questions.stream().mapToDouble(Graded::maxPoints).sum());
        }
        double share() { return correct == null ? 100 * points / max : 100.0 * correct / total; } // counts are exact, points may not be
        Cell cell() { return new Cell(correct, total, Scoring.round(share(), 10)); }
    }
    /** One cell per exam, null where the exam has no question of the topic. */
    record Line(UUID topicId, String topic, Integer grade, List<Cell> cells, Double change, Trend trend) {
        /** Only the exams marked open. What changed between exams is not told when one of them is closed. */
        Line without(List<Boolean> open) {
            if (IntStream.range(0, cells.size()).allMatch(i -> open.get(i) || cells.get(i) == null)) return this;
            return new Line(topicId, topic, grade, IntStream.range(0, cells.size()).mapToObj(i -> open.get(i) ? cells.get(i) : null).toList(), null, Trend.NOT_ENOUGH_DATA);
        }
    }
    /** Where a learner stands in a topic: the last exam with enough questions of it, and the change since the first such exam. */
    public record Standing(UUID topicId, String topic, double percent, Trend trend, boolean weak) {}
    /** exam: index of the exam the warning is about, empty when it is about all of them. */
    record Warning(String code, Integer exam) {}

    static Comparison of(List<List<Graded>> exams) {
        Map<UUID, Graded> topics = new LinkedHashMap<>();
        exams.forEach(e -> e.forEach(q -> topics.putIfAbsent(q.topicId(), q)));
        List<Line> lines = topics.values().stream().map(t -> {
            List<Sum> sums = sums(exams, t.topicId());
            Change c = change(sums);
            return new Line(t.topicId(), t.topic(), t.grade(), sums.stream().map(s -> s == null ? null : s.cell()).toList(), c.change(), c.trend());
        }).sorted(Comparator.comparing(l -> l.trend() == Trend.NOT_ENOUGH_DATA)).toList(); // comparable ones first, else in the order of the exams

        List<Warning> warnings = new ArrayList<>();
        Change overall = change(exams.stream().map(Sum::of).toList());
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
            List<Sum> sums = sums(exams, l.topicId()).stream().filter(s -> s != null && s.total() >= MIN_QUESTIONS).toList();
            return sums.isEmpty() ? null : new Standing(l.topicId(), l.topic(), sums.getLast().cell().percent(), change(sums).trend(),
                    sums.getLast().share() < WEAK_PERCENT - EPSILON);
        }).filter(Objects::nonNull).toList();
    }

    /** One per exam, null where the exam has no question of the topic. */
    private static List<Sum> sums(List<List<Graded>> exams, UUID topic) {
        return exams.stream().map(e -> Sum.of(e.stream().filter(q -> Objects.equals(q.topicId(), topic)).toList())).toList();
    }

    private static Change change(List<Sum> sums) {
        if (sums.stream().anyMatch(s -> s == null || s.total() < MIN_QUESTIONS)) return new Change(null, Trend.NOT_ENOUGH_DATA);
        if (sums.size() == 1) return new Change(null, Trend.NOT_COMPARABLE); // one exam shows no progress
        double change = sums.getLast().share() - sums.getFirst().share();
        Trend trend = Math.abs(change) < MIN_CHANGE - EPSILON ? Trend.UNCLEAR : change > 0 ? Trend.IMPROVED : Trend.DECLINED;
        double shown = Scoring.round(change, 10);
        // 19.95 is below the threshold, so the page must not say 20.
        if (trend == Trend.UNCLEAR && Math.abs(shown) >= MIN_CHANGE) shown = Math.copySign(MIN_CHANGE - 0.1, change);
        return new Change(shown, trend);
    }

    private static boolean sameScope(List<List<Graded>> exams, List<Line> lines) {
        List<List<Cell>> shared = lines.stream().map(Line::cells).filter(cells -> !cells.contains(null)).toList();
        for (int i = 0; i < exams.size(); i++) {
            int exam = i;
            if (shared.stream().mapToInt(cells -> cells.get(exam).total()).sum() * 100 < SHARED_PERCENT * exams.get(i).size()) return false;
        }
        return true;
    }
}
