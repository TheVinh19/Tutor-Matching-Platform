package vn.giasu.booking.holds;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;

/** When HoldJobs runs: every minute and at each demo clock step. */
@Component
class HoldSchedule implements DemoJob {
    private final JdbcClient jdbc;
    private final HoldJobs jobs;

    HoldSchedule(JdbcClient jdbc, HoldJobs jobs) {
        this.jdbc = jdbc;
        this.jobs = jobs;
    }

    @Override
    @Scheduled(fixedDelayString = "${booking.jobs.delay:60000}", initialDelayString = "${booking.jobs.delay:60000}")
    public void runDue() {
        jobs.releaseExpired();
        jobs.autoConfirm();
        jobs.confirmAbsences();
        jobs.cancelExpiredReports();
        jobs.expireSlotChanges();
        jobs.remindSessions();
        jobs.remindRenewals();
    }

    /** The earliest deadline still ahead; the demo clock stops there so the transition happens at its own time. */
    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("""
                SELECT min(t) FROM (
                    SELECT min(hold_expires_at) AS t FROM plans WHERE status = 'PROPOSED' AND hold_expires_at > app_now()
                    UNION ALL SELECT min(confirm_deadline) FROM sessions
                        WHERE status = 'COMPLETED_PENDING_CONFIRM' AND started_at IS NOT NULL AND confirm_deadline > app_now()
                    UNION ALL SELECT min(absent_deadline) FROM sessions WHERE status = 'LEARNER_ABSENT_PENDING' AND absent_deadline > app_now()
                    UNION ALL SELECT min(cancel_deadline) FROM sessions WHERE status = 'CANCEL_REPORTED' AND cancel_deadline > app_now()
                    UNION ALL SELECT min(expires_at) FROM slot_changes WHERE status = 'PENDING' AND expires_at > app_now()) d""")
                .query(OffsetDateTime.class).list().stream().filter(Objects::nonNull).findFirst().map(OffsetDateTime::toInstant);
    }
}
