package vn.giasu.assessment.files;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.exams.Exams;
import vn.giasu.assessment.practice.Practice;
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

    /** What is given with homework, from the moment it is open; its solution from the moment that is. Handed in and returned work, for the other side. */
    private static final String HOMEWORK = """
            EXISTS (SELECT 1 FROM file_uses u JOIN homework_versions v ON v.id = u.ref_id JOIN homework h ON h.id = v.homework_id
                    WHERE u.file_id = :file AND h.learner_id = :caller AND h.opened_at IS NOT NULL
                      AND (u.kind IN ('HOMEWORK_QUESTION', 'HOMEWORK_REFERENCE') OR u.kind = 'HOMEWORK_SOLUTION' AND h.solution_released_at IS NOT NULL))
            OR EXISTS (SELECT 1 FROM file_uses u JOIN submissions s ON s.id = u.ref_id JOIN homework h ON h.id = s.homework_id
                       WHERE u.file_id = :file AND u.kind = 'SUBMISSION' AND h.tutor_id = :caller)
            OR EXISTS (SELECT 1 FROM file_uses u JOIN grade_versions g ON g.id = u.ref_id JOIN submissions s ON s.id = g.submission_id JOIN homework h ON h.id = s.homework_id
                       WHERE u.file_id = :file AND u.kind = 'GRADE' AND h.learner_id = :caller)""";

    /** Pictures in the exam, for its tutor and for the learner who has begun it; those of the explanations once these are open. Photos of the working, for the tutor once it is handed in; the marked ones, for the learner with the rest of what the tutor wrote. */
    private static final String EXAM = """
            EXISTS (SELECT 1 FROM file_uses u JOIN attempt_items i ON i.id = u.ref_id JOIN attempts a ON a.id = i.attempt_id JOIN exams e ON e.id = a.exam_id
                    WHERE u.file_id = :file AND u.kind = 'EXAM_ANSWER' AND e.tutor_id = :caller AND a.submitted_at IS NOT NULL)
            OR EXISTS (SELECT 1 FROM file_uses u JOIN attempt_items i ON i.id = u.ref_id JOIN attempts a ON a.id = i.attempt_id JOIN exams e ON e.id = a.exam_id
                    WHERE u.file_id = :file AND u.kind = 'EXAM_MARKED' AND e.learner_id = :caller AND a.returned_at IS NOT NULL AND a.score_visible_at <= app_now() AND %s)
            OR EXISTS (SELECT 1 FROM file_uses u JOIN exams e ON e.id = u.ref_id WHERE u.file_id = :file AND u.kind IN ('EXAM', 'EXAM_SOLUTION') AND (e.tutor_id = :caller
                OR e.learner_id = :caller AND EXISTS (SELECT 1 FROM attempts a WHERE a.exam_id = e.id) AND (u.kind = 'EXAM' OR %s)))""".formatted(Exams.ANSWERS_OPEN, Exams.EXPLANATIONS_OPEN);

    /** Pictures in a question of the bank: the shared one is for every tutor, and for admins also before it is approved. In a draft: for its tutor. */
    private static final String QUESTION = """
            EXISTS (SELECT 1 FROM file_uses u JOIN questions b ON b.id = u.ref_id WHERE u.file_id = :file AND u.kind = 'QUESTION' AND (b.owner_tutor_id = :caller
                OR b.owner_tutor_id IS NULL AND (:role = 'ADMIN' OR :role = 'TUTOR' AND b.status = 'APPROVED')))
            OR EXISTS (SELECT 1 FROM file_uses u JOIN exam_drafts d ON d.id = u.ref_id WHERE u.file_id = :file AND u.kind = 'EXAM_DRAFT' AND d.tutor_id = :caller)""";

    /** Of a question being practised, as long as what it was copied from is open; its explanation once the learner may read that. */
    private static final String PRACTICE = """
            EXISTS (SELECT 1 FROM file_uses u JOIN practice_questions q ON q.id = u.ref_id JOIN practice_sessions s ON s.id = q.session_id
                    WHERE u.file_id = :file AND s.learner_id = :caller AND (u.kind = 'PRACTICE' AND %s
                      OR u.kind = 'PRACTICE_SOLUTION' AND %s AND CASE s.mode WHEN 'PRACTICE' THEN q.answer IS NOT NULL ELSE s.status = 'DONE' END))"""
            .formatted(Practice.SOURCE_ANSWERS_OPEN, Practice.SOURCE_EXPLANATIONS_OPEN);

    private final JdbcClient jdbc;

    FileAccess(JdbcClient jdbc) { this.jdbc = jdbc; }

    void requireRead(UUID file, UUID caller, String role, UUID share) {
        if (!allowed("f.owner_id = :caller OR " + HOMEWORK + " OR " + EXAM + " OR " + QUESTION + " OR " + PRACTICE + " OR " + SHARED + ")", file, caller, role, share)) throw PrivateFile.notFound();
    }

    /** Materials are downloaded through one share, which must allow it. */
    void requireDownload(UUID file, UUID caller, String role, UUID share) {
        if (!allowed("f.owner_id = :caller OR " + HOMEWORK + " OR " + EXAM + " OR " + QUESTION + " OR " + PRACTICE + " OR CAST(:share AS uuid) IS NOT NULL AND " + SHARED + " AND s.can_download)", file, caller, role, share)) throw PrivateFile.notFound();
    }

    private boolean allowed(String rule, UUID file, UUID caller, String role, UUID share) {
        return jdbc.sql("SELECT count(*) FROM files f WHERE f.id = :file AND (" + rule + ")").param("file", file).param("caller", caller).param("role", role).param("share", share)
                .query(Long.class).single() > 0;
    }
}
