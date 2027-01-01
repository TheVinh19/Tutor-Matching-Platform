package vn.giasu.assessment.retention;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class RetentionTest {
    private static boolean over(String closed, String now) { return OffsetDateTime.parse(closed).isBefore(Retention.end(OffsetDateTime.parse(now))); }

    @Test
    void aYearIsTwelveCalendarMonthsInVietnam() {
        assertFalse(over("2026-03-10T10:00:00+07:00", "2027-03-10T10:00:00+07:00"));
        assertTrue(over("2026-03-10T10:00:00+07:00", "2027-03-10T10:00:01+07:00"));
        // There is no 29 February a year later: the files stay the last day of the month too.
        assertFalse(over("2028-02-29T10:00:00+07:00", "2029-02-28T23:59:59+07:00"));
        assertTrue(over("2028-02-29T10:00:00+07:00", "2029-03-01T10:00:01+07:00"));
    }
}
