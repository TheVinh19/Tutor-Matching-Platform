package vn.giasu.care.tickets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

/** 2026-12-26 is a Saturday. */
class SupportHoursTest {
    private static OffsetDateTime at(String vn) { return OffsetDateTime.parse(vn + ":00+07:00"); }

    private static void answeredBy(String sent, String due) { assertTrue(at(due).isEqual(SupportHours.deadline(at(sent))), () -> sent + " gave " + SupportHours.deadline(at(sent))); }

    @Test
    void oneWorkingDayToAnswer() {
        answeredBy("2026-12-28T10:00", "2026-12-29T10:00");
        answeredBy("2026-12-28T08:00", "2026-12-28T17:00");
        answeredBy("2026-12-28T16:50", "2026-12-29T16:50");
        answeredBy("2026-12-28T03:00", "2026-12-28T17:00");
        answeredBy("2026-12-28T17:00", "2026-12-29T17:00");
        answeredBy("2026-12-26T16:00", "2026-12-28T16:00"); // over Sunday
        answeredBy("2026-12-26T20:00", "2026-12-28T17:00");
        answeredBy("2026-12-27T12:00", "2026-12-28T17:00");
    }

    @Test
    void openingTimes() {
        assertTrue(SupportHours.isOpen(at("2026-12-26T08:00")));
        assertFalse(SupportHours.isOpen(at("2026-12-26T17:00")));
        assertFalse(SupportHours.isOpen(at("2026-12-27T10:00")));
        assertTrue(at("2026-12-28T08:00").isEqual(SupportHours.nextOpen(at("2026-12-26T17:00"))));
    }

    @Test
    void supportHoursBetweenTwoMoments() {
        assertEquals(Duration.ofHours(2), SupportHours.between(at("2026-12-26T16:00"), at("2026-12-28T09:00")));
        assertEquals(Duration.ZERO, SupportHours.between(at("2026-12-26T18:00"), at("2026-12-27T20:00")));
        assertEquals(Duration.ofMinutes(5), SupportHours.between(at("2026-12-28T10:00"), at("2026-12-28T10:05")));
    }
}
