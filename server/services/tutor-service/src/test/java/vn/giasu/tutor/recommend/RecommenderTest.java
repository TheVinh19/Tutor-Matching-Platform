package vn.giasu.tutor.recommend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.recommend.Recommender.Match;
import vn.giasu.tutor.recommend.Recommender.Need;
import vn.giasu.tutor.recommend.Recommender.Option;
import vn.giasu.tutor.recommend.Recommender.Price;
import vn.giasu.tutor.recommend.Recommender.Slot;
import vn.giasu.tutor.recommend.Recommender.Tutor;

/** Numbers come from docs/superpowers/specs/2026-12-24-tutor-recommendation-design.md. */
class RecommenderTest {
    static final Map<Price, Long> PRICES = Map.of(
            new Price(1, Mode.ONLINE), 200_000L, new Price(1, Mode.OFFLINE), 250_000L,
            new Price(2, Mode.ONLINE), 300_000L, new Price(2, Mode.OFFLINE), 360_000L,
            new Price(3, Mode.ONLINE), 440_000L, new Price(3, Mode.OFFLINE), 500_000L);
    static final Slot MON = new Slot(1, LocalTime.of(18, 0));
    static final Slot WED = new Slot(3, LocalTime.of(18, 0));
    static final Slot THU = new Slot(4, LocalTime.of(19, 0));
    static final LocalDate DAY = LocalDate.of(2026, 12, 24);
    static final Reasons.Names NAMES = new Reasons.Names(Map.of("TOAN", "Toán", "VAN", "Ngữ văn"), "THPT");

    static UUID id(int n) { return new UUID(0, n); }

    static Need need(List<String> subjects, Mode mode, boolean flexible, String area, List<Slot> slots, Long budget) {
        return new Need(subjects, "THPT", mode, flexible, area, slots, budget);
    }

    /** Only the subject and the level given. */
    static Need simple() { return need(List.of("TOAN"), null, false, null, List.of(), null); }

    static Tutor tutor(int n, Mode mode, int rank, Set<String> subjects, Set<String> videos, int taught, int failed, int learners, int renewals, Integer days) {
        return new Tutor(id(n), mode, rank, subjects, videos, Set.of("HN-CG"), taught, failed, learners, renewals, days);
    }

    /** Teaches Toán online with a matching video: only the history differs. */
    static Tutor veteran(int n) { return tutor(n, Mode.ONLINE, 1, Set.of("TOAN"), Set.of("TOAN"), 200, 2, 12, 15, 900); }
    static Tutor fresh(int n) { return tutor(n, Mode.ONLINE, 1, Set.of("TOAN"), Set.of("TOAN"), 0, 0, 0, 0, 10); }

    static List<Match> rank(Need need, List<Tutor> tutors, Map<Option, Set<Slot>> free) {
        return Recommender.rank(need, tutors, PRICES, free, Recommender.WEIGHTS);
    }

    static List<UUID> ids(List<Match> matches) { return matches.stream().map(m -> m.tutor().id()).toList(); }

