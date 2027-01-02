package vn.giasu.assessment.files;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.web.PrivateFile;

/** Pictures inside the text of questions. The text names the file, so the uses of a file follow the text and not a list from the browser. */
@Component
public class ContentFiles {
    /** SQL: files in questions this tutor may use: those of the shared bank and their own, of their drafts and of their exams. */
    private static final String IN_QUESTIONS = """
            EXISTS (SELECT 1 FROM file_uses u WHERE u.file_id = f.id AND (
                u.kind = 'QUESTION' AND EXISTS (SELECT 1 FROM questions q WHERE q.id = u.ref_id AND q.status = 'APPROVED' AND (q.owner_tutor_id IS NULL OR q.owner_tutor_id = :tutor))
                OR u.kind = 'EXAM_DRAFT' AND EXISTS (SELECT 1 FROM exam_drafts d WHERE d.id = u.ref_id AND d.tutor_id = :tutor)
                OR u.kind IN ('EXAM', 'EXAM_SOLUTION') AND EXISTS (SELECT 1 FROM exams e WHERE e.id = u.ref_id AND e.tutor_id = :tutor)))""";

    private final JdbcClient jdbc;
    private final Blobs blobs;

    ContentFiles(JdbcClient jdbc, Blobs blobs) {
        this.jdbc = jdbc;
        this.blobs = blobs;
    }

    /**
     * Makes the files of a place those named in its texts, in the caller's transaction. A new one must be the tutor's own or be in a question they
     * may use; anything else is not found. One whose content is gone may come back with an old text: see {@link #broken}.
     */
    public void sync(Use kind, UUID ref, UUID tutor, Collection<String> texts) {
        Set<UUID> wanted = new LinkedHashSet<>();
        texts.forEach(t -> wanted.addAll(RichText.files(t)));
        Set<UUID> now = new HashSet<>(jdbc.sql("SELECT file_id FROM file_uses WHERE kind = ? AND ref_id = ?").params(kind.name(), ref).query(UUID.class).list());
        if (wanted.equals(now)) return;
        Set<UUID> added = new LinkedHashSet<>(wanted);
        added.removeAll(now);
        if (!added.isEmpty()) {
            int allowed = jdbc.sql("SELECT count(*) FROM files f WHERE f.id IN (:ids) AND (f.owner_id = :tutor OR " + IN_QUESTIONS + ")")
                    .param("ids", added).param("tutor", tutor).query(Integer.class).single();
            if (allowed < added.size()) throw PrivateFile.notFound();
            blobs.refuseSources(added); // and locks them
        }
        blobs.release(kind, ref);
        int position = 0;
        for (UUID file : wanted) {
            jdbc.sql("INSERT INTO file_uses (kind, ref_id, file_id, position) VALUES (?, ?, ?, ?)").params(kind.name(), ref, file, position++).update();
        }
    }

    /** Which of these files have no content any more. */
    public Set<UUID> broken(Use kind, UUID ref) {
        return Set.copyOf(jdbc.sql("SELECT f.id FROM file_uses u JOIN files f ON f.id = u.file_id WHERE u.kind = ? AND u.ref_id = ? AND f.purged_at IS NOT NULL")
                .params(kind.name(), ref).query(UUID.class).list());
    }

    /** Gives an exam whose questions were picked from the bank when the learner began the pictures of those. */
    public void picked(UUID exam) {
        jdbc.sql("""
                INSERT INTO file_uses (kind, ref_id, file_id, position)
                SELECT CASE WHEN bool_or(strpos(q.content || q.body || q.passage, u.file_id::text) > 0) THEN 'EXAM' ELSE 'EXAM_SOLUTION' END, q.exam_id, u.file_id, 0
                FROM exam_questions q JOIN file_uses u ON u.kind = 'QUESTION' AND u.ref_id = q.source_question_id
                WHERE q.exam_id = ? GROUP BY q.exam_id, u.file_id""").param(exam).update();
    }

    /** Gives the questions of a practice session the pictures of what they were copied from. What is only in the explanation opens with it. */
    public void practice(UUID session) {
        jdbc.sql("""
                INSERT INTO file_uses (kind, ref_id, file_id, position)
                SELECT CASE WHEN strpos(q.content || q.body || q.passage, x.file_id::text) > 0 THEN 'PRACTICE' ELSE 'PRACTICE_SOLUTION' END, q.id, x.file_id, 0
                FROM practice_questions q JOIN practice_sessions s ON s.id = q.session_id CROSS JOIN LATERAL (
                    SELECT DISTINCT u.file_id FROM file_uses u
                    WHERE u.kind = 'QUESTION' AND q.source = 'BANK' AND u.ref_id = q.source_question_id
                       OR u.kind IN ('EXAM', 'EXAM_SOLUTION') AND q.source = 'EXAM' AND u.ref_id = (SELECT x.exam_id FROM exam_questions x WHERE x.id = q.source_ref)
                       OR u.kind IN ('PRACTICE', 'PRACTICE_SOLUTION') AND u.ref_id IN (SELECT o.id FROM practice_questions o WHERE o.session_id = s.source_session_id)) x
                WHERE q.session_id = ? AND strpos(q.content || q.body || q.passage || q.explanation, x.file_id::text) > 0""").param(session).update();
    }
}
