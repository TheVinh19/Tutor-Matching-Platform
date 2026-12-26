package vn.giasu.care.tickets;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import vn.giasu.care.Clients;
import vn.giasu.common.time.AppTime;

/**
 * Removes the content of attachments 90 days after everything about the request is over (P14): the request, the period it is linked to and
 * all cases of that period. The name, the size and the day of the removal stay.
 */
@Component
class FileRetention {
    private static final Logger log = LoggerFactory.getLogger(FileRetention.class);
    private static final int KEEP_DAYS = 90;
    private static final int BATCH = 100;

    private record Due(UUID id, UUID planId) {}

    private final JdbcClient jdbc;
    private final Clients clients;

    FileRetention(JdbcClient jdbc, Clients clients) {
        this.jdbc = jdbc;
        this.clients = clients;
    }

    /**
     * An appeal has no time limit, so booking is asked right before each removal. Without an answer nothing goes.
     * shortcut: an appeal in the moment between that answer and the update still loses its files, let booking hold the period first if that ever matters.
     */
    @Scheduled(fixedDelayString = "${care.files.purge-delay:3600000}", initialDelayString = "${care.files.purge-delay:3600000}")
    void purge() {
        OffsetDateTime over = AppTime.now().minusDays(KEEP_DAYS);
        // A lesson or case without its period is from before links were checked: nobody can tell whether it is over.
        List<Due> due = jdbc.sql("""
                SELECT t.id, t.plan_id FROM tickets t WHERE t.status = 'CLOSED' AND t.closed_at <= :over
                  AND (t.plan_id IS NOT NULL OR t.session_id IS NULL AND t.case_id IS NULL)
                  AND EXISTS (SELECT 1 FROM ticket_files f WHERE f.ticket_id = t.id AND f.data IS NOT NULL)""").param("over", over).query(Due.class).list();
        for (int from = 0; from < due.size(); from += BATCH) {
            List<Due> batch = due.subList(from, Math.min(from + BATCH, due.size()));
            List<UUID> plans = batch.stream().map(Due::planId).filter(Objects::nonNull).distinct().toList();
            Map<UUID, OffsetDateTime> settled;
            try {
                settled = plans.isEmpty() ? Map.of() : clients.settledPlans(plans);
            } catch (RestClientException e) {
                log.warn("Files kept, booking does not answer: {}", e.getClass().getSimpleName());
                return;
            }
            List<UUID> requests = batch.stream().filter(d -> d.planId() == null || settled.containsKey(d.planId()) && !settled.get(d.planId()).isAfter(over)).map(Due::id).toList();
            if (requests.isEmpty()) continue;
            int files = jdbc.sql("UPDATE ticket_files SET data = NULL, purged_at = app_now() WHERE ticket_id IN (:ids) AND data IS NOT NULL").param("ids", requests).update();
            log.info("Removed the content of {} files of {} requests", files, requests.size());
        }
    }
}
