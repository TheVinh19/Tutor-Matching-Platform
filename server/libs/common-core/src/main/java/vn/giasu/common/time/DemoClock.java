package vn.giasu.common.time;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Holds the demo shift in the service's own one-row table demo_clock, which app_now() also reads. */
public class DemoClock implements DisposableBean {
    private static final long CACHE_NANOS = 1_000_000_000L;

    /** readAt: System.nanoTime(), null before the first read. */
    private record Reading(Duration shift, Long readAt) {}

    private final JdbcClient jdbc;
    private final AtomicReference<Reading> cached = new AtomicReference<>(new Reading(Duration.ZERO, null));

    public DemoClock(JdbcClient jdbc) {
        this.jdbc = jdbc;
        AppTime.use(this::shift);
    }

    public Duration shift() {
        long now = System.nanoTime();
        Reading last = cached.get();
        if (last.readAt() == null || now - last.readAt() > CACHE_NANOS) {
            Duration shift = last.shift();
            try {
                shift = Duration.ofMillis(jdbc.sql("SELECT (extract(epoch FROM shift) * 1000)::bigint FROM demo_clock").query(Long.class).single());
            } catch (DataAccessException e) {
                // Database briefly unreachable: keep the last known shift rather than fail every time lookup.
            }
            // Not when set() came in between: this read may be older than the move.
            cached.compareAndSet(last, new Reading(shift, now));
        }
        return cached.get().shift();
    }

    public void set(Duration shift) {
        jdbc.sql("UPDATE demo_clock SET shift = ? * interval '1 millisecond'").param(shift.toMillis()).update();
        cached.set(new Reading(shift, System.nanoTime()));
    }

    /** A closed context (tests) must not leave AppTime reading a dead database. */
    @Override
    public void destroy() {
        AppTime.use(() -> Duration.ZERO);
    }
}
