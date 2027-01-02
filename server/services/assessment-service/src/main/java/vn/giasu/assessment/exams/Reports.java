package vn.giasu.assessment.exams;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.Finding;
import vn.giasu.assessment.ai.AiClient.Report;
import vn.giasu.assessment.ai.AiClient.ReportRequest;
import vn.giasu.assessment.ai.AiClient.Result;
import vn.giasu.assessment.ai.AiClient.TopicLine;
import vn.giasu.assessment.ai.AiClient.Wrong;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.ai.AiTasks.Outcome;
import vn.giasu.assessment.ai.AiTasks.Task;
import vn.giasu.assessment.exams.Comparison.Line;
import vn.giasu.assessment.exams.Comparison.Trend;
import vn.giasu.assessment.exams.Exams.Compared;
import vn.giasu.assessment.exams.Exams.Row;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.web.ApiException;

/**
 * Reports of a tutor on the results of one learner. The numbers are fixed here, AI may put them into words for the tutor, and the learner reads
 * only what the tutor wrote, chose to share and published.
 */
@Component
class Reports {
    enum Section { SUMMARY, STRENGTHS, WEAKNESSES, ADVICE, NOTE }
    /** topic: its name; evidence: names of topics and places of questions, "Bài 1, câu 4". */
    record AiContent(List<Finding> strengths, List<Finding> weaknesses, List<String> advice, String summary, boolean simulated) {}
    /**
     * content: what is published. Only the tutor gets the fields after it: sections, the text of AI and the tutor's own, whether there is enough
     * to conclude anything, the last AI task, the exams whose topics the learner does not see because their answers are closed, and whether a score is
     * another one now than in the report.
     */
    record View(UUID id, UUID planId, List<UUID> examIds, String status, JsonNode metrics, Map<Section, String> content, OffsetDateTime publishedAt,
                Set<Section> sections, AiContent aiContent, Map<Section, String> tutorContent, Boolean enoughData, Task task, OffsetDateTime updatedAt, List<UUID> closedExamIds, Boolean scoresChanged) {}
    private record Stored(UUID id, UUID planId, UUID tutorId, UUID learnerId, List<UUID> examIds, String status, JsonNode metrics, Map<Section, String> content,
                          OffsetDateTime publishedAt, Set<Section> sections, AiContent ai, Map<Section, String> tutorContent, OffsetDateTime updatedAt) {}
    /** What is kept with the task. */
    private record Order(UUID operationId, String instruction) {}

    private static final TypeReference<Map<Section, String>> TEXTS = new TypeReference<>() {};
    /** What ai-service takes in one request. */
    private static final int MAX_WRONG = 40;
    private static final String MOCK = "[Mock]";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Exams exams;
    private final AiTasks tasks;
    private final AiClient ai;
    private final Outbox outbox;

    Reports(JdbcClient jdbc, JsonMapper json, Exams exams, AiTasks tasks, AiClient ai, Outbox outbox) {
        this.jdbc = jdbc;
        this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build(); // numbers of a report made before a field was added
        this.exams = exams;
        this.tasks = tasks;
        this.ai = ai;
        this.outbox = outbox;
    }

    /** A draft for these exams, or the report they already have; the numbers of a draft are brought up to date, and what AI wrote about other numbers goes. */
    @Transactional
    View create(PlanSummary plan, List<UUID> chain, List<UUID> examIds, boolean useAi) {
        Compared numbers = exams.compare(chain, examIds, 1);
        if (numbers.exams().stream().anyMatch(e -> !e.exam().tutorId().equals(plan.tutorId()) || !e.exam().learnerId().equals(plan.learnerId()))) throw Exams.notFound();
        UUID id = jdbc.sql("""
                INSERT INTO learning_reports (id, plan_id, tutor_id, learner_id, exam_ids, metrics) VALUES (?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (exam_ids) DO UPDATE SET metrics = CASE learning_reports.status WHEN 'DRAFT' THEN excluded.metrics ELSE learning_reports.metrics END,
                    ai_content = CASE WHEN learning_reports.status = 'DRAFT' AND learning_reports.metrics -> 'topics' <> excluded.metrics -> 'topics' THEN NULL
                        ELSE learning_reports.ai_content END
                RETURNING id""").params(UUID.randomUUID(), plan.id(), plan.tutorId(), plan.learnerId(), examIds.stream().sorted().toArray(UUID[]::new),
                json.writeValueAsString(numbers)).query(UUID.class).single();
        Stored r = lock(id, plan.tutorId());
        if (useAi && r.status().equals("DRAFT") && enough(numbers)) write(r, numbers, UUID.randomUUID(), null);
        return forTutor(r);
    }

