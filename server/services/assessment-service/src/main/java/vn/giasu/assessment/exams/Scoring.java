package vn.giasu.assessment.exams;

import java.math.BigDecimal;

/** An exam is worth 10 points: every essay has its own maximum, the multiple-choice questions share the rest equally. */
public final class Scoring {
    public static final double FULL = 10;

    private Scoring() {}

    static double pointsPerChoice(int choices, double essayMax) {
        return choices == 0 ? 0 : (FULL - essayMax) / choices;
    }

    /** The only rounding in a score: the points of single questions stay exact, so 30 right answers out of 30 give 10. */
    public static double score(double points) { return round(points, 100); }

    /** What learners, tutors and comparisons see: points earned out of the points available, one decimal. */
    public static double percent(double earned, double max) { return max == 0 ? 0 : round(earned / max * 100, 10); }

    /** 7.5 is "7,5", 6.0 is "6". */
    public static String text(double points) { return BigDecimal.valueOf(points).stripTrailingZeros().toPlainString().replace('.', ','); }

    /** Half up. The tiny addition keeps an exact half (5 of 16 is 31.25%) from falling below itself in binary. */
    static double round(double value, int unit) { return Math.round(value * unit + 1e-7) / (double) unit; }
}
