package vn.giasu.assessment.retention;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.classes.Classes;
import vn.giasu.assessment.classes.Classes.Period;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.homework.Homeworks;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;

/**
 * Lets go of the files of a class a year after its last period closed. Texts, marks, the names of the files and the pictures in exams stay. A file that the library or
 * another class still uses is not touched.
 */
@Component
class Retention implements DemoJob {
    record Amount(int files, long bytes) {}

    private static final Logger log = LoggerFactory.getLogger(Retention.class);
    private static final int MONTHS = 12;

    /**
     * Classes all of whose periods, as far as this service knows, closed before :end, with nothing left to mark. Nobody can mark what was handed in
     * to cancelled homework, so that does not hold the class up.
     */
    private static final String OVER = """
            SELECT course_id FROM class_plans GROUP BY course_id
            HAVING bool_or(files_expired_at IS NULL) AND bool_and(status NOT IN ('CONFIRMED', 'HET_KY_CON_NGHIA_VU') AND coalesce(closed_at < :end, false))
               AND NOT EXISTS (SELECT 1 FROM submissions s JOIN homework h ON h.id = s.homework_id
                               WHERE h.course_id = class_plans.course_id AND h.status <> 'CANCELLED' AND s.state IN ('SUBMITTED', 'GRADING'))
               AND NOT EXISTS (SELECT 1 FROM attempts a JOIN exams e ON e.id = a.exam_id JOIN class_plans p ON p.plan_id = e.plan_id
                               WHERE p.course_id = class_plans.course_id AND a.score IS NULL)""";

    /**
     * Every use of a file by the classes :courses. A version counts as theirs when it is not in the library any more, no template names it, and all
     * classes it was given to are among them or were cleared before.
     */
    private static final String USES = """
            SELECT u.kind, u.ref_id, u.file_id FROM file_uses u WHERE u.expired_at IS NULL AND (
              u.kind = 'LESSON' AND u.ref_id IN (SELECT l.session_id FROM session_lessons l JOIN class_plans p USING (plan_id) WHERE p.course_id IN (:courses))
              OR u.kind IN ('HOMEWORK_QUESTION', 'HOMEWORK_REFERENCE', 'HOMEWORK_SOLUTION')
                 AND u.ref_id IN (SELECT v.id FROM homework_versions v JOIN homework h ON h.id = v.homework_id WHERE h.course_id IN (:courses))
              OR u.kind = 'DRAFT' AND u.ref_id IN (SELECT id FROM homework WHERE course_id IN (:courses))
              OR u.kind IN ('SUBMISSION', 'GRADE_DRAFT') AND u.ref_id IN (SELECT s.id FROM submissions s JOIN homework h ON h.id = s.homework_id WHERE h.course_id IN (:courses))
              OR u.kind = 'GRADE' AND u.ref_id IN
                 (SELECT g.id FROM grade_versions g JOIN submissions s ON s.id = g.submission_id JOIN homework h ON h.id = s.homework_id WHERE h.course_id IN (:courses))
              OR u.kind IN ('EXAM_ANSWER', 'EXAM_MARKED') AND u.ref_id IN (SELECT i.id FROM attempt_items i JOIN attempts a ON a.id = i.attempt_id
                 JOIN exams e ON e.id = a.exam_id JOIN class_plans p ON p.plan_id = e.plan_id WHERE p.course_id IN (:courses))
              OR u.kind = 'VERSION' AND u.ref_id IN (
                 SELECT v.id FROM item_versions v JOIN library_items i ON i.id = v.item_id
                 WHERE (i.purged_at IS NOT NULL OR NOT i.in_library)
                   AND EXISTS (SELECT 1 FROM material_shares m WHERE m.version_id = v.id AND m.course_id IN (:courses))
                   AND NOT EXISTS (SELECT 1 FROM material_shares m WHERE m.version_id = v.id AND m.course_id NOT IN (:courses)
                                     AND EXISTS (SELECT 1 FROM class_plans p WHERE p.course_id = m.course_id AND p.files_expired_at IS NULL))
                   AND NOT EXISTS (SELECT 1 FROM library_items t WHERE t.tutor_id = i.tutor_id AND t.kind = 'LESSON' AND t.purged_at IS NULL AND position(i.id::text IN t.content::text) > 0)))""";

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final BookingClient booking;
    private final Classes classes;
    private final Homeworks homeworks;
    private final Blobs blobs;
    private final boolean enabled;

