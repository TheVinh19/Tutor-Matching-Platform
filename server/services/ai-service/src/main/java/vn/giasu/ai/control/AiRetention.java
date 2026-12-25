package vn.giasu.ai.control;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Removes what people wrote to AI once it is old (plan 14.4). Real time: this is about privacy, not about the demo clock. */
@Component
class AiRetention {
    private final JdbcClient jdbc;

    AiRetention(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** The numbers of a call stay. A question that became a ticket stays as long as the ticket does. */
    @Scheduled(fixedDelayString = "${ai.retention.delay:3600000}", initialDelayString = "${ai.jobs.delay:60000}")
    void clean() {
        // The reason of an INVALID answer may quote it.
        jdbc.sql("""
                UPDATE ai_logs SET prompt_masked = '', response = NULL, error_message = CASE WHEN status = 'INVALID' THEN NULL ELSE error_message END
                WHERE created_at < now() - interval '90 days' AND (prompt_masked <> '' OR response IS NOT NULL)""").update();
        jdbc.sql("DELETE FROM chat_turns WHERE created_at < now() - interval '180 days' AND ticket_id IS NULL").update();
    }
}
