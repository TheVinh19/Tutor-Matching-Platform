package vn.giasu.payment;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;

/**
 * Tells people what happened to their money, after commit, also when the payment page is closed.
 * shortcut: best effort like booking's Notifier, the payment page always shows the true state; move to outbox if a notice must arrive.
 */
@Component
public class Notifier {
    private static final Logger log = LoggerFactory.getLogger(Notifier.class);

    record Notice(UUID recipientId, String type, String title, String body, String refType, UUID refId) {}

    private final RestClient client;

    Notifier(InternalClients clients, @Value("${NOTIFICATION_SERVICE_URL:http://localhost:8085}") String baseUrl) {
        this.client = clients.create(baseUrl);
    }

    public void send(UUID recipientId, String type, String title, String body, UUID planId) { send(recipientId, type, title, body, "PLAN", planId); }

    /** refType tells the web which page the notice opens: PLAN, INCOME for the tutor's own income page, or PROFILE for their profile (no refId). */
    public void send(UUID recipientId, String type, String title, String body, String refType, UUID refId) {
        Notice notice = new Notice(recipientId, type, title, body, refType, refId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { post(notice); }
        });
    }

    private void post(Notice notice) {
        try {
            client.post().uri("/api/v1/notifications/internal").body(notice).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Notification {} for {} not delivered: {}", notice.type(), notice.refId(), e.getMessage());
        }
    }
}
