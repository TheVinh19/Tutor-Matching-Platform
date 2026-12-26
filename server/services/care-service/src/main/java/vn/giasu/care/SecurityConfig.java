package vn.giasu.care;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import vn.giasu.common.security.ApiSecurity;
@Configuration
class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return ApiSecurity.stateless(http).authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/care/faqs").permitAll() // the /help page, before signing in
                .requestMatchers("/api/v1/care/internal/**").hasRole("SERVICE")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll()).build();
    }
}
