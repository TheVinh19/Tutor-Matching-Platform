package vn.giasu.assessment.materials;

import java.time.OffsetDateTime;
import vn.giasu.assessment.classes.SessionPhase;

/** When something given to a class is released. */
final class Release {
    enum Mode {
        PRIVATE, NOW, AT, BEFORE_SESSION, ON_START, AFTER_SESSION;

        boolean needsSession() { return ordinal() >= BEFORE_SESSION.ordinal(); }
    }
    enum Step { NOW, AT, WAIT, STOP }
    record Decision(Step step, OffsetDateTime at) {}

    private static final Decision NOW = new Decision(Step.NOW, null);
    private static final Decision WAIT = new Decision(Step.WAIT, null);
    private static final Decision STOP = new Decision(Step.STOP, null);

    private Release() {}

    /** phase and startAt are null for what belongs to no lesson. Start and end are what really happened, not the planned hours. */
    static Decision dueAt(Mode mode, OffsetDateTime at, int offsetMinutes, SessionPhase phase, OffsetDateTime startAt) {
        if (mode == Mode.PRIVATE) return WAIT;
        if (phase == SessionPhase.STOPPED) return STOP;
        if (mode == Mode.NOW) return NOW;
        if (phase == SessionPhase.PAUSED) return WAIT;
        if (mode == Mode.AT) return new Decision(Step.AT, at);
        return switch (phase) {
            case AHEAD -> mode == Mode.BEFORE_SESSION ? new Decision(Step.AT, startAt.minusMinutes(offsetMinutes)) : WAIT;
            case RUNNING -> mode == Mode.AFTER_SESSION ? WAIT : NOW;
            default -> NOW;
        };
    }
}
