package vn.giasu.assessment.homework;

import java.time.OffsetDateTime;
import vn.giasu.assessment.homework.Homework.LatePolicy;
import vn.giasu.assessment.homework.Homework.Redo;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.SubmissionState;
import vn.giasu.assessment.homework.Homework.Tries;

/** Whether the learner can hand something in at this moment. */
enum SubmitRight {
    NONE, NORMAL, REDO;

    static SubmitRight of(Homework h, Tries t, OffsetDateTime now) {
        if (!h.running() || h.solutionReleasedAt() != null) return NONE;
        Redo r = t.redo();
        // Also when it is closed, without tries left or past its deadline: the tutor asked for it.
        if (r != null) return r.dueAt() == null || !now.isAfter(r.dueAt()) || h.latePolicy() == LatePolicy.ACCEPT ? REDO : NONE;
        if (t.latest() == SubmissionState.GRADING) return NONE;
        OffsetDateTime end = h.end();
        return h.status() == Status.OPEN && t.used() < h.maxSubmissions() && (end == null || !now.isAfter(end)) ? NORMAL : NONE;
    }
}
