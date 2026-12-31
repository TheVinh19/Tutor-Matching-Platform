package vn.giasu.tutor.recommend;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import vn.giasu.tutor.profiles.ProfileStore.Mode;

/**
 * Weighted match between what a learner asks for and the tutors that passed the profile filter. No I/O, so the evaluation runs the same
 * code as the API. Formulas and constants: docs/superpowers/specs/2026-12-24-tutor-recommendation-design.md.
 */
final class Recommender {
    private Recommender() {}

    enum Criterion { SUBJECT, LEVEL, FEE, SCHEDULE, MODE, REPUTATION }

    /** By {@link Criterion}. */
    static final double[] WEIGHTS = {0.20, 0.10, 0.20, 0.25, 0.05, 0.20};
    static final int SIZE = 5;
    static final int NEW_DAYS = 90;
    static final int NEW_SESSIONS = 5;
    /** How far below the fifth tutor's fit a new tutor may be, in units of 0.0001. */
    private static final long NEW_FIT_GAP = 1500;

    /** One weekly session of 120 minutes. */
    record Slot(int day, LocalTime from) {}
    /** mode and budget are null and slots empty when not given; subjects hold no duplicate. */
    record Need(List<String> subjects, String level, Mode mode, boolean modeFlexible, List<Slot> slots, Long budget) {}
    /** subjects: those asked for and approved at that level; videoSubjects: those of them with a public video at that level.
     * inReach: comes to the place of the learner; true when no place was named. */
    record Tutor(UUID id, Mode teachingMode, int rank, Set<String> subjects, Set<String> videoSubjects, boolean inReach,
                 int taught, int failed, int learners, int renewals, Integer daysSinceApproval) {}
    record Option(UUID tutorId, Mode mode) {}
    record Price(int rank, Mode mode) {}
    /** A tutor with the study mode that suits the need best. parts by Criterion, NaN when not asked for; fit is the score without reputation. */
    record Match(Tutor tutor, Mode mode, Long price, List<Slot> free, double[] parts, double score, double fit, boolean newTutorPick) {}

    /** Every tutor with a possible study mode, best first. free: which wanted sessions each tutor can teach in each mode. */
    static List<Match> rank(Need need, Collection<Tutor> tutors, Map<Price, Long> prices, Map<Option, Set<Slot>> free, double[] weights) {
        Comparator<Match> bestMode = Comparator.comparingDouble(Match::score).reversed()
                .thenComparing(m -> m.mode() != need.mode()).thenComparing(m -> m.mode() != Mode.ONLINE);
        return tutors.stream()
                .map(t -> Stream.of(Mode.ONLINE, Mode.OFFLINE).map(mode -> match(need, t, mode, prices, free, weights))
                        .filter(Objects::nonNull).min(bestMode).orElse(null))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingDouble(Match::score).reversed()
                        .thenComparing(Comparator.comparingDouble((Match m) -> reputation(m.tutor())).reversed())
                        .thenComparing(m -> m.tutor().id().toString()))
                .toList();
    }

    /** The first five; when none of them is new, the fifth place goes to a new tutor who fits almost as well. day only rotates equal ones. */
    static List<Match> top(List<Match> ranked, LocalDate day) {
        if (ranked.size() <= SIZE) return ranked;
        List<Match> top = new ArrayList<>(ranked.subList(0, SIZE));
        if (top.stream().anyMatch(m -> isNew(m.tutor()))) return top;
        double fifth = top.getLast().fit();
        ranked.stream().skip(SIZE)
                .filter(m -> isNew(m.tutor()) && Math.round((fifth - m.fit()) * 10_000) <= NEW_FIT_GAP)
                .min(Comparator.comparingInt((Match m) -> m.tutor().taught()).thenComparing(m -> sha256(day + "|" + m.tutor().id())))
                .ifPresent(m -> top.set(SIZE - 1, new Match(m.tutor(), m.mode(), m.price(), m.free(), m.parts(), m.score(), m.fit(), true)));
        return top;
    }

    /** Completed sessions and renewals, pulled towards an assumed average while there is little data. */
    static double reputation(Tutor t) {
        double completed = (t.taught() + 9.0) / (t.taught() + t.failed() + 10);
        double renewed = (Math.min(t.renewals(), t.learners()) + 1.0) / (t.learners() + 4);
        return 0.6 * Math.clamp((completed - 0.8) / 0.2, 0, 1) + 0.4 * renewed;
    }

    static boolean isNew(Tutor t) {
        return t.daysSinceApproval() != null && t.daysSinceApproval() <= NEW_DAYS && t.taught() < NEW_SESSIONS && t.failed() == 0;
    }

    /** Null when the tutor cannot teach this need in this mode. */
    private static Match match(Need need, Tutor t, Mode mode, Map<Price, Long> prices, Map<Option, Set<Slot>> free, double[] weights) {
        if (t.teachingMode() != Mode.FLEX && t.teachingMode() != mode) return null;
        if (need.mode() != null && need.mode() != mode && !need.modeFlexible()) return null;
        if (mode == Mode.OFFLINE && !t.inReach()) return null;
        Set<Slot> open = free.getOrDefault(new Option(t.id(), mode), Set.of());
        List<Slot> possible = need.slots().stream().filter(open::contains).toList();
        if (possible.size() * 2 < need.slots().size()) return null;

        Long price = need.budget() == null ? null : prices.get(new Price(t.rank(), mode));
        double wanted = need.subjects().size();
        double[] parts = {
                t.subjects().size() / wanted,
                0.5 + 0.5 * t.videoSubjects().size() / wanted,
                price == null ? Double.NaN : Math.clamp(1 - (price - need.budget()) / (0.5 * need.budget()), 0, 1),
                need.slots().isEmpty() ? Double.NaN : (double) possible.size() / need.slots().size(),
                need.mode() == null || !need.modeFlexible() ? Double.NaN : mode == need.mode() ? 1 : 0,
                reputation(t)};
        return new Match(t, mode, price, possible, parts, average(parts, weights, parts.length),
                average(parts, weights, Criterion.REPUTATION.ordinal()), false);
    }

    /** Weighted average of the first count parts that apply, to 4 decimals. */
    private static double average(double[] parts, double[] weights, int count) {
        double sum = 0;
        double total = 0;
        for (int i = 0; i < count; i++) {
            if (Double.isNaN(parts[i])) continue;
            sum += weights[i] * parts[i];
            total += weights[i];
        }
        return Math.round(sum / total * 10_000) / 10_000.0;
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JDK has SHA-256
        }
    }
}
