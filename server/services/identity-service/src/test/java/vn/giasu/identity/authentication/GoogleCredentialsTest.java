package vn.giasu.identity.authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import vn.giasu.common.web.ApiException;

class GoogleCredentialsTest {
    private Jwt claims(String issuer, String audience, boolean verified, Instant expiry) {
        return Jwt.withTokenValue("signed").header("alg", "RS256")
                .claim("iss", issuer).audience(List.of(audience)).subject("123")
                .claim("email", "Owner@example.com").claim("email_verified", verified).claim("picture", "https://lh3.googleusercontent.com/a/x=s96-c")
                .expiresAt(expiry).build();
    }

    @Test
    void acceptsBothGoogleIssuersAndNormalizesEmail() {
        for (String issuer : List.of("accounts.google.com", "https://accounts.google.com")) {
            var jwt = claims(issuer, "my-client", true, Instant.now().plusSeconds(60));
            assertThat(new GoogleCredentials("my-client", token -> jwt).verify("signed"))
                    .isEqualTo(new GoogleCredentials.Person("owner@example.com", "https://lh3.googleusercontent.com/a/x=s512-c"));
        }
    }

    @Test
    void rejectsIncorrectIssuerAudienceVerificationOrExpiration() {
        Instant future = Instant.now().plusSeconds(60);
        for (Jwt jwt : List.of(claims("https://example.com", "my-client", true, future),
                claims("accounts.google.com", "another-client", true, future),
                claims("accounts.google.com", "my-client", false, future),
                claims("accounts.google.com", "my-client", true, Instant.now().minusSeconds(10)))) {
            assertThatThrownBy(() -> new GoogleCredentials("my-client", token -> jwt).verify("signed"))
                    .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status().value()).isEqualTo(401));
        }
    }

    @Test
    void disabledBeforeDecoderIsCalled() {
        assertThatThrownBy(() -> new GoogleCredentials("", token -> { throw new AssertionError(); }).verify("signed"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code()).isEqualTo("GOOGLE_DISABLED"));
    }
}
