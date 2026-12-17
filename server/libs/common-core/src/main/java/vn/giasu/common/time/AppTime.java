package vn.giasu.common.time;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.function.Supplier;

/**
 * Business time. Equals the system clock unless the demo clock (profile demo) has shifted it forward; SQL uses app_now() for the
 * same shift. Security timing (JWT expiry, email codes, rate limits) keeps the real clock on purpose.
 */
public final class AppTime {
    public static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static volatile Supplier<Duration> shift = () -> Duration.ZERO;

    private AppTime() {}

    public static Instant instant() { return Instant.now().plus(shift.get()); }

    public static OffsetDateTime now() { return instant().atOffset(ZoneOffset.UTC); }

    public static LocalDate today() { return LocalDate.now(clock(VN)); }

    /** Demo shift now in force (zero outside the demo profile). */
    public static Duration shift() { return shift.get(); }

    public static Clock clock(ZoneId zone) { return Clock.offset(Clock.system(zone), shift.get()); }

    static void use(Supplier<Duration> source) { shift = source; }
}
