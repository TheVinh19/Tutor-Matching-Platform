package vn.giasu.assessment.drafts;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.ai.AiTasks.Task;
import vn.giasu.assessment.drafts.AiAction.Field;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.web.ApiException;

/** What AI proposes for a draft that already has questions. The draft changes only when the tutor accepts. */
@Component
class Proposals {
    /** What a question with four options says; AI writes no other kind. topic: the name at the time, for the page. */
    record Text(String content, List<String> options, String correct, String explanation, UUID topicId, String topic, int difficulty) {
        static Text of(DraftQuestion q) {
            return new Text(q.content(), q.options(), q.correct(), q.explanation(), q.topicId(), q.topic(), q.difficulty());
        }

        /** These fields of the other text, the rest of this one. */
        Text with(Text o, List<Field> f) {
            return new Text(f.contains(Field.CONTENT) ? o.content : content, f.contains(Field.OPTIONS) ? o.options : options,
                    f.contains(Field.CORRECT) ? o.correct : correct, f.contains(Field.EXPLANATION) ? o.explanation : explanation,
                    f.contains(Field.TOPIC) ? o.topicId : topicId, f.contains(Field.TOPIC) ? o.topic : topic, f.contains(Field.DIFFICULTY) ? o.difficulty : difficulty);
        }

        boolean same(Text o, Field f) {
            return switch (f) {
                case CONTENT -> content.equals(o.content);
                case OPTIONS -> options.equals(o.options);
                case CORRECT -> Objects.equals(correct, o.correct);
                case EXPLANATION -> explanation.equals(o.explanation);
                case TOPIC -> Objects.equals(topicId, o.topicId);
                case DIFFICULTY -> difficulty == o.difficulty;
            };
        }
    }
    /**
     * ADD: a new question. UPDATE: `fields` of the question become those of `after`, which is the whole question. STALE: the question is no longer
     * what it was when AI was asked. action and instruction: of the task, to ask the same again. warning: what to look at after accepting.
     */
    record Proposal(UUID id, UUID taskId, int no, String op, UUID questionId, List<Field> fields, AiAction action, String instruction, @JsonIgnore Text before,
                    Text after, String status, String warning) {}
    record Result(UUID id, String status) {}

    /** The question itself: whatever changes, it must fit these. */
    private static final List<Field> CORE = List.of(Field.CONTENT, Field.OPTIONS, Field.CORRECT);
    private static final String SELECT = """
            SELECT p.*, t.kind, t.request ->> 'instruction' AS instruction FROM ai_proposals p JOIN ai_tasks t ON t.id = p.task_id
            """;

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

    /** before: the question as AI got it. A proposal still waiting for the same question is dropped: the tutor has asked for another one. */
    void change(UUID task, int no, DraftQuestion before, List<Field> fields, Text after) {
        jdbc.sql("UPDATE ai_proposals SET status = 'REJECTED', decided_at = app_now() WHERE question_id = ? AND op = 'UPDATE' AND status = 'PENDING'")
                .param(before.id()).update();
        jdbc.sql("INSERT INTO ai_proposals (id, task_id, no, op, question_id, fields, before, after) VALUES (?, ?, ?, 'UPDATE', ?, ?::text[], ?::jsonb, ?::jsonb)")
                .params(UUID.randomUUID(), task, no, before.id(), fields.stream().map(Field::name).collect(Collectors.joining(",", "{", "}")),
                        json.writeValueAsString(Text.of(before)), json.writeValueAsString(after)).update();
    }

    /** Without those for a question that is gone. */
    List<Proposal> ofTask(Task task) {
        Map<UUID, DraftQuestion> now = now(task.draftId());
        return all(task.id(), now).stream().filter(p -> !p.status().equals("STALE") || now.containsKey(p.questionId())).toList();
    }

    /** Of every task of the draft, oldest first; with those whose question has changed since. */
    List<Proposal> pending(UUID draft) {
        Map<UUID, DraftQuestion> now = now(draft);
        return jdbc.sql(SELECT + "WHERE t.draft_id = ? AND p.status = 'PENDING' ORDER BY t.created_at, p.no").param(draft).query((rs, n) -> proposal(rs, now)).list()
                .stream().filter(p -> p.op().equals("ADD") || now.containsKey(p.questionId())).toList();
    }

