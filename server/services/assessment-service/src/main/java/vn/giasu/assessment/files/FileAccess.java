package vn.giasu.assessment.files;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.PrivateFile;

/**
 * Who may read a file: whoever uploaded it, and the other side of a class once it was released, handed in or returned to them. Everybody else,
 * staff included, is told that there is no such file. A new feature adds its rule here, not an endpoint of its own.
 */
@Component
class FileAccess {
    /** Released materials. :share empty = any place that still gives it to this learner. */
    private static final String SHARED = """
            EXISTS (SELECT 1 FROM file_uses u JOIN material_shares s ON s.version_id = u.ref_id
                    WHERE u.file_id = :file AND u.kind = 'VERSION' AND s.learner_id = :caller AND s.released_at IS NOT NULL AND s.revoked_at IS NULL
                      AND (CAST(:share AS uuid) IS NULL OR s.id = :share)""";

    private final JdbcClient jdbc;

    FileAccess(JdbcClient jdbc) { this.jdbc = jdbc; }

    void requireRead(UUID file, UUID caller, UUID share) {
        if (!allowed("f.owner_id = :caller OR " + SHARED + ")", file, caller, share)) throw PrivateFile.notFound();
    }

    /** Materials are downloaded through one share, which must allow it. */
    void requireDownload(UUID file, UUID caller, UUID share) {
        if (!allowed("f.owner_id = :caller OR CAST(:share AS uuid) IS NOT NULL AND " + SHARED + " AND s.can_download)", file, caller, share)) throw PrivateFile.notFound();
    }

    private boolean allowed(String rule, UUID file, UUID caller, UUID share) {
        return jdbc.sql("SELECT count(*) FROM files f WHERE f.id = :file AND (" + rule + ")").param("file", file).param("caller", caller).param("share", share)
                .query(Long.class).single() > 0;
    }
}
