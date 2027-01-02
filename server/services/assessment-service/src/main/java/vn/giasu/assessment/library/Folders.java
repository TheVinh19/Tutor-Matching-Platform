package vn.giasu.assessment.library;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.drafts.DraftLibrary;
import vn.giasu.assessment.library.Shelf.Kind;
import vn.giasu.assessment.questions.PrivateQuestions;
import vn.giasu.common.web.ApiException;

/** Folders of a library. Every change first locks the tutor's tree, so two moves at once cannot make a circle. */
@Component
class Folders {
    record Folder(UUID id, UUID parentId, String name, boolean starred, int items, int exams, int questions, OffsetDateTime deletedAt) {}

    private static final int MAX_DEPTH = 5;
    private static final int MAX_FOLDERS = 500;
    private static final List<String> IN_FOLDERS = List.of("library_items", Kind.EXAM.table, Kind.QUESTION.table);
    private static final String SELECT = """
            SELECT f.id, f.parent_id, f.name, f.starred, f.deleted_at,
                   (SELECT count(*) FROM library_items i WHERE i.folder_id = f.id AND i.deleted_at IS NOT DISTINCT FROM f.deleted_at AND i.purged_at IS NULL)::int AS items,
                   (SELECT count(*) FROM exam_drafts i WHERE i.folder_id = f.id AND i.deleted_at IS NOT DISTINCT FROM f.deleted_at)::int AS exams,
                   (SELECT count(*) FROM questions i WHERE i.folder_id = f.id AND i.deleted_at IS NOT DISTINCT FROM f.deleted_at)::int AS questions
            FROM library_folders f""";
    /** The folder :id and everything below it. */
    private static final String BRANCH = """
            WITH RECURSIVE branch AS (SELECT id, 1 AS depth FROM library_folders WHERE id = :id
                UNION ALL SELECT f.id, b.depth + 1 FROM library_folders f JOIN branch b ON f.parent_id = b.id) """;

    private final JdbcClient jdbc;
    private final Library library;
    private final Shelf shelf;
    private final DraftLibrary exams;
    private final PrivateQuestions questions;

    Folders(JdbcClient jdbc, Library library, Shelf shelf, DraftLibrary exams, PrivateQuestions questions) {
        this.jdbc = jdbc;
        this.library = library;
        this.shelf = shelf;
        this.exams = exams;
        this.questions = questions;
    }

    /** trash: only the folders that were deleted themselves, not what went with them. */
    List<Folder> list(UUID tutor, boolean trash) {
        return jdbc.sql(SELECT + " WHERE f.tutor_id = ? AND " + (trash ? "f.deleted_with = f.id" : "f.deleted_at IS NULL") + " ORDER BY f.starred DESC, lower(f.name), f.id")
                .param(tutor).query(Folder.class).list();
    }

