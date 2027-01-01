package vn.giasu.tutor.profiles;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Repository;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** Read/write of tutor_profiles + subjects. Plain SQL: the search needs dynamic EXISTS filters anyway. */
@Repository
public class ProfileStore {
    public enum Mode { ONLINE, OFFLINE, FLEX }
    public enum Status { DRAFT, PENDING, APPROVED, REJECTED }
    public enum Language { VI, EN, ZH, JA, KO, FR, DE }

    public record SubjectLevel(String subjectCode, String levelCode) {}

    /** The part of a profile an admin approves as a whole. */
    public record Content(String fullName, String bio, String experience, String education, String teachingMethod, UUID avatarId, UUID coverId,
                          String headline, Integer teachingSince) {
        static Content of(String fullName, String bio, String experience, String education, String teachingMethod, UUID avatarId, UUID coverId,
                          String headline, Integer teachingSince) {
            if (teachingSince != null && teachingSince > AppTime.today().getYear()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Năm bắt đầu dạy không hợp lệ",
                        List.of(Map.of("field", "teachingSince", "message", "Năm bắt đầu dạy không hợp lệ")));
            }
            return new Content(fullName.strip(), bio.strip(), experience.strip(), education == null ? "" : education.strip(),
                    teachingMethod == null ? "" : teachingMethod.strip(), avatarId, coverId,
                    headline == null ? "" : headline.strip(), teachingSince);
        }
    }

    /** The part an approved tutor may change at once. */
    public record Settings(Mode teachingMode, List<Language> languages, String coverPreset) {}

    /** Where lessons in person are taught, as others may know it. */
    public record Reach(String ward, String province, int radiusKm) {}

    /** The same for the tutor alone: with the point they set out from. */
    public record TravelRange(double lat, double lng, String ward, String province, int radiusKm) {}

    /** reach: null until the tutor has set it. coverPreset: one of the covers the web draws itself, shown while there is no coverId. */
    public record Profile(UUID accountId, @JsonUnwrapped Content content, Mode teachingMode, List<Language> languages, String coverPreset, int rank,
                          Status status, String rejectReason, Instant submittedAt, Instant reviewedAt,
                          List<SubjectLevel> subjects, Reach reach) {
        public String fullName() { return content.fullName(); }

        Profile withDetails(List<SubjectLevel> subjects) {
            return new Profile(accountId, content, teachingMode, languages, coverPreset, rank, status, rejectReason,
                    submittedAt, reviewedAt, subjects, reach);
        }
    }

    public record Evidence(long id, String kind, String title, String url, String note, String status, String rejectReason,
                           java.time.OffsetDateTime createdAt, List<String> subjectCodes) {}

    /** Videos learners may see: approved, and not about a subject the tutor is not approved for. */
    public static final String PUBLIC_VIDEO = """
            v.status = 'APPROVED' AND (v.subject_code IS NULL OR EXISTS (SELECT 1 FROM tutor_subjects vs WHERE vs.account_id = v.account_id
                AND vs.subject_code = v.subject_code AND vs.level_code = v.level_code AND vs.status = 'APPROVED'))""";

    private static final String SELECT = "SELECT * FROM tutor_profiles";

    private final JdbcClient jdbc;
    private final Outbox outbox;

    public ProfileStore(JdbcClient jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    public Optional<Profile> find(UUID accountId) {
        return jdbc.sql(SELECT + " WHERE account_id = ?").param(accountId).query(this::row).optional()
                .map(p -> p.withDetails(subjects(List.of(accountId)).getOrDefault(accountId, List.of())));
    }

    public List<Profile> findAll(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) return List.of();
        return withDetails(jdbc.sql(SELECT + " WHERE account_id IN (:ids)").param("ids", accountIds).query(this::row).list());
    }

    /** TODO: every profile waiting for a decision, sent for the first time or approved with NEW_ITEMS. The others are the statuses. */
    public enum View { TODO, NEW_ITEMS, DRAFT, PENDING, APPROVED, REJECTED }
    /** newItems: approved, with an edit, subject, video or piece of evidence still waiting for a decision. */
    public record QueueRow(UUID accountId, String fullName, Status status, Instant submittedAt, List<SubjectLevel> subjects, boolean newItems) {}
    public record QueuePage(List<QueueRow> items, int page, int size, long total) {}

    private static final String NEW_ITEMS = """
            (p.status = 'APPROVED' AND (EXISTS (SELECT 1 FROM profile_revisions x WHERE x.account_id = p.account_id AND x.status = 'PENDING')
                OR EXISTS (SELECT 1 FROM tutor_subjects x WHERE x.account_id = p.account_id AND x.status = 'PENDING')
                OR EXISTS (SELECT 1 FROM tutor_videos x WHERE x.account_id = p.account_id AND x.status = 'PENDING')
                OR EXISTS (SELECT 1 FROM tutor_evidence x WHERE x.account_id = p.account_id AND x.status = 'PENDING')))""";

    /** For the admin: the longest waiting first, then approved ones by name. name: part of it, whatever the case. */
    public QueuePage queue(View view, String name, int page, int size) {
        String where = switch (view) {
            case TODO -> "(p.status = 'PENDING' OR " + NEW_ITEMS + ")";
            case NEW_ITEMS -> NEW_ITEMS;
            default -> "p.status = '" + view.name() + "'";
        } + " AND position(lower(:name) IN lower(p.full_name)) > 0 ";
        List<QueueRow> rows = jdbc.sql("SELECT p.account_id, p.full_name, p.status, p.submitted_at, " + NEW_ITEMS + " FROM tutor_profiles p WHERE " + where + """
                 ORDER BY p.status = 'APPROVED', CASE WHEN p.status <> 'APPROVED' THEN p.submitted_at END NULLS LAST, p.full_name, p.account_id
                 LIMIT :size OFFSET :offset""").param("name", name).param("size", size).param("offset", (long) page * size)
                .query((rs, n) -> new QueueRow(rs.getObject(1, UUID.class), rs.getString(2), Status.valueOf(rs.getString(3)),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant(), List.of(), rs.getBoolean(5))).list();
        Map<UUID, List<SubjectLevel>> subjects = subjects(rows.stream().map(QueueRow::accountId).toList());
        long total = jdbc.sql("SELECT count(*) FROM tutor_profiles p WHERE " + where).param("name", name).query(Long.class).single();
        return new QueuePage(rows.stream().map(r -> new QueueRow(r.accountId(), r.fullName(), r.status(), r.submittedAt(),
                subjects.getOrDefault(r.accountId(), List.of()), r.newItems())).toList(), page, size, total);
    }

    public List<Profile> withDetails(List<Profile> profiles) {
        List<UUID> ids = profiles.stream().map(Profile::accountId).toList();
        Map<UUID, List<SubjectLevel>> subjects = subjects(ids);
        return profiles.stream()
                .map(p -> p.withDetails(subjects.getOrDefault(p.accountId(), List.of())))
                .toList();
    }

    /** Approved subjects; before the profile itself is approved, everything the tutor declared. */
    Map<UUID, List<SubjectLevel>> subjects(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return jdbc.sql("SELECT s.account_id, s.subject_code, s.level_code FROM tutor_subjects s JOIN tutor_profiles p ON p.account_id = s.account_id"
                        + " WHERE s.account_id IN (:ids) AND (s.status = 'APPROVED' OR p.status <> 'APPROVED') ORDER BY s.subject_code, s.level_code")
                .param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), new SubjectLevel(rs.getString(2), rs.getString(3))))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /** Locks the profile until the transaction ends. */
    Status lock(UUID accountId) {
        return jdbc.sql("SELECT status FROM tutor_profiles WHERE account_id = ? FOR UPDATE").param(accountId).query(Status.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Chưa có hồ sơ"));
    }

    public void upsert(UUID accountId, Content content, Settings settings, List<SubjectLevel> subjects) {
        jdbc.sql("""
                INSERT INTO tutor_profiles (account_id, full_name, teaching_mode, status) VALUES (:id, :name, :mode, 'DRAFT')
                ON CONFLICT (account_id) DO UPDATE SET status = 'DRAFT'""")
                .param("id", accountId).param("name", content.fullName()).param("mode", settings.teachingMode().name()).update();
        saveContent(accountId, content);
        saveSettings(accountId, settings);
        // Subjects that stay keep their decision, so after a rejection the tutor only has to fix what was marked.
        String[] keep = subjects.stream().map(s -> s.subjectCode() + "|" + s.levelCode()).toArray(String[]::new);
        jdbc.sql("DELETE FROM tutor_subjects WHERE account_id = ? AND subject_code || '|' || level_code <> ALL (?)").params(accountId, keep).update();
        subjects.stream().distinct().forEach(s -> jdbc.sql("INSERT INTO tutor_subjects (account_id, subject_code, level_code, status) VALUES (?, ?, ?, 'PENDING') ON CONFLICT DO NOTHING")
                .params(accountId, s.subjectCode(), s.levelCode()).update());
    }

    void saveContent(UUID accountId, Content c) {
        jdbc.sql("""
                UPDATE tutor_profiles SET full_name = ?, bio = ?, experience = ?, education = ?, teaching_method = ?, avatar_id = ?, cover_id = ?,
                    headline = ?, teaching_since = ?, updated_at = app_now() WHERE account_id = ?""")
                .params(c.fullName(), c.bio(), c.experience(), c.education(), c.teachingMethod(), c.avatarId(), c.coverId(),
                        c.headline(), c.teachingSince(), accountId).update();
    }

    void saveSettings(UUID accountId, Settings s) {
        jdbc.sql("UPDATE tutor_profiles SET teaching_mode = ?, languages = ?, cover_preset = ?, updated_at = app_now() WHERE account_id = ?")
                .params(s.teachingMode().name(), s.languages().stream().distinct().map(Enum::name).toArray(String[]::new), s.coverPreset(), accountId).update();
    }

    Optional<TravelRange> travelRange(UUID accountId) {
        return jdbc.sql("""
                SELECT origin_lat AS lat, origin_lng AS lng, origin_ward AS ward, origin_province AS province, travel_radius_km AS radius_km
                FROM tutor_profiles WHERE account_id = ? AND travel_radius_km IS NOT NULL""").param(accountId).query(TravelRange.class).optional();
    }

    /** False without a profile. Plans already sent keep the place they were agreed for. */
    boolean saveTravelRange(UUID accountId, TravelRange r) {
        return jdbc.sql("""
                UPDATE tutor_profiles SET origin_lat = ?, origin_lng = ?, origin_ward = ?, origin_province = ?, travel_radius_km = ?,
                    updated_at = app_now() WHERE account_id = ?""")
                .params(r.lat(), r.lng(), r.ward(), r.province(), r.radiusKm(), accountId).update() > 0;
    }

    /** P12: approved, with a video learners may see. */
    public boolean isPublic(UUID accountId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM tutor_profiles p JOIN tutor_videos v ON v.account_id = p.account_id WHERE p.account_id = ? AND p.status = 'APPROVED' AND "
                + PUBLIC_VIDEO + ")").param(accountId).query(Boolean.class).single();
    }

    /** title: what the tutor calls the item, null when its type says enough. */
    void logDecision(Jwt admin, UUID accountId, String type, String itemId, String title, String status, String reason) {
        jdbc.sql("INSERT INTO item_decisions (account_id, item_type, item_id, status, reason, actor_id, actor_email) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(accountId, type, itemId, status, reason, UUID.fromString(admin.getSubject()), admin.getClaimAsString("email")).update();
        announce(accountId, type, title, status, reason);
    }

    /** Tells the tutor about a decision, in the transaction that makes it. reason: only of a refusal, a note on an approval stays with the admins. */
    public void announce(UUID accountId, String item, String title, String status, String reason) {
        Map<String, Object> payload = new HashMap<>(Map.of("tutorId", accountId, "item", item, "status", status));
        if (title != null && !title.isBlank()) payload.put("title", title);
        if (reason != null && "REJECTED".equals(status)) payload.put("reason", reason);
        outbox.add("tutor.events", accountId.toString(), "REVIEW_DECIDED", payload);
    }

    /** Address of a picture as the web asks for it; null when there is none. */
    public static String photoUrl(UUID id) { return id == null ? null : "/v1/tutors/photos/" + id; }

    /** Conditional status change; returns false if the profile was not in one of the expected statuses (race-safe). */
    public boolean transition(UUID accountId, Collection<Status> from, Status to, UUID actorId, String reason) {
        String timestamps = to == Status.PENDING
                ? "submitted_at = app_now(), reject_reason = NULL"
                : "reviewed_at = app_now(), reviewed_by = :actor, reject_reason = :reason"
                        // Days at the current rank count from the first approval (P10).
                        + (to == Status.APPROVED ? ", rank_since = coalesce(rank_since, app_now())" : "");
        int updated = jdbc.sql("UPDATE tutor_profiles SET status = :to, updated_at = app_now(), " + timestamps
                        + " WHERE account_id = :id AND status IN (:from)")
                .param("to", to.name()).param("id", accountId).param("actor", actorId).param("reason", reason)
                .param("from", from.stream().map(Enum::name).toList())
                .update();
        if (updated == 0) return false;
        String action = switch (to) { case PENDING -> "SUBMIT"; case APPROVED -> "APPROVE"; default -> "REJECT"; };
        jdbc.sql("INSERT INTO approval_history (account_id, action, reason, actor_id) VALUES (?, ?, ?, ?)")
                .params(accountId, action, reason, actorId).update();
        return true;
    }

    public List<Evidence> evidence(UUID accountId) {
        Map<Long, List<String>> subjects = jdbc.sql("""
                SELECT es.evidence_id, es.subject_code FROM evidence_subjects es JOIN tutor_evidence e ON e.id = es.evidence_id
                WHERE e.account_id = ? ORDER BY es.subject_code""").param(accountId)
                .query((rs, n) -> Map.entry(rs.getLong(1), rs.getString(2))).list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return jdbc.sql("SELECT id, kind, title, url, note, status, reject_reason, created_at FROM tutor_evidence WHERE account_id = ? ORDER BY id")
                .param(accountId)
                .query((rs, n) -> new Evidence(rs.getLong("id"), rs.getString("kind"), rs.getString("title"), rs.getString("url"), rs.getString("note"),
                        rs.getString("status"), rs.getString("reject_reason"), rs.getObject("created_at", java.time.OffsetDateTime.class),
                        subjects.getOrDefault(rs.getLong("id"), List.of())))
                .list();
    }

    /** Rank is account-wide and sets the price, so rank 2 entry needs approved degree and experience evidence for every subject taught. */
    public void requireRank2Evidence(UUID accountId, Collection<String> subjectCodes) {
        List<Evidence> approved = evidence(accountId).stream().filter(e -> "APPROVED".equals(e.status())).toList();
        List<String> missing = subjectCodes.stream().distinct()
                .filter(s -> approved.stream().filter(e -> e.subjectCodes().contains(s)).map(Evidence::kind).distinct().count() < 2).toList();
        if (!missing.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "EVIDENCE_REQUIRED",
                    "Hạng 2 đầu vào: mỗi môn cần bằng cấp và kinh nghiệm ≥ 1 năm đã duyệt", missing);
        }
    }

    /** Whoever is approved for a level may teach the lower levels of that subject they declared. */
    public void approveCoveredLevels(UUID accountId) {
        jdbc.sql("""
                UPDATE tutor_subjects s SET status = 'APPROVED', reject_reason = NULL FROM levels l
                WHERE s.account_id = ? AND l.code = s.level_code AND s.status <> 'APPROVED'
                  AND EXISTS (SELECT 1 FROM tutor_subjects a JOIN levels al ON al.code = a.level_code
                      WHERE a.account_id = s.account_id AND a.subject_code = s.subject_code AND a.status = 'APPROVED' AND al.sort_order > l.sort_order)""")
                .param(accountId).update();
    }

    public boolean hasPendingSubjects(UUID accountId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM tutor_subjects WHERE account_id = ? AND status = 'PENDING')")
                .param(accountId).query(Boolean.class).single();
    }

    public record HistoryEntry(String action, String reason, UUID actorId, java.time.OffsetDateTime createdAt) {}

    public List<HistoryEntry> history(UUID accountId) {
        return jdbc.sql("SELECT action, reason, actor_id, created_at FROM approval_history WHERE account_id = ? ORDER BY id")
                .param(accountId).query(HistoryEntry.class).list();
    }

    /** Returns the codes in the request that do not exist in the catalog. */
    public List<String> unknownCodes(List<SubjectLevel> subjects) {
        List<String> unknown = new java.util.ArrayList<>();
        unknown.addAll(missing("subjects", subjects.stream().map(SubjectLevel::subjectCode).toList()));
        unknown.addAll(missing("levels", subjects.stream().map(SubjectLevel::levelCode).toList()));
        return unknown;
    }

    /** Returns "SUBJECT|TIEU_HOC" pairs whose subject is not allowed at primary level. */
    public List<String> notPrimarySchool(List<SubjectLevel> subjects) {
        List<String> codes = subjects.stream().filter(s -> "TIEU_HOC".equals(s.levelCode())).map(SubjectLevel::subjectCode).distinct().toList();
        if (codes.isEmpty()) return List.of();
        return jdbc.sql("SELECT code FROM subjects WHERE code IN (:codes) AND NOT primary_school").param("codes", codes)
                .query(String.class).list().stream().map(c -> c + "|TIEU_HOC").toList();
    }

    private List<String> missing(String table, List<String> codes) {
        if (codes.isEmpty()) return List.of();
        List<String> found = jdbc.sql("SELECT code FROM " + table + " WHERE code IN (:codes)").param("codes", codes).query(String.class).list();
        return codes.stream().filter(c -> !found.contains(c)).distinct().toList();
    }

    public Profile row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Profile(rs.getObject("account_id", UUID.class), content(rs), Mode.valueOf(rs.getString("teaching_mode")),
                java.util.Arrays.stream((String[]) rs.getArray("languages").getArray()).map(Language::valueOf).toList(), rs.getString("cover_preset"), rs.getInt("rank"),
                Status.valueOf(rs.getString("status")), rs.getString("reject_reason"),
                instant(rs, "submitted_at"), instant(rs, "reviewed_at"), List.of(), reach(rs));
    }

    private static Reach reach(java.sql.ResultSet rs) throws java.sql.SQLException {
        Integer km = rs.getObject("travel_radius_km", Integer.class);
        return km == null ? null : new Reach(rs.getString("origin_ward"), rs.getString("origin_province"), km);
    }

    static Content content(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Content(rs.getString("full_name"), rs.getString("bio"), rs.getString("experience"), rs.getString("education"), rs.getString("teaching_method"),
                rs.getObject("avatar_id", UUID.class), rs.getObject("cover_id", UUID.class), rs.getString("headline"), rs.getObject("teaching_since", Integer.class));
    }

    static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        java.sql.Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
