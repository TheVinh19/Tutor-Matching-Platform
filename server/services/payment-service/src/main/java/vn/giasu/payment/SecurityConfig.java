package vn.giasu.payment;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import vn.giasu.common.security.ApiSecurity;
@Configuration
class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return ApiSecurity.stateless(http).authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                // Partner webhooks carry no JWT: WebhookController rejects any body without a valid HMAC signature.
                .requestMatchers("/api/v1/payments/webhooks/**").permitAll()
                .requestMatchers("/api/v1/payments/internal/**").hasRole("SERVICE")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll()).build();
    }
}
