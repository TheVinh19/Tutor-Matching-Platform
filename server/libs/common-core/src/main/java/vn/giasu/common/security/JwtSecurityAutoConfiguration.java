package vn.giasu.common.security;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import vn.giasu.common.web.ApiExceptionHandler;

/** Every servlet service validates the HS256 token issued by identity-service with the shared JWT_SECRET. */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableMethodSecurity
@Import(ApiExceptionHandler.class)
public class JwtSecurityAutoConfiguration {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record AccountState(String status) {}

    @Bean
    @ConditionalOnMissingBean
    SecretKey jwtSecretKey(@Value("${JWT_SECRET:}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be set and at least 32 bytes long");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    @ConditionalOnMissingBean
    JwtDecoder jwtDecoder(SecretKey key, StaffAccounts staff) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(JwtValidators.createDefaultWithIssuer(JwtIssuer.ISSUER), token ->
                StaffAccounts.ROLE.equals(token.getClaimAsString(JwtIssuer.ROLE_CLAIM)) && !staff.active(UUID.fromString(token.getSubject()))
                        ? OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Staff account disabled", null)) : OAuth2TokenValidatorResult.success()));
        return decoder;
    }

    /** identity-service has its own, on its accounts. */
    @Bean
    @ConditionalOnMissingBean
    StaffAccounts staffAccounts(InternalClients clients, @Value("${IDENTITY_SERVICE_URL:}") String identityUrl) {
        if (identityUrl.isEmpty()) {
            LoggerFactory.getLogger(StaffAccounts.class).warn("IDENTITY_SERVICE_URL is not set: a disabled staff account works here until its token ends");
            return new StaffAccounts(id -> true, Duration.ZERO);
        }
        RestClient identity = clients.create(identityUrl, Duration.ofSeconds(2));
        return new StaffAccounts(id -> {
            try {
                AccountState account = identity.get().uri("/api/v1/identity/internal/accounts/{id}/support-view", id).retrieve().body(AccountState.class);
                return account != null && "ACTIVE".equals(account.status());
            } catch (HttpClientErrorException.NotFound e) {
                return false;
            }
        }, Duration.ofSeconds(30));
    }

    @Bean
    @ConditionalOnMissingBean
    JwtIssuer jwtIssuer(SecretKey key) {
        return new JwtIssuer(key);
    }

    @Bean
    @ConditionalOnMissingBean
    InternalClients internalClients(JwtIssuer issuer, @Value("${spring.application.name:service}") String serviceName) {
        return new InternalClients(issuer, serviceName);
    }

    /** Maps claim role=TUTOR to authority ROLE_TUTOR so hasRole('TUTOR') works. */
    @Bean
    @ConditionalOnMissingBean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtIssuer.ROLE_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
