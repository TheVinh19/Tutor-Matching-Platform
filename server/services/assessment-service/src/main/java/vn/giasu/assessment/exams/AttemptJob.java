package vn.giasu.assessment.exams;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;

/** Submits attempts whose time is over and nobody came back to, with the answers saved until then. */
@Component
class AttemptJob implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(AttemptJob.class);

    private final Attempts attempts;

    AttemptJob(Attempts attempts) { this.attempts = attempts; }

    @Override
    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        for (UUID attempt : attempts.overdue()) {
            try {
                attempts.closeOverdue(attempt);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.error("Attempt {} not closed", attempt, e);
            }
        }
    }

    @Override
    public Optional<Instant> nextDue() { return attempts.nextOverdue().map(OffsetDateTime::toInstant); }
}
