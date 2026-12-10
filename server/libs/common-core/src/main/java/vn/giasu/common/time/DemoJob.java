package vn.giasu.common.time;

import java.time.Instant;
import java.util.Optional;

/** A time-driven job the demo clock runs while it moves time forward step by step. */
public interface DemoJob {
    /** Does whatever is due at the current app time; called at every step. */
    void runDue();

    /** The next app time after now at which this job has work; the clock stops there so it runs on time. */
    default Optional<Instant> nextDue() { return Optional.empty(); }

    /** Once after the last step of a jump, for slow syncs that do not depend on exact timing. */
    default void afterJump() {}

    /** After a demo reset (data back to the seed, clock back to real time): drop any state cached in memory. */
    default void reset() {}
}
