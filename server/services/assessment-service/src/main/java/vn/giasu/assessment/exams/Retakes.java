package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import vn.giasu.assessment.exams.Exams.AttemptSummary;

/** Whether the learner may work on an exam (again), and which attempt counts. */
final class Retakes {
    /** WAIT: until the time in {@link Right}. WAIT_GRADING: the score decides, and an essay is not graded yet. */
    enum Kind { NOT_OPEN, FIRST, CONTINUE, AGAIN, WAIT, WAIT_GRADING, NONE }
    /** left: attempts not started yet; they may still be out of reach. */
    record Right(Kind kind, OffsetDateTime at, int left) {}

    private Retakes() {}

    /** The first rule that fits decides. attempts: in order. */
    static Right of(ExamRules e, List<AttemptSummary> attempts, OffsetDateTime now) {
        int left = Math.max(0, e.maxAttempts() - attempts.size());
        if (attempts.stream().anyMatch(a -> !a.submitted())) return new Right(Kind.CONTINUE, null, left);
        if (e.cancelledAt() != null || e.endedAt() != null || e.answersOpened() || e.dueAt() != null && !now.isBefore(e.dueAt())) return new Right(Kind.NONE, null, left);
        if (e.openAt() != null && now.isBefore(e.openAt())) return new Right(Kind.NOT_OPEN, e.openAt(), left);
        if (attempts.isEmpty()) return new Right(Kind.FIRST, null, left);
        if (left == 0) return new Right(Kind.NONE, null, left);
        if (e.retakeRule().equals("BELOW_SCORE")) {
            if (attempts.stream().anyMatch(a -> !a.graded())) return new Right(Kind.WAIT_GRADING, null, left);
            if (official(e.officialRule(), attempts).orElseThrow().score() >= e.retakeBelow()) return new Right(Kind.NONE, null, left);
        }
        OffsetDateTime free = attempts.getLast().submittedAt().plusMinutes(e.retakeWaitMinutes());
        return now.isBefore(free) ? new Right(Kind.WAIT, free, left) : new Right(Kind.AGAIN, null, left);
    }

    /** Only an attempt with a score counts; the first one stays the first, also while its essay waits. */
    static Optional<AttemptSummary> official(String rule, List<AttemptSummary> attempts) {
        if (rule.equals("FIRST")) return attempts.stream().limit(1).filter(AttemptSummary::graded).findFirst();
        Comparator<AttemptSummary> no = Comparator.comparingInt(AttemptSummary::no);
        return attempts.stream().filter(AttemptSummary::graded).max(rule.equals("LATEST") ? no : Comparator.comparing(AttemptSummary::score).thenComparing(no.reversed()));
    }
}
