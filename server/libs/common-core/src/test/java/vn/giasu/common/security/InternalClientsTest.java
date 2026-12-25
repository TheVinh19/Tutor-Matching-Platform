package vn.giasu.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class InternalClientsTest {
    final InternalClients clients = new InternalClients(new JwtIssuer(new SecretKeySpec("test-secret-test-secret-test-secret-123".getBytes(), "HmacSHA256")), "test");
    final AtomicReference<String> authorization = new AtomicReference<>();
    HttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/quick", e -> { authorization.set(e.getRequestHeaders().getFirst("Authorization")); e.sendResponseHeaders(204, -1); e.close(); });
        server.createContext("/stuck", e -> { try { Thread.sleep(3000); } catch (InterruptedException x) { Thread.currentThread().interrupt(); } e.close(); });
        server.start();
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void aStuckServiceIsWaitedForNoLongerThanAllowed() {
        RestClient client = clients.create("http://localhost:" + server.getAddress().getPort(), Duration.ofMillis(200));
        assertTimeout(Duration.ofSeconds(2), () -> assertThrows(ResourceAccessException.class, () -> client.get().uri("/stuck").retrieve().toBodilessEntity()));
    }

    @Test
    void callsCarryAServiceToken() {
        clients.create("http://localhost:" + server.getAddress().getPort()).get().uri("/quick").retrieve().toBodilessEntity();
        assertEquals("Bearer ", authorization.get().substring(0, 7));
    }
}
