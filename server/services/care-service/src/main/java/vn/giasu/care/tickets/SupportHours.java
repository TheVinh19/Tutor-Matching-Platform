package vn.giasu.care.tickets;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import vn.giasu.common.time.AppTime;

/** P14 support hours: 08:00-17:00 Vietnam time, Monday to Saturday. Public holidays are not counted as days off. */
public final class SupportHours {
    static final LocalTime OPEN = LocalTime.of(8, 0);
    static final LocalTime CLOSE = LocalTime.of(17, 0);
    /** One working day to answer. */
    static final Duration REPLY = Duration.between(OPEN, CLOSE);

    private SupportHours() {}

    public static boolean isOpen(OffsetDateTime at) { return nextOpen(at).isEqual(at); }

    /** The same moment while open, else the next opening. */
    public static OffsetDateTime nextOpen(OffsetDateTime at) {
        ZonedDateTime t = at.atZoneSameInstant(AppTime.VN);
        if (t.toLocalTime().isBefore(OPEN)) t = t.with(OPEN);
        else if (!t.toLocalTime().isBefore(CLOSE)) t = t.plusDays(1).with(OPEN);
        if (t.getDayOfWeek() == DayOfWeek.SUNDAY) t = t.plusDays(1).with(OPEN);
        return t.toInstant().equals(at.toInstant()) ? at : t.toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }

    /** One working day of support hours after at. */
    public static OffsetDateTime deadline(OffsetDateTime at) {
        Duration left = REPLY;
        ZonedDateTime t = nextOpen(at).atZoneSameInstant(AppTime.VN);
        while (true) {
            Duration today = Duration.between(t, t.with(CLOSE));
            if (left.compareTo(today) <= 0) return t.plus(left).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
            left = left.minus(today);
            t = nextOpen(t.with(CLOSE).toOffsetDateTime()).atZoneSameInstant(AppTime.VN);
        }
    }

    /** Support hours between two moments. */
    public static Duration between(OffsetDateTime from, OffsetDateTime to) {
        Duration sum = Duration.ZERO;
        ZonedDateTime end = to.atZoneSameInstant(AppTime.VN);
        for (LocalDate day = from.atZoneSameInstant(AppTime.VN).toLocalDate(); !day.isAfter(end.toLocalDate()); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            ZonedDateTime open = day.atTime(OPEN).atZone(AppTime.VN);
            ZonedDateTime close = day.atTime(CLOSE).atZone(AppTime.VN);
            ZonedDateTime start = from.atZoneSameInstant(AppTime.VN).isAfter(open) ? from.atZoneSameInstant(AppTime.VN) : open;
            ZonedDateTime stop = end.isBefore(close) ? end : close;
            if (start.isBefore(stop)) sum = sum.plus(Duration.between(start, stop));
        }
        return sum;
    }
}