    Retention(JdbcClient jdbc, TransactionTemplate tx, BookingClient booking, Classes classes, Homeworks homeworks, Blobs blobs,
              @Value("${coursework.retention.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.booking = booking;
        this.classes = classes;
        this.homeworks = homeworks;
        this.blobs = blobs;
        this.enabled = enabled;
    }

    @Override
    @Scheduled(fixedDelayString = "${assessment.retention.delay:3600000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        List<UUID> courses = over();
        if (courses.isEmpty()) return;
        if (!enabled) {
            Amount a = amount(courses);
            log.info("Retention is off: {} classes with {} files ({} bytes) are past {} months. Before removing them booking is asked about renewals and disputes", courses.size(), a.files(), a.bytes(), MONTHS);
            return;
        }
        for (UUID course : courses) {
            try {
                int gone = clear(course);
                if (gone > 0) log.info("Removed the content of {} files of a class that ended more than {} months ago", gone, MONTHS);
            } catch (RuntimeException e) { // booking does not answer, for example: the next round tries again
                log.warn("Files of a class left for the next round: {}", e.toString());
            }
        }
    }

    @Override
    public Optional<Instant> nextDue() {
        if (!enabled) return Optional.empty();
        return jdbc.sql("""
                SELECT max(closed_at) AS last FROM class_plans GROUP BY course_id
                HAVING bool_or(files_expired_at IS NULL) AND bool_and(status NOT IN ('CONFIRMED', 'HET_KY_CON_NGHIA_VU') AND closed_at IS NOT NULL) AND max(closed_at) >= :end
                ORDER BY last LIMIT 1""").param("end", end(AppTime.now())).query(OffsetDateTime.class).optional()
                .map(t -> t.atZoneSameInstant(AppTime.VN).plusMonths(MONTHS).plusSeconds(1).toInstant());
    }

    /** Files that only these classes use. */
    Amount amount(List<UUID> courses) {
        return jdbc.sql("WITH mine AS (" + USES + """
                ) SELECT count(*)::int AS files, coalesce(sum(f.size), 0)::bigint AS bytes FROM files f WHERE f.purged_at IS NULL AND f.id IN (SELECT file_id FROM mine)
                  AND NOT EXISTS (SELECT 1 FROM file_uses u WHERE u.file_id = f.id AND u.expired_at IS NULL
                                    AND NOT EXISTS (SELECT 1 FROM mine m WHERE m.kind = u.kind AND m.ref_id = u.ref_id AND m.file_id = u.file_id))""")
                .param("courses", courses).query(Amount.class).single();
    }

    /** Returns how many files went. Booking is asked first: a renewal or a dispute may not have reached this service. A period it does not know says neither, so everything stays. */
    private int clear(UUID course) {
        classes.refreshCourse(course);
        for (Period p : classes.ofCourse(course)) if (booking.classView(p.planId()).filter(v -> !v.caseOpen()).isEmpty()) return 0;
        return tx.execute(t -> {
            jdbc.sql("SELECT plan_id FROM class_plans WHERE course_id = ? ORDER BY plan_id FOR NO KEY UPDATE").param(course).query(UUID.class).list();
            // The lock a share and "put it into the library" take: whichever comes second sees the other.
            jdbc.sql("SELECT id FROM library_items WHERE id IN (SELECT item_id FROM material_shares WHERE course_id = ?) ORDER BY id FOR UPDATE").param(course).query(UUID.class).list();
            // And the one handing in takes.
            jdbc.sql("SELECT id FROM homework WHERE course_id = ? ORDER BY id FOR UPDATE").param(course).query(UUID.class).list();
            // Work for an exam, too.
            jdbc.sql("SELECT a.id FROM attempts a JOIN exams e ON e.id = a.exam_id JOIN class_plans p ON p.plan_id = e.plan_id WHERE p.course_id = ? ORDER BY a.id FOR UPDATE OF a")
                    .param(course).query(UUID.class).list();
            if (!over().contains(course)) return 0;
            homeworks.closeCourse(course);
            List<UUID> files = jdbc.sql("UPDATE file_uses u SET expired_at = app_now() FROM (" + USES + ") m WHERE u.kind = m.kind AND u.ref_id = m.ref_id AND u.file_id = m.file_id RETURNING u.file_id")
                    .param("courses", List.of(course)).query(UUID.class).list();
            jdbc.sql("UPDATE class_plans SET files_expired_at = app_now() WHERE course_id = ?").param(course).update();
            return blobs.purgeUnused(files);
        });
    }

    private List<UUID> over() { return jdbc.sql(OVER).param("end", end(AppTime.now())).query(UUID.class).list(); }

    /** Whole calendar months in Vietnam. */
    static OffsetDateTime end(OffsetDateTime now) { return now.atZoneSameInstant(AppTime.VN).minusMonths(MONTHS).toOffsetDateTime(); }
}
