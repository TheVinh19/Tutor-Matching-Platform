package vn.giasu.tutor.experience;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.BookingClient;

/** Keeps the ledger and rank inputs current for every approved tutor; rank itself is never changed here (P09). */
@Component
public class ExpSyncJob implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(ExpSyncJob.class);

    static final Duration EVERYBODY_EVERY = Duration.ofDays(1);
    /** Booking stamps a row when it is written, not when its transaction ends. */
    private static final Duration OVERLAP = Duration.ofMinutes(15);

    private final JdbcClient jdbc;
    private final ExpLedger ledger;
    private final BookingClient booking;
    /** App time up to which every change is in. Kept in memory: a restart begins with everybody. */
    private volatile Instant upTo;
    private volatile Instant everybodyAt;

    ExpSyncJob(JdbcClient jdbc, ExpLedger ledger, BookingClient booking) {
        this.booking = booking;
        this.jdbc = jdbc;
        this.ledger = ledger;
    }

    /** Only tutors with something new. Once a day, after a start and when the demo clock went back, everybody: learners of the last 90 days and shared phones change without booking. */
    @Scheduled(fixedDelayString = "${tutor.exp.sync-delay:600000}", initialDelayString = "${tutor.exp.sync-delay:600000}")
    public void syncChanged() {
        Instant now = AppTime.instant();
        if (everybodyAt == null || now.isBefore(upTo) || !now.isBefore(everybodyAt.plus(EVERYBODY_EVERY))) {
            syncAll();
            return;
        }
        try {
            List<UUID> changed = booking.changedTutors(upTo.minus(OVERLAP));
            // Also the ones never synced, and those an admin judged while booking did not answer.
            List<UUID> tutors = jdbc.sql("""
                    SELECT p.account_id FROM tutor_profiles p LEFT JOIN tutor_stats s ON s.account_id = p.account_id
                    WHERE p.status = 'APPROVED' AND (p.account_id = ANY (cast(:changed AS uuid[])) OR s.synced_at IS NULL OR EXISTS (
                        SELECT 1 FROM fraud_flags f JOIN fraud_decisions d ON d.flag_id = f.id WHERE f.tutor_id = p.account_id AND d.created_at >= s.synced_at))""")
                    .param("changed", changed.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"))).query(UUID.class).list();
            if (sync(tutors) == tutors.size()) upTo = now;
        } catch (ApiException e) {
            log.warn("EXP sync stopped: {}", e.getMessage());
        }
    }

    public int syncAll() {
        Instant now = AppTime.instant();
        List<UUID> tutors = jdbc.sql("SELECT account_id FROM tutor_profiles WHERE status = 'APPROVED'").query(UUID.class).list();
        int synced = sync(tutors);
        if (synced == tutors.size()) {
            upTo = now;
            everybodyAt = now;
        }
        return synced;
    }

    private int sync(List<UUID> tutors) {
        int synced = 0;
        for (UUID tutor : tutors) {
            try {
                ledger.sync(tutor);
                synced++;
            } catch (ApiException e) {
                log.warn("EXP sync stopped: {}", e.getMessage()); // booking down: next run catches up
                break;
            }
        }
        return synced;
    }

    /** EXP events carry their own times from booking, so the demo clock syncs once after a jump, not at every step. */
    @Override
    public void runDue() {}

    @Override
    public void afterJump() { syncAll(); }
}
