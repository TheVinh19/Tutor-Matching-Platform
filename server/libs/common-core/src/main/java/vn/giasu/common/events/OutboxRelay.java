package vn.giasu.common.events;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import vn.giasu.common.time.DemoBacklog;

/** Sends unsent outbox rows to Kafka in order and marks them sent. At-least-once: a crash between send and mark resends. */
public class OutboxRelay implements DemoBacklog {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    record Row(UUID id, String topic, String eventKey, String body) {}

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;

    public OutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka) {
        this.jdbc = jdbc;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelayString = "${events.relay.delay:500}")
    public synchronized void relay() { // the clock's settle() calls it too, and the order must hold
        List<Row> rows = jdbc.sql("SELECT id, topic, event_key, body FROM outbox WHERE sent_at IS NULL ORDER BY created_at, id LIMIT 100")
                .query(Row.class).list();
        for (Row row : rows) {
            try {
                kafka.send(row.topic(), row.eventKey(), row.body()).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                log.warn("Outbox relay stopped at {}: {}", row.id(), e.getMessage());
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                return; // keep the order: retry this row first next time
            }
            jdbc.sql("UPDATE outbox SET sent_at = now() WHERE id = ?").param(row.id()).update();
        }
    }

    @Override
    public long waiting() {
        relay();
        return jdbc.sql("SELECT count(*) FROM outbox WHERE sent_at IS NULL").query(Long.class).single();
    }
}
