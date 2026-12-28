package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class ScheduleTest {
    @Test
    void textIsVietnamTimeWithoutSeconds() {
        assertEquals("13:40 29/12/2026", Schedule.text(OffsetDateTime.parse("2026-12-29T06:40:20.499048708Z")));
        assertEquals("01:05 01/01/2027", Schedule.text(OffsetDateTime.parse("2026-12-31T18:05:00Z"))); // next day in Vietnam
        assertEquals("18/01/2027", Schedule.text(LocalDate.of(2027, 1, 18)));
    }
}
