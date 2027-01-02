package vn.giasu.assessment.homework;

import java.time.OffsetDateTime;
import vn.giasu.assessment.homework.Homework.LatePolicy;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;

/** When the solution may be shown: its moment has come and nothing can be handed in any more, so nobody hands in what they read there. */
final class Solutions {
    private Solutions() {}

    static boolean open(Homework h, Tries t, OffsetDateTime now) { return h.running() && reached(h, t, now) && over(h, t, now); }

    /** While the tutor is marking, corrections may still be asked for. */
    static boolean over(Homework h, Tries t, OffsetDateTime now) { return t.latest() != SubmissionState.GRADING && SubmitRight.of(h, t, now) == SubmitRight.NONE; }

    private static boolean reached(Homework h, Tries t, OffsetDateTime now) {
        return switch (h.solutionPolicy()) {
            case MANUAL -> false;
            case WITH_RESULT -> t.latest() == SubmissionState.RETURNED;
            case AFTER_DUE -> h.isLate(now) && (h.latePolicy() == LatePolicy.REFUSE || (h.end() == null ? h.status() == Status.CLOSED : now.isAfter(h.end())));
        };
    }
}
