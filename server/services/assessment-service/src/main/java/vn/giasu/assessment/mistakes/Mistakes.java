package vn.giasu.assessment.mistakes;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.exams.Exams;
import vn.giasu.assessment.exams.Exams.Spot;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.mistakes.Answers.Full;
import vn.giasu.assessment.mistakes.Answers.Ref;
import vn.giasu.assessment.mistakes.Answers.Short;
import vn.giasu.assessment.mistakes.Answers.Similar;
import vn.giasu.assessment.mistakes.Answers.Source;
import vn.giasu.assessment.mistakes.Mastery.Answered;
import vn.giasu.assessment.mistakes.Mastery.Status;
import vn.giasu.assessment.practice.Practice;
import vn.giasu.assessment.practice.Practice.Made;
import vn.giasu.assessment.practice.Practice.Pick;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * The questions a learner got wrong, one line for each, wherever it was asked. Like practice it is closed while the learner takes an exam.
 * shortcut: every request goes through all answers of the learner, keep a summary once that takes longer than 300 ms.
 */
@Component
public class Mistakes {
    /** Empty: any. from and to: days in Vietnam, both included, of the mistake. due: only what is to be reviewed now. */
    record Filter(String subject, UUID topicId, Source source, Status status, LocalDate from, LocalDate to, boolean due) {}
    /** wrong: how often it went wrong. paper, practicable: see {@link #practicable}. topic: empty when nobody has given it one. */
    record Item(String key, String subjectCode, UUID topicId, String topic, int difficulty, QuestionType type, Format format, String content, Spot paper, Status status, int streak,
                OffsetDateTime nextReview, OffsetDateTime selfCheckedAt, int wrong, OffsetDateTime lastAt, List<Source> sources, boolean practicable) {}
    /** total: of everything the filter lets through. waiting: questions that wait for a tutor, which are in no other number. */
    record Page(List<Item> items, int total, int waiting) {}
    record TopicMistakes(String subjectCode, UUID topicId, String topic, int total, int mastered, int due) {}
    /** observed: seen in what the learner wrote. possible: guesses. ask: what AI would like to see. */
    record Findings(List<String> observed, List<String> possible, String ask, List<String> steps, List<String> review) {}
    /** status: RUNNING, DONE or FAILED; message: why it failed. */
    record Analysed(UUID id, String status, String message, Findings findings, boolean simulated, OffsetDateTime createdAt) {}
    record SimilarDone(UUID sessionId, OffsetDateTime at, int right, int total, Outcome outcome) {}
    /** What a session of similar questions is for. title: of the exam or homework. */
    record SimilarFor(String key, Ref occurrence, String title, int right, int total, Outcome outcome) {}
    /** analyses: the latest first. chosen, correctOption: letters as shown there. link: the page of this very answer. paper, pages: of an exam on pages. */
    record Said(Source source, UUID ref, UUID item, String title, OffsetDateTime at, Outcome outcome, String link, QuestionType type, Format format, boolean numeric, String passage, String passageFormat, String content,
                List<String> options, String chosen, String text, String correctOption, List<Accepted> accepted, String explanation, boolean explanationClosed, String comment, Spot paper, List<UUID> pages, List<Analysed> analyses) {}
    record Detail(String key, String subjectCode, String topic, int difficulty, QuestionType type, Status status, int streak, OffsetDateTime nextReview, OffsetDateTime selfCheckedAt, String note,
                  boolean practicable, List<Said> answers, List<SimilarDone> similar) {}
    /** ESSAY: nobody marks it in practice. PAPER: the question is only on a page of the exam. CLOSED: an exam keeps its answers closed, or it is not in the notebook. */
    enum Why { ESSAY, PAPER, CLOSED }
    record Skipped(String key, Why reason) {}
    record Started(UUID sessionId, boolean created, List<Skipped> skipped) {}
    record Topic(UUID id, String name) { static final Topic UNKNOWN = new Topic(null, null); }
    /** A question that went wrong at least once, or that waits for the tutor; its answers in the order they were given. */
    record Group(String key, List<Short> answers, Mastery mastery, OffsetDateTime selfCheckedAt) {
        Short last() { return answers.getLast(); }
        /** The last one that says it: homework may ask the same without a topic. */
        Topic topic() { return answers.reversed().stream().filter(a -> a.topicId() != null).findFirst().map(a -> new Topic(a.topicId(), a.topic())).orElse(Topic.UNKNOWN); }
        boolean waiting() { return mastery.status() == Status.WAITING; }
        boolean due(OffsetDateTime now) { return !waiting() && mastery.nextReview() != null && !mastery.nextReview().isAfter(now); }
        List<Short> counted() { return answers.stream().filter(a -> waiting() ? a.outcome() == Outcome.WAITING : mistake(a.outcome())).toList(); }
    }
    private record Written(UUID id, Source source, UUID ref, UUID item, String content, boolean withSolution, boolean simulated, OffsetDateTime createdAt, String status, String message) {}
    private record Kept(String textKey, String note, OffsetDateTime selfCheckedAt) {}

