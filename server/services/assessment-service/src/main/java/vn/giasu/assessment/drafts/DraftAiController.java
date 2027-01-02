package vn.giasu.assessment.drafts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.Cell;
import vn.giasu.assessment.ai.AiClient.GenerateRequest;
import vn.giasu.assessment.ai.AiClient.Past;
import vn.giasu.assessment.ai.AiClient.Plan;
import vn.giasu.assessment.ai.AiClient.PlanRequest;
import vn.giasu.assessment.ai.AiClient.Spec;
import vn.giasu.assessment.ai.AiClient.Written;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.Outcome;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.ai.AiTasks.Task;
import vn.giasu.assessment.drafts.DraftConfig.TopicWeight;
import vn.giasu.assessment.drafts.DraftEdits.IntentView;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.exams.Paper;
import vn.giasu.assessment.drafts.Proposals.Proposal;
import vn.giasu.assessment.drafts.Proposals.Result;
import vn.giasu.assessment.drafts.Targets.Target;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.assessment.topics.Topics.Topic;
import vn.giasu.assessment.exams.Comparison.Standing;
import vn.giasu.assessment.exams.Exams;
import vn.giasu.common.web.ApiException;

/**
 * AI for the tutor who writes a draft. ai-service decides who may use AI and how often; here is decided what is asked and what the answer may
 * change. Topics go out as t1, t2..., never with our ids.
 */
@RestController
@RequestMapping("/api/v1/assessments")
@PreAuthorize("hasRole('TUTOR')")
class DraftAiController {
    /** fromResults: for the next exam of the period's learner, from how the last ones went; then the message may be left out. */
    record SentenceRequest(@Size(max = 1000) String message, Boolean fromResults) {}
    /** questionIds: what the tutor has chosen; left out when only the sentence says which questions are meant. */
    record IntentRequest(@NotBlank @Size(max = 1000) String message, @Size(max = 50) List<@NotNull UUID> questionIds) {}
    /** Null, or no topics: the sentence does not say. operationId: send it with the task that follows, then both are one use. basis: the results used. */
    record PlanView(UUID operationId, Integer durationMinutes, DraftConfig config, boolean simulated, List<Standing> basis) {}
    /**
     * clientRequestId: made for one click, so a request sent twice is one task. missingOf, with GENERATE: only the questions that task could not
     * get. questionIds, with every other action: the questions it is about; instruction: the tutor's own words.
     */
    record TaskRequest(@NotNull UUID clientRequestId, UUID operationId, @NotNull AiAction action, UUID missingOf, @Size(max = 50) List<@NotNull UUID> questionIds,
                       @Size(max = 1000) String instruction) {}
    record Started(UUID taskId) {}
    record TaskView(Task task, List<Proposal> proposals) {}
    /** task: the last one. review: the last with remarks, which stay useful while the tutor works on them. proposals: everything still waiting. */
    record WorkView(Task task, Task review, List<Proposal> proposals) {}
    /** overwrite: for questions changed since, the version of the question the tutor sees and gives up for AI's. */
    record DecideRequest(@Size(max = 50) List<@NotNull UUID> accept, @Size(max = 50) List<@NotNull UUID> reject,
                         @Size(max = 50) Map<UUID, @NotNull Integer> overwrite) {}
    record Decided(Draft draft, List<DraftQuestion> questions, List<Result> results) {}
    /** Kept with the task. note: the tutor's own words. */
    private record Order(UUID operationId, String note, List<Target> targets) {}

    /** What ai-service takes in one request. */
    static final int MAX_KNOWN = 100;
    static final int MAX_AVOID = 200;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Drafts drafts;
    private final Proposals proposals;
    private final DraftEdits edits;
    private final Topics topics;
    private final AiTasks tasks;
    private final AiClient ai;
    private final Exams exams;
    private final BookingClient booking;

    DraftAiController(JdbcClient jdbc, JsonMapper json, Drafts drafts, Proposals proposals, DraftEdits edits, Topics topics, AiTasks tasks, AiClient ai,
                      Exams exams, BookingClient booking) {
        this.jdbc = jdbc;
        this.json = json;
        this.drafts = drafts;
        this.proposals = proposals;
        this.edits = edits;
        this.topics = topics;
        this.tasks = tasks;
        this.ai = ai;
        this.exams = exams;
        this.booking = booking;
    }