    @Transactional
    Folder create(UUID tutor, UUID id, String name, UUID parent) {
        lock(tutor);
        if (jdbc.sql("SELECT count(*) FROM library_folders WHERE tutor_id = ?").param(tutor).query(Integer.class).single() >= MAX_FOLDERS) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_FOLDERS", "Mỗi kho có tối đa " + MAX_FOLDERS + " thư mục");
        }
        requirePlace(tutor, parent, 1);
        jdbc.sql("INSERT INTO library_folders (id, tutor_id, parent_id, name) VALUES (?, ?, ?, ?) ON CONFLICT (id) DO NOTHING").params(id, tutor, parent, name.strip()).update();
        return get(id, tutor);
    }

    @Transactional
    Folder update(UUID tutor, UUID id, String name, Boolean starred) {
        lock(tutor);
        live(id, tutor);
        jdbc.sql("UPDATE library_folders SET name = coalesce(?, name), starred = coalesce(?, starred) WHERE id = ?").params(name == null ? null : name.strip(), starred, id).update();
        return get(id, tutor);
    }

    @Transactional
    Folder move(UUID tutor, UUID id, UUID parent) {
        lock(tutor);
        live(id, tutor);
        if (parent != null && jdbc.sql(BRANCH + "SELECT count(*) FROM branch WHERE id = :parent").param("id", id).param("parent", parent).query(Long.class).single() > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FOLDER_LOOP", "Không thể chuyển thư mục vào chính nó hoặc thư mục con của nó");
        }
        requirePlace(tutor, parent, jdbc.sql(BRANCH + "SELECT max(depth) FROM branch").param("id", id).query(Integer.class).single());
        jdbc.sql("UPDATE library_folders SET parent_id = ? WHERE id = ?").params(parent, id).update();
        return get(id, tutor);
    }

    /** The folder and everything in it that is not in the bin already. */
    @Transactional
    void trash(UUID tutor, UUID id) {
        lock(tutor);
        live(id, tutor);
        trashIn(id); // before the folders, in the order in which others lock them
        jdbc.sql(BRANCH + "UPDATE library_folders SET deleted_at = app_now(), deleted_with = :id WHERE deleted_at IS NULL AND id IN (SELECT id FROM branch)").param("id", id).update();
        trashIn(id); // and what was being put into them while this waited for the folders
    }

    private void trashIn(UUID id) {
        for (String table : IN_FOLDERS) {
            jdbc.sql(BRANCH + "UPDATE " + table + " SET deleted_at = app_now(), deleted_with = :id WHERE deleted_at IS NULL AND folder_id IN (SELECT id FROM branch)").param("id", id).update();
        }
    }

    /** Brings back what went with it; at the top when its own place is gone. */
    @Transactional
    Folder restore(UUID tutor, UUID id) {
        lock(tutor);
        deleted(id, tutor);
        jdbc.sql("UPDATE library_folders f SET parent_id = (SELECT p.id FROM library_folders p WHERE p.id = f.parent_id AND p.deleted_at IS NULL) WHERE f.id = ?").param(id).update();
        jdbc.sql("UPDATE library_folders SET deleted_at = NULL, deleted_with = NULL WHERE deleted_with = ? AND tutor_id = ?").params(id, tutor).update();
        jdbc.sql("UPDATE library_items SET deleted_at = NULL, deleted_with = NULL WHERE deleted_with = ? AND tutor_id = ? AND purged_at IS NULL").params(id, tutor).update();
        for (Kind kind : Kind.values()) {
            jdbc.sql("UPDATE " + kind.table + " SET deleted_at = NULL, deleted_with = NULL WHERE deleted_with = ? AND " + kind.owner + " = ?").params(id, tutor).update();
        }
        return get(id, tutor);
    }

    @Transactional
    void purge(UUID tutor, UUID id) {
        lock(tutor);
        deleted(id, tutor);
        empty(tutor, id);
    }

    /** When its 30 days are over; asked again under the lock, as the tutor may just have taken it back. */
    @Transactional
    void purgeOld(UUID id) {
        UUID tutor = jdbc.sql("SELECT tutor_id FROM library_folders WHERE id = ?").param(id).query(UUID.class).optional().orElse(null);
        if (tutor == null) return;
        lock(tutor);
        if (jdbc.sql("SELECT count(*) FROM library_folders WHERE id = ? AND deleted_with = id AND " + Library.OLD).param(id).query(Long.class).single() > 0) empty(tutor, id);
    }

    /** What was put into the bin before the folder went stays there on its own. The id of a folder comes from the browser: it may be that of somebody's item. */
    private void empty(UUID tutor, UUID id) {
        jdbc.sql("SELECT id FROM library_items WHERE deleted_with = ? AND tutor_id = ? AND purged_at IS NULL ORDER BY id").params(id, tutor).query(UUID.class).list().forEach(library::purge);
        shelf.gone(Kind.EXAM, id, tutor).forEach(exams::purge);
        shelf.gone(Kind.QUESTION, id, tutor).forEach(questions::purge);
        jdbc.sql("DELETE FROM library_folders WHERE deleted_with = ? AND tutor_id = ?").params(id, tutor).update();
    }

    private Folder get(UUID id, UUID tutor) { return jdbc.sql(SELECT + " WHERE f.id = ? AND f.tutor_id = ?").params(id, tutor).query(Folder.class).optional().orElseThrow(Folders::notFound); }

    private void live(UUID id, UUID tutor) { if (get(id, tutor).deletedAt() != null) throw notFound(); }

    private void deleted(UUID id, UUID tutor) {
        get(id, tutor);
        if (jdbc.sql("SELECT count(*) FROM library_folders WHERE id = ? AND deleted_with = id").param(id).query(Long.class).single() == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_IN_TRASH", "Chỉ làm được với thư mục đã ở trong thùng rác");
        }
    }

    /** height: how many levels go there. */
    private void requirePlace(UUID tutor, UUID parent, int height) {
        int above = 0;
        if (parent != null) {
            live(parent, tutor);
            above = jdbc.sql("""
                    WITH RECURSIVE up AS (SELECT parent_id FROM library_folders WHERE id = ? UNION ALL SELECT f.parent_id FROM library_folders f JOIN up ON f.id = up.parent_id)
                    SELECT count(*) FROM up""").param(parent).query(Integer.class).single();
        }
        if (above + height > MAX_DEPTH) throw new ApiException(HttpStatus.BAD_REQUEST, "FOLDER_TOO_DEEP", "Thư mục lồng nhau tối đa " + MAX_DEPTH + " cấp");
    }

    private void lock(UUID tutor) { jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('library:' || ?, 0))").param(tutor.toString()).query((rs, n) -> 0).list(); }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "FOLDER_NOT_FOUND", "Không tìm thấy thư mục"); }
}
