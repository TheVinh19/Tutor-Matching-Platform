package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static vn.giasu.assessment.exams.Retakes.Kind.AGAIN;
import static vn.giasu.assessment.exams.Retakes.Kind.CONTINUE;
import static vn.giasu.assessment.exams.Retakes.Kind.FIRST;
import static vn.giasu.assessment.exams.Retakes.Kind.NONE;
import static vn.giasu.assessment.exams.Retakes.Kind.NOT_OPEN;
import static vn.giasu.assessment.exams.Retakes.Kind.WAIT;
import static vn.giasu.assessment.exams.Retakes.Kind.WAIT_GRADING;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.exams.Exams.AttemptSummary;
import vn.giasu.assessment.exams.Releases.Opening;
import vn.giasu.assessment.exams.Retakes.Kind;

/** Who may take an exam once more, which attempt counts, and what opens when. */
class RetakesTest {
    static final OffsetDateTime NOW = OffsetDateTime.parse("2027-01-10T09:00:00+07:00");

    /** An exam of three attempts without a due time that opens all after submission. */
    static ExamRules exam() { return new ExamRules(null, null, null, null, false, 3, "ANY", null, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"); }

    static ExamRules due(ExamRules e, OffsetDateTime at) {
        return new ExamRules(e.openAt(), at, e.cancelledAt(), e.endedAt(), e.answersOpened(), e.maxAttempts(), e.retakeRule(), e.retakeBelow(), e.retakeWaitMinutes(), e.officialRule(), e.scorePolicy(), e.answerPolicy(), e.explanationPolicy());
    }

    static ExamRules below(double x) { return new ExamRules(null, null, null, null, false, 3, "BELOW_SCORE", x, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"); }

    static ExamRules policies(OffsetDateTime due, int max, String score, String answers, String explanations) {
        return new ExamRules(null, due, null, null, false, max, "ANY", null, 0, "BEST", score, answers, explanations);
    }

    static AttemptSummary attempt(int no, OffsetDateTime submitted, Double score) {
        return new AttemptSummary(new UUID(0, no), no, null, NOW.minusHours(5), NOW.plusHours(1), submitted, false, null, 4, submitted == null ? null : "LEARNER", score, submitted != null && score == null, false, null, null);
    }

    static AttemptSummary scored(int no, double score) { return attempt(no, NOW.minusHours(4 - no), score); }

    static Kind of(ExamRules e, AttemptSummary... attempts) { return Retakes.of(e, List.of(attempts), NOW).kind(); }

    @Test
    void theFirstRuleThatFitsDecides() {
        assertEquals(FIRST, of(exam()));
        assertEquals(CONTINUE, of(due(exam(), NOW.minusSeconds(30)), attempt(1, null, null)), "also in the minute after the due time");
        assertEquals(NONE, of(due(exam(), NOW)));
        assertEquals(NONE, of(due(exam(), NOW), scored(1, 4)));
        assertEquals(NONE, of(new ExamRules(null, null, NOW, null, false, 3, "ANY", null, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT")), "taken back");
        assertEquals(NONE, of(new ExamRules(null, null, null, NOW, false, 3, "ANY", null, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), scored(1, 4)), "ended");
        assertEquals(NONE, of(new ExamRules(null, null, null, null, true, 3, "ANY", null, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), scored(1, 4)), "the answers were open once");
        assertEquals(NOT_OPEN, of(new ExamRules(NOW.plusHours(1), null, null, null, false, 3, "ANY", null, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT")));
        assertEquals(AGAIN, of(exam(), scored(1, 10), scored(2, 10)));
        assertEquals(NONE, of(exam(), scored(1, 1), scored(2, 1), scored(3, 1)));
    }

    @Test
    void belowAScoreItIsTheOfficialOneThatCounts() {
        assertEquals(AGAIN, of(below(5), scored(1, 4.99)));
        assertEquals(NONE, of(below(5), scored(1, 5)), "exactly as much as asked for is enough");
        assertEquals(NONE, of(below(5), scored(1, 6), scored(2, 2)), "the better one counts");
        assertEquals(WAIT_GRADING, of(below(5), scored(1, 6), attempt(2, NOW.minusHours(1), null)));
        // corrected from 6 to 4: once more, unless the answers were open already
        assertEquals(AGAIN, of(below(5), scored(1, 4)));
        assertEquals(NONE, of(new ExamRules(null, null, null, null, true, 3, "BELOW_SCORE", 5.0, 0, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), scored(1, 4)));
    }

    @Test
    void theWaitStartsWhenTheLastAttemptWasHandedIn() {
        ExamRules e = new ExamRules(null, null, null, null, false, 3, "ANY", null, 60, "BEST", "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT");
        Retakes.Right right = Retakes.of(e, List.of(attempt(1, NOW.minusMinutes(59), 3.0)), NOW);
        assertEquals(WAIT, right.kind());
        assertEquals(NOW.plusMinutes(1), right.at());
        assertEquals(2, right.left());
        assertEquals(AGAIN, of(e, attempt(1, NOW.minusMinutes(60), 3.0)));
    }

    @Test
    void oneAttemptIsTheOfficialOne() {
        List<AttemptSummary> attempts = List.of(scored(1, 7), scored(2, 9), scored(3, 9), attempt(4, NOW, null));
        assertEquals(2, Retakes.official("BEST", attempts).orElseThrow().no(), "the earlier of two equal ones");
        assertEquals(3, Retakes.official("LATEST", attempts).orElseThrow().no(), "one that waits for the tutor does not count yet");
        assertEquals(1, Retakes.official("FIRST", attempts).orElseThrow().no());
        assertTrue(Retakes.official("FIRST", List.of(attempt(1, NOW, null), scored(2, 9))).isEmpty(), "the first stays the first");
        assertTrue(Retakes.official("BEST", List.of()).isEmpty());
    }

    static Opening opening(ExamRules e, AttemptSummary... attempts) { return Releases.opening(e, List.of(attempts), NOW); }

    @Test
    void everyPolicyOpensAtItsTime() {
        OffsetDateTime later = NOW.plusDays(1), justOver = NOW.minusSeconds(59), over = NOW.minusSeconds(60);
        AttemptSummary graded = scored(1, 4), waiting = attempt(1, NOW.minusHours(1), null), open = attempt(2, null, null);
        // nothing before the first attempt is handed in
        assertEquals(new Opening(false, false, false), opening(policies(over, 1, "AFTER_DUE", "AFTER_DUE", "AFTER_DUE")));
        assertEquals(new Opening(true, true, true), opening(policies(later, 1, "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), graded));
        assertEquals(new Opening(true, false, false), opening(policies(later, 2, "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), graded), "may be taken again");
        assertEquals(new Opening(true, false, false), opening(policies(later, 2, "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), graded, open));
        assertEquals(new Opening(true, true, true), opening(policies(over, 2, "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), graded));
        assertEquals(new Opening(false, false, false), opening(policies(later, 1, "AFTER_DUE", "AFTER_DUE", "AFTER_DUE"), graded));
        assertEquals(new Opening(false, false, false), opening(policies(justOver, 1, "AFTER_DUE", "AFTER_DUE", "AFTER_DUE"), graded), "the last answers may still be on their way");
        assertEquals(new Opening(true, true, true), opening(policies(over, 1, "AFTER_DUE", "AFTER_DUE", "AFTER_DUE"), graded));
        assertEquals(new Opening(true, false, false), opening(policies(over, 2, "AFTER_DUE", "AFTER_DUE", "AFTER_DUE"), graded, open), "still being taken");
        assertEquals(new Opening(false, false, false), opening(policies(over, 1, "WHEN_RELEASED", "WHEN_RELEASED", "WHEN_RELEASED"), graded));
        // each on its own, but no explanation before the answers
        assertEquals(new Opening(false, true, false), opening(policies(over, 1, "WHEN_RELEASED", "AFTER_SUBMIT", "WHEN_RELEASED"), graded));
        assertEquals(new Opening(true, false, false), opening(policies(over, 1, "AFTER_SUBMIT", "WHEN_RELEASED", "AFTER_SUBMIT"), graded));
        assertEquals(new Opening(true, true, false), opening(policies(later, 1, "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_DUE"), graded));
        // the answers may open while an essay waits; its score has to come first, so only the time for it has come
        assertTrue(opening(policies(later, 1, "AFTER_SUBMIT", "AFTER_SUBMIT", "AFTER_SUBMIT"), waiting).answers());
        assertFalse(opening(policies(later, 1, "WHEN_RELEASED", "AFTER_SUBMIT", "AFTER_SUBMIT"), waiting).score());
    }
}
