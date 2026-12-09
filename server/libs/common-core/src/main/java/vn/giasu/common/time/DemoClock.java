package vn.giasu.common.time;

import java.time.Duration;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Holds the demo shift in the service's own one-row table demo_clock, which app_now() also reads. */
public class DemoClock implements DisposableBean {
    private static final long CACHE_NANOS = 1_000_000_000L;

    private final JdbcClient jdbc;
    private volatile Duration cached = Duration.ZERO;
    private volatile long readAt = Long.MIN_VALUE;

    public DemoClock(JdbcClient jdbc) {
        this.jdbc = jdbc;
        AppTime.use(this::shift);
    }

    public Duration shift() {
        long now = System.nanoTime();
        if (readAt == Long.MIN_VALUE || now - readAt > CACHE_NANOS) {
            try {
                cached = Duration.ofMillis(jdbc.sql("SELECT (extract(epoch FROM shift) * 1000)::bigint FROM demo_clock").query(Long.class).single());
            } catch (DataAccessException e) {
                // Database briefly unreachable: keep the last known shift rather than fail every time lookup.
            }
            readAt = now;
        }
        return cached;
    }

    public void set(Duration shift) {
        jdbc.sql("UPDATE demo_clock SET shift = ? * interval '1 millisecond'").param(shift.toMillis()).update();
        cached = shift;
        readAt = System.nanoTime();
    }

    /** A closed context (tests) must not leave AppTime reading a dead database. */
    @Override
    public void destroy() {
        AppTime.use(() -> Duration.ZERO);
    }
}
