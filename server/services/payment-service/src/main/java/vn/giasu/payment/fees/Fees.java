package vn.giasu.payment.fees;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What Lumi keeps of each session (TASK 6.9.2). A change applies to new invoices only: every invoice keeps the rate it was made with. */
@Service
public class Fees {
    public record Change(int percent, Integer oldPercent, UUID changedBy, OffsetDateTime changedAt) {}

    private final JdbcClient jdbc;

    Fees(JdbcClient jdbc) { this.jdbc = jdbc; }

    public int current() { return jdbc.sql("SELECT percent FROM fee_settings ORDER BY id DESC LIMIT 1").query(Integer.class).single(); }

    @Transactional
    public void change(int percent, UUID admin) {
        jdbc.sql("LOCK TABLE fee_settings IN SHARE ROW EXCLUSIVE MODE").update(); // two admins at once: each change knows the one before it
        int old = current();
        if (old == percent) return;
        jdbc.sql("INSERT INTO fee_settings (percent, old_percent, changed_by) VALUES (?, ?, ?)").params(percent, old, admin).update();
    }

    /** Newest first. */
    public List<Change> history() {
        return jdbc.sql("SELECT percent, old_percent, changed_by, changed_at FROM fee_settings ORDER BY id DESC").query(Change.class).list();
    }

    /** Rounded to the đồng, half up; the fee is whatever remains, so both always add up to the amount. */
    public static long tutorShare(long amount, int feePercent) { return (amount * (100 - feePercent) + 50) / 100; }
}
