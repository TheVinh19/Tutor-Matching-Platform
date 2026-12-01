package vn.giasu.identity.authentication;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import jakarta.annotation.PreDestroy;

@Component
class Mailer {
    private static final Logger log = LoggerFactory.getLogger(Mailer.class);
    private final RestClient client;
    private final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

    record Email(String to, String subject, String body) {}

    Mailer(InternalClients clients, @Value("${NOTIFICATION_SERVICE_URL:http://localhost:8085}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = clients.create(baseUrl, factory);
        executor.setCorePoolSize(2);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("account-email-");
        executor.initialize();
    }

    void sendAfterCommit(String to, String subject, String body) {
        var email = new Email(to, subject, body);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    executor.execute(() -> post(email));
                } catch (TaskRejectedException ex) {
                    log.warn("Account email queue is full");
                }
            }
        });
    }

    private void post(Email email) {
        try {
            client.post().uri("/api/v1/notifications/internal/email").body(email).retrieve().toBodilessEntity();
        } catch (RestClientException ex) {
            log.warn("Account email delivery failed ({})", ex.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
