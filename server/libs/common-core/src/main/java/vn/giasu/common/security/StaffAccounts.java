package vn.giasu.common.security;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whether a customer care account may still work. Its token can live for 30 days, so every service asks identity-service again after a while.
 * A refusal is not kept: an account the admin opens again works at once. When identity does not answer, the last answer stands; an account
 * not asked about before may go on, or customer care stops with identity.
 */
public class StaffAccounts {
    public static final String ROLE = "SUPPORT";
    private static final Logger log = LoggerFactory.getLogger(StaffAccounts.class);

    /** askedAt: System.nanoTime(). */
    private record Known(boolean active, long askedAt) {}

    private final Predicate<UUID> ask;
    private final Duration keep;
    private final Map<UUID, Known> known = new ConcurrentHashMap<>();

    public StaffAccounts(Predicate<UUID> ask, Duration keep) {
        this.ask = ask;
        this.keep = keep;
    }

    public boolean active(UUID accountId) {
        long now = System.nanoTime();
        Known last = known.get(accountId);
        if (last != null && last.active() && now - last.askedAt() < keep.toNanos()) return true;
        boolean active;
        try {
            active = ask.test(accountId);
        } catch (RuntimeException e) {
            log.warn("Staff account not checked: {}", e.getClass().getSimpleName());
            active = last == null || last.active();
        }
        known.put(accountId, new Known(active, now));
        return active;
    }
}
