package vn.giasu.assessment.files;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/** Stored files and where they are used. Only `use` ties a file to something, and only a file of the caller's own. */
@Component
public class Blobs {
    public enum Use { VERSION, TEMPLATE, LESSON, HOMEWORK_QUESTION, HOMEWORK_REFERENCE, HOMEWORK_SOLUTION, DRAFT, SUBMISSION, GRADE_DRAFT, GRADE,
                      EXAM_DRAFT, IMPORT, QUESTION, EXAM, EXAM_SOLUTION, EXAM_ANSWER, EXAM_MARKED, PRACTICE, PRACTICE_SOLUTION }

    public record StoredFile(UUID id, String name, String mime, long size) {}
    public record FileRef(@NotNull UUID fileId, @Size(max = 500) String note) {}
    /** purged: the content is gone, the name is all there is. */
    public record UsedFile(UUID id, String name, String mime, long size, String note, boolean purged) {}

    private static final Set<Use> PART_OF_EXAM = Set.of(Use.EXAM_DRAFT, Use.QUESTION, Use.EXAM, Use.EXAM_SOLUTION);

    private final JdbcClient jdbc;
    private final Quotas quotas;

    Blobs(JdbcClient jdbc, Quotas quotas) {
        this.jdbc = jdbc;
        this.quotas = quotas;
    }

    /** The same clientId again gives the file stored the first time. */
    @Transactional
    public StoredFile store(UUID owner, String role, UUID clientId, PrivateFile f) {
        quotas.lock();
        Optional<StoredFile> before = jdbc.sql("SELECT id, name, mime, size FROM files WHERE owner_id = ? AND client_id = ?").params(owner, clientId)
                .query(StoredFile.class).optional();
        if (before.isPresent()) {
            if (jdbc.sql("SELECT purged_at IS NOT NULL FROM files WHERE id = ?").param(before.get().id()).query(Boolean.class).single()) throw PrivateFile.purged();
            return before.get();
        }
        quotas.requireRoom(owner, role, f.data().length);
        return jdbc.sql("INSERT INTO files (owner_id, client_id, name, mime, size, sha256, data) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id, name, mime, size")
                .params(owner, clientId, f.name(), f.mime(), f.data().length, sha256(f.data()), f.data()).query(StoredFile.class).single();
    }

    /**
     * Replaces the files of one place, in the caller's transaction. Each must belong to `owner` and still have its content: being able to read a
     * file is not enough to pass it on. The lock keeps a cleanup from taking a file away meanwhile.
     */
    public void use(UUID owner, Use kind, UUID ref, List<FileRef> files) {
        List<FileRef> wanted = files == null ? List.of() : files;
        Set<UUID> ids = new HashSet<>();
        for (FileRef f : wanted) if (!ids.add(f.fileId())) throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_TWICE", "Một tệp bị chọn hai lần");
        if (!ids.isEmpty()) {
            boolean change = kind == Use.IMPORT || PART_OF_EXAM.contains(kind); // the stronger lock at once: two that hold the weaker one would wait for each other
            if (change) same(ids);
            List<UUID> own = jdbc.sql("SELECT id FROM files WHERE id IN (:ids) AND owner_id = :owner AND purged_at IS NULL ORDER BY id FOR SHARE")
                    .param("ids", ids).param("owner", owner).query(UUID.class).list();
            if (own.size() != ids.size()) throw PrivateFile.notFound();
        }
        if (kind == Use.IMPORT) {
            same(ids);
            jdbc.sql("UPDATE files SET source_at = coalesce(source_at, app_now()) WHERE id IN (:ids)").param("ids", ids).update();
        } else if (PART_OF_EXAM.contains(kind)) {
            Set<UUID> added = new HashSet<>(ids);
            list(kind, ref).forEach(f -> added.remove(f.id())); // what is there already does not keep the tutor from changing the rest
            refuseSources(added);
        }
        release(kind, ref);
        for (int i = 0; i < wanted.size(); i++) {
            jdbc.sql("INSERT INTO file_uses (kind, ref_id, file_id, position, note) VALUES (?, ?, ?, ?, ?)")
                    .params(kind.name(), ref, wanted.get(i).fileId(), i, wanted.get(i).note() == null ? "" : wanted.get(i).note().strip()).update();
        }
    }

