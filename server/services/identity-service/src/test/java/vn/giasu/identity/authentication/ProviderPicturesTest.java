package vn.giasu.identity.authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.giasu.identity.accounts.LearnerProfiles;

class ProviderPicturesTest {
    private final LearnerProfiles profiles = mock(LearnerProfiles.class);
    private final UUID learner = UUID.randomUUID();
    private HttpServer server;
    private String base;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.start();
    }

    @AfterEach
    void stop() { server.stop(0); }

    private void answer(String path, int status, String location, byte[] body) {
        server.createContext(path, exchange -> {
            if (location != null) exchange.getResponseHeaders().add("Location", location);
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
    }

    private void copy(String path) {
        var pictures = new ProviderPictures(profiles, uri -> uri.getPath().startsWith("/ok"));
        pictures.copy(learner, base + path);
        pictures.shutdown();
    }

    private static byte[] png() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void copiesThePictureAlsoBehindARedirect() throws Exception {
        answer("/ok/a", 302, "/ok/b", new byte[0]);
        answer("/ok/b", 200, null, png());
        copy("/ok/a");
        verify(profiles).addAvatar(eq(learner), any());
    }

    @Test
    void anythingElseIsLeftOutWithoutAnError() throws Exception {
        answer("/inside", 200, null, png());
        answer("/ok/away", 302, "/inside", new byte[0]);
        answer("/ok/loop", 302, "/ok/loop", new byte[0]);
        answer("/ok/html", 200, null, "<html>".getBytes());
        answer("/ok/big", 200, null, new byte[2 * 1024 * 1024 + 1]);
        answer("/ok/gone", 404, null, new byte[0]);
        for (String path : new String[] {"/inside", "/ok/away", "/ok/loop", "/ok/html", "/ok/big", "/ok/gone"}) copy(path);
        verify(profiles, never()).addAvatar(any(), any());
    }

    /** A source that never finishes: the sign-in does not wait for it, and the copy gives up after three seconds. */
    @Test
    void aSlowSourceHoldsNobodyUp() {
        server.createContext("/ok/slow", exchange -> {
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write(1);
            exchange.getResponseBody().flush();
            try { Thread.sleep(10_000); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        });
        long start = System.nanoTime();
        copy("/ok/slow");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(8));
        verify(profiles, never()).addAvatar(any(), any());

        var pictures = new ProviderPictures(profiles, uri -> true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            long commit = System.nanoTime();
            pictures.copyAfterCommit(learner, base + "/ok/slow");
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            assertThat(Duration.ofNanos(System.nanoTime() - commit)).isLessThan(Duration.ofSeconds(1));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            pictures.shutdown();
        }
    }

    @Test
    void trustsOnlyThePictureHosts() {
        for (String good : new String[] {"https://lh3.googleusercontent.com/a/x=s512-c", "https://scontent-hkg1-1.xx.fbcdn.net/v/x.jpg", "https://platform-lookaside.fbsbx.com/platform/profilepic/?asid=1"}) {
            assertThat(ProviderPictures.isProvider(URI.create(good))).as(good).isTrue();
        }
        for (String bad : new String[] {"http://lh3.googleusercontent.com/a", "https://1.2.3.4.bc.googleusercontent.com/a", "https://localhost/a", "https://169.254.169.254/latest",
                "https://fbcdn.net.evil.example/a", "https://evilfbcdn.net/a", "https://lh3.googleusercontent.com:8081/a", "https://x@lh3.googleusercontent.com/a", "file:///etc/passwd"}) {
            assertThat(ProviderPictures.isProvider(URI.create(bad))).as(bad).isFalse();
        }
    }
}