    static final int PAGE = 20;
    private final JdbcClient jdbc;
    private final Answers answers;
    private final Practice practice;
    private final Exams exams;
    private final JsonMapper json;

    Mistakes(JsonMapper json, JdbcClient jdbc, Answers answers, Practice practice, Exams exams) {
        this.json = json;
        this.jdbc = jdbc;
        this.answers = answers;
        this.practice = practice;
        this.exams = exams;
    }

    static boolean mistake(Outcome o) { return o == Outcome.WRONG || o == Outcome.PARTIAL || o == Outcome.BLANK; }

    /** Everything in the notebook. */
    List<Group> groups(UUID learner) {
        Map<String, OffsetDateTime> checked = new LinkedHashMap<>();
        jdbc.sql("SELECT text_key, note, self_checked_at FROM mistake_notes WHERE learner_id = ? AND self_checked_at IS NOT NULL").param(learner).query(Kept.class).list()
                .forEach(k -> checked.put(k.textKey(), k.selfCheckedAt()));
        Map<String, List<Similar>> similar = answers.similar(learner).stream().filter(s -> s.outcome() != null).collect(Collectors.groupingBy(Similar::textKey));
        List<Group> all = new ArrayList<>();
        answers.of(learner).stream().collect(Collectors.groupingBy(Short::textKey, LinkedHashMap::new, Collectors.toList())).forEach((key, list) -> {
            boolean wrong = list.stream().anyMatch(a -> mistake(a.outcome()));
            if (!wrong && list.stream().noneMatch(a -> a.outcome() == Outcome.WAITING)) return;
            List<Short> every = Stream.concat(list.stream(), similar.getOrDefault(key, List.of()).stream().filter(s -> list.stream().anyMatch(s.of()::of))
                    .map(s -> new Short(key, Source.SIMILAR, s.at(), s.outcome(), list.getLast().subjectCode(), list.getLast().type(), null, null, s.id(), null))).sorted(Comparator.comparing(Short::at)).toList();
            all.add(new Group(key, every, wrong ? Mastery.of(every.stream().map(a -> new Answered(a.at(), a.outcome())).toList(), checked.get(key)) : Mastery.WAITING, checked.get(key)));
        });
        return all;
    }

    /** By question: what the learner got wrong, and whether they have it in hand now. */
    public Map<String, Boolean> mastered(UUID learner) {
        return groups(learner).stream().filter(g -> !g.waiting()).collect(Collectors.toMap(Group::key, g -> g.mastery().status() == Status.MASTERED));
    }

    /** The latest mistake first. */
    Page list(UUID learner, Filter f, int page) {
        practice.requireNoExam(learner);
        List<Group> all = groups(learner).stream().filter(g -> (f.subject() == null || f.subject().equals(g.last().subjectCode())) && (f.topicId() == null || f.topicId().equals(g.topic().id()))
                && g.counted().stream().anyMatch(a -> (f.source() == null || a.source() == f.source()) && within(a.at(), f))).toList();
        OffsetDateTime now = AppTime.now();
        List<Group> shown = all.stream().filter(g -> !f.due() || g.due(now)).filter(g -> f.status() == null ? !g.waiting() : g.mastery().status() == f.status())
                .sorted(Comparator.comparing((Group g) -> g.counted().getLast().at()).reversed().thenComparing(Group::key)).toList();
        List<Group> here = shown.stream().skip((long) page * PAGE).limit(PAGE).toList();
        Map<String, Full> last = new LinkedHashMap<>();
        answers.full(learner, here.stream().map(Group::key).toList()).forEach(a -> last.putIfAbsent(a.textKey(), a));
        return new Page(here.stream().filter(g -> last.containsKey(g.key())).map(g -> item(g, last.get(g.key()))).toList(), shown.size(), (int) all.stream().filter(Group::waiting).count());
    }

    private static boolean within(OffsetDateTime at, Filter f) {
        LocalDate day = at.atZoneSameInstant(Mastery.ZONE).toLocalDate();
        return (f.from() == null || !day.isBefore(f.from())) && (f.to() == null || !day.isAfter(f.to()));
    }

