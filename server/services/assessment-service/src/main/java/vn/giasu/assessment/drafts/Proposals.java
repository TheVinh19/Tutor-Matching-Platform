package vn.giasu.assessment.drafts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.common.web.ApiException;

/** What AI proposes for a draft that already has questions. The draft changes only when the tutor accepts. */
@Component
class Proposals {
    /** What a question says. topic: the name at the time, for the page. */
    record Text(String content, List<String> options, String correct, String explanation, UUID topicId, String topic, int difficulty) {
        static Text of(DraftQuestion q) {
            return new Text(q.content(), q.options(), q.correct(), q.explanation(), q.topicId(), q.topic(), q.difficulty());
        }
    }
    record Proposal(UUID id, UUID taskId, int no, String op, Text after, String status) {}
    record Result(UUID id, String status) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Drafts drafts;

    Proposals(JdbcClient jdbc, JsonMapper json, Drafts drafts) {
        this.jdbc = jdbc;
        this.json = json;
        this.drafts = drafts;
    }

    void add(UUID task, List<DraftQuestion> questions) {
        for (int i = 0; i < questions.size(); i++) {
            jdbc.sql("INSERT INTO ai_proposals (id, task_id, no, op, after) VALUES (?, ?, ?, 'ADD', ?::jsonb)")
                    .params(UUID.randomUUID(), task, i + 1, json.writeValueAsString(Text.of(questions.get(i)))).update();
        }
    }

    List<Proposal> ofTask(UUID task) {
        return jdbc.sql("SELECT * FROM ai_proposals WHERE task_id = ? ORDER BY no").param(task).query((rs, n) -> proposal(rs)).list();
    }

    /** Of every task of the draft, oldest first. */
    List<Proposal> pending(UUID draft) {
        return jdbc.sql("""
                SELECT p.* FROM ai_proposals p JOIN ai_tasks t ON t.id = p.task_id
                WHERE t.draft_id = ? AND p.status = 'PENDING' ORDER BY t.created_at, p.no""").param(draft).query((rs, n) -> proposal(rs)).list();
    }

    /**
     * The caller has locked the draft. A question accepted by itself counts as read; several at once still have to be read one by one. What was
     * decided before keeps its answer, so a request sent twice changes nothing.
     */
    List<Result> decide(Draft d, UUID task, List<UUID> accept, List<UUID> reject) {
        List<UUID> ids = Stream.concat(accept.stream(), reject.stream()).distinct().toList();
        List<Proposal> chosen = ofTask(task).stream().filter(p -> ids.contains(p.id())).toList();
        if (chosen.size() != ids.size()) throw new ApiException(HttpStatus.NOT_FOUND, "PROPOSAL_NOT_FOUND", "Không tìm thấy đề xuất");
        List<Proposal> taken = chosen.stream().filter(p -> p.status().equals("PENDING") && accept.contains(p.id())).toList();
        if (!taken.isEmpty()) {
            drafts.requireRoom(d.id(), taken.size());
            if (taken.size() > 1) drafts.saveVersion(d, "BEFORE_AI", null);
            int version = drafts.bump(d.id());
            for (Proposal p : taken) {
                Text t = p.after();
                UUID question = UUID.randomUUID();
                drafts.save(d.id(), new DraftQuestion(question, 0, "MULTIPLE_CHOICE", null, t.topicId(), t.topic(), t.difficulty(), t.content(), t.options(),
                        t.correct(), t.explanation(), version, false, taken.size() == 1, "AI", "AI", null, task, false), version);
                jdbc.sql("UPDATE ai_proposals SET status = 'ACCEPTED', question_id = ?, decided_at = app_now() WHERE id = ?").params(question, p.id()).update();
            }
        }
        if (!reject.isEmpty()) {
            jdbc.sql("UPDATE ai_proposals SET status = 'REJECTED', decided_at = app_now() WHERE task_id = :task AND id IN (:ids) AND status = 'PENDING'")
                    .param("task", task).param("ids", reject).update();
        }
        return ofTask(task).stream().filter(p -> ids.contains(p.id())).map(p -> new Result(p.id(), p.status())).toList();
    }

    private Proposal proposal(ResultSet rs) throws SQLException {
        return new Proposal(rs.getObject("id", UUID.class), rs.getObject("task_id", UUID.class), rs.getInt("no"), rs.getString("op"),
                json.readValue(rs.getString("after"), Text.class), rs.getString("status"));
    }
}
