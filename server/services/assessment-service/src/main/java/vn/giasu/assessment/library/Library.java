package vn.giasu.assessment.library;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.StoredFile;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.library.ItemContent.Checked;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/** What a tutor collected: files, links, lesson plan templates and homework templates. */
@Component
public class Library {
    /** file: null for a link, or when its content was let go. */
    public record Version(UUID id, int no, String url, StoredFile file) {}
    public record Item(UUID id, UUID folderId, String kind, String title, String description, String source, String subjectCode, String levelCode, UUID topicId,
                       List<String> tags, boolean starred, boolean inLibrary, JsonNode content, int revision, long size, OffsetDateTime createdAt,
                       OffsetDateTime updatedAt, OffsetDateTime deletedAt, OffsetDateTime purgedAt, Version version) {}
    /** How much would notice if the item went. */
    public record Uses(int classes, int lessons, int homework) {}
    record Page(List<Item> items, long total) {}
    record Filter(UUID folder, boolean anyFolder, String kind, String q, String subject, String level, String tag, boolean starred, boolean trash, String sort, int page) {}
    /** Null: not given. */
    public record Fields(String title, String description, String source, String subjectCode, String levelCode, UUID topicId, List<String> tags, Boolean starred) {}

    static final int PAGE = 40;
    /** Only the web over https, and no name or password before the host. */
    public static final String LINK = "https://[^\\s/?#@]+([/?#]\\S*)?";
    static final String OLD = "deleted_at <= app_now() - interval '30 days'";
    private static final String SELECT = """
            SELECT i.*, v.id AS version_id, v.no, v.url, f.id AS file_id, f.name AS file_name, f.mime, f.size AS file_size FROM library_items i
            LEFT JOIN LATERAL (SELECT id, no, url FROM item_versions WHERE item_id = i.id ORDER BY no DESC LIMIT 1) v ON true
            LEFT JOIN file_uses u ON u.kind = 'VERSION' AND u.ref_id = v.id LEFT JOIN files f ON f.id = u.file_id AND f.purged_at IS NULL""";
    static final String STRAY = " AND NOT i.in_library AND NOT EXISTS (SELECT 1 FROM material_shares s WHERE s.item_id = i.id)";
    private static final Map<String, String> SORTS = Map.of("updated", "i.updated_at DESC", "name", "lower(i.title)", "size", "i.size DESC");

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Blobs blobs;
    private final Topics topics;
    private final Map<String, ItemContent> contents;

    Library(JdbcClient jdbc, JsonMapper json, Blobs blobs, Topics topics, List<ItemContent> contents) {
        this.jdbc = jdbc;
        this.json = json;
        this.blobs = blobs;
        this.topics = topics;
        this.contents = contents.stream().collect(Collectors.toMap(ItemContent::kind, Function.identity()));
    }

    /** Also one in the bin, not one that is gone. */
    public Item item(UUID id, UUID tutor) {
        return jdbc.sql(SELECT + " WHERE i.id = ? AND i.tutor_id = ? AND i.purged_at IS NULL").params(id, tutor).query((rs, n) -> item(rs, true)).optional().orElseThrow(Library::notFound);
    }

    List<UsedFile> files(UUID id, UUID tutor) { return blobs.list(Use.TEMPLATE, item(id, tutor).id()); }

    /** For giving it to a class: not from the bin. Keeps the item from being purged until the caller's transaction ends. */
    public Item forUse(UUID id, UUID tutor) {
        jdbc.sql("SELECT id FROM library_items WHERE id = ? AND tutor_id = ? AND deleted_at IS NULL AND purged_at IS NULL FOR SHARE").params(id, tutor)
                .query(UUID.class).optional().orElseThrow(Library::notFound);
        return revived(item(id, tutor));
    }

    /** A file whose classes were all over has a user again, so the year begins anew. */
    private Item revived(Item i) {
        if (i.version() != null && !blobs.revive(Use.VERSION, i.version().id())) throw PrivateFile.purged();
        return i;
    }

