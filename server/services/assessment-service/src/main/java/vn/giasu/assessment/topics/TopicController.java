package vn.giasu.assessment.topics;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.topics.Topics.Topic;
import vn.giasu.common.web.ApiException;

/** Topic catalogue per subject and level. Everyone signed in reads the active topics; only an admin changes them. */
@RestController
class TopicController {
    record CreateRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,32}") String subjectCode,
                         @NotBlank @Pattern(regexp = "[A-Z0-9_]{2,32}") String levelCode,
                         @Min(1) @Max(12) Integer grade, @NotBlank @Size(max = 100) String name) {}
    record UpdateRequest(@Size(max = 100) @Pattern(regexp = "(?s).*\\S.*") String name, @Pattern(regexp = "ACTIVE|HIDDEN") String status) {}
    record MergeRequest(@NotNull UUID intoId) {}

    private final JdbcClient jdbc;

    TopicController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @GetMapping("/api/v1/assessments/topics")
    List<Topic> active(@RequestParam String subject, @RequestParam String level, @RequestParam(required = false) Integer grade) {
        return jdbc.sql(Topics.SELECT + " WHERE t.status = 'ACTIVE' AND t.subject_code = :subject AND t.level_code = :level"
                        + " AND (cast(:grade AS smallint) IS NULL OR t.grade IS NULL OR t.grade = :grade) ORDER BY t.grade NULLS FIRST, t.name")
                .param("subject", subject).param("level", level).param("grade", grade).query(Topic.class).list();
    }

    @GetMapping("/api/v1/assessments/admin/topics")
    @PreAuthorize("hasRole('ADMIN')")
    List<Topic> all(@RequestParam String subject, @RequestParam String level) {
        return jdbc.sql(Topics.SELECT + " WHERE t.subject_code = ? AND t.level_code = ? ORDER BY t.status, t.grade NULLS FIRST, t.name")
                .params(subject, level).query(Topic.class).list();
    }

    @PostMapping("/api/v1/assessments/admin/topics")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    Topic create(@Valid @RequestBody CreateRequest r) {
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO topics (id, subject_code, level_code, grade, name) VALUES (?, ?, ?, ?, ?)")
                    .params(id, r.subjectCode(), r.levelCode(), r.grade(), clean(r.name())).update();
        } catch (DuplicateKeyException e) {
            throw exists();
        }
        return get(id);
    }

    @PatchMapping("/api/v1/assessments/admin/topics/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Topic update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        Topic t = lock(id);
        String name = r.name() == null ? t.name() : clean(r.name());
        try {
            jdbc.sql("UPDATE topics SET name = ?, status = ? WHERE id = ?").params(name, r.status() == null ? t.status() : r.status(), id).update();
        } catch (DuplicateKeyException e) {
            throw exists();
        }
        jdbc.sql("UPDATE questions SET topic = ? WHERE topic_id = ?").params(name, id).update();
        renameInWaitingExams(t, name);
        return get(id);
    }

    /** Moves every question to the other topic. Copies already given to learners keep the old name. There is no undo. */
    @PostMapping("/api/v1/assessments/admin/topics/{id}/merge")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Topic merge(@PathVariable UUID id, @Valid @RequestBody MergeRequest r) {
        Topic from = lock(id);
        Topic into = get(r.intoId());
        if (into.id().equals(id) || !into.status().equals("ACTIVE") || !into.subjectCode().equals(from.subjectCode())
                || !into.levelCode().equals(from.levelCode())) throw Topics.invalid();
        jdbc.sql("UPDATE questions SET topic_id = ?, topic = ? WHERE topic_id = ?").params(into.id(), into.name(), id).update();
        jdbc.sql("UPDATE draft_questions SET topic_id = ? WHERE topic_id = ?").params(into.id(), id).update();
        jdbc.sql("UPDATE topics SET status = 'HIDDEN', merged_into = ? WHERE id = ? OR merged_into = ?").params(into.id(), id, id).update();
        renameInWaitingExams(from, into.name());
        return get(into.id());
    }

    /** Exams assigned before the exam snapshot pick their questions by topic name when the learner starts. */
    private void renameInWaitingExams(Topic t, String name) {
        jdbc.sql("""
                UPDATE exams e SET topics = array_to_string(ARRAY(
                    SELECT CASE WHEN topic_key(x) = topic_key(:old) THEN :new ELSE x END FROM unnest(string_to_array(topics, E'\\n')) x), E'\\n')
                WHERE topics IS NOT NULL AND subject_code = :subject AND level_code = :level
                  AND NOT EXISTS (SELECT 1 FROM attempts a WHERE a.exam_id = e.id)""")
                .param("old", t.name()).param("new", name).param("subject", t.subjectCode()).param("level", t.levelCode()).update();
    }

    private Topic lock(UUID id) {
        jdbc.sql("SELECT id FROM topics WHERE id = ? FOR UPDATE").param(id).query(UUID.class).optional();
        Topic t = get(id);
        if (t.mergedInto() != null) throw new ApiException(HttpStatus.CONFLICT, "TOPIC_MERGED", "Chủ đề đã gộp vào chủ đề khác");
        return t;
    }

    private Topic get(UUID id) {
        return jdbc.sql(Topics.SELECT + " WHERE t.id = ?").param(id).query(Topic.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TOPIC_NOT_FOUND", "Không tìm thấy chủ đề"));
    }

    private static String clean(String name) { return name.strip().replaceAll("\\s+", " "); }

    private static ApiException exists() {
        return new ApiException(HttpStatus.CONFLICT, "TOPIC_EXISTS", "Môn và cấp này đã có chủ đề cùng tên");
    }
}
