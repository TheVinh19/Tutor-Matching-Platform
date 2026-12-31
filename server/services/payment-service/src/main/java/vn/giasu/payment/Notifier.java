package vn.giasu.payment;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.giasu.common.events.Outbox;

/** Tells people what happened to their money, saved with the change itself: both happen or neither, also when the payment page is closed. */
@Component
public class Notifier {
    private final Outbox outbox;

    Notifier(Outbox outbox) { this.outbox = outbox; }

    public void send(UUID recipientId, String type, String title, String body, UUID planId) { send(recipientId, type, title, body, "PLAN", planId); }

    /** refType tells the web which page the notice opens: PLAN, INCOME for the tutor's own income page, or PROFILE for their profile (no refId). */
    public void send(UUID recipientId, String type, String title, String body, String refType, UUID refId) {
        outbox.notice(UUID.randomUUID(), recipientId, type, title, body, refType, refId);
    }
}
