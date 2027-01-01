package vn.giasu.booking;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.giasu.common.events.Outbox;

/** Asks notification-service for a notice, saved with the change it is about: both happen or neither, and it waits while that service is down. */
@Component
public class Notifier {
    private final Outbox outbox;

    Notifier(Outbox outbox) { this.outbox = outbox; }

    public void send(UUID recipientId, String type, String title, String body, String refType, UUID refId) {
        send(UUID.randomUUID(), recipientId, type, title, body, refType, refId);
    }

    /** id: chosen by the caller, who waits to hear what became of this very notice. */
    public void send(UUID id, UUID recipientId, String type, String title, String body, String refType, UUID refId) {
        outbox.notice(id, recipientId, type, title, body, refType, refId);
    }
}
