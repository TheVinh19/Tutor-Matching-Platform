package vn.giasu.assessment.exams;

import vn.giasu.assessment.exams.Exams.Row;

/** What one question of an attempt brought, from whoever marked it. Everything that shows or counts points asks here. earned: empty while it waits for the tutor. */
public record ItemResult(Double earned, double max, Outcome outcome) {
    public enum Outcome { RIGHT, PARTIAL, WRONG, BLANK, WAITING }

    static ItemResult of(Row r, double max) { return of(r.answered(), r.credit(), r.essayPoints(), r.overridePoints(), max); }

    /**
     * credit: the share the question got by itself, empty for an essay. essay, override: points the tutor typed, with two decimals at most. Typing the
     * maximum as it is shown gives all of it: 0,33 of a third of a point.
     */
    public static ItemResult of(boolean answered, Double credit, Double essay, Double override, double max) {
        Double typed = override != null ? override : essay;
        if (typed == null && credit == null) return new ItemResult(null, max, Outcome.WAITING);
        double earned = typed == null ? credit * max : typed > 0 && typed >= limit(max) ? max : typed;
        return new ItemResult(earned, max, earned > 0 && earned >= max ? Outcome.RIGHT : earned > 0 ? Outcome.PARTIAL : answered ? Outcome.WRONG : Outcome.BLANK);
    }

    /** The most a tutor can type for a question worth max. */
    static double limit(double max) { return Scoring.score(max); }

    /** A learner learns nothing about an essay before the whole attempt has its score, not even that it was marked. */
    static ItemResult shown(ItemResult r, boolean essay, boolean scored, boolean learner) {
        return learner && essay && !scored ? new ItemResult(null, r.max(), Outcome.WAITING) : r;
    }
}
