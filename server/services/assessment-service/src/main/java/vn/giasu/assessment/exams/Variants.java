package vn.giasu.assessment.exams;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;

/** The orders (codes) of one exam, made when it is given: questions mixed within their section, options mixed if asked for. */
@Component
public class Variants {
    record Item(UUID id, UUID sectionId, UUID stimulusId, boolean pinned, QuestionType type, QuestionBody body) {}
    record Place(UUID questionId, String optionOrder) {}
    record Variant(String code, List<Place> places) {}
    private record Stored(String code, String places) {}

    public static final int MAX = 4;
    private static final int FIRST_CODE = 101, TRIES = 50;
    private static final RowMapper<Item> ITEM = QuestionBody.rows(Item.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    Variants(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** For an exam that has its questions; the caller is the one that makes the exam. */
    public void create(UUID exam, Layout layout, int count, boolean shuffleOptions) {
        List<Item> items = jdbc.sql("SELECT id, section_id, stimulus_id, pinned, type, body FROM exam_questions WHERE exam_id = ? ORDER BY position").param(exam).query(ITEM).list();
        for (Variant v : make(layout, items, count, shuffleOptions, ThreadLocalRandom.current())) {
            jdbc.sql("INSERT INTO exam_variants (exam_id, code, places) VALUES (?, ?, ?::jsonb)").params(exam, v.code(), JSON.writeValueAsString(v.places())).update();
        }
    }

    /** In order of their codes; empty for an exam without. */
    List<Variant> of(UUID exam) {
        return jdbc.sql("SELECT code, places::text AS places FROM exam_variants WHERE exam_id = ? ORDER BY code").param(exam).query(Stored.class).list().stream()
                .map(v -> new Variant(v.code(), List.of(JSON.readValue(v.places(), Place[].class)))).toList();
    }

    /** The one after the last attempt's; the first is drawn by lot, so two learners with the same draft need not have the same. */
    static Variant next(List<Variant> variants, String last) {
        int at = IntStream.range(0, variants.size()).filter(i -> variants.get(i).code().equals(last)).findFirst().orElse(-1);
        return variants.get(at < 0 ? ThreadLocalRandom.current().nextInt(variants.size()) : (at + 1) % variants.size());
    }

    /** Different orders, as far as the exam allows it. */
    static List<Variant> make(Layout layout, List<Item> questions, int count, boolean shuffleOptions, Random rnd) {
        List<Variant> made = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            List<Item> order = order(layout, questions, rnd);
            for (int i = 0; i < TRIES && same(made, order); i++) order = order(layout, questions, rnd);
            made.add(new Variant(String.valueOf(FIRST_CODE + n), order.stream().map(q -> new Place(q.id(), AnswerCode.order(q.type(), q.body(), shuffleOptions ? rnd : null))).toList()));
        }
        return made;
    }

    private static boolean same(List<Variant> made, List<Item> order) {
        List<UUID> ids = order.stream().map(Item::id).toList();
        return made.stream().anyMatch(v -> v.places().stream().map(Place::questionId).toList().equals(ids));
    }

    private static List<Item> order(Layout layout, List<Item> questions, Random rnd) {
        List<Item> order = new ArrayList<>();
        for (int i = 0; i < layout.sections().size(); i++) {
            int section = i;
            List<Item> own = questions.stream().filter(q -> layout.indexOf(q.sectionId()) == section).toList();
            order.addAll(layout.sections().get(i).shuffle() ? mixed(own, rnd) : own);
        }
        return order;
    }

    /** Questions of one text move together. A group with a pinned question stays where it is, and the others go into the gaps between the pinned ones. */
    private static List<Item> mixed(List<Item> questions, Random rnd) {
        Map<Object, List<Item>> groups = new LinkedHashMap<>();
        for (Item q : questions) groups.computeIfAbsent(q.stimulusId() == null ? q.id() : q.stimulusId(), k -> new ArrayList<>()).add(q);
        List<List<Item>> gaps = new ArrayList<>(List.of(new ArrayList<>())), fixed = new ArrayList<>(), free = new ArrayList<>();
        for (List<Item> g : groups.values()) {
            if (g.stream().anyMatch(Item::pinned)) {
                fixed.add(g);
                gaps.add(new ArrayList<>());
            } else {
                free.add(g);
                gaps.getLast().addAll(g);
            }
        }
        List<List<Item>> filled = null;
        for (int i = 0; i < TRIES && filled == null; i++) {
            Collections.shuffle(free, rnd);
            filled = fill(free, gaps.stream().map(List::size).toList());
        }
        if (filled == null) filled = gaps.stream().map(gap -> within(gap, free, rnd)).toList(); // groups too big to change places
        List<Item> order = new ArrayList<>(filled.getFirst());
        for (int i = 0; i < fixed.size(); i++) {
            order.addAll(fixed.get(i));
            order.addAll(filled.get(i + 1));
        }
        return order;
    }

    /** Each gap filled to the last place, always with the next group that still fits; null if that does not work out. */
    private static List<List<Item>> fill(List<List<Item>> groups, List<Integer> sizes) {
        List<List<Item>> left = new ArrayList<>(groups), filled = new ArrayList<>();
        for (int size : sizes) {
            List<Item> gap = new ArrayList<>();
            while (gap.size() < size) {
                int room = size - gap.size();
                List<Item> next = left.stream().filter(g -> g.size() <= room).findFirst().orElse(null);
                if (next == null) return null;
                left.remove(next);
                gap.addAll(next);
            }
            filled.add(gap);
        }
        return filled;
    }

    private static List<Item> within(List<Item> gap, List<List<Item>> groups, Random rnd) {
        List<List<Item>> own = new ArrayList<>(groups.stream().filter(gap::containsAll).toList());
        Collections.shuffle(own, rnd);
        return own.stream().flatMap(List::stream).toList();
    }
}
