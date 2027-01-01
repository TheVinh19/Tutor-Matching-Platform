package vn.giasu.assessment.homework;

import java.time.OffsetDateTime;
import vn.giasu.assessment.homework.Homework.Status;
import vn.giasu.assessment.homework.Homework.Tries;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;

/** How far the learner is. Never stored. GRADED: returned, and can still be handed in again. */
enum Progress {
    NOT_STARTED, IN_PROGRESS, SUBMITTED, GRADING, REDO, GRADED, DONE, CANCELLED;

    static Progress of(Homework h, Tries t, boolean draft, OffsetDateTime now) {
        if (h.status() == Status.CANCELLED) return CANCELLED;
        if (t.latest() == null) return draft ? IN_PROGRESS : NOT_STARTED;
        return switch (t.latest()) {
            case SUBMITTED, REPLACED -> SUBMITTED;
            case GRADING -> GRADING;
            case REDO -> REDO;
            case RETURNED -> h.answerMode() == AnswerMode.CONFIRM || SubmitRight.of(h, t, now) == SubmitRight.NONE ? DONE : GRADED;
        };
    }
}
