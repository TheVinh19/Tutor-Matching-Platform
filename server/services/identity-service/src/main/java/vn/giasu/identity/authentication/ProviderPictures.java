package vn.giasu.identity.authentication;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.giasu.common.web.Pictures;
import vn.giasu.identity.accounts.LearnerProfiles;

/**
 * Copies the picture a new learner has at Google or Facebook, once. Signing in neither waits for it nor fails with it, and a picture
 * the learner chose is never replaced.
 */
@Component
public class ProviderPictures {
    private static final Logger log = LoggerFactory.getLogger(ProviderPictures.class);
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_HOPS = 3;

    private final LearnerProfiles profiles;
    private final Predicate<URI> trusted;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    private final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

    @Autowired
    ProviderPictures(LearnerProfiles profiles) { this(profiles, ProviderPictures::isProvider); }

    ProviderPictures(LearnerProfiles profiles, Predicate<URI> trusted) {
        this.profiles = profiles;
        this.trusted = trusted;
        executor.setCorePoolSize(2);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("provider-picture-");
        executor.initialize();
    }

    /** Only the picture hosts of Google and Facebook, so that an address can never lead into our own network. */
    static boolean isProvider(URI uri) {
        String host = uri.getHost();
        return "https".equals(uri.getScheme()) && host != null && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)
                && (host.matches("lh[3-6]\\.googleusercontent\\.com") || host.endsWith(".fbcdn.net") || host.equals("platform-lookaside.fbsbx.com"));
    }

    /** address: from the answer of the provider itself, never from the browser; null when it gave none. */
    public void copyAfterCommit(UUID learner, String address) {
        if (address == null) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    executor.execute(() -> copy(learner, address));
                } catch (TaskRejectedException ex) {
                    log.warn("Provider picture queue is full");
                }
            }
        });
    }

    void copy(UUID learner, String address) {
        try {
            profiles.addAvatar(learner, Pictures.jpegOf(fetch(URI.create(address))));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("Provider picture not copied ({})", ex.getClass().getSimpleName());
        }
    }

    private byte[] fetch(URI uri) throws Exception {
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            if (!trusted.test(uri)) throw new IOException("Not a picture host");
            var answer = http.sendAsync(HttpRequest.newBuilder(uri).build(), BodyHandlers.limiting(BodyHandlers.ofByteArray(), MAX_BYTES));
            HttpResponse<byte[]> response;
            try {
                response = answer.get(3, TimeUnit.SECONDS); // the whole body too, not only the first byte
            } finally {
                answer.cancel(true);
            }
            if (response.statusCode() == 200) return response.body();
            String next = response.headers().firstValue("Location").orElse(null);
            if (response.statusCode() / 100 != 3 || next == null) throw new IOException("Status " + response.statusCode());
            uri = uri.resolve(next);
        }
        throw new IOException("Too many redirects");
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        http.shutdownNow();
    }
}
