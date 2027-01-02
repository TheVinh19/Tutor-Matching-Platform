package vn.giasu.assessment.exams;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.common.web.ApiException;

/** Photos of the working for one essay question, as long as answers are taken. */
@Component
class AnswerFiles {
    /** version: counts the changes, so two tabs do not throw away each other's photos. */
    record Files(List<UsedFile> files, int version) {}

    static final int MAX = 10;
    private static final Set<String> KINDS = Set.of("image/jpeg", "image/png", "application/pdf");

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Attempts attempts;
    private final Blobs blobs;

    AnswerFiles(JdbcClient jdbc, Exams exams, Attempts attempts, Blobs blobs) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.attempts = attempts;
        this.blobs = blobs;
    }

    /** All files of the question, in order. The list that is there already is no change, for example sent again because the reply was lost. */
    @Transactional
    Files attach(UUID attempt, UUID learner, int position, List<FileRef> files, int version) {
        attempts.lockOpen(attempt);
        Row row = exams.rows(attempt).stream().filter(r -> r.position() == position && r.essay()).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_POSITION", "Câu " + position + " không nhận ảnh bài giải"));
        List<UsedFile> now = blobs.list(Use.EXAM_ANSWER, row.itemId());
        if (refs(now).equals(files.stream().map(f -> new FileRef(f.fileId(), f.note() == null ? "" : f.note().strip())).toList())) return new Files(now, row.filesVersion());
        if (row.filesVersion() != version) {
            throw new ApiException(HttpStatus.CONFLICT, "FILES_CHANGED", "Ảnh của câu này vừa được đổi ở nơi khác", Map.of("files", now, "version", row.filesVersion()));
        }
        blobs.use(learner, Use.EXAM_ANSWER, row.itemId(), files);
        List<UsedFile> kept = blobs.list(Use.EXAM_ANSWER, row.itemId());
        if (!kept.stream().allMatch(f -> KINDS.contains(f.mime()))) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE", "Bài giải nhận ảnh JPG, PNG hoặc tệp PDF");
        jdbc.sql("UPDATE attempt_items SET files_version = files_version + 1 WHERE id = ?").param(row.itemId()).update();
        return new Files(kept, version + 1);
    }

    private static List<FileRef> refs(List<UsedFile> files) { return files.stream().map(f -> new FileRef(f.id(), f.note())).toList(); }
}
