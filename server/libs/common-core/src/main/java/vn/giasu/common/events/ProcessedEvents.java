package vn.giasu.common.events;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Consumer side: parses an event and records its id in the handler's transaction, so a repeated delivery does nothing. */
public class ProcessedEvents {
    public record Event(UUID eventId, String type, JsonNode payload) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public ProcessedEvents(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Event parse(String body) {
        JsonNode node = json.readTree(body);
        return new Event(UUID.fromString(node.get("eventId").asString()), node.get("type").asString(), node.get("payload"));
    }

    /** True the first time this event id is seen; call inside the transaction that applies the event. */
    public boolean firstTime(UUID eventId) {
        return jdbc.sql("INSERT INTO processed_events (event_id) VALUES (?) ON CONFLICT DO NOTHING").param(eventId).update() == 1;
    }
}
