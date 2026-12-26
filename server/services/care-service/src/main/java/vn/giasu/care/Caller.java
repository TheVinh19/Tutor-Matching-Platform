package vn.giasu.care;

import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

/** The caller, from the token only. */
public record Caller(UUID id, String role, String login) {
    public static Caller of(Jwt jwt) { return new Caller(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("role"), jwt.getClaimAsString("email")); }

    public boolean admin() { return "ADMIN".equals(role); }
    public boolean support() { return "SUPPORT".equals(role); }
}
