package vn.giasu.tutor.profiles;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.profiles.ProfileStore.Content;
import vn.giasu.tutor.profiles.ProfileStore.Status;

/**
 * Edits of an approved profile. The profile stays approved and public as it was until an admin approves exactly the revision they read.
 * Every change locks the profile first, so of two at the same time the second sees what the first did.
 */
@Component
public class Revisions {
    public record Revision(long id, String status, String rejectReason, OffsetDateTime createdAt, OffsetDateTime reviewedAt, Content content) {}

    private final JdbcClient jdbc;
    private final ProfileStore store;
    private final Photos photos;

    Revisions(JdbcClient jdbc, ProfileStore store, Photos photos) {
        this.jdbc = jdbc;
        this.store = store;
        this.photos = photos;
    }

    /** What the tutor still has to know about: the revision that waits, or the last one if it was sent back. */
    public Optional<Revision> open(UUID accountId) {
        return jdbc.sql("SELECT * FROM profile_revisions WHERE account_id = ? ORDER BY id DESC LIMIT 1").param(accountId).query(Revisions::row).optional()
                .filter(r -> "PENDING".equals(r.status()) || "REJECTED".equals(r.status()));
    }

    /** Which edit was the last and what became of it; changes whenever one is sent, replaced, withdrawn or decided. */
    public String version(UUID accountId) {
        return jdbc.sql("SELECT id || '-' || status FROM profile_revisions WHERE account_id = ? ORDER BY id DESC LIMIT 1").param(accountId)
                .query(String.class).optional().orElse("0");
    }

    /** What the tutor changes starts from what they saw. If that is no longer so, a refused picture or the other tab's text would be sent unseen. */
    private void requireSeen(UUID accountId, String seen) {
        if (seen != null && !seen.equals(version(accountId))) {
            throw new ApiException(HttpStatus.CONFLICT, "REVISION_CHANGED", "Bản sửa vừa được thay, thu hồi hoặc xử lý ở nơi khác. Hãy xem lại nội dung mới nhất");
        }
    }

    /**
     * Replaces the one waiting, under a new id: an admin who is reading the old one cannot approve what they have not seen.
     * seen: the version the tutor started from; null is not checked.
     */
    @Transactional
    void send(UUID accountId, Content c, String seen) {
        if (store.lock(accountId) != Status.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_NOT_APPROVED", "Hồ sơ chưa được duyệt: sửa trực tiếp trong hồ sơ giảng dạy");
        }
        requireSeen(accountId, seen);
        photos.requireOwn(accountId, c.avatarId(), c.coverId());
        if (c.equals(store.find(accountId).orElseThrow().content())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_CHANGES", "Nội dung giống bản đang công khai");
        }
        close(accountId);
        jdbc.sql("""
                INSERT INTO profile_revisions (account_id, full_name, bio, experience, education, teaching_method, avatar_id, cover_id, headline, teaching_since)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(accountId, c.fullName(), c.bio(), c.experience(), c.education(), c.teachingMethod(), c.avatarId(), c.coverId(),
                        c.headline(), c.teachingSince()).update();
        photos.deleteUnused(accountId);
    }

    @Transactional
    void withdraw(UUID accountId, String seen) {
        store.lock(accountId);
        requireSeen(accountId, seen);
        if (close(accountId) == 0) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Không có bản sửa nào đang chờ duyệt");
        photos.deleteUnused(accountId);
    }

    /** Also out of an edit that shows the same picture, or approving that edit would bring it back. */
    @Transactional
    void removePhoto(UUID accountId, Photos.Kind kind) {
        if (store.lock(accountId) == Status.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_LOCKED", "Hồ sơ đang chờ duyệt, không sửa được");
        }
        String column = kind == Photos.Kind.AVATAR ? "avatar_id" : "cover_id";
        jdbc.sql("UPDATE profile_revisions r SET " + column + " = NULL FROM tutor_profiles p WHERE p.account_id = ? AND r.account_id = p.account_id AND r." + column
                + " = p." + column).param(accountId).update();
        jdbc.sql("UPDATE tutor_profiles SET " + column + " = NULL, updated_at = app_now() WHERE account_id = ?").param(accountId).update();
        photos.deleteUnused(accountId);
    }

    private int close(UUID accountId) {
        return jdbc.sql("UPDATE profile_revisions SET status = 'WITHDRAWN' WHERE account_id = ? AND status = 'PENDING'").param(accountId).update();
    }

    /** reason: null to approve. approval_history is left alone: "new tutor" and the newest-first order count from the first approval in it. */
    @Transactional
    void decide(Jwt admin, long id, String reason) {
        UUID accountId = jdbc.sql("SELECT account_id FROM profile_revisions WHERE id = ?").param(id).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REVISION_NOT_FOUND", "Không tìm thấy bản sửa"));
        store.lock(accountId);
        String to = reason == null ? "APPROVED" : "REJECTED";
        Content content = jdbc.sql("""
                UPDATE profile_revisions SET status = ?, reject_reason = ?, reviewed_by = ?, reviewed_at = app_now()
                WHERE id = ? AND status = 'PENDING' RETURNING *""")
                .params(to, reason, TutorProfileController.id(admin), id).query(Revisions::row).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "REVISION_CHANGED", "Bản sửa này đã được thay, thu hồi hoặc xử lý. Hãy xem lại nội dung mới nhất"))
                .content();
        if (reason == null) store.saveContent(accountId, content);
        photos.deleteUnused(accountId);
        store.logDecision(admin, accountId, "REVISION", String.valueOf(id), null, to, reason);
    }

    private static Revision row(ResultSet rs, int n) throws SQLException {
        return new Revision(rs.getLong("id"), rs.getString("status"), rs.getString("reject_reason"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("reviewed_at", OffsetDateTime.class), ProfileStore.content(rs));
    }
}
