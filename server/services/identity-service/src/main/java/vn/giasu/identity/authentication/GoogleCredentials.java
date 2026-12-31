package vn.giasu.identity.authentication;

import java.time.Instant;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

@Component
public class GoogleCredentials {
    /** picture: address of the one shown at Google, null when there is none. */
    public record Person(String email, String picture) {}

    private final String clientId;
    private final JwtDecoder decoder;

    @Autowired
    GoogleCredentials(@Value("${GOOGLE_CLIENT_ID:}") String clientId) {
        this(clientId, NimbusJwtDecoder.withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs").build());
    }

    GoogleCredentials(String clientId, JwtDecoder decoder) {
        this.clientId = clientId.strip();
        this.decoder = decoder;
    }

    public Person verify(String credential) {
        if (clientId.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_DISABLED", "Đăng nhập Google chưa được cấu hình");
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(credential);
        } catch (JwtException ex) {
            throw invalidCredential();
        }
        String issuer = jwt.getClaimAsString("iss");
        String email = jwt.getClaimAsString("email");
        if (!("https://accounts.google.com".equals(issuer) || "accounts.google.com".equals(issuer))
                || jwt.getAudience() == null || !jwt.getAudience().contains(clientId)
                || jwt.hasClaim("azp") && !clientId.equals(jwt.getClaimAsString("azp"))
                || jwt.getExpiresAt() == null || !jwt.getExpiresAt().isAfter(Instant.now())
                || !Boolean.TRUE.equals(jwt.getClaims().get("email_verified"))
                || email == null || email.isBlank() || email.length() > 254) {
            throw invalidCredential();
        }
        String picture = jwt.getClaimAsString("picture");
        // Google names a 96 px version, too small for the top of a profile.
        return new Person(email.strip().toLowerCase(Locale.ROOT), picture == null ? null : picture.replaceFirst("=s\\d+-c$", "=s512-c"));
    }

    private static ApiException invalidCredential() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_GOOGLE_CREDENTIAL", "Thông tin đăng nhập Google không hợp lệ");
    }
}