    /** The same files at another place, for what was copied on the server from something already checked. */
    public void copy(Use from, UUID fromRef, Use to, UUID toRef) {
        if (PART_OF_EXAM.contains(to)) refuseSources(Set.copyOf(list(from, fromRef).stream().map(UsedFile::id).toList()));
        jdbc.sql("""
                INSERT INTO file_uses (kind, ref_id, file_id, position, note)
                SELECT ?, ?, u.file_id, u.position, u.note FROM file_uses u WHERE u.kind = ? AND u.ref_id = ?""").params(to.name(), toRef, from.name(), fromRef).update();
    }

    /** A file an exam was read from may hold the answers, so neither it nor another upload of the same file may become part of an exam. */
    private void refuseSources(Set<UUID> ids) {
        List<String> names = same(ids);
        if (!names.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "SOURCE_FILE", "Tệp \"" + names.getFirst() + "\" là đề gốc đã nhập, có thể chứa đáp án nên không đưa vào đề được");
    }

    /** Locks these files and every other upload of the same content by the same owner, so an import and an exam cannot both take it. Returns the names of the sources among them. */
    private List<String> same(Set<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        record Locked(String name, boolean source) {}
        return jdbc.sql("""
                SELECT f.name, f.source_at IS NOT NULL AS source FROM files f
                WHERE EXISTS (SELECT 1 FROM files x WHERE x.id IN (:ids) AND x.owner_id = f.owner_id AND x.sha256 = f.sha256) ORDER BY f.id FOR UPDATE OF f""")
                .param("ids", ids).query(Locked.class).list().stream().filter(Locked::source).map(Locked::name).toList();
    }

    /** The place counts again after its class had expired. False when a content is gone already. */
    public boolean revive(Use kind, UUID ref) {
        List<Boolean> gone = jdbc.sql("""
                SELECT f.purged_at IS NOT NULL FROM file_uses u JOIN files f ON f.id = u.file_id
                WHERE u.kind = ? AND u.ref_id = ? AND u.expired_at IS NOT NULL ORDER BY f.id FOR SHARE OF f""").params(kind.name(), ref).query(Boolean.class).list();
        if (gone.contains(true)) return false;
        if (!gone.isEmpty()) jdbc.sql("UPDATE file_uses SET expired_at = NULL WHERE kind = ? AND ref_id = ?").params(kind.name(), ref).update();
        return true;
    }

    public void release(Use kind, UUID ref) { jdbc.sql("DELETE FROM file_uses WHERE kind = ? AND ref_id = ?").params(kind.name(), ref).update(); }

    public List<UsedFile> list(Use kind, UUID ref) {
        return jdbc.sql("""
                SELECT f.id, f.name, f.mime, f.size, u.note, f.purged_at IS NOT NULL AS purged FROM file_uses u JOIN files f ON f.id = u.file_id
                WHERE u.kind = ? AND u.ref_id = ? ORDER BY u.position""").params(kind.name(), ref).query(UsedFile.class).list();
    }

    /** Takes the content of those files that nothing uses any more, as far as the class of each use has not expired. Returns how many went. */
    @Transactional
    public int purgeUnused(Collection<UUID> ids) {
        if (ids.isEmpty()) return 0;
        // First the lock, then the question: a use added in between would not be seen by a single statement.
        jdbc.sql("SELECT id FROM files WHERE id IN (:ids) ORDER BY id FOR UPDATE").param("ids", ids).query(UUID.class).list();
        return jdbc.sql("""
                UPDATE files f SET data = NULL, purged_at = app_now() WHERE f.id IN (:ids) AND f.purged_at IS NULL
                  AND NOT EXISTS (SELECT 1 FROM file_uses u WHERE u.file_id = f.id AND u.expired_at IS NULL)""").param("ids", ids).update();
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
