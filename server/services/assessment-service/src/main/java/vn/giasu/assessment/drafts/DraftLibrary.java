package vn.giasu.assessment.drafts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.library.Shelf;
import vn.giasu.assessment.library.Shelf.Filter;
import vn.giasu.assessment.library.Shelf.Kind;
import vn.giasu.assessment.questions.QuestionBank;
import vn.giasu.assessment.questions.QuestionBank.Fit;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.common.web.ApiException;

/** Drafts as things a tutor keeps: found by what is in them, put into the bin, used again, filled from a set of questions. */
@Component
public class DraftLibrary {
    /** exams: how many were given from it. */
    record Summary(UUID id, UUID planId, String title, String kind, String subjectCode, String levelCode, Integer grade, int durationMinutes, String status, int revision, int questionCount,
                   OffsetDateTime updatedAt, UUID folderId, List<String> tags, boolean starred, OffsetDateTime deletedAt, int exams) {}
    record Page(List<Summary> items, int page, int size, long total) {}
    /** versionNo: the version of the draft the class got. */
    record Use(UUID examId, String title, UUID planId, UUID learnerId, int versionNo, OffsetDateTime assignedAt) {}
    record Cell(@NotNull UUID topicId, @NotNull @Min(1) @Max(3) Integer difficulty, @NotNull @Min(1) @Max(DraftRules.MAX_QUESTIONS) Integer count) {}
    /** folderId, tag: the set the questions come from; the whole bank and all my questions without them. */
    record FillRequest(@NotNull Integer revision, UUID folderId, @Size(max = 30) @Pattern(regexp = ".*\\S.*") String tag, @NotNull @Size(min = 1, max = 60) List<@Valid @NotNull Cell> cells) {}
    record Missing(UUID topicId, int difficulty, int wanted, int available) {}

    private final JdbcClient jdbc;
    private final Drafts drafts;
    private final Shelf shelf;
    private final Blobs blobs;
    private final QuestionBank bank;

    DraftLibrary(JdbcClient jdbc, Drafts drafts, Shelf shelf, Blobs blobs, QuestionBank bank) {
        this.jdbc = jdbc;
        this.drafts = drafts;
        this.shelf = shelf;
        this.blobs = blobs;
        this.bank = bank;
    }

    /** In the bin, whatever its status. */
    Page list(UUID tutor, String status, Filter f, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        String where = shelf.where(Kind.EXAM, tutor, f, params) + (f.bin() ? "" : " AND i.status = :status");
        params.put("status", status);
        long total = jdbc.sql("SELECT count(*) FROM exam_drafts i" + where).params(params).query(Long.class).single();
        List<Summary> items = jdbc.sql("""
                SELECT i.*, (SELECT count(*) FROM draft_questions q WHERE q.draft_id = i.id)::int AS question_count,
                    (SELECT count(*) FROM exams e JOIN draft_versions v ON v.id = e.draft_version_id WHERE v.draft_id = i.id)::int AS exams FROM exam_drafts i""" + where
                        + " ORDER BY i.updated_at DESC, i.id LIMIT :limit OFFSET :skip").params(params).param("limit", size).param("skip", (long) page * size).query(QuestionBody.rows(Summary.class)).list();
        return new Page(items, page, size, total);
    }

    List<Use> uses(UUID id, UUID tutor) {
        drafts.get(id, tutor);
        return jdbc.sql("""
                SELECT e.id AS exam_id, e.title, e.plan_id, e.learner_id, v.no AS version_no, e.snapshot_at AS assigned_at FROM exams e JOIN draft_versions v ON v.id = e.draft_version_id
                WHERE v.draft_id = ? ORDER BY e.snapshot_at DESC, e.id""").param(id).query(Use.class).list();
    }

    @Transactional
    void trash(UUID id, UUID tutor) {
        drafts.find(id, tutor, " FOR UPDATE");
        shelf.trash(Kind.EXAM, id);
    }

    @Transactional
    void restore(UUID id, UUID tutor) {
        drafts.find(id, tutor, " FOR UPDATE");
        shelf.restore(Kind.EXAM, id);
    }

    @Transactional
    void purge(UUID id, UUID tutor) {
        Shelf.requireInBin(drafts.find(id, tutor, " FOR UPDATE").deletedAt());
        purge(id);
    }

    /** Takes a draft that is in the bin away for good. What classes got has its own copy; only the versions they were given from stay. */
    @Transactional
    public void purge(UUID id) {
        if (jdbc.sql("SELECT id FROM exam_drafts WHERE id = ? AND deleted_with IS NOT NULL FOR UPDATE").param(id).query(UUID.class).optional().isEmpty()) return;
        List<UUID> files = jdbc.sql("DELETE FROM file_uses WHERE kind = 'EXAM_DRAFT' AND ref_id = :id OR kind = 'IMPORT' AND ref_id IN (SELECT i.id FROM exam_imports i WHERE i.draft_id = :id) RETURNING file_id")
                .param("id", id).query(UUID.class).list();
        jdbc.sql("DELETE FROM exam_imports WHERE draft_id = ?").param(id).update();
        jdbc.sql("DELETE FROM draft_questions WHERE draft_id = ?").param(id).update();
        jdbc.sql("DELETE FROM ai_proposals WHERE task_id IN (SELECT t.id FROM ai_tasks t WHERE t.draft_id = ?)").param(id).update();
        jdbc.sql("UPDATE ai_tasks SET draft_id = NULL WHERE draft_id = ?").param(id).update();
        jdbc.sql("DELETE FROM draft_versions v WHERE v.draft_id = ? AND NOT EXISTS (SELECT 1 FROM exams e WHERE e.draft_version_id = v.id)").param(id).update();
        jdbc.sql("UPDATE exam_drafts SET deleted_with = NULL WHERE id = ?").param(id).update();
        jdbc.sql("DELETE FROM exam_drafts d WHERE d.id = ? AND NOT EXISTS (SELECT 1 FROM draft_versions v WHERE v.draft_id = d.id)").param(id).update();
        blobs.purgeUnused(files);
    }

    @Transactional
    public void purgeOld(UUID id) { if (shelf.old(Kind.EXAM, id)) purge(id); }

    /** All the questions asked for, or none: 409 with every cell that has too few. */
    @Transactional
    void fill(UUID id, UUID tutor, FillRequest r) {
        Draft d = drafts.lock(id, tutor, r.revision());
        shelf.requireFolder(r.folderId(), tutor);
        Set<UUID> used = new HashSet<>(drafts.questions(id).stream().map(DraftQuestion::sourceQuestionId).filter(Objects::nonNull).toList());
        List<Fit> fitting = bank.fitting(id, d.subjectCode(), d.levelCode(), tutor, r.folderId(), r.tag());
        Set<String> taken = new HashSet<>();
        List<UUID> chosen = new ArrayList<>();
        List<Missing> missing = new ArrayList<>();
        for (Cell c : r.cells()) {
            int found = 0;
            for (Fit q : fitting) {
                if (found == c.count()) break;
                if (!c.topicId().equals(q.topicId()) || c.difficulty() != q.difficulty() || used.contains(q.id()) || !taken.add(q.key())) continue;
                chosen.add(q.id());
                found++;
            }
            if (found < c.count()) missing.add(new Missing(c.topicId(), c.difficulty(), c.count(), found));
        }
        if (!missing.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_QUESTIONS", "Không đủ câu ở " + missing.size() + " ô", missing);
        drafts.copy(d, chosen, drafts.bump(id), false);
        drafts.syncFiles(d);
    }
}
