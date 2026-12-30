package vn.giasu.tutor.profiles;

import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/** Pictures of tutors. Uploading makes nothing public: a profile or a revision has to name the picture. */
@Component
class Photos {
    enum Kind { AVATAR, COVER }
    record Photo(UUID accountId, byte[] data, boolean isPublic) {}

    /** Named by the profile, or by the last revision while it waits or, sent back, can still be sent again. */
    private static final String UNUSED = """
            NOT EXISTS (SELECT 1 FROM tutor_profiles p WHERE p.account_id = f.account_id AND f.id IN (p.avatar_id, p.cover_id))
            AND NOT EXISTS (SELECT 1 FROM profile_revisions r WHERE r.id = (SELECT max(id) FROM profile_revisions WHERE account_id = f.account_id)
                AND r.status IN ('PENDING', 'REJECTED') AND f.id IN (r.avatar_id, r.cover_id))""";

    private final JdbcClient jdbc;

    Photos(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Takes the place of an earlier upload of this kind that nothing uses. */
    UUID add(UUID accountId, Kind kind, byte[] jpeg) {
        jdbc.sql("DELETE FROM tutor_photos f WHERE f.account_id = ? AND f.kind = ? AND " + UNUSED).params(accountId, kind.name()).update();
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO tutor_photos (id, account_id, kind, data) VALUES (?, ?, ?, ?)").params(id, accountId, kind.name(), jpeg).update();
        return id;
    }

    boolean delete(UUID accountId, UUID id) {
        return jdbc.sql("DELETE FROM tutor_photos f WHERE f.account_id = ? AND f.id = ? AND " + UNUSED).params(accountId, id).update() > 0;
    }

    void deleteUnused(UUID accountId) {
        jdbc.sql("DELETE FROM tutor_photos f WHERE f.account_id = ? AND " + UNUSED).param(accountId).update();
    }

    Optional<Photo> find(UUID id) {
        return jdbc.sql("""
                SELECT f.account_id, f.data, EXISTS (SELECT 1 FROM tutor_profiles p WHERE p.account_id = f.account_id AND p.status = 'APPROVED'
                    AND f.id IN (p.avatar_id, p.cover_id)) AS is_public
                FROM tutor_photos f WHERE f.id = ?""").param(id)
                .query((rs, n) -> new Photo(rs.getObject("account_id", UUID.class), rs.getBytes("data"), rs.getBoolean("is_public"))).optional();
    }

    /** Only the tutor's own pictures, each in its own place. */
    void requireOwn(UUID accountId, UUID avatarId, UUID coverId) {
        requireOwn(accountId, avatarId, Kind.AVATAR);
        requireOwn(accountId, coverId, Kind.COVER);
    }

    private void requireOwn(UUID accountId, UUID id, Kind kind) {
        if (id == null) return;
        if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM tutor_photos WHERE id = ? AND account_id = ? AND kind = ?)").params(id, accountId, kind.name())
                .query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PHOTO_NOT_FOUND", "Ảnh không còn trên máy chủ, hãy tải lên lại");
        }
    }
}
