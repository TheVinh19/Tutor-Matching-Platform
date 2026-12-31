package vn.giasu.identity.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;

/** Payment is asked before the clock of any service moves. */
class DemoClockJumpTest {
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private int prepareStatus = 204;
    /** What the services still have to do, one answer per round of six; empty: nothing. */
    private final Deque<Integer> waiting = new ConcurrentLinkedDeque<>();
    private HttpServer services;
    private DemoClockAdminController controller;

    @BeforeEach
    void start() throws Exception {
        services = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        services.createContext("/", e -> {
            String path = e.getRequestURI().getPath();
            if (!"GET".equals(e.getRequestMethod())) calls.add(e.getRequestMethod() + " " + path);
            boolean prepare = path.endsWith("/prepare");
            boolean settle = path.endsWith("/settle");
            Integer left = settle && path.contains("/bookings/") ? waiting.poll() : null;
            byte[] body = prepare ? new byte[0] : settle ? ("{\"waiting\":" + (left == null ? 0 : left) + ",\"delayed\":" + (path.contains("/notifications/") ? 2 : 0) + "}")
                    .getBytes(StandardCharsets.UTF_8) : ("{\"now\":\"" + Instant.now() + "\",\"shiftSeconds\":0,\"nextDue\":null}").getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().add("Content-Type", "application/json");
            e.sendResponseHeaders(prepare ? prepareStatus : 200, prepare ? -1 : body.length);
            if (!prepare) e.getResponseBody().write(body);
            e.close();
        });
        services.start();
        String url = "http://localhost:" + services.getAddress().getPort();
        InternalClients clients = mock(InternalClients.class);
        when(clients.create(anyString(), any())).thenAnswer(i -> RestClient.create(i.getArgument(0, String.class)));
        controller = new DemoClockAdminController(clients, null, url, url, url, url, url, url);
    }

    @AfterEach
    void stop() { services.stop(0); }

    @Test
    void openSepayInvoiceStopsTheJumpBeforeAnyClockMoves() {
        prepareStatus = 409;
        ApiException e = assertThrows(ApiException.class, () -> controller.jump(new DemoClockAdminController.JumpRequest(60L, null)));
        assertEquals("SEPAY_PENDING", e.code());
        assertEquals(List.of("POST /api/v1/payments/internal/demo/clock/prepare"), calls);
    }

    @Test
    void paymentIsAskedFirstThenEveryClockMoves() {
        controller.jump(new DemoClockAdminController.JumpRequest(60L, null));
        assertEquals("POST /api/v1/payments/internal/demo/clock/prepare", calls.get(0));
        assertEquals(6, calls.stream().filter(c -> c.startsWith("PUT ")).count());
    }

    /** A deadline set by an event of the step must be known before the clock looks for the next one. */
    @Test
    void theClockWaitsForTheEventsOfAStep() {
        waiting.addAll(List.of(3, 1));
        var done = controller.jump(new DemoClockAdminController.JumpRequest(60L, null));
        List<String> booking = calls.stream().filter(c -> c.contains("/bookings/")).toList();
        assertEquals(4, booking.indexOf("PUT /api/v1/bookings/internal/demo/clock")); // busy, busy, then quiet twice
        assertEquals("POST /api/v1/bookings/internal/demo/settle", booking.getLast());
        assertEquals(2, done.emailsWaiting());
    }
}
