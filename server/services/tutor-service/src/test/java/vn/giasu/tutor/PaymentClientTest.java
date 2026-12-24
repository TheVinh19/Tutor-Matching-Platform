package vn.giasu.tutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.web.ApiException;

class PaymentClientTest {
    @Test
    void anAnswerWithoutABodyCountsAsUnavailable() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> { exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.start();
        try {
            PaymentClient client = new PaymentClient(new InternalClients(new JwtIssuer(new SecretKeySpec(new byte[32], "HmacSHA256")), "tutor-service"),
                    "http://127.0.0.1:" + server.getAddress().getPort());
            assertEquals("PAYMENT_SERVICE_UNAVAILABLE", assertThrows(ApiException.class, client::rankPrices).code());
        } finally {
            server.stop(0);
        }
    }
}
