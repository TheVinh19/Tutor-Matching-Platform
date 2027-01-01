package vn.giasu.assessment.homework;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.homework.HomeworkContent.Grading;

/** One homework of one period, without its text. */
record Homework(UUID id, UUID batchId, UUID planId, UUID courseId, UUID sessionId, UUID tutorId, UUID learnerId, UUID sourceItemId, String title, int version, Grading grading,
                BigDecimal maxPoints, AnswerMode answerMode, int maxSubmissions, DueMode dueMode, UUID dueSessionId, boolean dueWaiting, OffsetDateTime dueAt, OffsetDateTime dueSetAt,
                boolean remind, LatePolicy latePolicy, OffsetDateTime lateUntil, SolutionPolicy solutionPolicy, OffsetDateTime solutionReleasedAt, Status status, OffsetDateTime openAt,
                OffsetDateTime openedAt, OffsetDateTime closedAt, OffsetDateTime cancelledAt, UUID replacesId, OffsetDateTime createdAt) {
    enum DueMode { NONE, FIXED, NEXT_SESSION }
    enum LatePolicy { REFUSE, ACCEPT }
    enum SolutionPolicy { WITH_RESULT, AFTER_DUE, MANUAL }
    enum Status { DRAFT, SCHEDULED, OPEN, CLOSED, ARCHIVED, CANCELLED }
    enum SubmissionState { SUBMITTED, REPLACED, GRADING, REDO, RETURNED }

    /** A request to correct submission `no` that was neither used nor withdrawn. */
    record Redo(UUID id, int no, List<UUID> questionIds, Map<UUID, String> notes, String comment, OffsetDateTime dueAt, OffsetDateTime setAt) {}

    /** What was handed in so far. used: without those that answered a request for corrections. latest empty: nothing. */
    record Tries(int used, int latestNo, SubmissionState latest, OffsetDateTime latestAt, boolean latestLate, OffsetDateTime firstAt, boolean firstLate, Redo redo) {
        static final Tries NONE = new Tries(0, 0, null, null, false, null, false, null);
    }

    boolean running() { return status == Status.OPEN || status == Status.CLOSED; }

    /** The last moment for a normal submission. Null: none is known. */
    OffsetDateTime end() {
        if (dueAt == null || dueWaiting) return null;
        if (latePolicy == LatePolicy.REFUSE) return dueAt;
        return lateUntil == null || !lateUntil.isBefore(dueAt) ? lateUntil : dueAt; // a lesson that moved may take the deadline past it
    }

    boolean isLate(OffsetDateTime at) { return dueAt != null && !dueWaiting && at.isAfter(dueAt); }

    /** What holds whatever the time is. */
    Homework undated() {
        return new Homework(id, batchId, planId, courseId, sessionId, tutorId, learnerId, sourceItemId, title, version, grading, maxPoints, answerMode, maxSubmissions, dueMode, dueSessionId,
                true, dueAt, dueSetAt, remind, latePolicy, lateUntil, solutionPolicy, solutionReleasedAt, status, openAt, openedAt, closedAt, cancelledAt, replacesId, createdAt);
    }
}
