package vn.giasu.assessment.homework;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.assessment.files.Blobs.UsedFile;

/** What was returned to the learner. Only ever added to. */
@Component
class Results {
    /** actorId null: the server marked it. reason: why an earlier result was corrected. */
    record Result(int no, BigDecimal score, Marks marks, UUID actorId, String reason, OffsetDateTime createdAt, List<UsedFile> files) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Blobs blobs;

    Results(JdbcClient jdbc, JsonMapper json, Blobs blobs) {
        this.jdbc = jdbc;
        this.json = json;
        this.blobs = blobs;
    }

    /** With the homework locked. Returns the id, which the files of the result hang on. The first result gives the work back. */
    UUID publish(UUID submission, UUID actor, BigDecimal score, Marks marks, String reason) {
        UUID id = jdbc.sql("""
                INSERT INTO grade_versions (submission_id, no, score, marks, actor_id, reason, created_at)
                SELECT ?, coalesce(max(no), 0) + 1, ?, ?::jsonb, ?, ?, ? FROM grade_versions WHERE submission_id = ? RETURNING id""")
                .params(submission, score, json.writeValueAsString(marks), actor, reason, Homeworks.moment(), submission).query(UUID.class).single();
        giveBack(submission);
        return id;
    }

    void giveBack(UUID submission) {
        jdbc.sql("UPDATE submissions SET state = 'RETURNED', returned_at = coalesce(returned_at, ?) WHERE id = ? AND state IN ('SUBMITTED', 'GRADING')").params(Homeworks.moment(), submission).update();
    }

    /** Oldest first. */
    List<Result> of(UUID submission) {
        return jdbc.sql("SELECT * FROM grade_versions WHERE submission_id = ? ORDER BY no").param(submission).query((rs, n) -> new Result(rs.getInt("no"), rs.getBigDecimal("score"),
                json.readValue(rs.getString("marks"), Marks.class), rs.getObject("actor_id", UUID.class), rs.getString("reason"), rs.getObject("created_at", OffsetDateTime.class),
                blobs.list(Use.GRADE, rs.getObject("id", UUID.class)))).list();
    }

    /** homeworkId, score: of the latest submission that was returned with one, as it was corrected last. */
    Map<UUID, BigDecimal> official(java.util.Collection<UUID> homework) {
        if (homework.isEmpty()) return Map.of();
        return jdbc.sql("""
                SELECT DISTINCT ON (s.homework_id) s.homework_id, g.score FROM submissions s JOIN grade_versions g ON g.submission_id = s.id
                WHERE s.homework_id IN (:ids) AND g.score IS NOT NULL ORDER BY s.homework_id, s.no DESC, g.no DESC""").param("ids", homework)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getBigDecimal(2))).list().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** 7.50 is "7,5". */
    static String text(BigDecimal points) { return points == null ? "" : points.stripTrailingZeros().toPlainString().replace('.', ','); }
}
