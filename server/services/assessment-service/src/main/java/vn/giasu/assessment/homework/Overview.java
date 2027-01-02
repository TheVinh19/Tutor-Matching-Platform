package vn.giasu.assessment.homework;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.Tries;

/**
 * Counts over homework that was given. Each counts once, however often it was handed in; cancelled ones do not, so neither does one that was replaced.
 * waiting: nothing handed in yet and not late. overdue: past its deadline, also one for corrections, and nothing came.
 */
record Overview(int assigned, int waiting, int overdue, int toGrade, int redo, Share completion, Share onTime, Average average) {
    /** of 0: there is nothing to say yet, which is not 0%. */
    record Share(int done, int of) {}
    /** score: out of 10, null without any. */
    record Average(BigDecimal score, int of) {}
    /** score: the official one. */
    record Row(Homework homework, Tries tries, boolean begun, BigDecimal score) {}

    static Overview of(List<Row> all, OffsetDateTime now) {
        int assigned = 0, waiting = 0, overdue = 0, toGrade = 0, redo = 0, done = 0, dated = 0, inTime = 0, scored = 0;
        BigDecimal sum = BigDecimal.ZERO;
        for (Row r : all) {
            Homework h = r.homework();
            Tries t = r.tries();
            if (h.status() != Status.OPEN && h.status() != Status.CLOSED && h.status() != Status.ARCHIVED) continue;
            assigned++;
            switch (Progress.of(h, t, r.begun(), now)) {
                case NOT_STARTED, IN_PROGRESS -> {
                    if (h.running() && h.isLate(now)) overdue++;
                    else if (h.status() == Status.OPEN) waiting++;
                }
                case SUBMITTED, GRADING -> toGrade++;
                case REDO -> {
                    redo++;
                    if (h.running() && t.redo() != null && t.redo().dueAt() != null && now.isAfter(t.redo().dueAt())) overdue++;
                }
                case GRADED, DONE -> done++;
                case CANCELLED -> {}
            }
            if (h.dueAt() != null && !h.dueWaiting() && (t.firstAt() != null || h.isLate(now))) {
                dated++;
                if (t.firstAt() != null && !t.firstLate()) inTime++;
            }
            if (r.score() != null && h.maxPoints() != null) {
                scored++;
                sum = sum.add(r.score().multiply(BigDecimal.TEN).divide(h.maxPoints(), 6, RoundingMode.HALF_UP));
            }
        }
        return new Overview(assigned, waiting, overdue, toGrade, redo, new Share(done, assigned), new Share(inTime, dated),
                new Average(scored == 0 ? null : sum.divide(BigDecimal.valueOf(scored), 1, RoundingMode.HALF_UP), scored));
    }
}
