package vn.giasu.assessment.stats;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.exams.AttemptTimes;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.exams.Layout;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.mistakes.Mistakes;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;

/**
 * Numbers about an exam, counted each time from the marks as they are now. Every rate is of the first attempt of each class, so that an exam taken twice
 * is not counted twice; the average is of the official scores.
 */
@Component
class ExamStats {
    /** answers: those that are marked, which the other numbers add up to; waiting are not among them. */
    record Count(int answers, int right, int partial, int wrong, int blank, int waiting) {
        static Count of(Collection<Line> lines) {
            Map<Outcome, Long> n = lines.stream().filter(l -> l.outcome() != null).collect(Collectors.groupingBy(Line::outcome, Collectors.counting()));
            int right = n.getOrDefault(Outcome.RIGHT, 0L).intValue(), partial = n.getOrDefault(Outcome.PARTIAL, 0L).intValue(), wrong = n.getOrDefault(Outcome.WRONG, 0L).intValue(),
                    blank = n.getOrDefault(Outcome.BLANK, 0L).intValue();
            return new Count(right + partial + wrong + blank, right, partial, wrong, blank, n.getOrDefault(Outcome.WAITING, 0L).intValue());
        }
    }
    /** exams: given and not taken back. attempts: first ones that were handed in. scored: exams with a score, which the average is of. timed, untimed: attempts whose time is counted, and is not because it stops too early. */
    record Summary(int exams, int attempts, Count count, Double averageScore, int scored, int timed, int untimed, Integer missed, Integer fixed) {}
    record Group(String name, Count count) {}
    record Difficulty(int difficulty, int questions, Count count) {}
    /**
     * version: only when the question was changed between two times the exam was given; each is a line of its own. seconds: the median, an estimate. missed: learners who got it wrong
     * somewhere; fixed: those who have it in hand now. Both are empty for fewer than three, because then they would tell about one.
     */
    record Question(UUID id, int position, QuestionType type, Format format, String content, String topic, String section, int difficulty, Integer version, Count count, Integer seconds, int timed,
                    Integer missed, Integer fixed) {}
    /** hardest: ids of the questions that were right least often, of those with enough answers. */
    record Stats(Summary exam, List<Group> sections, List<Group> topics, List<Question> questions, List<Difficulty> difficulty, List<UUID> hardest) {}
    private record Line(UUID examId, UUID learnerId, UUID id, UUID source, String textKey, int position, QuestionType type, String content, QuestionBody body, String topic, int difficulty, UUID sectionId,
                        String layout, UUID attempt, Integer place, Outcome outcome) {}
    private record Official(UUID id, Double score) {}

    private static final int ENOUGH_ANSWERS = 5, HARDEST = 5, ENOUGH_LEARNERS = 3;
    private static final RowMapper<Line> LINE = QuestionBody.rows(Line.class);

    private final JdbcClient jdbc;
    private final AttemptTimes times;
    private final Mistakes mistakes;

    ExamStats(JdbcClient jdbc, AttemptTimes times, Mistakes mistakes) {
        this.jdbc = jdbc;
        this.times = times;
        this.mistakes = mistakes;
    }

    /** SQL: exams of every class the draft was given to. */
    static final String OF_DRAFT = "e.draft_version_id IN (SELECT v.id FROM draft_versions v WHERE v.draft_id = :id)", OF_EXAM = "e.id = :id";

