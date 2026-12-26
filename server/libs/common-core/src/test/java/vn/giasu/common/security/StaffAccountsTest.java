package vn.giasu.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class StaffAccountsTest {
    final UUID staff = UUID.randomUUID();

    @Test
    void anAccountThatWorksIsNotAskedAboutForAWhile() {
        AtomicInteger asked = new AtomicInteger();
        StaffAccounts accounts = new StaffAccounts(id -> asked.incrementAndGet() > 1, Duration.ofMinutes(1));
        assertFalse(accounts.active(staff));
        assertTrue(accounts.active(staff)); // opened again: at once
        assertTrue(accounts.active(staff));
        assertEquals(2, asked.get());
        accounts.active(UUID.randomUUID());
        assertEquals(3, asked.get());
    }

    @Test
    void theLastAnswerStandsWhileIdentityIsSilent() {
        AtomicReference<Boolean> identity = new AtomicReference<>(); // null: down
        StaffAccounts accounts = new StaffAccounts(id -> identity.get(), Duration.ZERO);
        assertTrue(accounts.active(staff));
        identity.set(false);
        assertFalse(accounts.active(staff));
        identity.set(null);
        assertFalse(accounts.active(staff));
        identity.set(true);
        assertTrue(accounts.active(staff));
    }

    /** The token itself stays valid for a month: only identity knows that the account is disabled or gone. */
    @Test
    void aTokenOfADisabledStaffAccountIsRefused() throws Exception {
        SecretKey key = new SecretKeySpec("test-secret-test-secret-test-secret-123".getBytes(), "HmacSHA256");
        JwtIssuer issuer = new JwtIssuer(key);
        UUID gone = UUID.randomUUID();
        AtomicReference<String> status = new AtomicReference<>("ACTIVE");
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/v1/identity/internal/accounts/" + staff + "/support-view", e -> {
            byte[] body = ("{\"accountId\":\"" + staff + "\",\"role\":\"SUPPORT\",\"status\":\"" + status.get() + "\",\"email\":null}").getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().add("Content-Type", "application/json");
            e.sendResponseHeaders(200, body.length);
            e.getResponseBody().write(body);
            e.close();
        });
        server.start();
        try {
            var config = new JwtSecurityAutoConfiguration();
            String url = "http://localhost:" + server.getAddress().getPort();
            JwtDecoder before = config.jwtDecoder(key, config.staffAccounts(new InternalClients(issuer, "test"), url));
            String token = issuer.issue(staff, "SUPPORT", "cskh", Duration.ofDays(30)).getTokenValue();
            assertEquals(staff.toString(), before.decode(token).getSubject());
            assertThrows(JwtValidationException.class, () -> before.decode(issuer.issue(gone, "SUPPORT", "cskh", Duration.ofDays(30)).getTokenValue()));
            before.decode(issuer.issue(gone, "LEARNER", "a", Duration.ofDays(30)).getTokenValue()); // nobody else is asked about

            status.set("RESTRICTED");
            JwtDecoder after = config.jwtDecoder(key, config.staffAccounts(new InternalClients(issuer, "test"), url));
            assertThrows(JwtValidationException.class, () -> after.decode(token));
            config.jwtDecoder(key, config.staffAccounts(new InternalClients(issuer, "test"), "")).decode(token); // not configured
        } finally {
            server.stop(0);
        }
    }
}
