package vn.giasu.care.tickets;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;

/** Resolves requests whose author did not answer for 7 days, and closes those resolved for 7 days (D-08). */
@Component
class TicketJob implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(TicketJob.class);
    private static final String SILENT = "status = 'WAITING_USER' AND case_confirming_at IS NULL AND (case_id IS NULL OR case_status = 'DECIDED')";
    private static final String RESOLVED = "status = 'RESOLVED'";

    private final JdbcClient jdbc;
    private final TicketDesk desk;
    private final FileRetention files;

    TicketJob(JdbcClient jdbc, TicketDesk desk, FileRetention files) {
        this.jdbc = jdbc;
        this.desk = desk;
        this.files = files;
    }

    @Override
    @Scheduled(fixedDelayString = "${care.jobs.delay:60000}", initialDelayString = "${care.jobs.delay:60000}")
    public void runDue() {
        run(SILENT, "waiting_since", desk::expire);
        run(RESOLVED, "resolved_at", desk::closeOld);
    }

    @Override
    public Optional<Instant> nextDue() {
        return Optional.ofNullable(jdbc.sql("SELECT least((SELECT min(waiting_since) FROM tickets WHERE " + SILENT + "), (SELECT min(resolved_at) FROM tickets WHERE " + RESOLVED + "))")
                .query((rs, n) -> new OffsetDateTime[] { rs.getObject(1, OffsetDateTime.class) }).single()[0]).map(at -> at.plus(TicketDesk.WAIT).toInstant());
    }

    @Override
    public void afterJump() { files.purge(); }

    private void run(String which, String since, Consumer<UUID> step) {
        for (UUID id : jdbc.sql("SELECT id FROM tickets WHERE " + which + " AND " + since + " <= app_now() - interval '7 days'").query(UUID.class).list()) {
            try {
                step.accept(id);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.error("Request {} not moved on", id, e);
            }
        }
    }
}
