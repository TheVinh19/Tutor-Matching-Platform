package vn.giasu.assessment.questions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.drafts.Drafts;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.ContentFiles;

/** Approved questions a tutor may use: the shared bank and their own private ones. */
@Component
public class QuestionBank {
    public record Candidate(UUID id, int difficulty) {}

    static final String USABLE = "status = 'APPROVED' AND deleted_at IS NULL AND subject_code = :subject AND level_code = :level AND (owner_tutor_id IS NULL OR owner_tutor_id = :tutor)";

    /** SQL: what homework and AI can work with. */
    static final String CLASSIC = QuestionBody.CLASSIC.formatted("");

    private final JdbcClient jdbc;
    private final ContentFiles files;

    QuestionBank(JdbcClient jdbc, ContentFiles files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    /** No topics = every topic. used: bank questions to leave out. */
    public List<Candidate> candidates(String subject, String level, UUID tutor, Collection<UUID> topics, Collection<UUID> used) {
        String sql = "SELECT id, difficulty FROM questions WHERE " + USABLE + (topics.isEmpty() ? "" : " AND topic_id IN (:topics)")
                + (used.isEmpty() ? "" : " AND id NOT IN (:used)");
        JdbcClient.StatementSpec spec = jdbc.sql(sql).param("subject", subject).param("level", level).param("tutor", tutor);
        if (!topics.isEmpty()) spec = spec.param("topics", topics);
        if (!used.isEmpty()) spec = spec.param("used", used);
        return spec.query(Candidate.class).list();
    }

    /** A question an exam can be filled with. key: see question_key. */
    public record Fit(UUID id, UUID topicId, int difficulty, String key) {}

    /** In random order, without those the draft has in the same words. folder: with the folders in it; folder, tag empty: everything the tutor may use. */
    public List<Fit> fitting(UUID draft, String subject, String level, UUID tutor, UUID folder, String tag) {
        return jdbc.sql("""
                WITH RECURSIVE branch AS (SELECT cast(:folder AS uuid) AS id UNION ALL SELECT f.id FROM library_folders f JOIN branch b ON f.parent_id = b.id AND f.deleted_at IS NULL)
                SELECT id, topic_id, difficulty, text_key AS key FROM questions WHERE """ + " " + USABLE + """

                  AND (cast(:folder AS uuid) IS NULL OR folder_id IN (SELECT id FROM branch)) AND (cast(:tag AS text) IS NULL OR lower(:tag) = ANY (tags))
                  AND text_key NOT IN (SELECT question_key(q.type, q.content, q.body, coalesce(p.content, '')) FROM draft_questions q JOIN exam_drafts d ON d.id = q.draft_id
                """ + Drafts.STIMULUS + """

                    WHERE d.id = :draft) ORDER BY random()""").param("draft", draft).param("subject", subject).param("level", level).param("tutor", tutor).param("folder", folder)
                .param("tag", tag == null ? null : tag.strip()).query(Fit.class).list();
    }

    /** False for a question of another subject or level, or one the tutor may not see. */
    public boolean usable(UUID question, String subject, String level, UUID tutor) {
        return jdbc.sql("SELECT count(*) FROM questions WHERE id = :id AND " + USABLE).param("id", question).param("subject", subject)
                .param("level", level).param("tutor", tutor).query(Integer.class).single() > 0;
    }

    public record Copy(String content, List<String> options, String correct, String explanation) {}

    /** The text of a question this tutor may use in homework, which knows four plain options only. subject, level null: any. */
    public Optional<Copy> copy(UUID question, String subject, String level, UUID tutor) {
        return jdbc.sql("SELECT content, body, explanation, subject_code, level_code FROM questions"
                        + " WHERE id = ? AND status = 'APPROVED' AND deleted_at IS NULL AND " + CLASSIC + " AND (owner_tutor_id IS NULL OR owner_tutor_id = ?)").params(question, tutor)
                .query((rs, n) -> {
                    if (subject != null && !subject.equals(rs.getString("subject_code")) || level != null && !level.equals(rs.getString("level_code"))) return null;
                    QuestionBody body = QuestionBody.of(rs.getString("body"));
                    return new Copy(rs.getString("content"), body.texts(), body.correct(), rs.getString("explanation"));
                }).list().stream().filter(Objects::nonNull).findFirst();
    }

    /** Puts a copy of a complete draft question into the shared bank, waiting for an admin. Null when the bank already has it, waiting or approved. */
    public UUID suggest(UUID draftQuestion, UUID tutor) {
        // One at a time for the same text: two drafts, or two tutors, may suggest it at once. Its own statement, so the insert sees what the other one did.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(content, 0)) FROM draft_questions WHERE id = ?").param(draftQuestion).query((rs, n) -> 0).list();
        UUID added = jdbc.sql("""
                INSERT INTO questions (id, subject_code, level_code, grade, topic_id, topic, difficulty, type, content, body, passage, passage_format,
                    explanation, source, origin, status, created_by)
                SELECT gen_random_uuid(), d.subject_code, d.level_code, t.grade, t.id, t.name, q.difficulty, q.type, q.content, q.body, coalesce(p.content, ''), coalesce(p.format, 'PLAIN'),
                    q.explanation, 'Gia sư đề xuất', CASE WHEN q.origin = 'AI' THEN 'AI' ELSE 'TUTOR' END, 'PENDING', :tutor
                FROM draft_questions q JOIN exam_drafts d ON d.id = q.draft_id JOIN topics t ON t.id = q.topic_id
                """ + Drafts.STIMULUS + """

                WHERE q.id = :question AND NOT EXISTS (SELECT 1 FROM questions b WHERE b.owner_tutor_id IS NULL AND b.status IN ('PENDING', 'APPROVED')
                    AND b.subject_code = d.subject_code AND b.level_code = d.level_code AND b.text_key = question_key(q.type, q.content, q.body, coalesce(p.content, '')))
                RETURNING id""").param("tutor", tutor).param("question", draftQuestion).query(UUID.class).optional().orElse(null);
        if (added != null) files.sync(Use.QUESTION, added, tutor, jdbc.sql("SELECT content || body || passage || explanation FROM questions WHERE id = ?").param(added).query(String.class).list());
        return added;
    }

    /** Easy/medium/hard targets 30/50/20%; a short bucket is filled from the others; final order shuffled. */
    public static List<UUID> pick(List<Candidate> candidates, int n, Random rnd) {
        Map<Integer, List<Candidate>> buckets = new HashMap<>();
        for (Candidate c : candidates) buckets.computeIfAbsent(c.difficulty(), k -> new ArrayList<>()).add(c);
        buckets.values().forEach(b -> Collections.shuffle(b, rnd));
        int easy = Math.round(n * 0.3f);
        int hard = Math.round(n * 0.2f);
        int[] target = {0, easy, n - easy - hard, hard};
        List<UUID> picked = new ArrayList<>();
        List<Candidate> rest = new ArrayList<>();
        for (int d = 1; d <= 3; d++) {
            List<Candidate> b = buckets.getOrDefault(d, List.of());
            int take = Math.min(target[d], b.size());
            b.subList(0, take).forEach(c -> picked.add(c.id()));
            rest.addAll(b.subList(take, b.size()));
        }
        Collections.shuffle(rest, rnd);
        for (int i = 0; picked.size() < n && i < rest.size(); i++) picked.add(rest.get(i).id());
        Collections.shuffle(picked, rnd);
        return picked;
    }
}
