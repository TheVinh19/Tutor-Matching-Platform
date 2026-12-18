package vn.giasu.common.events;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.messaging.converter.MessageConversionException;
import tools.jackson.core.JacksonException;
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

    /** A malformed event throws MessageConversionException, which the listener does not retry (EventRetry). */
    public Event parse(String body) {
        try {
            JsonNode node = json.readTree(body);
            return new Event(UUID.fromString(node.required("eventId").asString()), node.required("type").asString(), node.required("payload"));
        } catch (JacksonException | IllegalArgumentException e) {
            throw new MessageConversionException("Malformed event", e);
        }
    }

    /** True the first time this event id is seen; call inside the transaction that applies the event. */
    public boolean firstTime(UUID eventId) {
        return jdbc.sql("INSERT INTO processed_events (event_id) VALUES (?) ON CONFLICT DO NOTHING").param(eventId).update() == 1;
    }
}
