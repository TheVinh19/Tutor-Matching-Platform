package vn.giasu.identity.authentication;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;
import vn.giasu.identity.accounts.Account;

/** Callers serialize mutations for each account by locking its row in the enclosing transaction. */
@Component
public class EmailCodes {
    enum Purpose { VERIFY, RESET, FACEBOOK }

    static final class InvalidCode extends ApiException {
        InvalidCode() {
            super(HttpStatus.BAD_REQUEST, "INVALID_CODE", "Mã không hợp lệ hoặc đã hết hạn");
        }
    }

    private record StoredCode(String hash, Instant expiresAt, int attempts) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final Mailer mailer;
    private final SecureRandom random = new SecureRandom();

    EmailCodes(JdbcTemplate jdbc, PasswordEncoder encoder, Mailer mailer) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.mailer = mailer;
    }

    void issue(Account account, Purpose purpose) {
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String hash = encoder.encode(code);
        // Do the password hash even for a missing/restricted RESET account so the request has similar cost.
        if (account == null) return;
        Instant now = Instant.now();
        int changed = jdbc.update("""
                INSERT INTO email_codes(account_id, purpose, code_hash, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (account_id, purpose) DO UPDATE
                SET code_hash = EXCLUDED.code_hash, created_at = EXCLUDED.created_at,
                    expires_at = EXCLUDED.expires_at, attempts = 0
                WHERE email_codes.created_at <= ?
                """, account.getId(), purpose.name(), hash, Timestamp.from(now),
                Timestamp.from(now.plus(Duration.ofMinutes(10))), Timestamp.from(now.minusSeconds(60)));
        if (changed == 0) {
            if (purpose == Purpose.VERIFY) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "CODE_RESEND_TOO_SOON", "Vui lòng chờ 60 giây trước khi gửi lại mã");
            }
            return;
        }
        String subject = purpose == Purpose.VERIFY ? "Xác minh email Gia Sư" : "Đặt lại mật khẩu Gia Sư";
        if (purpose == Purpose.FACEBOOK) subject = "Xác nhận liên kết Facebook với Lumi";
        mailer.sendAfterCommit(account.getEmail(), subject, "Mã của bạn là " + code + ". Mã có hiệu lực trong 10 phút.");
    }

    void consume(UUID accountId, Purpose purpose, String code) {
        var stored = jdbc.query("""
                SELECT code_hash, expires_at, attempts FROM email_codes WHERE account_id = ? AND purpose = ?
                """, (row, index) -> new StoredCode(row.getString(1), row.getTimestamp(2).toInstant(), row.getInt(3)),
                accountId, purpose.name()).stream().findFirst().orElseThrow(InvalidCode::new);
        if (stored.attempts() >= 5 || !stored.expiresAt().isAfter(Instant.now())) throw new InvalidCode();
        if (!encoder.matches(code, stored.hash())) {
            jdbc.update("UPDATE email_codes SET attempts = attempts + 1 WHERE account_id = ? AND purpose = ?",
                    accountId, purpose.name());
            throw new InvalidCode();
        }
        jdbc.update("DELETE FROM email_codes WHERE account_id = ? AND purpose = ?", accountId, purpose.name());
    }

    void clear(UUID accountId) {
        jdbc.update("DELETE FROM email_codes WHERE account_id = ?", accountId);
    }
}
