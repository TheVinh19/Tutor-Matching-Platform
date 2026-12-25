package vn.giasu.assessment.topics;

import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/** Looks topics up for the features that attach one to a question. */
@Component
public class Topics {
    /** questionCount: approved questions of the shared bank, without tutors' private ones. */
    public record Topic(UUID id, String subjectCode, String levelCode, Integer grade, String name, String status, UUID mergedInto,
                        int questionCount) {}

    static final String SELECT = """
            SELECT t.id, t.subject_code, t.level_code, t.grade, t.name, t.status, t.merged_into,
                   (SELECT count(*) FROM questions q WHERE q.topic_id = t.id AND q.status = 'APPROVED' AND q.owner_tutor_id IS NULL)::int
                       AS question_count
            FROM topics t
            """;

    private final JdbcClient jdbc;

    Topics(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** The topic a new question may use: active, and of the same subject and level. */
    public Topic require(UUID id, String subject, String level) {
        return jdbc.sql(SELECT + " WHERE t.id = ? AND t.subject_code = ? AND t.level_code = ? AND t.status = 'ACTIVE'").params(id, subject, level)
                .query(Topic.class).optional().orElseThrow(Topics::invalid);
    }

    /** By name, ignoring case and extra spaces. The name of a merged topic gives the topic that replaced it. */
    public Optional<Topic> byName(String subject, String level, String name) {
        return jdbc.sql(SELECT + """
                WHERE t.status = 'ACTIVE' AND t.id IN (SELECT coalesce(n.merged_into, n.id) FROM topics n
                      WHERE n.subject_code = ? AND n.level_code = ? AND topic_key(n.name) = topic_key(?))
                ORDER BY t.grade NULLS FIRST LIMIT 1""").params(subject, level, name).query(Topic.class).optional();
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOPIC", "Chủ đề không thuộc danh mục của môn và cấp này");
    }
}