    private static Item item(Group g, Full q) {
        List<Short> counted = g.counted();
        return new Item(g.key(), q.subjectCode(), g.topic().id(), g.topic().name(), q.difficulty(), q.type(), q.body().format(), q.content(), spot(q), g.mastery().status(), g.mastery().streak(), g.mastery().nextReview(),
                g.selfCheckedAt(), g.waiting() ? 0 : counted.size(), counted.getLast().at(), counted.stream().map(Short::source).distinct().toList(), practicable(q) == null);
    }

    /** One line for each subject and topic, the most mistakes still to be fixed first. */
    List<TopicMistakes> summary(UUID learner) {
        practice.requireNoExam(learner);
        record Line(String subject, Topic topic) {}
        OffsetDateTime now = AppTime.now();
        return groups(learner).stream().filter(g -> !g.waiting()).collect(Collectors.groupingBy(g -> new Line(g.last().subjectCode(), g.topic()), LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream().map(t -> new TopicMistakes(t.getKey().subject(), t.getKey().topic().id(), t.getKey().topic().name(), t.getValue().size(),
                        (int) t.getValue().stream().filter(g -> g.mastery().status() == Status.MASTERED).count(), (int) t.getValue().stream().filter(g -> g.due(now)).count()))
                .sorted(Comparator.comparingInt((TopicMistakes t) -> t.mastered() - t.total())).toList();
    }

    Detail detail(UUID learner, String key) {
        practice.requireNoExam(learner);
        Group g = group(learner, key);
        List<Full> all = answers.full(learner, List.of(key));
        if (all.isEmpty()) throw notFound(); // closed just now
        Full last = all.getFirst();
        String note = jdbc.sql("SELECT note FROM mistake_notes WHERE learner_id = ? AND text_key = ?").params(learner, key).query(String.class).optional().orElse("");
        List<Written> written = written(learner, all);
        return new Detail(key, last.subjectCode(), g.topic().name(), last.difficulty(), last.type(), g.mastery().status(), g.mastery().streak(), g.mastery().nextReview(), g.selfCheckedAt(), note,
                practicable(last) == null, all.stream().map(a -> said(a, written)).toList(),
                answers.similar(learner).stream().filter(s -> s.textKey().equals(key) && s.at() != null && all.stream().anyMatch(s.of()::of))
                        .map(s -> new SimilarDone(s.id(), s.at(), s.hits(), s.total(), s.outcome())).toList());
    }

    private List<Written> written(UUID learner, List<Full> all) {
        return jdbc.sql("""
                SELECT m.id, m.source, m.source_ref AS ref, m.source_item AS item, m.content, m.with_solution, m.simulated, m.created_at, t.status, t.message
                FROM mistake_analyses m JOIN ai_tasks t ON t.analysis_id = m.id WHERE m.learner_id = :learner AND m.source_ref IN (:refs) ORDER BY t.created_at DESC""")
                .param("learner", learner).param("refs", all.stream().map(Full::ref).toList()).query(Written.class).list();
    }

    /** One that failed is told only while nothing newer is there. */
    private List<Analysed> analyses(Full a, List<Written> written) {
        List<Written> here = written.stream().filter(w -> new Ref(w.source(), w.ref(), w.item()).of(a) && (a.explanationOpen() || !w.withSolution())).toList();
        return here.stream().filter(w -> w.content() != null || w.equals(here.getFirst())).map(w -> w.content() != null
                ? new Analysed(w.id(), "DONE", null, json.readValue(w.content(), Findings.class), w.simulated(), w.createdAt())
                : new Analysed(w.id(), w.status().equals("RUNNING") ? "RUNNING" : "FAILED", w.message(), null, false, w.createdAt())).toList();
    }

    /** For the page of a session of similar questions. Once the answer it is for is closed, nobody is told which it was. */
    SimilarFor similarFor(UUID learner, UUID session) {
        practice.requireNoExam(learner);
        Similar s = answers.similar(learner).stream().filter(x -> x.id().equals(session)).findFirst().orElseThrow(Mistakes::notFound);
        Full a = answers.full(learner, List.of(s.textKey())).stream().filter(s.of()::of).findFirst().orElseThrow(Mistakes::notFound);
        return new SimilarFor(s.textKey(), s.of(), a.title(), s.hits(), s.total(), s.outcome());
    }

    private Said said(Full a, List<Written> written) {
        String order = a.optionOrder() == null ? a.body().ids() : a.optionOrder();
        Spot paper = spot(a);
        return new Said(a.source(), a.ref(), a.item(), a.title(), a.at(), a.outcome(), link(a), a.type(), a.body().format(), a.body().numeric(), a.passage(), a.passageFormat(), a.content(),
                a.type().lettered() ? order.chars().mapToObj(c -> a.body().text((char) c)).toList() : List.of(), AnswerCode.shown(a.type(), a.answer(), order), a.answerText(),
                AnswerCode.shown(a.type(), a.body().correct(), order), a.body().accepted(), a.explanationOpen() && !a.explanation().isBlank() ? a.explanation() : null, !a.explanationOpen(), a.comment(),
                paper, paper == null ? List.of() : exams.pages(a.home()), analyses(a, written));
    }

    private static String link(Full a) {
        return switch (a.source()) {
            case EXAM -> "/learner/exams/" + a.home() + "?luot=" + a.no();
            case HOMEWORK -> "/learner/homework/" + a.home() + "?tab=ket-qua&lan=" + a.no();
            case PRACTICE, MOCK_EXAM, SIMILAR -> "/learner/practice/" + a.home();
        } + "#q" + a.place();
    }

    /** Only in an exam: practice shows no pages. */
    private static Spot spot(Full a) {
        var at = a.source() == Source.EXAM ? a.body().paper() : null;
        return at == null ? null : new Spot(at.page(), at.no(), at.box());
    }

    private static Why practicable(Full a) { return a.type().essay() ? Why.ESSAY : a.body().paper() != null && a.content().isBlank() ? Why.PAPER : null; }

    /** The note stays when the question leaves the notebook, and is there again when it comes back. */
    @Transactional
    void note(UUID learner, String key, String note) {
        group(learner, key);
        jdbc.sql("INSERT INTO mistake_notes (learner_id, text_key, note) VALUES (?, ?, ?) ON CONFLICT (learner_id, text_key) DO UPDATE SET note = excluded.note").params(learner, key, note).update();
    }

    @Transactional
    void selfCheck(UUID learner, String key) {
        if (!group(learner, key).last().type().essay()) throw new ApiException(HttpStatus.CONFLICT, "NOT_AN_ESSAY", "Chỉ câu tự luận mới tự đánh giá. Câu này hãy luyện lại");
        jdbc.sql("INSERT INTO mistake_notes (learner_id, text_key, self_checked_at) VALUES (?, ?, app_now()) ON CONFLICT (learner_id, text_key) DO UPDATE SET self_checked_at = excluded.self_checked_at")
                .params(learner, key).update();
    }

    /** All of one subject, because a session has one. */
    @Transactional
    Started practise(UUID learner, List<String> keys) {
        practice.requireNoExam(learner);
        Map<String, Topic> known = groups(learner).stream().filter(g -> keys.contains(g.key())).collect(Collectors.toMap(Group::key, Group::topic));
        Map<String, Full> last = new LinkedHashMap<>();
        answers.full(learner, List.copyOf(known.keySet())).forEach(a -> last.putIfAbsent(a.textKey(), a));
        List<Skipped> skipped = new ArrayList<>();
        List<Full> may = new ArrayList<>();
        for (String key : keys) {
            Why not = last.containsKey(key) ? practicable(last.get(key)) : Why.CLOSED;
            if (not == null) may.add(last.get(key)); else skipped.add(new Skipped(key, not));
        }
        if (may.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PRACTICE", "Không có câu nào luyện được. Câu tự luận và câu chỉ có trên trang đề phải làm lại ở bài gốc");
        if (may.stream().map(Full::subjectCode).distinct().count() > 1) throw new ApiException(HttpStatus.BAD_REQUEST, "MIXED_SUBJECTS", "Mỗi lần chỉ luyện câu của một môn");
        Full one = may.getFirst();
        Made made = practice.ofMistakes(learner, one.subjectCode(), one.levelCode(), one.grade(), may.stream().map(a -> new Pick(a.textKey(), a.from(), a.fromRef(), a.fromItem(), a.fromQuestion(), known.get(a.textKey()).id(),
                known.get(a.textKey()).name(), a.difficulty(), a.type(), a.content(), a.body(), a.passage(), a.passageFormat(), a.explanation())).toList());
        made.closed().forEach(k -> skipped.add(new Skipped(k, Why.CLOSED)));
        return new Started(made.sessionId(), made.created(), skipped);
    }

    Group group(UUID learner, String key) { return groups(learner).stream().filter(g -> g.key().equals(key)).findFirst().orElseThrow(Mistakes::notFound); }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "MISTAKE_NOT_FOUND", "Câu này không có trong sổ tay của bạn"); }
}