    /** Reads settings out of a sentence for the tutor to check; the draft stays as it is. No transaction: the answer may take a minute. */
    @PostMapping("/drafts/{id}/ai-plan")
    PlanView plan(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SentenceRequest r) {
        Draft d = drafts.get(id, caller(jwt));
        List<Topic> known = topics.active(d.subjectCode(), d.levelCode(), d.grade()).stream().limit(MAX_KNOWN).toList();
        if (known.isEmpty()) throw noTopics();
        boolean fromResults = Boolean.TRUE.equals(r.fromResults());
        String message = r.message() == null || r.message().isBlank() ? null : r.message().strip();
        if (message == null && !fromResults) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Nhập mô tả đề bạn cần");
        List<UUID> ids = known.stream().map(Topic::id).toList();
        List<Standing> basis = fromResults ? basis(d, ids) : List.of();
        UUID operation = UUID.randomUUID();
        Plan p = ai.plan(new PlanRequest(operation, d.tutorId(), "TUTOR", d.subjectCode(), d.levelCode(), d.grade(), coded(known), message,
                basis.stream().map(s -> new Past(code(ids.indexOf(s.topicId())), s.percent(), s.trend().name())).toList(),
                basis.isEmpty() ? null : booking.plan(d.planId()).learnerId()));
        return new PlanView(operation, p.durationMinutes(), new DraftConfig(p.questionCount(), p.easy(), p.medium(), p.hard(),
                p.topics().stream().map(t -> new TopicWeight(known.get(index(t.code())).id(), t.weight())).toList(), p.note()), p.simulated(), basis);
    }

