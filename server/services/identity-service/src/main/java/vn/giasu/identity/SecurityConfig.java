package vn.giasu.identity;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import vn.giasu.common.security.ApiSecurity;
import vn.giasu.common.security.StaffAccounts;
import vn.giasu.identity.accounts.Account;
import vn.giasu.identity.accounts.AccountRepository;
@Configuration
class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return ApiSecurity.stateless(http).authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/identity/auth/**").permitAll()
                .requestMatchers("/api/v1/identity/internal/**").hasRole("SERVICE")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll()).build();
    }
    @Bean
    StaffAccounts staffAccounts(AccountRepository accounts) {
        return new StaffAccounts(id -> accounts.findById(id).filter(a -> a.getStatus() == Account.Status.ACTIVE).isPresent(), Duration.ZERO);
    }
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
}
