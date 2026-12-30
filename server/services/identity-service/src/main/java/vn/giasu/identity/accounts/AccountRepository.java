package vn.giasu.identity.accounts;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AccountRepository extends JpaRepository<Account, UUID> {
    Optional<Account> findByEmail(String email);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Account> findByFacebookSubject(String facebookSubject);
    Optional<Account> findByUsername(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.email = :email")
    Optional<Account> lockByEmail(String email);

    @Modifying
    @Query(value = """
        INSERT INTO accounts(id, username, email, password_hash, role)
        VALUES (:id, :username, :email, :passwordHash, :role)
        ON CONFLICT DO NOTHING
        """, nativeQuery = true)
    int insertIfAvailable(UUID id, String username, String email, String passwordHash, String role);
}