    /** The tutor's own; other people see published ones only. */
    List<View> ofPlans(List<UUID> plans, boolean tutor, boolean learner) {
        return jdbc.sql("SELECT * FROM learning_reports WHERE plan_id IN (:plans) AND (:all OR status = 'PUBLISHED') ORDER BY created_at DESC")
                .param("plans", plans).param("all", tutor).query((rs, n) -> stored(rs)).list().stream().map(tutor ? this::forTutor : r -> forReader(r, learner)).toList();
    }

    View get(UUID id, UUID caller, boolean admin) {
        Stored r = find(id, "");
        if (caller.equals(r.tutorId())) return forTutor(r);
        if (r.status().equals("PUBLISHED") && (admin || caller.equals(r.learnerId()))) return forReader(r, caller.equals(r.learnerId()));
        throw notFound();
    }

    /** Sections and fields left out keep their value. */
    @Transactional
    View edit(UUID id, UUID tutor, Map<Section, String> content, Set<Section> sections) {
        Stored r = draft(id, tutor);
        Map<Section, String> texts = new TreeMap<>(r.tutorContent());
        if (content != null) texts.putAll(content);
        texts.values().removeIf(t -> t == null || t.isBlank());
        jdbc.sql("UPDATE learning_reports SET tutor_content = ?::jsonb, sections = ?, updated_at = app_now() WHERE id = ?")
                .params(json.writeValueAsString(texts), (sections == null ? r.sections() : sections).stream().map(Section::name).toArray(String[]::new), id).update();
        return forTutor(find(id, ""));
    }

