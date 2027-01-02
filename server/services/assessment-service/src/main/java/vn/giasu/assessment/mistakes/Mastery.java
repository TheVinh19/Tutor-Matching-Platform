package vn.giasu.assessment.mistakes;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import vn.giasu.assessment.exams.ItemResult.Outcome;

/** How well a question sits after every answer to it. nextReview: when to do it again, empty when there is no need. */
record Mastery(Status status, int streak, OffsetDateTime nextReview) {
    /** WAITING: no answer to it is marked yet. */
    enum Status { UNFIXED, PRACTISING, MASTERED, WAITING }
    record Answered(OffsetDateTime at, Outcome outcome) {}

    static final Mastery WAITING = new Mastery(Status.WAITING, 0, null);
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int RIGHT_IN_A_ROW = 3, ON_DAYS = 2;
    /** Days until the next review after no, one, two... right answers in a row. */
    private static final int[] DAYS = {1, 3, 7, 14, 30};

    /** inOrder: as they were given, not as they were marked. lastSelfCheck: the learner says the essay went well this time; that only moves the review. */
    static Mastery of(List<Answered> inOrder, OffsetDateTime lastSelfCheck) {
        int streak = 0;
        Set<LocalDate> days = new HashSet<>();
        OffsetDateTime last = null;
        for (Answered a : inOrder) {
            if (a.outcome() == Outcome.WAITING) continue;
            last = a.at();
            if (a.outcome() == Outcome.RIGHT) {
                streak++;
                days.add(a.at().atZoneSameInstant(ZONE).toLocalDate());
            } else {
                streak = 0;
                days.clear();
            }
        }
        if (last == null) return WAITING;
        if (lastSelfCheck != null && lastSelfCheck.isAfter(last)) last = lastSelfCheck;
        Status status = streak == 0 ? Status.UNFIXED : streak >= RIGHT_IN_A_ROW && days.size() >= ON_DAYS ? Status.MASTERED : Status.PRACTISING;
        return new Mastery(status, streak, streak < DAYS.length ? last.plusDays(DAYS[streak]) : null);
    }
}