    /** The caller has checked whose it is. */
    Stats of(String which, UUID id) {
        String open = " WHERE e.cancelled_at IS NULL AND " + which;
        // The newest exam first, so a question is shown as it is now and stands where it stands now.
        List<Line> lines = jdbc.sql("""
                SELECT e.id AS exam_id, e.learner_id, x.id, x.source_question_id AS source, x.text_key, x.position, x.type, x.content, x.body, x.topic, x.difficulty, x.section_id, e.layout,
                    a.id AS attempt, i.position AS place, i.outcome
                FROM exams e JOIN exam_questions x ON x.exam_id = e.id
                    LEFT JOIN LATERAL (SELECT a.id FROM attempts a WHERE a.exam_id = e.id AND a.submitted_at IS NOT NULL ORDER BY a.no LIMIT 1) a ON true
                    LEFT JOIN attempt_items i ON i.attempt_id = a.id AND i.exam_question_id = x.id""" + open + " ORDER BY e.snapshot_at DESC, e.id, x.position").param("id", id).query(LINE).list();
        List<Double> scores = jdbc.sql("SELECT e.id, a.score FROM exams e JOIN attempts a ON a.id = e.official_attempt_id" + open + " AND a.score IS NOT NULL").param("id", id).query(Official.class).list()
                .stream().map(Official::score).toList();

        Map<UUID, Map<Integer, Integer>> spent = new HashMap<>();
        Set<UUID> attempts = lines.stream().map(Line::attempt).filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        int untimed = 0;
        for (UUID a : attempts) {
            Map<Integer, Integer> of = times.of(a);
            if (of.isEmpty()) continue;
            if (lost(a)) untimed++; else spent.put(a, of);
        }

        Map<UUID, Map<String, Boolean>> notebooks = new HashMap<>();
        Set<UUID> learners = lines.stream().map(Line::learnerId).collect(Collectors.toSet());
        // shortcut: reads the whole notebook of every learner, keep a summary once an exam is given to hundreds of classes.
        if (learners.size() >= ENOUGH_LEARNERS) learners.forEach(l -> notebooks.put(l, mistakes.mastered(l)));

        // The same text is the same question, also in an exam from before phase 6, which does not say where a typed question came from, or after it was saved to the library.
        Map<String, String> origin = new HashMap<>();
        lines.forEach(l -> origin.putIfAbsent(l.textKey(), l.source() == null ? l.textKey() : l.source().toString()));
        Map<String, Map<String, List<Line>>> bySource = lines.stream().collect(Collectors.groupingBy(l -> origin.get(l.textKey()), LinkedHashMap::new, Collectors.groupingBy(Line::textKey, LinkedHashMap::new, Collectors.toList())));
        List<Question> questions = new ArrayList<>();
        for (Map<String, List<Line>> versions : bySource.values()) {
            List<List<Line>> oldestFirst = new ArrayList<>(versions.values()).reversed();
            for (int v = 0; v < oldestFirst.size(); v++) questions.add(question(oldestFirst.get(v), oldestFirst.size() == 1 ? null : v + 1, spent, notebooks));
        }
        return new Stats(new Summary((int) lines.stream().map(Line::examId).distinct().count(), attempts.size(), Count.of(lines), scores.isEmpty() ? null : scores.stream().mapToDouble(s -> s).average().orElseThrow(),
                scores.size(), spent.size(), untimed, sum(questions.stream().map(Question::missed)), sum(questions.stream().map(Question::fixed))),
                groups(lines, l -> section(l).id(), ExamStats::name), groups(lines, Line::topic, Line::topic), questions,
                IntStream.rangeClosed(1, 3).mapToObj(d -> new Difficulty(d, (int) questions.stream().filter(q -> q.difficulty() == d).count(), Count.of(lines.stream().filter(l -> l.difficulty() == d).toList()))).toList(),
                questions.stream().filter(q -> q.count().answers() >= ENOUGH_ANSWERS && q.count().right() < q.count().answers())
                        .sorted(Comparator.comparingDouble(q -> (double) q.count().right() / q.count().answers())).limit(HARDEST).map(Question::id).toList());
    }

    /** Handed in by the clock after the browser had been silent for more than a tenth of the time. */
    private boolean lost(UUID attempt) {
        return jdbc.sql("""
                SELECT a.submit_kind = 'AUTO' AND (SELECT max(t.updated_at) FROM attempt_times t WHERE t.attempt_id = a.id) < a.submitted_at - (a.submitted_at - a.started_at) * 0.1
                FROM attempts a WHERE a.id = ?""").param(attempt).query(Boolean.class).single();
    }

    private static Question question(List<Line> lines, Integer version, Map<UUID, Map<Integer, Integer>> spent, Map<UUID, Map<String, Boolean>> notebooks) {
        Line q = lines.getFirst();
        List<Integer> seconds = lines.stream().filter(l -> l.attempt() != null && spent.containsKey(l.attempt())).map(l -> spent.get(l.attempt()).get(l.place())).filter(Objects::nonNull).sorted().toList();
        List<Boolean> missed = lines.stream().map(Line::learnerId).distinct().map(l -> notebooks.getOrDefault(l, Map.of()).get(q.textKey())).filter(Objects::nonNull).toList();
        boolean told = missed.size() >= ENOUGH_LEARNERS;
        return new Question(q.id(), q.position(), q.type(), q.body().format(), q.content(), q.topic(), name(q), q.difficulty(), version, Count.of(lines), median(seconds), seconds.size(),
                told ? missed.size() : null, told ? (int) missed.stream().filter(m -> m).count() : null);
    }

    private static Integer median(List<Integer> sorted) {
        int n = sorted.size();
        return n == 0 ? null : (sorted.get((n - 1) / 2) + sorted.get(n / 2)) / 2;
    }

    private static Integer sum(Stream<Integer> numbers) { return numbers.filter(Objects::nonNull).reduce(Integer::sum).orElse(null); }

    private static <K> List<Group> groups(List<Line> lines, Function<Line, K> key, Function<Line, String> name) {
        Map<K, List<Line>> all = new LinkedHashMap<>();
        lines.forEach(l -> all.computeIfAbsent(key.apply(l), k -> new ArrayList<>()).add(l));
        return all.values().stream().map(g -> new Group(name.apply(g.getFirst()), Count.of(g))).toList();
    }

    private static Section section(Line l) {
        Layout all = Layout.of(l.layout());
        return all.sections().get(all.indexOf(l.sectionId()));
    }

    private static String name(Line l) {
        Section s = section(l);
        return s.title().isBlank() ? "Phần " + (Layout.of(l.layout()).indexOf(l.sectionId()) + 1) : s.title();
    }
}
