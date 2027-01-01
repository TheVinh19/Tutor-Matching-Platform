package vn.giasu.booking.holds;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.trials.Trials;
import vn.giasu.common.time.DemoJob;

/** When HoldJobs runs: every minute and at each demo clock step. */
@Component
class HoldSchedule implements DemoJob {
    private final JdbcClient jdbc;
    private final HoldJobs jobs;
    private final Incidents incidents;
    private final Trials trials;

    HoldSchedule(JdbcClient jdbc, HoldJobs jobs, Incidents incidents, Trials trials) {
        this.trials = trials;
        this.incidents = incidents;
        this.jdbc = jdbc;
        this.jobs = jobs;
    }

    @Override
    @Scheduled(fixedDelayString = "${booking.jobs.delay:60000}", initialDelayString = "${booking.jobs.delay:60000}")
    public void runDue() {
        jobs.releaseExpired();
        jobs.askAgain();
        jobs.autoConfirm();
        jobs.confirmAbsences();
        jobs.cancelExpiredReports();
        incidents.expirePenalties();
        jobs.expirePicks();
        jobs.endPeriods();
        jobs.expireSlotChanges();
        jobs.expirePlaceChanges();
        jobs.remindSessions();
        jobs.nudgeTutors();
        jobs.remindRenewals();
        incidents.remind();
        trials.expire();
        trials.finish();
        trials.remind();
        jobs.publishMoneyOutcomes();
    }

    /** The earliest deadline still ahead; the demo clock stops there so the transition happens at its own time. */
    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("""
                SELECT min(t) FROM (
                    SELECT min(i.penalty_deadline) AS t FROM session_incidents i JOIN sessions s ON s.id = i.session_id
                        WHERE i.result IS NULL AND i.paused_at IS NULL AND s.status = 'LOCKED' AND i.penalty_deadline > app_now()
                    UNION ALL SELECT min(i.pick_deadline) FROM session_incidents i JOIN sessions s ON s.id = i.session_id
                        WHERE i.result IS NULL AND i.paused_at IS NULL AND s.status = 'MAKEUP_PENDING' AND i.pick_deadline > app_now()
                    UNION ALL SELECT min(due_at) FROM incident_reminders WHERE sent_at IS NULL AND due_at > app_now()
                    UNION ALL SELECT min((p.end_date + 1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh') FROM plans p
                        WHERE p.status = 'CONFIRMED' AND (p.end_date + 1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh' > app_now()
                          AND EXISTS (SELECT 1 FROM sessions s WHERE s.plan_id = p.id AND s.status IN ('MAKEUP_PENDING', 'LOCKED'))
                    UNION ALL
                    SELECT min(hold_expires_at + interval '2 minutes') AS t FROM plans WHERE status = 'PROPOSED' AND hold_expires_at + interval '2 minutes' > app_now()
                    UNION ALL SELECT min(confirm_deadline) FROM sessions
                        WHERE status = 'COMPLETED_PENDING_CONFIRM' AND started_at IS NOT NULL AND confirm_deadline > app_now()
                    UNION ALL SELECT min(absent_deadline) FROM sessions WHERE status = 'LEARNER_ABSENT_PENDING' AND absent_deadline > app_now()
                    UNION ALL SELECT min(cancel_deadline) FROM sessions WHERE status = 'CANCEL_REPORTED' AND cancel_deadline > app_now()
                    UNION ALL SELECT min(expires_at) FROM slot_changes WHERE status IN ('PENDING', 'AWAITING_PAYMENT') AND expires_at > app_now()
                    UNION ALL SELECT min(expires_at) FROM place_changes WHERE status = 'PENDING' AND expires_at > app_now()
                    UNION ALL SELECT min(expires_at) FROM trials WHERE status = 'REQUESTED' AND expires_at > app_now()
                    UNION ALL SELECT min(end_at) FROM trials WHERE status = 'ACCEPTED' AND end_at > app_now()
                    UNION ALL SELECT min(start_at - interval '60 minutes') FROM trials
                        WHERE status = 'ACCEPTED' AND reminded_60_at IS NULL AND start_at - interval '60 minutes' > app_now()
                    UNION ALL SELECT min(start_at - interval '30 minutes') FROM trials
                        WHERE status = 'ACCEPTED' AND reminded_30_at IS NULL AND start_at - interval '30 minutes' > app_now()
                    UNION ALL SELECT min(end_at + interval '15 minutes') FROM sessions WHERE status = 'IN_PROGRESS' AND end_at + interval '15 minutes' > app_now()
                    UNION ALL SELECT min(start_at + interval '10 minutes') FROM sessions WHERE start_at + interval '10 minutes' > app_now() AND\s
                """ + HoldJobs.NOT_STARTED + ") d")
                .query(OffsetDateTime.class).list().stream().filter(Objects::nonNull).findFirst().map(OffsetDateTime::toInstant);
    }
}
