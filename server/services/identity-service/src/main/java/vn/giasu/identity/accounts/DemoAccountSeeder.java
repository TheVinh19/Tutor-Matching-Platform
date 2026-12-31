package vn.giasu.identity.accounts;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import vn.giasu.identity.accounts.Account.Role;

/**
 * Mock login (mục 3): upserts the demo accounts (5 users + 1 CSKH + 55 extra tutors) when env DEMO_PASSWORD is set; no seeding otherwise.
 * Fixed UUIDs so tutor/booking seed data can reference the same accounts.
 * Demo addresses are provisioned as verified.
 */
@Component
@ConditionalOnProperty("demo.password")
class DemoAccountSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoAccountSeeder.class);

    record DemoAccount(UUID id, String email, Role role, String phone) {}

    static final List<DemoAccount> ACCOUNTS = Stream.concat(Stream.of(
            new DemoAccount(UUID.fromString("00000000-0000-0000-0000-000000000001"), "admin@demo.giasu.vn", Role.ADMIN, null),
            new DemoAccount(UUID.fromString("00000000-0000-0000-0000-000000000002"), "tutor1@demo.giasu.vn", Role.TUTOR, "0901000002"),
            new DemoAccount(UUID.fromString("00000000-0000-0000-0000-000000000003"), "tutor2@demo.giasu.vn", Role.TUTOR, "0901000003"),
            new DemoAccount(UUID.fromString("00000000-0000-0000-0000-000000000004"), "learner1@demo.giasu.vn", Role.LEARNER, "0901000004"),
            new DemoAccount(UUID.fromString("00000000-0000-0000-0000-000000000005"), "learner2@demo.giasu.vn", Role.LEARNER, "0901000005"),
            new DemoAccount(UUID.fromString("00000000-0000-0000-0000-000000000006"), "support@demo.giasu.vn", Role.SUPPORT, null)),
            // tutor3..tutor57: profiles seeded by tutor-service R__demo_tutors.sql and R__demo_tutors_search.sql, ids ...0103..0157.
            IntStream.rangeClosed(3, 57).mapToObj(n -> new DemoAccount(
                    UUID.fromString("00000000-0000-0000-0000-000000000%d".formatted(100 + n)),
                    "tutor%d@demo.giasu.vn".formatted(n), Role.TUTOR, "0901000%d".formatted(100 + n)))).toList();

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final String password;

    DemoAccountSeeder(AccountRepository accounts, PasswordEncoder encoder, @Value("${demo.password}") String password) {
        if (password.length() < 8) {
            throw new IllegalStateException("DEMO_PASSWORD must be at least 8 characters");
        }
        this.accounts = accounts;
        this.encoder = encoder;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        String hash = encoder.encode(password); // once: BCrypt is slow on purpose
        ACCOUNTS.forEach(a -> {
            // Changes the stored one, so a restart neither empties what its user filled in nor lets disabled staff back in.
            Account account = accounts.findById(a.id()).orElseGet(() -> new Account(a.id(), a.email(), hash, a.role()));
            account.setPasswordHash(hash); // DEMO_PASSWORD may have changed
            account.verifyEmail();
            if (account.getPhone() == null) account.setPhone(a.phone());
            accounts.save(account);
        });
        log.info("Demo accounts ready: {}", ACCOUNTS.size());
    }
}
