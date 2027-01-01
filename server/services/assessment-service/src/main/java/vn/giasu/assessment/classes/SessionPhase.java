package vn.giasu.assessment.classes;

/**
 * Where a lesson stands, as far as its materials and homework care. PAUSED: nobody knows yet whether and when it happens; a makeup keeps the
 * lesson's id, so it goes back to AHEAD. STOPPED: it will not happen.
 */
public enum SessionPhase {
    AHEAD, RUNNING, TAUGHT, PAUSED, STOPPED;

    public static SessionPhase of(String status, boolean taught) {
        return switch (status) {
            case "SCHEDULED" -> AHEAD;
            case "IN_PROGRESS" -> RUNNING;
            case "COMPLETED_PENDING_CONFIRM", "CONFIRMED", "PARTIAL_REFUND" -> TAUGHT;
            case "CANCELLED", "FORFEITED", "LEARNER_ABSENT", "FAILED_TUTOR", "RELEASED" -> STOPPED;
            case "DISPUTED" -> taught ? TAUGHT : PAUSED;
            default -> PAUSED;
        };
    }
}