    @Transactional
    UUID rewrite(UUID id, UUID tutor, UUID clientRequestId, String instruction) {
        Stored r = draft(id, tutor);
        Compared numbers = json.treeToValue(r.metrics(), Compared.class);
        if (!enough(numbers)) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_DATA", "Chưa đủ dữ liệu: cần ít nhất một chủ đề có từ " + Comparison.MIN_QUESTIONS + " câu trong mỗi bài");
        }
        return write(r, numbers, clientRequestId, instruction);
    }

    /** acceptMock: the tutor knows that the text still holds sample sentences. */
    @Transactional
    View publish(UUID id, UUID tutor, boolean acceptMock) {
        Stored r = lock(id, tutor);
        if (r.status().equals("PUBLISHED")) return forTutor(r);
        Map<Section, String> shared = new TreeMap<>(r.tutorContent());
        shared.keySet().retainAll(r.sections());
        if (shared.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_EMPTY", "Viết nhận xét cho ít nhất một mục được chia sẻ rồi mới công bố");
        if (!acceptMock && shared.values().stream().anyMatch(t -> t.contains(MOCK))) {
            throw new ApiException(HttpStatus.CONFLICT, "MOCK_CONTENT", "Nhận xét còn chữ mẫu của AI mô phỏng ([Mock])");
        }
        jdbc.sql("UPDATE learning_reports SET status = 'PUBLISHED', published_content = ?::jsonb, published_at = app_now(), updated_at = app_now() WHERE id = ?")
                .params(json.writeValueAsString(shared), id).update();
        List<String> titles = r.metrics().path("exams").valueStream().map(e -> e.path("exam").path("title").asString("")).toList();
        outbox.add("assessment.events", id.toString(), "REPORT_PUBLISHED", Map.of("reportId", id, "planId", r.planId(), "learnerId", r.learnerId(),
                "tutorId", r.tutorId(), "title", String.join(", ", titles)));
        return forTutor(find(id, ""));
    }

    /** The numbers as they are now, also in a published report. What AI wrote about other numbers goes; the tutor's own words stay. */
    @Transactional
    View refresh(UUID id, UUID tutor, List<UUID> chain) {
        Stored r = lock(id, tutor);
        jdbc.sql("""
                UPDATE learning_reports SET metrics = :numbers::jsonb, updated_at = app_now(), ai_content = CASE WHEN metrics -> 'topics' <> :numbers::jsonb -> 'topics' THEN NULL ELSE ai_content END
                WHERE id = :id""").param("numbers", json.writeValueAsString(exams.compare(chain, r.examIds(), 1))).param("id", id).update();
        return forTutor(find(id, ""));
    }

    /** Back to a draft: from now on nobody else sees it. */
    @Transactional
    View unpublish(UUID id, UUID tutor) {
        lock(id, tutor);
        jdbc.sql("UPDATE learning_reports SET status = 'DRAFT', published_content = NULL, published_at = NULL, updated_at = app_now() WHERE id = ?").param(id).update();
        return forTutor(find(id, ""));
    }

    private UUID write(Stored r, Compared numbers, UUID clientRequestId, String instruction) {
        List<Line> lines = numbers.topics();
        List<TopicLine> topics = IntStream.range(0, lines.size()).mapToObj(i -> new TopicLine(code(i), lines.get(i).topic(), lines.get(i).cells().stream()
                .map(c -> c == null ? null : new Result(c.correct(), c.total(), c.percent())).toList(), lines.get(i).change(), lines.get(i).trend().name())).toList();
        List<Wrong> wrong = new ArrayList<>();
        List<String> places = new ArrayList<>(); // of the wrong answers, for the tutor
        for (int exam = numbers.exams().size() - 1; exam >= 0; exam--) { // the latest first: there may be too many
            for (Mistake m : mistakes(numbers.exams().get(exam).attempt().id())) {
                int topic = IntStream.range(0, lines.size()).filter(i -> Objects.equals(m.topic(), lines.get(i).topicId())).findFirst().orElse(-1);
                if (topic < 0 || wrong.size() == MAX_WRONG) continue; // -1: the topic was merged since the numbers were taken
                wrong.add(new Wrong("q" + (wrong.size() + 1), code(topic), exam + 1, m.row().content(), m.text(m.row().answer()), m.text(m.row().body().correct()), m.row().explanation()));
                places.add("Bài " + (exam + 1) + ", câu " + m.row().position());
            }
        }
        Order order = new Order(UUID.randomUUID(), instruction);
        var exam = numbers.exams().getFirst().exam();
        ReportRequest request = new ReportRequest(order.operationId(), r.tutorId(), "TUTOR", r.learnerId(), exam.subjectCode(), exam.levelCode(), numbers.exams().size(),
                topics, wrong, instruction);
        return tasks.start(r.tutorId(), clientRequestId, On.REPORT, r.id(), "REPORT", order, 1, () -> ai.report(request), (task, written) -> {
            AiContent content = new AiContent(named(written.strengths(), lines, places), named(written.weaknesses(), lines, places), written.advice(), written.summary(),
                    "MOCK".equals(written.provider()));
            int kept = jdbc.sql("UPDATE learning_reports SET ai_content = ?::jsonb, ai_log_ref = ?, updated_at = app_now() WHERE id = ? AND metrics -> 'topics' = ?::jsonb")
                    .params(json.writeValueAsString(content), order.operationId(), r.id(), json.writeValueAsString(numbers.topics())).update();
            if (kept == 0) throw new ApiException(HttpStatus.CONFLICT, "NUMBERS_CHANGED", "Điểm đã thay đổi trong lúc AI viết. Nhờ AI viết lại theo điểm mới nhé");
            return new Outcome(1, Map.of(), written.provider(), written.model());
        });
    }

    /** One wrong answer to a question with four options; no other kind goes to AI. It stands under the topic it counts for today, as in {@link Comparison}. */
    private record Mistake(Row row, UUID topic) {
        String text(String letter) { return letter == null ? null : row.body().text(letter.charAt(0)); }
    }

    private List<Mistake> mistakes(UUID attempt) {
        List<Row> rows = exams.rows(attempt);
        List<Exams.Graded> graded = exams.graded(attempt);
        return IntStream.range(0, rows.size()).filter(i -> Boolean.FALSE.equals(graded.get(i).correct()) && rows.get(i).body().classic(rows.get(i).type())).mapToObj(i -> new Mistake(rows.get(i), graded.get(i).topicId())).toList();
    }

    private static List<Finding> named(List<Finding> findings, List<Line> lines, List<String> places) {
        return findings.stream().map(f -> new Finding(name(f.topic(), lines, places), f.text(), f.evidence().stream().map(e -> name(e, lines, places)).toList())).toList();
    }

    private static String name(String code, List<Line> lines, List<String> places) {
        int index = Integer.parseInt(code.substring(1)) - 1;
        return code.charAt(0) == 't' ? lines.get(index).topic() : places.get(index);
    }

    private static String code(int index) { return "t" + (index + 1); }

    private static boolean enough(Compared c) { return c.topics().stream().anyMatch(t -> t.trend() != Trend.NOT_ENOUGH_DATA); }

    private Stored draft(UUID id, UUID tutor) {
        Stored r = lock(id, tutor);
        if (!r.status().equals("DRAFT")) throw new ApiException(HttpStatus.CONFLICT, "REPORT_PUBLISHED", "Báo cáo đã công bố. Thu hồi rồi mới sửa được");
        return r;
    }

    private Stored lock(UUID id, UUID tutor) {
        Stored r = find(id, " FOR UPDATE");
        if (!tutor.equals(r.tutorId())) throw notFound();
        return r;
    }

    private Stored find(UUID id, String lock) {
        return jdbc.sql("SELECT * FROM learning_reports WHERE id = ?" + lock).param(id).query((rs, n) -> stored(rs)).optional().orElseThrow(Reports::notFound);
    }

    private View forTutor(Stored r) {
        return new View(r.id(), r.planId(), r.examIds(), r.status(), r.metrics(), r.content(), r.publishedAt(), r.sections(), r.ai(), r.tutorContent(),
                enough(json.treeToValue(r.metrics(), Compared.class)), tasks.latest(On.REPORT, r.id()).orElse(null), r.updatedAt(),
                exams.closed(r.examIds()), scoresChanged(r));
    }

    /** Another attempt counts now, or its score was corrected. */
    private boolean scoresChanged(Stored r) {
        return json.treeToValue(r.metrics(), Compared.class).exams().stream().anyMatch(t -> jdbc.sql("SELECT count(*) FROM exams e JOIN attempts a ON a.id = e.official_attempt_id WHERE e.id = ? AND a.id = ? AND a.score = ?")
                .params(t.exam().id(), t.attempt().id(), t.attempt().score()).query(Integer.class).single() == 0);
    }

    private View forReader(Stored r, boolean learner) {
        JsonNode metrics = learner ? json.valueToTree(exams.forLearner(json.treeToValue(r.metrics(), Compared.class))) : r.metrics();
        return new View(r.id(), r.planId(), r.examIds(), r.status(), metrics, r.content(), r.publishedAt(), null, null, null, null, null, null, null, null);
    }

    private Stored stored(ResultSet rs) throws SQLException {
        String content = rs.getString("published_content"), written = rs.getString("ai_content");
        return new Stored(rs.getObject("id", UUID.class), rs.getObject("plan_id", UUID.class), rs.getObject("tutor_id", UUID.class), rs.getObject("learner_id", UUID.class),
                List.of((UUID[]) rs.getArray("exam_ids").getArray()), rs.getString("status"), json.readTree(rs.getString("metrics")),
                content == null ? null : json.readValue(content, TEXTS), rs.getObject("published_at", OffsetDateTime.class),
                Set.copyOf(Arrays.stream((String[]) rs.getArray("sections").getArray()).map(Section::valueOf).toList()),
                written == null ? null : json.readValue(written, AiContent.class), json.readValue(rs.getString("tutor_content"), TEXTS),
                rs.getObject("updated_at", OffsetDateTime.class));
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Không tìm thấy báo cáo"); }
}
