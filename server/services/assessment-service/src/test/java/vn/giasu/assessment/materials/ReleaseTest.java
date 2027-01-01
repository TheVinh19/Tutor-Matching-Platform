package vn.giasu.assessment.materials;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.giasu.assessment.classes.SessionPhase;
import vn.giasu.assessment.materials.Release.Decision;
import vn.giasu.assessment.materials.Release.Mode;
import vn.giasu.assessment.materials.Release.Step;

class ReleaseTest {
    private static final OffsetDateTime AT = OffsetDateTime.parse("2027-01-05T10:00:00+07:00");
    private static final OffsetDateTime START = OffsetDateTime.parse("2027-01-06T18:00:00+07:00");

    @ParameterizedTest
    @CsvSource({
            "PRIVATE,       WAIT, WAIT, WAIT, WAIT, WAIT",
            "NOW,           NOW,  NOW,  NOW,  NOW,  STOP",
            "AT,            AT,   AT,   AT,   WAIT, STOP",
            "BEFORE_SESSION,AT,   NOW,  NOW,  WAIT, STOP",
            "ON_START,      WAIT, NOW,  NOW,  WAIT, STOP",
            "AFTER_SESSION, WAIT, WAIT, NOW,  WAIT, STOP"})
    void everyModeInEveryPhase(Mode mode, Step ahead, Step running, Step taught, Step paused, Step stopped) {
        Step[] expected = {ahead, running, taught, paused, stopped};
        for (SessionPhase phase : SessionPhase.values()) {
            Decision d = Release.dueAt(mode, AT, 90, phase, START);
            assertEquals(expected[phase.ordinal()], d.step(), mode + " " + phase);
            if (d.step() == Step.AT) assertEquals(mode == Mode.AT ? AT : START.minusMinutes(90), d.at());
        }
    }

    @ParameterizedTest
    @CsvSource({"PRIVATE,WAIT", "NOW,NOW", "AT,AT"})
    void withoutALesson(Mode mode, Step step) { assertEquals(step, Release.dueAt(mode, AT, 0, null, null).step()); }
}
