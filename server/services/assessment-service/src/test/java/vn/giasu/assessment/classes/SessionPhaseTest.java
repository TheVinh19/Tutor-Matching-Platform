package vn.giasu.assessment.classes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SessionPhaseTest {
    @ParameterizedTest
    @CsvSource({"SCHEDULED,AHEAD", "IN_PROGRESS,RUNNING", "COMPLETED_PENDING_CONFIRM,TAUGHT", "CONFIRMED,TAUGHT", "PARTIAL_REFUND,TAUGHT", "CANCEL_REPORTED,PAUSED",
            "MAKEUP_PENDING,PAUSED", "LOCKED,PAUSED", "LEARNER_ABSENT_PENDING,PAUSED", "TUTOR_ABSENT_REPORTED,PAUSED", "DISPUTED,PAUSED", "CANCELLED,STOPPED", "FORFEITED,STOPPED",
            "LEARNER_ABSENT,STOPPED", "FAILED_TUTOR,STOPPED", "RELEASED,STOPPED", "SOMETHING_NEW,PAUSED"})
    void everyStatusOfBooking(String status, SessionPhase phase) { assertEquals(phase, SessionPhase.of(status, false)); }

    @ParameterizedTest
    @CsvSource({"DISPUTED,TAUGHT", "MAKEUP_PENDING,PAUSED"})
    void aDisputedLessonWasTaughtWhenItWasReported(String status, SessionPhase phase) { assertEquals(phase, SessionPhase.of(status, true)); }
}
