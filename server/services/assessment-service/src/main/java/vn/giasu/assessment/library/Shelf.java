package vn.giasu.assessment.library;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/** What the exams and questions of a tutor share with the rest of the library: a folder, tags, a star and the bin. Callers check whose it is and lock it. */
@Component
public class Shelf {
    public enum Kind {
        EXAM("exam_drafts", "tutor_id", "title"), QUESTION("questions", "owner_tutor_id", "content");

        final String table, owner, text;

        Kind(String table, String owner, String text) {
            this.table = table;
            this.owner = owner;
            this.text = text;
        }
    }

    public static final String TOP = "top";
    /** The id of a folder, or "top". */
    public static final String PLACE = TOP + "|[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";

    /** topicId, difficulty: of an exam, that it has such a question. */
    public record Filter(@Pattern(regexp = PLACE) String folderId, @Size(max = 30) String tag, String subject, String level, Integer grade, UUID topicId, Integer difficulty,
                         Boolean starred, Boolean trash, @Size(max = 200) String q) {
        public boolean bin() { return Boolean.TRUE.equals(trash); }
    }
    /** Null: not given. */
    public record Place(String folderId, List<String> tags, Boolean starred) {
        public boolean empty() { return folderId == null && tags == null && starred == null; }
    }

    private final JdbcClient jdbc;

    Shelf(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** SQL: WHERE over the table of this kind as i. What it compares with goes into params. */
    public String where(Kind kind, UUID tutor, Filter f, Map<String, Object> params) {
        StringBuilder sql = new StringBuilder(" WHERE i." + kind.owner + " = :tutor AND " + (f.bin() ? "i.deleted_with = i.id" : "i.deleted_at IS NULL"));
        params.put("tutor", tutor);
        if (f.folderId() != null && !f.bin()) sql.append(f.folderId().equals(TOP) ? " AND i.folder_id IS NULL" : with(" AND i.folder_id = :folder", "folder", UUID.fromString(f.folderId()), params));
        if (f.tag() != null) sql.append(with(" AND lower(:tag) = ANY (i.tags)", "tag", f.tag().strip(), params));
        if (f.subject() != null) sql.append(with(" AND i.subject_code = :subject", "subject", f.subject(), params));
        if (f.level() != null) sql.append(with(" AND i.level_code = :level", "level", f.level(), params));
        if (f.grade() != null) sql.append(with(" AND i.grade = :grade", "grade", f.grade(), params));
        if (Boolean.TRUE.equals(f.starred())) sql.append(" AND i.starred");
        if (f.q() != null && !f.q().isBlank()) sql.append(with(" AND (strpos(lower(i." + kind.text + "), lower(:q)) > 0 OR lower(:q) = ANY (i.tags))", "q", f.q().strip(), params));
        if (f.topicId() != null || f.difficulty() != null) {
            String one = (f.topicId() == null ? "" : with(" AND x.topic_id = :topic", "topic", f.topicId(), params))
                    + (f.difficulty() == null ? "" : with(" AND x.difficulty = :difficulty", "difficulty", f.difficulty(), params));
            sql.append(kind == Kind.EXAM ? " AND EXISTS (SELECT 1 FROM draft_questions x WHERE x.draft_id = i.id" + one + ")" : one.replace("x.", "i."));
        }
        return sql.toString();
    }

    private static String with(String sql, String name, Object value, Map<String, Object> params) {
        params.put(name, value);
        return sql;
    }

    public void put(Kind kind, UUID id, UUID tutor, Place p) {
        if (p.empty()) return;
        UUID folder = p.folderId() == null || p.folderId().equals(TOP) ? null : UUID.fromString(p.folderId());
        requireFolder(folder, tutor);
        jdbc.sql("UPDATE " + kind.table + " SET folder_id = CASE WHEN ? THEN ?::uuid ELSE folder_id END, tags = coalesce(?::text[], tags), starred = coalesce(?::boolean, starred) WHERE id = ?")
                .params(p.folderId() != null, folder, p.tags() == null ? null : Library.tags(p.tags()), p.starred(), id).update();
    }

    public void requireFolder(UUID folder, UUID tutor) {
        if (folder != null && jdbc.sql("SELECT id FROM library_folders WHERE id = ? AND tutor_id = ? AND deleted_at IS NULL FOR SHARE").params(folder, tutor)
                .query(UUID.class).optional().isEmpty()) throw Folders.notFound();
    }

    public void trash(Kind kind, UUID id) { jdbc.sql("UPDATE " + kind.table + " SET deleted_at = app_now(), deleted_with = id WHERE id = ? AND deleted_at IS NULL").param(id).update(); }

    /** At the top when its own folder is gone. */
    public void restore(Kind kind, UUID id) {
        jdbc.sql("UPDATE " + kind.table + " i SET deleted_at = NULL, deleted_with = NULL, folder_id = (SELECT f.id FROM library_folders f WHERE f.id = i.folder_id AND f.deleted_at IS NULL) WHERE i.id = ?")
                .param(id).update();
    }

    /** Whether its 30 days in the bin are over, asked under a lock: the tutor may just have taken it back. */
    public boolean old(Kind kind, UUID id) { return jdbc.sql("SELECT id FROM " + kind.table + " WHERE id = ? AND deleted_with = id AND " + Library.OLD + " FOR UPDATE").param(id).query(UUID.class).optional().isPresent(); }

    List<UUID> old(Kind kind) { return jdbc.sql("SELECT id FROM " + kind.table + " WHERE deleted_with = id AND " + Library.OLD).query(UUID.class).list(); }

    /** What went into the bin with this folder. */
    List<UUID> gone(Kind kind, UUID folder, UUID tutor) {
        return jdbc.sql("SELECT id FROM " + kind.table + " WHERE deleted_with = ? AND " + kind.owner + " = ? ORDER BY id").params(folder, tutor).query(UUID.class).list();
    }

    public static void requireInBin(Object deletedAt) {
        if (Objects.isNull(deletedAt)) throw new ApiException(HttpStatus.CONFLICT, "NOT_IN_TRASH", "Chỉ xóa hẳn được mục đã ở trong thùng rác");
    }
}
