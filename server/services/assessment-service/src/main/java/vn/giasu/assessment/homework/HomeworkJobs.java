package vn.giasu.assessment.homework;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;

/** Gives what was scheduled, reminds, and shows solutions when their time has come. When booking does not answer, they wait for the next round. */
@Component
class HomeworkJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(HomeworkJobs.class);

    private final Homeworks homeworks;

    HomeworkJobs(Homeworks homeworks) { this.homeworks = homeworks; }

    @Override
    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        for (UUID id : homeworks.due()) {
            try {
                homeworks.tick(id);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.warn("Homework {} left for the next round: {}", id, e.toString());
            }
        }
    }

    @Override
    public Optional<Instant> nextDue() { return homeworks.nextDue().map(OffsetDateTime::toInstant); }
}
