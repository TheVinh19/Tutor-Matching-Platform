package vn.giasu.assessment.files;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;

/** Lets go of files that were uploaded a day ago and that nothing uses, or nothing uses any more. */
@Component
class FileJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(FileJobs.class);
    private static final String UNUSED = " FROM files f WHERE f.purged_at IS NULL AND NOT EXISTS (SELECT 1 FROM file_uses u WHERE u.file_id = f.id AND u.expired_at IS NULL)";

    private final JdbcClient jdbc;
    private final Blobs blobs;

    FileJobs(JdbcClient jdbc, Blobs blobs) {
        this.jdbc = jdbc;
        this.blobs = blobs;
    }

    @Override
    @Scheduled(fixedDelayString = "${assessment.retention.delay:3600000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        List<UUID> ids = jdbc.sql("SELECT f.id" + UNUSED + " AND f.created_at <= app_now() - interval '1 day' ORDER BY f.created_at LIMIT 500").query(UUID.class).list();
        int gone = blobs.purgeUnused(ids);
        if (gone > 0) log.info("Removed the content of {} unused files", gone);
    }

    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("SELECT f.created_at + interval '1 day'" + UNUSED + " AND f.created_at > app_now() - interval '1 day' ORDER BY f.created_at LIMIT 1")
                .query(OffsetDateTime.class).optional().map(OffsetDateTime::toInstant);
    }
}