    /** Also of items that are gone by now, as far as they are this tutor's. */
    public Map<UUID, Item> known(Collection<UUID> ids, UUID tutor) {
        Map<UUID, Item> found = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql(SELECT + " WHERE i.tutor_id = :tutor AND i.id IN (:ids)").param("tutor", tutor).param("ids", ids).query((rs, n) -> item(rs, false)).list()
                    .forEach(i -> found.put(i.id(), i));
        }
        return found;
    }

    Page list(UUID tutor, Filter f) {
        StringBuilder where = new StringBuilder(" WHERE i.tutor_id = :tutor AND i.purged_at IS NULL");
        where.append(f.trash() ? " AND i.deleted_with = i.id" : " AND i.deleted_at IS NULL AND i.in_library");
        if (!f.trash() && !f.anyFolder()) where.append(f.folder() == null ? " AND i.folder_id IS NULL" : " AND i.folder_id = :folder");
        if (f.kind() != null) where.append(" AND i.kind = :kind");
        if (f.q() != null && !f.q().isBlank()) where.append(" AND (position(lower(:q) IN lower(i.title)) > 0 OR lower(:q) = ANY (i.tags))");
        if (f.subject() != null) where.append(" AND i.subject_code = :subject");
        if (f.level() != null) where.append(" AND i.level_code = :level");
        if (f.tag() != null) where.append(" AND lower(:tag) = ANY (i.tags)");
        if (f.starred()) where.append(" AND i.starred");
        Map<String, Object> params = new HashMap<>();
        params.put("tutor", tutor);
        params.put("folder", f.folder());
        params.put("kind", f.kind());
        params.put("q", f.q() == null ? null : f.q().strip());
        params.put("subject", f.subject());
        params.put("level", f.level());
        params.put("tag", f.tag());
        params.put("limit", PAGE);
        params.put("skip", f.page() * PAGE);
        String order = SORTS.getOrDefault(f.sort(), SORTS.get("updated"));
        List<Item> items = jdbc.sql(SELECT + where + " ORDER BY " + order + ", i.id LIMIT :limit OFFSET :skip").params(params).query((rs, n) -> item(rs, false)).list();
        return new Page(items, jdbc.sql("SELECT count(*) FROM library_items i" + where).params(params).query(Long.class).single());
    }

    /** id: made by the browser, so the same click sent twice adds one item. */
    @Transactional
    public Item create(UUID tutor, UUID id, String kind, UUID folder, Fields f, boolean inLibrary, UUID file, String url, JsonNode content) {
        boolean template = content(kind, content) != null;
        Checked checked = template ? contents.get(kind).check(content, tutor) : null;
        requireFolder(folder, tutor);
        requireTopic(f.subjectCode(), f.levelCode(), f.topicId());
        int added = jdbc.sql("""
                INSERT INTO library_items (id, tutor_id, folder_id, kind, title, description, source, subject_code, level_code, topic_id, tags, starred, in_library, content)
                VALUES (?, ?, ?, ?, ?, coalesce(?, ''), coalesce(?, ''), ?, ?, ?, ?::text[], ?, ?, ?::jsonb) ON CONFLICT (id) DO NOTHING""")
                .params(id, tutor, folder, kind, f.title().strip(), f.description(), f.source(), f.subjectCode(), f.levelCode(), f.topicId(), tags(f.tags()),
                        Boolean.TRUE.equals(f.starred()), inLibrary, template ? json.writeValueAsString(checked.content()) : null).update();
        if (added == 0) return item(id, tutor);
        if (template) blobs.use(tutor, Use.TEMPLATE, id, checked.files());
        else addVersion(id, kind, tutor, file, url);
        return item(id, tutor);
    }

    /** revision: the one the page showed. Templates are changed in place. */
    @Transactional
    public Item update(UUID id, UUID tutor, int revision, Fields f, JsonNode content) {
        Item now = lock(id, tutor);
        if (now.revision() != revision) throw new ApiException(HttpStatus.CONFLICT, "ITEM_CHANGED", "Mục này vừa được sửa ở nơi khác. Tải lại trang để xem bản mới nhất");
        String subject = f.subjectCode() == null ? now.subjectCode() : blankToNull(f.subjectCode());
        String level = f.levelCode() == null ? now.levelCode() : blankToNull(f.levelCode());
        // The page always sends the three together, so no topic means none.
        UUID topic = f.subjectCode() == null && f.levelCode() == null && f.topicId() == null ? now.topicId() : f.topicId();
        if (topic != null && !topic.equals(now.topicId())) requireTopic(subject, level, topic);
        String text = null;
        if (content != null) {
            if (now.content() == null) throw badContent();
            Checked checked = contents.get(now.kind()).check(content, tutor);
            text = json.writeValueAsString(checked.content());
            blobs.use(tutor, Use.TEMPLATE, id, checked.files());
        }
        jdbc.sql("""
                UPDATE library_items SET title = coalesce(?, title), description = coalesce(?, description), source = coalesce(?, source), subject_code = ?, level_code = ?,
                    topic_id = ?, tags = coalesce(?::text[], tags), starred = coalesce(?, starred), content = coalesce(?::jsonb, content), revision = revision + 1,
                    updated_at = app_now() WHERE id = ?""")
                .params(f.title() == null ? null : f.title().strip(), f.description(), f.source(), subject, level, topic, f.tags() == null ? null : tags(f.tags()),
                        f.starred(), text, id).update();
        return item(id, tutor);
    }

    @Transactional
    Item move(UUID id, UUID tutor, UUID folder) {
        lock(id, tutor);
        requireFolder(folder, tutor);
        jdbc.sql("UPDATE library_items SET folder_id = ? WHERE id = ?").params(folder, id).update();
        return item(id, tutor);
    }

    /** Classes keep the version they have until the tutor says otherwise. */
    @Transactional
    Item newVersion(UUID id, UUID tutor, UUID file, String url) {
        Item now = lock(id, tutor);
        if (now.content() != null) throw badContent();
        addVersion(id, now.kind(), tutor, file, url);
        jdbc.sql("UPDATE library_items SET revision = revision + 1, updated_at = app_now() WHERE id = ?").param(id).update();
        return item(id, tutor);
    }

    /** The same file, stored once. */
    @Transactional
    Item copy(UUID id, UUID tutor, UUID copyId) {
        Item from = forUse(id, tutor);
        int added = jdbc.sql("""
                INSERT INTO library_items (id, tutor_id, folder_id, kind, title, description, source, subject_code, level_code, topic_id, tags, content, size)
                SELECT ?, tutor_id, folder_id, kind, left('Bản sao của ' || title, 160), description, source, subject_code, level_code, topic_id, tags, content, size
                FROM library_items WHERE id = ? ON CONFLICT (id) DO NOTHING""").params(copyId, id).update();
        if (added == 1 && from.version() != null) {
            UUID version = jdbc.sql("INSERT INTO item_versions (item_id, no, url) VALUES (?, 1, ?) RETURNING id").params(copyId, from.version().url()).query(UUID.class).single();
            blobs.copy(Use.VERSION, from.version().id(), Use.VERSION, version);
        } else if (added == 1) {
            blobs.copy(Use.TEMPLATE, id, Use.TEMPLATE, copyId);
        }
        return item(copyId, tutor);
    }

    @Transactional
    void trash(UUID id, UUID tutor) {
        lock(id, tutor);
        jdbc.sql("UPDATE library_items SET deleted_at = app_now(), deleted_with = id WHERE id = ? AND deleted_at IS NULL").param(id).update();
    }

    @Transactional
    Item restore(UUID id, UUID tutor) {
        lock(id, tutor);
        jdbc.sql("""
                UPDATE library_items i SET deleted_at = NULL, deleted_with = NULL,
                    folder_id = (SELECT id FROM library_folders WHERE id = i.folder_id AND deleted_at IS NULL) WHERE id = ?""").param(id).update();
        return item(id, tutor);
    }

    @Transactional
    void purge(UUID id, UUID tutor) {
        if (lock(id, tutor).deletedAt() == null) throw new ApiException(HttpStatus.CONFLICT, "NOT_IN_TRASH", "Chỉ xóa hẳn được mục đã ở trong thùng rác");
        purge(id);
    }

    /** The item leaves the library for good. A version a class still has keeps its file, and the row keeps the title for that class. */
    @Transactional
    void purge(UUID id) {
        // The same lock a share takes: it sees the item, or this sees the share.
        if (jdbc.sql("SELECT id FROM library_items WHERE id = ? AND purged_at IS NULL AND deleted_at IS NOT NULL FOR UPDATE").param(id).query(UUID.class).optional().isEmpty()) return;
        List<UUID> files = jdbc.sql("""
                DELETE FROM file_uses WHERE kind = 'TEMPLATE' AND ref_id = :id OR kind = 'VERSION' AND ref_id IN
                    (SELECT v.id FROM item_versions v WHERE v.item_id = :id AND NOT EXISTS (SELECT 1 FROM material_shares s WHERE s.version_id = v.id))
                RETURNING file_id""").param("id", id).query(UUID.class).list();
        jdbc.sql("UPDATE library_items SET purged_at = app_now() WHERE id = ?").param(id).update();
        blobs.purgeUnused(files);
    }

    /** When its 30 days are over; asked again under the lock, as the tutor may just have taken it back. */
    @Transactional
    void purgeOld(UUID id) {
        if (jdbc.sql("SELECT id FROM library_items WHERE id = ? AND " + OLD + " FOR UPDATE").param(id).query(UUID.class).optional().isPresent()) purge(id);
    }

    /** A file meant for one class only that no class got, or that was taken out again before it was released: nobody can see it, and it counts. */
    @Transactional
    void purgeStray(UUID id) {
        jdbc.sql("SELECT id FROM library_items WHERE id = ? FOR UPDATE").param(id).query(UUID.class).optional();
        if (jdbc.sql("UPDATE library_items i SET deleted_at = app_now(), deleted_with = id WHERE id = ? AND deleted_at IS NULL" + STRAY).param(id).update() == 1) purge(id);
    }

    /** For the plan of a lesson, which keeps its materials also when they left the library. file: the one the plan holds. */
    public Item forLesson(UUID id, UUID tutor, UUID file) {
        jdbc.sql("SELECT id FROM library_items WHERE id = ? AND tutor_id = ? FOR SHARE").params(id, tutor).query(UUID.class).optional().orElseThrow(Library::notFound);
        Item i = known(List.of(id), tutor).get(id);
        if (i.version() != null) blobs.revive(Use.VERSION, i.version().id());
        if (i.purgedAt() == null || i.version() == null || i.version().file() != null || file == null) return i;
        blobs.use(tutor, Use.VERSION, i.version().id(), List.of(new FileRef(file, null)));
        return known(List.of(id), tutor).get(id);
    }

    /** Puts a file that was given to a class directly into the library. */
    @Transactional
    public Item keep(UUID id, UUID tutor, UUID folder) {
        revived(lock(id, tutor));
        requireFolder(folder, tutor);
        jdbc.sql("UPDATE library_items SET in_library = true, folder_id = ?, updated_at = app_now() WHERE id = ?").params(folder, id).update();
        return item(id, tutor);
    }

    Uses uses(UUID id, UUID tutor) {
        item(id, tutor);
        return jdbc.sql("""
                SELECT (SELECT count(DISTINCT course_id) FROM material_shares WHERE item_id = :id AND revoked_at IS NULL)::int AS classes,
                       (SELECT count(*) FROM session_lessons WHERE tutor_id = :tutor AND (source_item_id = :id OR position(:text IN content::text) > 0))::int
                       + (SELECT count(*) FROM library_items WHERE tutor_id = :tutor AND kind = 'LESSON' AND purged_at IS NULL AND position(:text IN content::text) > 0)::int AS lessons,
                       (SELECT count(*) FROM homework WHERE source_item_id = :id)::int AS homework""").param("id", id).param("tutor", tutor).param("text", id.toString()).query(Uses.class).single();
    }

    private void addVersion(UUID item, String kind, UUID tutor, UUID file, String url) {
        boolean link = "LINK".equals(kind);
        if (link ? url == null || file != null : file == null || url != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_INVALID", link ? "Hãy nhập liên kết" : "Hãy chọn một tệp");
        }
        UUID version = jdbc.sql("INSERT INTO item_versions (item_id, no, url) SELECT ?, coalesce(max(no), 0) + 1, ? FROM item_versions WHERE item_id = ? RETURNING id")
                .params(item, url, item).query(UUID.class).single();
        if (link) return;
        blobs.use(tutor, Use.VERSION, version, List.of(new FileRef(file, null)));
        jdbc.sql("UPDATE library_items SET size = (SELECT size FROM files WHERE id = ?) WHERE id = ?").params(file, item).update();
    }

    private Item lock(UUID id, UUID tutor) {
        jdbc.sql("SELECT id FROM library_items WHERE id = ? AND tutor_id = ? AND purged_at IS NULL FOR UPDATE").params(id, tutor).query(UUID.class).optional().orElseThrow(Library::notFound);
        return item(id, tutor);
    }

    private void requireFolder(UUID folder, UUID tutor) {
        if (folder != null && jdbc.sql("SELECT id FROM library_folders WHERE id = ? AND tutor_id = ? AND deleted_at IS NULL FOR SHARE").params(folder, tutor)
                .query(UUID.class).optional().isEmpty()) throw Folders.notFound();
    }

    private void requireTopic(String subject, String level, UUID topic) {
        if (topic != null) topics.require(topic, subject, level);
    }

    private JsonNode content(String kind, JsonNode content) {
        boolean template = contents.containsKey(kind);
        if (template != (content != null)) throw badContent();
        return content;
    }

    /** Lower case, each once: the search compares them as they are. */
    private static String[] tags(List<String> tags) {
        return tags == null ? new String[0] : tags.stream().map(t -> t.strip().toLowerCase()).filter(t -> !t.isEmpty()).distinct().toArray(String[]::new);
    }

    private static String blankToNull(String s) { return s.isBlank() ? null : s; }

    private Item item(ResultSet rs, boolean withContent) throws SQLException {
        UUID version = rs.getObject("version_id", UUID.class);
        UUID file = rs.getObject("file_id", UUID.class);
        String content = withContent ? rs.getString("content") : null;
        return new Item(rs.getObject("id", UUID.class), rs.getObject("folder_id", UUID.class), rs.getString("kind"), rs.getString("title"), rs.getString("description"),
                rs.getString("source"), rs.getString("subject_code"), rs.getString("level_code"), rs.getObject("topic_id", UUID.class),
                Arrays.asList((String[]) rs.getArray("tags").getArray()), rs.getBoolean("starred"), rs.getBoolean("in_library"), content == null ? null : json.readTree(content),
                rs.getInt("revision"), rs.getLong("size"), rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class),
                rs.getObject("deleted_at", OffsetDateTime.class), rs.getObject("purged_at", OffsetDateTime.class),
                version == null ? null : new Version(version, rs.getInt("no"), rs.getString("url"),
                        file == null ? null : new StoredFile(file, rs.getString("file_name"), rs.getString("mime"), rs.getLong("file_size"))));
    }

    public static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND", "Không tìm thấy mục này trong kho"); }

    private static ApiException badContent() { return new ApiException(HttpStatus.BAD_REQUEST, "CONTENT_INVALID", "Nội dung không hợp với loại mục này"); }
}
