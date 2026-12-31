package vn.giasu.identity.accounts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The learner's own profile and pictures. Who may read what is decided by the controllers. */
@Component
public class LearnerProfiles {
    public enum LearnerKind { SELF, CHILD }
    public enum Mode { ONLINE, OFFLINE }
    public enum PhotoKind { AVATAR, COVER }

    /** coverPreset: one of the covers the web draws itself, used while there is no uploaded one. */
    public record Profile(String headline, String bio, String area, LearnerKind learnerKind, String studentName, Integer grade, String goal,
                          List<String> interests, Mode preferredMode, String coverPreset, String hobbies, String school) {
        static final Profile EMPTY = new Profile(null, null, null, null, null, null, null, List.of(), null, null, null, null);
    }
    public record Look(UUID avatarId, UUID coverId, String coverPreset) {}
    /** What the tutor will see; booking-service keeps a copy with the request. */
    public record Snapshot(String fullName, LearnerKind learnerKind, String studentName, Integer grade, String goal, String area, UUID avatarId) {}

    private final JdbcClient jdbc;

    LearnerProfiles(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Profile get(UUID account) {
        return jdbc.sql("SELECT * FROM learner_profiles WHERE account_id = ?").param(account)
                .query((rs, n) -> new Profile(rs.getString("headline"), rs.getString("bio"), rs.getString("area"), kind(rs), rs.getString("student_name"), rs.getObject("grade", Integer.class),
                        rs.getString("goal"), List.of((String[]) rs.getArray("interests").getArray()),
                        rs.getString("preferred_mode") == null ? null : Mode.valueOf(rs.getString("preferred_mode")), rs.getString("cover_preset"),
                        rs.getString("hobbies"), rs.getString("school")))
                .optional().orElse(Profile.EMPTY);
    }

    /** The top of the profile, saved together with the account in one transaction. */
    public void saveTop(UUID account, String headline, String area) {
        jdbc.sql("""
                INSERT INTO learner_profiles (account_id, headline, area) VALUES (?, ?, ?)
                ON CONFLICT (account_id) DO UPDATE SET headline = excluded.headline, area = excluded.area, updated_at = now()""")
                .params(account, headline, area).update();
    }

    /** Everything but the headline, which belongs to saveTop. */
    public void save(UUID account, Profile p) {
        jdbc.sql("""
                INSERT INTO learner_profiles (account_id, bio, area, learner_kind, student_name, grade, goal, interests, preferred_mode, cover_preset, hobbies, school)
                VALUES (:account, :bio, :area, :kind, :student, :grade, :goal, :interests, :mode, :cover, :hobbies, :school)
                ON CONFLICT (account_id) DO UPDATE SET bio = excluded.bio, area = excluded.area, learner_kind = excluded.learner_kind,
                    student_name = excluded.student_name, grade = excluded.grade, goal = excluded.goal, interests = excluded.interests,
                    preferred_mode = excluded.preferred_mode, cover_preset = excluded.cover_preset, hobbies = excluded.hobbies, school = excluded.school,
                    updated_at = now()""")
                .param("account", account).param("bio", p.bio()).param("area", p.area()).param("kind", p.learnerKind() == null ? null : p.learnerKind().name())
                .param("student", p.studentName()).param("grade", p.grade()).param("goal", p.goal()).param("interests", p.interests().toArray(String[]::new))
                .param("mode", p.preferredMode() == null ? null : p.preferredMode().name()).param("cover", p.coverPreset())
                .param("hobbies", p.hobbies()).param("school", p.school()).update();
    }

    public Look look(UUID account) {
        return jdbc.sql("""
                SELECT (SELECT id FROM account_photos WHERE account_id = :account AND kind = 'AVATAR') AS avatar,
                       (SELECT id FROM account_photos WHERE account_id = :account AND kind = 'COVER') AS cover,
                       (SELECT cover_preset FROM learner_profiles WHERE account_id = :account) AS preset""").param("account", account)
                .query((rs, n) -> new Look(rs.getObject("avatar", UUID.class), rs.getObject("cover", UUID.class), rs.getString("preset"))).single();
    }

    public Optional<Snapshot> snapshot(UUID account) {
        return jdbc.sql("""
                SELECT a.full_name, p.learner_kind, p.student_name, p.grade, p.goal, p.area, f.id AS avatar_id
                FROM accounts a LEFT JOIN learner_profiles p ON p.account_id = a.id
                    LEFT JOIN account_photos f ON f.account_id = a.id AND f.kind = 'AVATAR' WHERE a.id = ? AND a.role = 'LEARNER'""").param(account)
                .query((rs, n) -> new Snapshot(rs.getString("full_name"), kind(rs), rs.getString("student_name"), rs.getObject("grade", Integer.class),
                        rs.getString("goal"), rs.getString("area"), rs.getObject("avatar_id", UUID.class))).optional();
    }

    public Optional<byte[]> photo(UUID account, PhotoKind kind) {
        return jdbc.sql("SELECT data FROM account_photos WHERE account_id = ? AND kind = ?").params(account, kind.name())
                .query((rs, n) -> rs.getBytes("data")).optional();
    }

    /** The avatar while it is still this one. */
    public Optional<byte[]> avatar(UUID account, UUID id) {
        return jdbc.sql("SELECT data FROM account_photos WHERE account_id = ? AND id = ? AND kind = 'AVATAR'").params(account, id)
                .query((rs, n) -> rs.getBytes("data")).optional();
    }

    public void putPhoto(UUID account, PhotoKind kind, byte[] jpeg) {
        jdbc.sql("""
                INSERT INTO account_photos (id, account_id, kind, data) VALUES (?, ?, ?, ?)
                ON CONFLICT (account_id, kind) DO UPDATE SET id = excluded.id, data = excluded.data, created_at = now()""")
                .params(UUID.randomUUID(), account, kind.name(), jpeg).update();
    }

    /** Only while there is none: the learner may have chosen one meanwhile. */
    public void addAvatar(UUID account, byte[] jpeg) {
        jdbc.sql("INSERT INTO account_photos (id, account_id, kind, data) VALUES (?, ?, 'AVATAR', ?) ON CONFLICT (account_id, kind) DO NOTHING")
                .params(UUID.randomUUID(), account, jpeg).update();
    }

    public void removePhoto(UUID account, PhotoKind kind) {
        jdbc.sql("DELETE FROM account_photos WHERE account_id = ? AND kind = ?").params(account, kind.name()).update();
    }

    /** Account to id of its avatar; accounts without one are left out. */
    public Map<UUID, UUID> avatars(List<UUID> accounts) {
        if (accounts.isEmpty()) return Map.of();
        return jdbc.sql("SELECT account_id, id FROM account_photos WHERE kind = 'AVATAR' AND account_id IN (:ids)").param("ids", accounts)
                .query((rs, n) -> Map.entry(rs.getObject("account_id", UUID.class), rs.getObject("id", UUID.class))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Groups of these accounts with the same phone number. */
    public List<List<UUID>> sharedPhones(List<UUID> accounts) {
        return jdbc.sql("SELECT array_agg(id ORDER BY id) FROM accounts WHERE id IN (:ids) AND phone IS NOT NULL GROUP BY phone HAVING count(*) > 1").param("ids", accounts)
                .query((rs, n) -> Arrays.asList((UUID[]) rs.getArray(1).getArray())).list();
    }

    private static LearnerKind kind(ResultSet rs) throws SQLException {
        String kind = rs.getString("learner_kind");
        return kind == null ? null : LearnerKind.valueOf(kind);
    }
}
