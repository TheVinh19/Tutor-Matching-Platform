package vn.giasu.assessment.materials;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;

/** Releases materials when their time has come. When booking does not answer, they wait for the next round. */
@Component
class ReleaseJob implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(ReleaseJob.class);

    private final Shares shares;

    ReleaseJob(Shares shares) { this.shares = shares; }

    @Override
    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        for (UUID course : shares.dueCourses()) {
            try {
                shares.releaseCourse(course);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.warn("Materials of class {} not released: {}", course, e.toString());
            }
        }
    }

    @Override
    public Optional<Instant> nextDue() { return shares.nextDue().map(OffsetDateTime::toInstant); }
}
