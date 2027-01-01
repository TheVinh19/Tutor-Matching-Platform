package vn.giasu.assessment.homework;

import java.time.Duration;
import java.time.OffsetDateTime;
import vn.giasu.assessment.classes.SessionPhase;

/** The deadline of homework that is due at one lesson, whenever that lesson changes. */
final class DueDates {
    private static final Duration NOTICE = Duration.ofHours(24);

    /** fixed: the lesson is gone, the deadline stands on its own from now on. */
    record Due(OffsetDateTime at, boolean waiting, boolean fixed) {}

    private DueDates() {}

    /** now, waiting: the deadline so far. Started or taught changes nothing: it is the time of the lesson that counts. */
    static Due next(OffsetDateTime current, boolean waiting, OffsetDateTime lessonStart, SessionPhase phase, OffsetDateTime now) {
        OffsetDateTime soonest = now.plus(NOTICE);
        return switch (phase) {
            case PAUSED -> new Due(current, true, false);
            case STOPPED -> new Due(later(current, soonest), false, true);
            case AHEAD, RUNNING, TAUGHT -> new Due(waiting || !lessonStart.isBefore(current) ? lessonStart : earlier(current, later(lessonStart, soonest)), false, false);
        };
    }

    private static OffsetDateTime later(OffsetDateTime a, OffsetDateTime b) { return a.isAfter(b) ? a : b; }

    private static OffsetDateTime earlier(OffsetDateTime a, OffsetDateTime b) { return a.isBefore(b) ? a : b; }
}
