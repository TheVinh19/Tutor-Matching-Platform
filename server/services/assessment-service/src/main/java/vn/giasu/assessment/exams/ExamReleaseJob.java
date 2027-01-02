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

/** Opens what the due time of an exam opens. An attempt still running then is closed by {@link AttemptJob}, which settles the exam itself. */
@Component
class ExamReleaseJob implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(ExamReleaseJob.class);

    private final Releases releases;

    ExamReleaseJob(Releases releases) { this.releases = releases; }

    @Override
    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        for (UUID exam : releases.due()) {
            try {
                releases.settleDue(exam);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.error("Exam {} not released", exam, e);
            }
        }
    }

    @Override
    public Optional<Instant> nextDue() { return releases.nextDue().map(OffsetDateTime::toInstant); }
}