    @Test
    void reputationTable() {
        assertEquals(0.400, Recommender.reputation(fresh(1)), 0.0005);
        assertEquals(0.693, Recommender.reputation(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 60, 1, 5, 3, 400)), 0.0005);
        assertEquals(0.883, Recommender.reputation(veteran(1)), 0.0005);
        assertEquals(0.685, Recommender.reputation(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 30, 0, 1, 4, 400)), 0.0005);
        assertEquals(0.136, Recommender.reputation(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 20, 5, 4, 0, 400)), 0.0005);
        assertEquals(0, Recommender.reputation(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 0, 100, 1000, 0, 400)), 0.001); // never negative
    }

    @Test
    void workedExampleAndItsReasons() {
        Need need = need(List.of("TOAN"), Mode.ONLINE, false, null, List.of(MON, THU), 300_000L);
        Tutor a = tutor(1, Mode.ONLINE, 2, Set.of("TOAN"), Set.of(), 0, 0, 0, 0, 10);
        Tutor b = tutor(2, Mode.ONLINE, 3, Set.of("TOAN"), Set.of("TOAN"), 200, 2, 12, 15, 900);
        List<Match> ranked = rank(need, List.of(b, a), Map.of(
                new Option(a.id(), Mode.ONLINE), Set.of(MON, THU), new Option(b.id(), Mode.ONLINE), Set.of(MON)));

        assertEquals(List.of(a.id(), b.id()), ids(ranked));
        assertEquals(0.8211, ranked.get(0).score());
        assertEquals(0.6472, ranked.get(1).score());
        assertEquals(List.of("Dạy Toán cấp THPT", "Rảnh đủ 2 buổi bạn chọn", "300.000đ/buổi, trong ngân sách"),
                Reasons.reasons(ranked.get(0), need, Recommender.WEIGHTS, NAMES));
        assertEquals(List.of(), Reasons.notes(ranked.get(0), need, NAMES));
        assertEquals(List.of("Dạy Toán cấp THPT", "Hoàn thành 200/202 buổi", "Có video dạy Toán cấp THPT"),
                Reasons.reasons(ranked.get(1), need, Recommender.WEIGHTS, NAMES));
        assertEquals(List.of("Vượt ngân sách 140.000đ/buổi", "Rảnh 1/2 buổi, cần đổi ca Thứ Năm 19:00"), Reasons.notes(ranked.get(1), need, NAMES));
    }

    @Test
    void criteriaNotAskedForAreLeftOutOfTheScore() {
        assertEquals(0.9530, rank(simple(), List.of(veteran(1)), Map.of()).getFirst().score());
        assertEquals(0.76, rank(simple(), List.of(fresh(1)), Map.of()).getFirst().score());
        assertEquals(1, rank(simple(), List.of(fresh(1)), Map.of()).getFirst().fit());
    }

    @Test
    void feeFallsToZeroAndNeverRemovesATutor() {
        for (var c : Map.of(200_000L, 1.0, 160_000L, 0.5, 133_333L, 0.0, 1L, 0.0).entrySet()) { // price 200 000
            Match m = rank(need(List.of("TOAN"), null, false, null, List.of(), c.getKey()), List.of(fresh(1)), Map.of()).getFirst();
            assertEquals(c.getValue(), m.parts()[Recommender.Criterion.FEE.ordinal()], 0.0001, "budget " + c.getKey());
        }
    }

    /** Every tutor mode, wanted mode, flexible or not, inside or outside the area: which study mode is offered, null when none. */
    @Test
    void optionsByModeAndArea() {
        for (Mode teaches : Mode.values()) for (Mode wants : new Mode[] {null, Mode.ONLINE, Mode.OFFLINE}) for (boolean flexible : new boolean[] {false, true})
            for (String area : new String[] {null, "HN-CG", "HN-DD"}) {
                if (wants == null && flexible) continue; // refused by the API
                boolean online = teaches != Mode.OFFLINE && (wants != Mode.OFFLINE || flexible);
                boolean offline = teaches != Mode.ONLINE && (wants != Mode.ONLINE || flexible) && !"HN-DD".equals(area);
                Mode expected = online && offline ? (wants == Mode.OFFLINE ? Mode.OFFLINE : Mode.ONLINE) : online ? Mode.ONLINE : offline ? Mode.OFFLINE : null;
                List<Match> found = rank(need(List.of("TOAN"), wants, flexible, area, List.of(), null),
                        List.of(tutor(1, teaches, 1, Set.of("TOAN"), Set.of(), 0, 0, 0, 0, 10)), Map.of());
                assertEquals(expected, found.isEmpty() ? null : found.getFirst().mode(), teaches + " for " + wants + " flexible=" + flexible + " area=" + area);
            }
    }

    @Test
    void theOtherModeIsNoted() {
        Need need = need(List.of("TOAN"), Mode.ONLINE, true, null, List.of(), null);
        Match other = rank(need, List.of(tutor(1, Mode.OFFLINE, 1, Set.of("TOAN"), Set.of("TOAN"), 0, 0, 0, 0, 10)), Map.of()).getFirst();
        assertEquals(List.of("Chỉ phù hợp học trực tiếp"), Reasons.notes(other, need, NAMES));
        Match wanted = rank(need, List.of(fresh(1)), Map.of()).getFirst();
        assertEquals(List.of("Dạy Toán cấp THPT", "Có video dạy Toán cấp THPT", "Dạy online như bạn muốn"), Reasons.reasons(wanted, need, Recommender.WEIGHTS, NAMES));
    }

    @Test
    void sessionsInTwoModesAreNeverAddedUp() {
        Need need = need(List.of("TOAN"), null, false, null, List.of(MON, WED), null);
        Tutor flex = tutor(1, Mode.FLEX, 1, Set.of("TOAN"), Set.of(), 0, 0, 0, 0, 10);
        Match m = rank(need, List.of(flex), Map.of(new Option(flex.id(), Mode.ONLINE), Set.of(MON), new Option(flex.id(), Mode.OFFLINE), Set.of(WED))).getFirst();
        assertEquals(List.of(MON), m.free());
        assertEquals(Mode.ONLINE, m.mode());
        assertEquals(List.of("Rảnh 1/2 buổi, cần đổi ca Thứ Tư 18:00"), Reasons.notes(m, need, NAMES));
    }

    @Test
    void atLeastHalfTheSessionsMustBeFree() {
        Tutor t = fresh(1);
        Map<Option, Set<Slot>> monday = Map.of(new Option(t.id(), Mode.ONLINE), Set.of(MON));
        assertEquals(1, rank(need(List.of("TOAN"), null, false, null, List.of(MON, WED), null), List.of(t), monday).size());
        assertEquals(0, rank(need(List.of("TOAN"), null, false, null, List.of(MON, WED, THU), null), List.of(t), monday).size());
        assertEquals(0, rank(need(List.of("TOAN"), null, false, null, List.of(MON), null), List.of(t), Map.of()).size());
    }

    @Test
    void equalScoresAreOrderedByReputationThenId() {
        assertEquals(List.of(id(1), id(2), id(3)), ids(rank(simple(), List.of(fresh(3), fresh(1), fresh(2)), Map.of())));
        // Same score once the weight of reputation is zero: reputation decides.
        double[] w = {0.5, 0.5, 0, 0, 0, 0};
        assertEquals(List.of(id(2), id(1)), ids(Recommender.rank(simple(), List.of(fresh(1), veteran(2)), PRICES, Map.of(), w)));
    }

    @Test
    void subjectsNotTaughtAreNoted() {
        Need need = need(List.of("TOAN", "VAN"), null, false, null, List.of(), null);
        Match m = rank(need, List.of(fresh(1)), Map.of()).getFirst();
        assertEquals(List.of("Dạy Toán cấp THPT"), Reasons.reasons(m, need, Recommender.WEIGHTS, NAMES)); // one of two videos: no video reason
        assertEquals(List.of("Chưa dạy Ngữ văn cấp THPT"), Reasons.notes(m, need, NAMES));
        assertEquals(0.75, m.parts()[Recommender.Criterion.LEVEL.ordinal()]);
    }

    /** Weights in steps of 0.05, at least 0.05 each, sum 1: the grid the weights are tuned on. */
    static List<double[]> grid() {
        List<double[]> grid = new ArrayList<>();
        for (int a = 1; a <= 15; a++) for (int b = 1; a + b <= 16; b++) for (int c = 1; a + b + c <= 17; c++)
            for (int d = 1; a + b + c + d <= 18; d++) for (int e = 1; a + b + c + d + e <= 19; e++)
                grid.add(new double[] {a / 20d, b / 20d, c / 20d, d / 20d, e / 20d, (20 - a - b - c - d - e) / 20d});
        return grid;
    }

    @Test
    void teachingOneMoreRequestedSubjectNeverLowersTheScore() {
        List<double[]> grid = grid();
        assertEquals(11_628, grid.size());
        Need need = need(List.of("TOAN", "VAN"), null, false, null, List.of(), null);
        Tutor one = fresh(1);
        Tutor two = tutor(1, Mode.ONLINE, 1, Set.of("TOAN", "VAN"), Set.of("TOAN"), 0, 0, 0, 0, 10); // no video for the second
        for (double[] w : grid) {
            double before = Recommender.rank(need, List.of(one), PRICES, Map.of(), w).getFirst().score();
            double after = Recommender.rank(need, List.of(two), PRICES, Map.of(), w).getFirst().score();
            assertTrue(after >= before, () -> Arrays.toString(w) + ": " + before + " -> " + after);
        }
    }

    // ---- The place kept for a new tutor ----

    static List<Tutor> sixVeteransAnd(Tutor... more) {
        List<Tutor> all = new ArrayList<>(IntStream.rangeClosed(1, 6).mapToObj(RecommenderTest::veteran).toList());
        all.addAll(List.of(more));
        return all;
    }

    @Test
    void aNewTutorWhoFitsTakesTheFifthPlace() {
        for (double[] w : List.of(Recommender.WEIGHTS, new double[] {0.05, 0.05, 0.05, 0.05, 0.05, 0.75})) {
            List<Match> top = Recommender.top(Recommender.rank(simple(), sixVeteransAnd(fresh(9)), PRICES, Map.of(), w), DAY);
            assertEquals(List.of(id(1), id(2), id(3), id(4), id(9)), ids(top));
            assertEquals(List.of(false, false, false, false, true), top.stream().map(Match::newTutorPick).toList());
            assertEquals("Gia sư mới, phù hợp nhu cầu của bạn", Reasons.reasons(top.getLast(), simple(), w, NAMES).getFirst());
        }
    }

    @Test
    void thePlaceIsNotUsedWithFiveCandidatesOrANewTutorAlreadyThere() {
        List<Tutor> five = new ArrayList<>(sixVeteransAnd().subList(0, 4));
        five.add(fresh(9));
        assertTrue(Recommender.top(rank(simple(), five, Map.of()), DAY).stream().noneMatch(Match::newTutorPick));
        // The only tutor with a video is new, so already first; the other new one gets no extra place.
        Tutor newAndBest = tutor(8, Mode.ONLINE, 1, Set.of("TOAN"), Set.of("TOAN"), 4, 0, 1, 1, 10);
        List<Tutor> weak = new ArrayList<>(IntStream.rangeClosed(1, 6)
                .mapToObj(n -> tutor(n, Mode.ONLINE, 1, Set.of("TOAN"), Set.of(), 20, 5, 4, 0, 900)).toList());
        weak.add(newAndBest);
        List<Match> top = Recommender.top(rank(simple(), weak, Map.of()), DAY);
        assertEquals(id(8), top.getFirst().tutor().id());
        assertTrue(top.stream().noneMatch(Match::newTutorPick));
    }

    @Test
    void aNewTutorTooFarFromTheFifthIsNotPicked() {
        assertTrue(topWithFit(0.85).getLast().newTutorPick()); // exactly 0.15 below
        assertFalse(topWithFit(0.8499).getLast().newTutorPick());
    }

    static List<Match> topWithFit(double fit) {
        List<Match> ranked = new ArrayList<>(rank(simple(), sixVeteransAnd(), Map.of())); // fit 1
        ranked.add(new Match(fresh(9), Mode.ONLINE, null, List.of(), new double[6], 0.5, fit, false));
        return Recommender.top(ranked, DAY);
    }

    @Test
    void whoCountsAsNew() {
        assertTrue(Recommender.isNew(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 4, 0, 1, 0, 90)));
        assertFalse(Recommender.isNew(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 4, 0, 1, 0, 91)));
        assertFalse(Recommender.isNew(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 5, 0, 1, 0, 10)));
        assertFalse(Recommender.isNew(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 0, 1, 0, 0, 10)));
        assertFalse(Recommender.isNew(tutor(1, Mode.ONLINE, 1, Set.of(), Set.of(), 0, 0, 0, 0, null)));
    }

    @Test
    void theFewestSessionsWinAndEqualOnesTakeTurnsByDay() {
        Tutor taughtTwo = tutor(8, Mode.ONLINE, 1, Set.of("TOAN"), Set.of("TOAN"), 2, 0, 1, 1, 10);
        assertEquals(id(9), Recommender.top(rank(simple(), sixVeteransAnd(taughtTwo, fresh(9)), Map.of()), DAY).getLast().tutor().id());

        List<Match> ranked = rank(simple(), sixVeteransAnd(fresh(10), fresh(11), fresh(12)), Map.of());
        Map<UUID, Integer> picks = new HashMap<>();
        for (int d = 0; d < 60; d++) {
            UUID pick = Recommender.top(ranked, DAY.plusDays(d)).getLast().tutor().id();
            assertEquals(pick, Recommender.top(ranked, DAY.plusDays(d)).getLast().tutor().id(), "same day, same tutor");
            picks.merge(pick, 1, Integer::sum);
        }
        assertEquals(Set.of(id(10), id(11), id(12)), picks.keySet());
    }

    @Test
    void fewerCandidatesGiveAShorterList() {
        assertEquals(2, Recommender.top(rank(simple(), List.of(fresh(1), veteran(2)), Map.of()), DAY).size());
        assertEquals(List.of(), Recommender.top(List.of(), DAY));
    }
}
