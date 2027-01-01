package vn.giasu.common.events;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.common.time.AppTime;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an event in the caller's transaction (table outbox); OutboxRelay sends it to Kafka after commit. A state change and
 * its event are saved together or not at all, and a crash only delays the event. Consumers must ignore repeats (ProcessedEvents).
 */
public class Outbox {
    /** Notices for people: any service asks for one, notification-service stores and delivers it. */
    public static final String NOTICES = "notification.requests";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void add(String topic, String key, String type, Map<String, ?> payload) {
        UUID id = UUID.randomUUID();
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", id);
        event.put("type", type);
        event.put("occurredAt", AppTime.instant().toString());
        event.put("payload", payload);
        jdbc.sql("INSERT INTO outbox (id, topic, event_key, body) VALUES (?, ?, ?, ?)")
                .params(id, topic, key, json.writeValueAsString(event)).update();
    }

    /**
     * Asks for a notice in the caller's transaction: rolled back with it, and kept until notification-service is up. The event type is the
     * notice's type. id names this one request, whatever number of times it is delivered. refType and refId: the page it opens, may be null.
     */
    public void notice(UUID id, UUID recipientId, String type, String title, String body, String refType, UUID refId) {
        Map<String, Object> notice = new LinkedHashMap<>();
        notice.put("noticeId", id);
        notice.put("recipientId", recipientId);
        notice.put("title", title);
        notice.put("body", body);
        notice.put("refType", refType);
        notice.put("refId", refId);
        add(NOTICES, recipientId.toString(), type, notice);
    }

    /**
     * Sends an event again when its answer never came. Same event id, so a consumer that did apply it ignores the copy.
     * Real time, like sent_at: how long to wait for Kafka does not depend on the demo clock.
     */
    public int resend(String topic, String key, String type, Duration sentBefore) {
        return jdbc.sql("""
                UPDATE outbox SET sent_at = NULL
                WHERE topic = ? AND event_key = ? AND body::jsonb ->> 'type' = ? AND sent_at <= now() - ? * interval '1 second'""")
                .params(topic, key, type, sentBefore.toSeconds()).update();
    }

    public long pending() {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE sent_at IS NULL").query(Long.class).single();
    }
}
