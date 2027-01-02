package vn.giasu.assessment.files;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/** How much each account, and everybody together, may store. A file counts once however often it is used. */
@Component
class Quotas {
    record Usage(long usedBytes, long maxBytes) {}

    private final JdbcClient jdbc;
    private final long tutorMax;
    private final long learnerMax;
    private final long totalMax;

    Quotas(JdbcClient jdbc, @Value("${coursework.files.tutor-bytes:524288000}") long tutorMax, @Value("${coursework.files.learner-bytes:209715200}") long learnerMax,
           @Value("${coursework.files.max-total-bytes:3221225472}") long totalMax) {
        this.jdbc = jdbc;
        this.tutorMax = tutorMax;
        this.learnerMax = learnerMax;
        this.totalMax = totalMax;
    }

    /** One upload at a time, for everybody: otherwise two accounts could both take the last of the room. */
    void lock() { jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('coursework files', 0))").query((rs, n) -> 0).list(); }

    void requireRoom(UUID account, String role, long bytes) {
        Usage u = usage(account, role);
        if (u.usedBytes() + bytes > u.maxBytes()) {
            throw new ApiException(HttpStatus.CONFLICT, "QUOTA_FULL", "Bạn đã dùng hết dung lượng lưu tệp. Hãy xóa hẳn tệp không cần trong thùng rác rồi thử lại", u);
        }
        long all = jdbc.sql("SELECT coalesce(sum(size), 0) FROM files WHERE purged_at IS NULL").query(Long.class).single();
        if (all + bytes > totalMax) throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "STORAGE_FULL", "Hệ thống tạm hết chỗ lưu tệp. Bạn vui lòng thử lại sau");
    }

    Usage usage(UUID account, String role) {
        long used = jdbc.sql("SELECT coalesce(sum(size), 0) FROM files WHERE owner_id = ? AND purged_at IS NULL").param(account).query(Long.class).single();
        long max = jdbc.sql("SELECT max_bytes FROM file_quotas WHERE account_id = ?").param(account).query(Long.class).optional()
                .orElse("LEARNER".equals(role) ? learnerMax : tutorMax);
        return new Usage(used, max);
    }

    void set(UUID account, long maxBytes, UUID admin) {
        jdbc.sql("""
                INSERT INTO file_quotas (account_id, max_bytes, updated_by) VALUES (?, ?, ?)
                ON CONFLICT (account_id) DO UPDATE SET max_bytes = excluded.max_bytes, updated_by = excluded.updated_by, updated_at = app_now()""")
                .params(account, maxBytes, admin).update();
    }
}
