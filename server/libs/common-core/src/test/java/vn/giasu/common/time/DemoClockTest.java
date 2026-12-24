package vn.giasu.common.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class DemoClockTest {
    /** A job reads the old shift just before the clock is moved, and gets its answer just after. */
    @Test
    void readOverlappingAMoveDoesNotBringTheOldShiftBack() {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        DemoClock clock = new DemoClock(jdbc);
        try {
            when(jdbc.sql("SELECT (extract(epoch FROM shift) * 1000)::bigint FROM demo_clock").query(Long.class).single()).thenAnswer(i -> {
                clock.set(Duration.ofDays(1));
                return 0L;
            });
            assertEquals(Duration.ofDays(1), clock.shift());
            assertEquals(Duration.ofDays(1), clock.shift());
        } finally {
            clock.destroy();
        }
    }
}