    /**
     * The caller has locked the draft. A question accepted by itself counts as read; several at once still have to be read one by one. What was
     * decided before keeps its answer, so a request sent twice changes nothing. Not taken: a proposal for a locked question, which goes on waiting,
     * and a stale one, unless overwrite has the version the question is at now, so the tutor has seen both: then the question becomes all of
     * `after`, because the new parts were written for the rest of it. A question that is no longer one for AI is never overwritten.
     */
    List<Result> decide(Draft d, UUID task, List<UUID> accept, List<UUID> reject, Map<UUID, Integer> overwrite) {
        List<UUID> ids = Stream.concat(accept.stream(), reject.stream()).distinct().toList();
        Map<UUID, DraftQuestion> now = now(d.id());
        List<Proposal> chosen = all(task, now).stream().filter(p -> ids.contains(p.id())).toList();
        if (chosen.size() != ids.size()) throw new ApiException(HttpStatus.NOT_FOUND, "PROPOSAL_NOT_FOUND", "Không tìm thấy đề xuất");
        List<Proposal> taken = chosen.stream().filter(p -> accept.contains(p.id()))
                .filter(p -> p.op().equals("ADD") || now.containsKey(p.questionId()) && !now.get(p.questionId()).locked())
                .filter(p -> p.status().equals("PENDING")
                        || p.status().equals("STALE") && now.get(p.questionId()).classic() && Objects.equals(overwrite.get(p.questionId()), now.get(p.questionId()).version())).toList();
        if (!taken.isEmpty()) {
            drafts.requireRoom(d.id(), (int) taken.stream().filter(p -> p.op().equals("ADD")).count());
            if (taken.size() > 1 || taken.getFirst().status().equals("STALE")) drafts.saveVersion(d, "BEFORE_AI", null);
            int version = drafts.bump(d.id());
            for (Proposal p : taken) {
                DraftQuestion q = accepted(p, now.get(p.questionId()), taken.size() == 1);
                drafts.save(d.id(), q, version);
                jdbc.sql("UPDATE ai_proposals SET status = 'ACCEPTED', question_id = ?, decided_at = app_now() WHERE id = ?").params(q.id(), p.id()).update();
            }
            drafts.syncFiles(d);
        }
        if (!reject.isEmpty()) {
            jdbc.sql("UPDATE ai_proposals SET status = 'REJECTED', decided_at = app_now() WHERE task_id = :task AND id IN (:ids) AND status = 'PENDING'")
                    .param("task", task).param("ids", reject).update();
        }
        Map<UUID, DraftQuestion> then = now(d.id());
        return all(task, then).stream().filter(p -> ids.contains(p.id())).map(p -> new Result(p.id(), p.status())).toList();
    }

    /** q: the question to change, null for a new one. */
    private static DraftQuestion accepted(Proposal p, DraftQuestion q, boolean read) {
        Text t = q == null || p.status().equals("STALE") ? p.after() : Text.of(q).with(p.after(), p.fields());
        boolean written = q == null || p.action() == AiAction.REPLACE; // nothing is left of where it came from
        QuestionBody body = q == null ? QuestionBody.plain(t.options(), t.correct()) : q.body().with(t.options(), t.correct());
        return new DraftQuestion(q == null ? UUID.randomUUID() : q.id(), 0, QuestionType.MULTIPLE_CHOICE, q == null ? null : q.maxPoints(), t.topicId(),
                t.topic(), t.difficulty(), t.content(), body, t.explanation(), 0, false, read, written ? "AI" : q.origin(), "AI",
                written ? null : q.sourceQuestionId(), p.taskId(), false,
                q == null ? null : q.sectionId(), q == null ? null : q.stimulusId(), q != null && q.pinned(), q == null ? null : q.problems());
    }

    private Map<UUID, DraftQuestion> now(UUID draft) {
        return draft == null ? Map.of() : drafts.questions(draft).stream().collect(Collectors.toMap(DraftQuestion::id, Function.identity()));
    }

    private List<Proposal> all(UUID task, Map<UUID, DraftQuestion> now) {
        return jdbc.sql(SELECT + "WHERE p.task_id = ? ORDER BY p.no").param(task).query((rs, n) -> proposal(rs, now)).list();
    }

    private Proposal proposal(ResultSet rs, Map<UUID, DraftQuestion> now) throws SQLException {
        Text after = json.readValue(rs.getString("after"), Text.class);
        String op = rs.getString("op"), status = rs.getString("status");
        AiAction action = AiAction.valueOf(rs.getString("kind"));
        UUID question = rs.getObject("question_id", UUID.class);
        List<Field> fields = Arrays.stream((String[]) rs.getArray("fields").getArray()).map(Field::valueOf).toList();
        Text before = null;
        if (op.equals("UPDATE")) {
            before = json.readValue(rs.getString("before"), Text.class);
            if (status.equals("PENDING") && !fresh(now.get(question), before, fields)) status = "STALE";
        }
        return new Proposal(rs.getObject("id", UUID.class), rs.getObject("task_id", UUID.class), rs.getInt("no"), op, question, fields, action,
                rs.getString("instruction"), before, after, status, action == AiAction.DISTRACTORS ? warning(before, after) : null);
    }

    /** Compared by what it says, not by version: moving the question or changing another field does not spoil a proposal. */
    private static boolean fresh(DraftQuestion q, Text before, List<Field> fields) {
        return q != null && q.classic() && Stream.concat(CORE.stream(), fields.stream()).allMatch(f -> Text.of(q).same(before, f));
    }

    /** The explanation stays, so it may still speak of an option that goes. */
    private static String warning(Text before, Text after) {
        String explanation = DraftRules.option(before.explanation());
        boolean named = before.options().stream().filter(o -> !after.options().contains(o)).map(DraftRules::option).filter(o -> !o.isEmpty())
                .anyMatch(o -> Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(o) + "(?![\\p{L}\\p{N}])").matcher(explanation).find());
        return named ? "Lời giải nhắc tới phương án bị thay. Xem lại lời giải sau khi chấp nhận." : null;
    }
}
