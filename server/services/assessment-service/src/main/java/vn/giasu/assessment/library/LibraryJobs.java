package vn.giasu.assessment.library;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.drafts.DraftLibrary;
import vn.giasu.assessment.library.Shelf.Kind;
import vn.giasu.assessment.questions.PrivateQuestions;
import vn.giasu.common.time.DemoJob;

/** Empties the bin of everything that has been in it for 30 days. */
@Component
class LibraryJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(LibraryJobs.class);

    private final JdbcClient jdbc;
    private final Library library;
    private final Folders folders;
    private final Shelf shelf;
    private final DraftLibrary exams;
    private final PrivateQuestions questions;

    LibraryJobs(JdbcClient jdbc, Library library, Folders folders, Shelf shelf, DraftLibrary exams, PrivateQuestions questions) {
        this.jdbc = jdbc;
        this.library = library;
        this.folders = folders;
        this.shelf = shelf;
        this.exams = exams;
        this.questions = questions;
    }

    @Override
    @Scheduled(fixedDelayString = "${assessment.retention.delay:3600000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        for (UUID id : jdbc.sql("SELECT id FROM library_folders WHERE deleted_with = id AND " + Library.OLD).query(UUID.class).list()) attempt(id, () -> folders.purgeOld(id));
        for (UUID id : jdbc.sql("SELECT id FROM library_items WHERE purged_at IS NULL AND " + Library.OLD).query(UUID.class).list()) attempt(id, () -> library.purgeOld(id));
        for (UUID id : shelf.old(Kind.EXAM)) attempt(id, () -> exams.purgeOld(id));
        for (UUID id : shelf.old(Kind.QUESTION)) attempt(id, () -> questions.purgeOld(id));
        for (UUID id : jdbc.sql("SELECT i.id FROM library_items i WHERE i.deleted_at IS NULL AND i.created_at <= app_now() - interval '1 day'" + Library.STRAY).query(UUID.class).list()) {
            attempt(id, () -> library.purgeStray(id));
        }
    }

    private static void attempt(UUID id, Runnable purge) {
        try {
            purge.run();
        } catch (RuntimeException e) { // the others must not wait for this one
            log.error("{} not removed from the bin", id, e);
        }
    }

    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("""
                SELECT deleted_at + interval '30 days' FROM (SELECT deleted_at FROM library_items WHERE purged_at IS NULL UNION ALL SELECT deleted_at FROM library_folders
                    UNION ALL SELECT deleted_at FROM exam_drafts WHERE deleted_with IS NOT NULL UNION ALL SELECT deleted_at FROM questions) d
                WHERE deleted_at > app_now() - interval '30 days' ORDER BY deleted_at LIMIT 1""").query(OffsetDateTime.class).optional().map(OffsetDateTime::toInstant);
    }
}