    /** Says which action and which questions a sentence means. The tutor confirms both before a task starts. No transaction, as above. */
    @PostMapping("/drafts/{id}/ai-intent")
    IntentView intent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody IntentRequest r) {
        return edits.intent(drafts.get(id, caller(jwt)), r.message().strip(), Objects.requireNonNullElse(r.questionIds(), List.of()));
    }

    /** GENERATE: questions for the settings saved in the draft. Any other action: work on the questions named. */
    @PostMapping("/drafts/{id}/ai-tasks")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    Started start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody TaskRequest r) {
        Draft d = drafts.lock(id, caller(jwt));
        if (d.paper() != null) throw Paper.fixed("AI chưa soạn được cho đề làm trên trang đề");
        UUID operation = r.operationId() == null ? UUID.randomUUID() : r.operationId();
        if (r.action() != AiAction.GENERATE) {
            return new Started(edits.start(d, r.clientRequestId(), operation, r.action(), Objects.requireNonNullElse(r.questionIds(), List.of()),
                    r.instruction() == null || r.instruction().isBlank() ? null : r.instruction().strip()));
        }
        Order order = r.missingOf() == null ? order(d, operation) : missing(d, operation, r.missingOf());
        List<UUID> ids = order.targets().stream().map(Target::topicId).distinct().toList();
        List<Topic> chosen = ids.stream().map(topics::current).toList();
        List<Cell> cells = order.targets().stream().map(t -> new Cell(code(ids.indexOf(t.topicId())), t.difficulty(), t.count())).toList();
        List<String> avoid = Stream.concat(drafts.questions(id).stream().filter(q -> !q.essay()).map(DraftQuestion::content), proposals.pending(id).stream().map(p -> p.after().content()))
                .filter(c -> !c.isBlank()).limit(MAX_AVOID).toList();
        GenerateRequest request = new GenerateRequest(operation, d.tutorId(), "TUTOR",
                new Spec(d.subjectCode(), d.levelCode(), d.grade(), coded(chosen), cells, order.note()), avoid);
        return new Started(tasks.start(d.tutorId(), r.clientRequestId(), On.DRAFT, id, r.action().name(), order, order.targets().stream().mapToInt(Target::count).sum(),
                () -> ai.generate(request), (task, written) -> write(d, task, chosen, written)));
    }

    /** What the page shows when it opens. */
    @GetMapping("/drafts/{id}/ai-tasks")
    WorkView work(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        drafts.get(id, caller(jwt));
        return new WorkView(tasks.latest(On.DRAFT, id).orElse(null), tasks.lastDone(id, AiAction.REVIEW.name()).orElse(null), proposals.pending(id));
    }

    @GetMapping("/ai-tasks/{id}")
    TaskView task(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return view(tasks.get(id, caller(jwt))); }

    @PostMapping("/ai-tasks/{id}/cancel")
    TaskView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return view(tasks.cancel(id, caller(jwt))); }

    @PostMapping("/ai-tasks/{id}/proposals/decide")
    @Transactional
    Decided decide(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DecideRequest r) {
        UUID tutor = caller(jwt);
        Task task = tasks.get(id, tutor);
        List<UUID> accept = Objects.requireNonNullElse(r.accept(), List.of());
        List<UUID> reject = Objects.requireNonNullElse(r.reject(), List.of());
        if (accept.isEmpty() && reject.isEmpty() || !Collections.disjoint(accept, reject)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DECISION", "Chọn chấp nhận hoặc từ chối cho từng đề xuất");
        }
        List<Result> results = proposals.decide(drafts.lock(task.draftId(), tutor), id, accept, reject,
                Objects.requireNonNullElse(r.overwrite(), Map.of()));
        return new Decided(drafts.get(task.draftId(), tutor), drafts.questions(task.draftId()), results);
    }

    /** Only topics the new exam may have. 409 NOT_ENOUGH_DATA rather than a guess. */
    private List<Standing> basis(Draft d, List<UUID> topics) {
        if (d.planId() == null) throw new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_DATA", "Đề chưa gắn với kỳ học nào nên không có kết quả để dựa vào");
        List<Standing> all = exams.standings(booking.chain(d.planId()).stream().map(PlanSummary::id).toList()).stream().filter(s -> topics.contains(s.topicId())).toList();
        if (all.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_DATA", "Chưa đủ dữ liệu: cần một bài đã nộp có từ 4 câu của cùng một chủ đề. Bạn mô tả đề bằng lời nhé");
        }
        return all;
    }

    private static Order order(Draft d, UUID operation) {
        DraftConfig c = d.config();
        if (c.questionCount() == null || c.topics() == null || c.topics().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONFIG_INCOMPLETE", "Nhập số câu và chọn ít nhất một chủ đề");
        }
        return new Order(operation, c.note(), Targets.of(c));
    }

    /** In the words of that task: the settings may have changed since. */
    private Order missing(Draft d, UUID operation, UUID earlier) {
        return jdbc.sql("SELECT request ->> 'note' AS note, coalesce(result -> 'missing', '[]')::text AS missing FROM ai_tasks WHERE id = ? AND draft_id = ?")
                .params(earlier, d.id()).query((rs, n) -> {
                    List<Target> targets = json.readValue(rs.getString("missing"), new TypeReference<>() {});
                    if (targets.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "NOTHING_MISSING", "Lần tạo đó không thiếu câu nào");
                    return new Order(operation, rs.getString("note"), targets);
                }).optional().orElseThrow(AiTasks::notFound);
    }

    /** Straight into a draft that is empty by now, where nothing can be overwritten; otherwise the tutor chooses what to add. */
    private Outcome write(Draft asked, UUID task, List<Topic> chosen, Written w) {
        Draft d = drafts.find(asked.id(), asked.tutorId(), " FOR UPDATE");
        List<DraftQuestion> questions = w.items().stream().map(q -> {
            Topic t = chosen.get(index(q.topic()));
            return new DraftQuestion(UUID.randomUUID(), 0, QuestionType.MULTIPLE_CHOICE, null, t.id(), t.name(), q.difficulty(), q.content(), QuestionBody.plain(q.options(), q.correct()),
                    q.explanation(), 0, false, false, "AI", "AI", null, task, false, null, null, false, null);
        }).toList();
        if (d.status().equals("ACTIVE") && drafts.questions(d.id()).isEmpty()) {
            int version = drafts.bump(d.id());
            questions.forEach(q -> drafts.save(d.id(), q, version));
        } else {
            proposals.add(task, questions);
        }
        List<Target> missing = w.missing().stream().map(c -> new Target(chosen.get(index(c.topic())).id(), c.difficulty(), c.count())).toList();
        return new Outcome(questions.size(), Map.of("missing", missing), w.provider(), w.model());
    }

    private TaskView view(Task task) { return new TaskView(task, proposals.ofTask(task)); }

    static ApiException noTopics() {
        return new ApiException(HttpStatus.CONFLICT, "NO_TOPICS", "Môn và cấp này chưa có chủ đề. Nhờ quản trị viên thêm chủ đề trước");
    }

    static List<AiClient.Topic> coded(List<Topic> topics) {
        return IntStream.range(0, topics.size()).mapToObj(i -> new AiClient.Topic(code(i), topics.get(i).name(), topics.get(i).grade())).toList();
    }

    static String code(int index) { return "t" + (index + 1); }

    static int index(String code) { return Integer.parseInt(code.substring(1)) - 1; }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
