package vn.giasu.assessment.drafts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.drafts.DraftRules.Issue;
import vn.giasu.assessment.drafts.Drafts.Draft;
import vn.giasu.assessment.drafts.Drafts.Version;
import vn.giasu.assessment.exams.ExamExport;
import vn.giasu.assessment.exams.Exams;
import vn.giasu.assessment.exams.Layout;
import vn.giasu.assessment.exams.Layout.Place;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Paper;
import vn.giasu.assessment.exams.Parts;
import vn.giasu.assessment.exams.Parts.Part;
import vn.giasu.assessment.exams.Variants;
import vn.giasu.assessment.library.Shelf;
import vn.giasu.assessment.library.Shelf.Filter;
import vn.giasu.assessment.questions.QuestionBank;
import vn.giasu.assessment.questions.QuestionBank.Candidate;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.topics.Topics;
import vn.giasu.assessment.topics.Topics.Topic;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * A tutor writes an exam here before assigning it. Each question is saved on its own and carries a version, so two tabs only meet when
 * they change the same question. Everything that depends on the whole draft asks for the revision the tutor sees.
 */
@RestController
@RequestMapping("/api/v1/assessments/drafts")
@PreAuthorize("hasRole('TUTOR')")
class DraftController {
    enum Kind { PLACEMENT, PERIODIC, MIDTERM, FINAL, CUSTOM }
    enum Status { ACTIVE, ARCHIVED }
    /** What a change can empty. */
    enum Clear { TOPIC, CORRECT, POINTS }
    enum Action { DELETE, DUPLICATE, LOCK, UNLOCK, SET_DIFFICULTY, SET_TOPIC, SET_POINTS, MARK_READ }

    record CreateRequest(UUID planId, @Pattern(regexp = "[A-Z0-9_]{2,32}") String subjectCode, @Pattern(regexp = "[A-Z0-9_]{2,32}") String levelCode,
                         @Size(max = 200) String title, Kind kind, @Min(1) @Max(12) Integer grade, UUID fromDraftId, UUID fromExamId) {}
    /** A field left out keeps its value. revision: only needed to change the draft itself, not to put it somewhere else. */
    record UpdateRequest(Integer revision, UUID planId, @Size(max = 200) @Pattern(regexp = ".*\\S.*", message = "không được để trống") String title, Kind kind, @Min(1) @Max(12) Integer grade,
                         @Size(max = 2000) String instructions, @Min(5) @Max(180) Integer durationMinutes, @Valid DraftConfig config, Status status,
                         @Pattern(regexp = Shelf.PLACE) String folderId, @Size(max = 10) List<@NotNull @Size(max = 30) String> tags, Boolean starred) {
        boolean changesDraft() { return Stream.of(planId, title, kind, grade, instructions, durationMinutes, config, status).anyMatch(Objects::nonNull); }
    }
    /**
     * A field left out keeps its value; clear names those to empty. version: the one the tutor started from, for a change. reviewed = false when
     * adding: text written by AI that is still to be read. type: multiple choice when left out; an existing question changes its type only together
     * with body. resolved: problems of an import the tutor looked at; choosing an answer settles those about the answer. problems: only when adding, for
     * undoing a delete. options, correct: the short form of body for a question with four plain options; the other types do without it.
     */
    record QuestionRequest(Integer version, UUID topicId, @Min(1) @Max(3) Integer difficulty, @Size(max = 4000) String content,
                           @Size(min = 4, max = 4) List<@NotNull @Size(max = 1000) String> options, @Pattern(regexp = "[ABCD]") String correct,
                           @Size(max = 4000) String explanation, Boolean reviewed, Set<Clear> clear, QuestionType type,
                           @DecimalMin("0.01") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal maxPoints, QuestionBody body, Boolean pinned,
                           Set<String> resolved, @Size(max = 10) List<@NotNull @Pattern(regexp = "[A-Z_]{1,32}") String> problems) {
        static QuestionRequest of(UUID topicId, Integer difficulty) { return new QuestionRequest(null, topicId, difficulty, null, null, null, null, null, null, null, null, null, null, null, null); }
    }
    /** sourceQuestionId: the bank question this text was copied from, for undoing a delete. sectionId, stimulusId: where it goes; the last section when left out.
     * insteadOf: the deleted question this one brings back, so that it is still known where in the imported file it came from. */
    record AddRequest(@Valid QuestionRequest question, @Min(1) @Max(50) Integer position, @Size(min = 1, max = 50) List<@NotNull UUID> fromQuestionIds,
                      UUID sourceQuestionId, UUID sectionId, UUID stimulusId, UUID insteadOf) {}
    record BulkRequest(@NotNull Integer revision, @NotNull Action action, @NotNull @Size(min = 1, max = 50) List<@NotNull UUID> ids, @Size(max = 64) String value) {}
    record PlaceRequest(@NotNull UUID id, UUID sectionId, UUID stimulusId) {}
    /** items, or questionIds alone: every question stays in its section and with its text. */
    record OrderRequest(@NotNull Integer revision, @Size(max = 50) List<@NotNull UUID> questionIds, @Size(max = 50) List<@Valid @NotNull PlaceRequest> items) {}
    record SectionRequest(@NotNull UUID id, @Size(max = 200) String title, @Size(max = 2000) String instructions,
                          @DecimalMin("0.01") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal points, Boolean shuffle) {}
    record StimulusRequest(@NotNull UUID id, @NotNull UUID sectionId, Format format, @NotNull @Size(max = 20_000) String content) {}
    record LayoutRequest(@NotNull Integer revision, @NotNull @Size(min = 1, max = 20) List<@Valid @NotNull SectionRequest> sections,
                         @NotNull @Size(max = 50) List<@Valid @NotNull StimulusRequest> stimuli) {}
    /** replaces: the file this page had before it was drawn again. */
    record PageRequest(@NotNull UUID fileId, UUID replaces) {}
    record PagesRequest(@NotNull Integer revision, @NotNull @Size(max = MAX_PAGES) List<@Valid @NotNull PageRequest> pages) {}
    /** One part of the answer sheet. options: how many letters, 4 when left out. points: of each question. page: counted from 1. first: the number of its first question, else the one after the last. */
    record RowRequest(@Size(max = 200) String title, @NotNull QuestionType type, @NotNull @Min(1) @Max(50) Integer count, @Min(1) @Max(10) Integer options,
                      @NotNull @DecimalMin("0.01") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal points, @NotNull Integer page,
                      @Min(1) @Max(Paper.MAX_NO) Integer first, UUID topicId) {}
    record SheetRequest(@NotNull Integer revision, @NotNull @Size(min = 1, max = 10) List<@Valid @NotNull RowRequest> rows) {}
    /** fileId: the picture of the question alone; empty takes it away. box: see QuestionBody.Paper. */
    record RegionRequest(@NotNull Integer revision, UUID fileId, List<@NotNull Double> box) {}
    record PickRequest(@NotNull @Min(1) @Max(50) Integer count, @Size(max = 20) List<@NotNull UUID> topicIds) {}
    record VersionRequest(@Size(max = 200) String note) {}
    /** When something is shown to the learner; see Releases. */
    enum AnswerPolicy { AFTER_SUBMIT, AFTER_DUE, WHEN_RELEASED }
    /** The attempt that counts; see Retakes. */
    enum OfficialRule { BEST, LATEST, FIRST }
    /**
     * clientRequestId: made by the browser, the same click sent twice is one exam. openAt, dueAt: open at once and never due when left out. answerPolicy: when the learner sees the right answers, AFTER_SUBMIT by default.
     * acceptMock: the tutor knows that some questions are sample text. watch: see AttemptEvents; off by default.
     */
    record AssignRequest(@NotNull UUID clientRequestId, @NotNull UUID planId, @NotNull Integer revision, @NotNull Boolean shuffleOptions,
                         OffsetDateTime openAt, OffsetDateTime dueAt, AnswerPolicy answerPolicy, Boolean acceptMock, AnswerPolicy scorePolicy, AnswerPolicy explanationPolicy,
                         @Min(1) @Max(10) Integer maxAttempts, @DecimalMin("0") @DecimalMax("10") @Digits(integer = 2, fraction = 2) BigDecimal retakeBelow, @Min(0) @Max(43_200) Integer retakeWaitMinutes,
                         OfficialRule officialRule, @Min(0) @Max(Variants.MAX) Integer variants, Boolean watch) {
        AnswerPolicy policy() { return answerPolicy == null ? AnswerPolicy.AFTER_SUBMIT : answerPolicy; }
        AnswerPolicy ofScore() { return scorePolicy == null ? AnswerPolicy.AFTER_SUBMIT : scorePolicy; }
        AnswerPolicy ofExplanations() { return explanationPolicy == null ? policy() : explanationPolicy; }
        int attempts() { return maxAttempts == null ? 1 : maxAttempts; }
        int codes() { return variants == null ? 0 : variants; }
        boolean watched() { return Boolean.TRUE.equals(watch); }
        /** What only matters when the exam can be taken again is left out for one that cannot. */
        BigDecimal below() { return attempts() == 1 ? null : retakeBelow; }
        int waitMinutes() { return attempts() == 1 || retakeWaitMinutes == null ? 0 : retakeWaitMinutes; }
        OfficialRule official() { return attempts() == 1 || officialRule == null ? OfficialRule.BEST : officialRule; }
        /** Empty for a request that could have come before these existed: the text of those is stored already. */
        private String more() {
            String more = " score=%s explanations=%s attempts=%d below=%s wait=%d official=%s codes=%d".formatted(ofScore(), ofExplanations(), attempts(),
                    below() == null ? null : below().stripTrailingZeros().toPlainString(), waitMinutes(), official(), codes());
            return (more.equals(" score=AFTER_SUBMIT explanations=%s attempts=1 below=null wait=0 official=BEST codes=0".formatted(policy())) ? "" : more) + (watched() ? " watch=true" : "");
        }
        /** What was asked for, the same text for the same content however it is written. acceptMock is not in it: it changes nothing in the exam. */
        String content(UUID draft) {
            return "draft=%s plan=%s revision=%d shuffle=%b open=%s due=%s policy=%s".formatted(draft, planId, revision, shuffleOptions,
                    openAt == null ? null : openAt.toInstant(), dueAt == null ? null : dueAt.toInstant(), policy()) + more();
        }
    }
    record Assigned(UUID examId) {}
    record Suggested(UUID questionId) {}
    private record Done(UUID id, String clientRequest) {}
    record RestoreRequest(@NotNull Integer revision) {}
    record DraftView(Draft draft, List<DraftQuestion> questions) {}
    record QuestionView(DraftQuestion question, int revision) {}
    record Validation(boolean ready, List<Issue> issues, List<Part> parts) {}

    private static final int MAX_PAGES = 30;
    private static final Set<String> RUNNING = Set.of("CONFIRMED");
    private static final Set<String> RUNNING_OR_ENDED = Set.of("CONFIRMED", "HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN", "HET_KY_CON_NGHIA_VU");
    private static final DraftQuestion BLANK = new DraftQuestion(null, 0, QuestionType.MULTIPLE_CHOICE, null, null, null, 2, "", QuestionBody.plain(List.of("", "", "", ""), null), "",
            0, false, true, "MANUAL", "TUTOR", null, null, false, null, null, false, null);

    private final JdbcClient jdbc;
    private final Drafts drafts;
    private final DraftLibrary library;
    private final Shelf shelf;
    private final Topics topics;
    private final QuestionBank bank;
    private final BookingClient booking;
    private final Outbox outbox;
    private final Variants variants;

    DraftController(JdbcClient jdbc, Drafts drafts, DraftLibrary library, Shelf shelf, Topics topics, QuestionBank bank, BookingClient booking, Outbox outbox, Variants variants) {
        this.variants = variants;
        this.jdbc = jdbc;
        this.drafts = drafts;
        this.library = library;
        this.shelf = shelf;
        this.topics = topics;
        this.bank = bank;
        this.booking = booking;
        this.outbox = outbox;
    }

    /** Empty, for one of my periods, or a copy of another draft or exam of mine. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    DraftView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest r) {
        UUID tutor = caller(jwt);
        UUID id = UUID.randomUUID();
        List<UUID> source = List.of();
        if (r.fromDraftId() != null) {
            source = drafts.questions(Drafts.live(drafts.get(r.fromDraftId(), tutor)).id()).stream().map(DraftQuestion::id).toList();
            jdbc.sql("""
                    INSERT INTO exam_drafts (id, tutor_id, plan_id, title, kind, subject_code, level_code, grade, instructions, duration_minutes, config, layout, paper, folder_id, tags)
                    SELECT ?, tutor_id, plan_id, left(title, 190) || ' (bản sao)', kind, subject_code, level_code, grade, instructions, duration_minutes, config, layout, paper, folder_id, tags
                    FROM exam_drafts WHERE id = ?""").params(id, r.fromDraftId()).update();
        } else if (r.fromExamId() != null) {
            int copied = jdbc.sql("""
                    INSERT INTO exam_drafts (id, tutor_id, title, kind, subject_code, level_code, instructions, duration_minutes, layout, paper)
                    SELECT ?, tutor_id, left(title, 190) || ' (bản sao)', kind, subject_code, level_code, instructions, duration_minutes, layout, paper
                    FROM exams WHERE id = ? AND tutor_id = ?""").params(id, r.fromExamId(), tutor).update();
            if (copied == 0) throw new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy bài kiểm tra");
            source = jdbc.sql("SELECT id FROM exam_questions WHERE exam_id = ? ORDER BY position").param(r.fromExamId()).query(UUID.class).list();
        } else {
            PlanSummary plan = r.planId() == null ? null : myPlan(tutor, r.planId());
            String subject = plan == null ? r.subjectCode() : plan.subjectCode();
            String level = plan == null ? r.levelCode() : plan.levelCode();
            if (subject == null || level == null) throw new ApiException(HttpStatus.BAD_REQUEST, "SUBJECT_REQUIRED", "Chọn kỳ học, hoặc môn và cấp");
            jdbc.sql("INSERT INTO exam_drafts (id, tutor_id, plan_id, title, kind, subject_code, level_code, grade, duration_minutes) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 45)")
                    .params(id, tutor, r.planId(), r.title() == null || r.title().isBlank() ? "Đề mới" : r.title().strip(),
                            (r.kind() == null ? Kind.PERIODIC : r.kind()).name(), subject, level, r.grade()).update();
        }
        Draft d = drafts.get(id, tutor);
        drafts.copy(d, source, d.revision(), true);
        drafts.syncFiles(d);
        return view(id, tutor);
    }

    @GetMapping
    DraftLibrary.Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "ACTIVE") Status status, @Valid Filter filter,
                           @RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return library.list(caller(jwt), status.name(), filter, page, size);
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    DraftView copy(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return create(jwt, new CreateRequest(null, null, null, null, null, null, id, null)); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void trash(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { library.trash(id, caller(jwt)); }

    @PostMapping("/{id}/restore")
    DraftView takeBack(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        library.restore(id, caller(jwt));
        return view(id, caller(jwt));
    }

    @PostMapping("/{id}/purge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void purge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { library.purge(id, caller(jwt)); }

    /** The exams given from this draft. */
    @GetMapping("/{id}/uses")
    List<DraftLibrary.Use> uses(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return library.uses(id, caller(jwt)); }

    @PostMapping("/{id}/fill")
    DraftView fill(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DraftLibrary.FillRequest r) {
        library.fill(id, caller(jwt), r);
        return view(id, caller(jwt));
    }

    @GetMapping("/{id}")
    DraftView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return view(id, caller(jwt)); }

    /** Settings of the draft. Subject and level never change, because the topics depend on them. */
    @PatchMapping("/{id}")
    @Transactional
    DraftView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        UUID tutor = caller(jwt);
        Draft d = r.status() == Status.ACTIVE || !r.changesDraft() ? Drafts.live(drafts.find(id, tutor, " FOR UPDATE")) : drafts.lock(id, tutor);
        shelf.put(Shelf.Kind.EXAM, id, tutor, new Shelf.Place(r.folderId(), r.tags(), r.starred()));
        if (!r.changesDraft()) return view(id, tutor);
        if (r.revision() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "REVISION_REQUIRED", "Cần số bản của đề đang sửa");
        Drafts.sameRevision(d, r.revision());
        if (r.planId() != null) {
            requireSameSubject(d, myPlan(tutor, r.planId()));
        }
        if (r.config() != null && r.config().topics() != null) r.config().topics().forEach(t -> topics.require(t.topicId(), d.subjectCode(), d.levelCode()));
        drafts.settings(id, r.planId() == null ? d.planId() : r.planId(), r.title() == null ? d.title() : r.title().strip(),
                r.kind() == null ? d.kind() : r.kind().name(), r.grade() == null ? d.grade() : r.grade(),
                r.instructions() == null ? d.instructions() : r.instructions().strip(), r.durationMinutes() == null ? d.durationMinutes() : r.durationMinutes(),
                r.config() == null ? d.config() : r.config(), r.status() == null ? d.status() : r.status().name());
        drafts.bump(id);
        return view(id, tutor);
    }

    /** One question, blank or filled in, or copies of questions from the bank and from my other drafts and exams. */
    @PostMapping("/{id}/questions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    DraftView add(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AddRequest r) {
        Draft d = drafts.lock(id, caller(jwt));
        int version = drafts.bump(id);
        List<UUID> before = drafts.questions(id).stream().map(DraftQuestion::id).toList();
        if (r.fromQuestionIds() != null) {
            drafts.copy(d, r.fromQuestionIds(), version, false);
        } else {
            QuestionRequest q = r.question() == null ? QuestionRequest.of(null, null) : r.question();
            if (q.body() != null && q.body().paper() != null) drafts.requireSpace(id, 1); // a question of the sheet comes back after it was deleted
            else drafts.requireRoom(id, 1);
            Stimulus text = d.layout().stimulus(r.stimulusId());
            if (r.stimulusId() != null && text == null || r.sectionId() != null && !d.layout().has(r.sectionId())) throw noSection();
            boolean unread = Boolean.FALSE.equals(q.reviewed());
            UUID source = r.sourceQuestionId() != null && bank.usable(r.sourceQuestionId(), d.subjectCode(), d.levelCode(), d.tutorId()) ? r.sourceQuestionId() : null;
            DraftQuestion filled = edited(d, blank(q.type()), q);
            UUID added = UUID.randomUUID();
            boolean imported = r.insteadOf() != null && jdbc.sql("UPDATE import_questions i SET question_id = ? FROM exam_imports x WHERE x.id = i.import_id AND x.draft_id = ? AND i.question_id = ?"
                    + " AND NOT EXISTS (SELECT 1 FROM draft_questions q WHERE q.id = i.question_id)").params(added, id, r.insteadOf()).update() > 0;
            drafts.save(id, new DraftQuestion(added, 0, filled.type(), filled.maxPoints(), filled.topicId(), filled.topic(), filled.difficulty(),
                    filled.content(), filled.body(), filled.explanation(), version, false, !unread, imported ? "IMPORT" : unread ? "AI" : source == null ? "MANUAL" : "BANK",
                    unread && !imported ? "AI" : "TUTOR", source, null, false, text == null ? r.sectionId() : text.sectionId(), r.stimulusId(), filled.pinned(), q.problems()), version);
        }
        List<UUID> order = new ArrayList<>(before);
        order.addAll(r.position() == null ? before.size() : Math.min(r.position() - 1, before.size()),
                drafts.questions(id).stream().map(DraftQuestion::id).filter(q -> !before.contains(q)).toList());
        drafts.arrange(id, order);
        drafts.syncFiles(d);
        return view(id, d.tutorId());
    }

    @PatchMapping("/{id}/questions/{questionId}")
    @Transactional
    QuestionView edit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID questionId, @Valid @RequestBody QuestionRequest r) {
        Draft d = drafts.lock(id, caller(jwt));
        DraftQuestion now = drafts.question(id, questionId);
        DraftQuestion wanted = edited(d, now, r);
        boolean sameText = wanted.sameText(now);
        // The browser sends a change again when the reply was lost: the text is already there, so there is nothing to refuse.
        if (Boolean.TRUE.equals(r.reviewed())) requireSettled(List.of(wanted));
        if (sameText && wanted.reviewed() == now.reviewed() && wanted.problems().equals(now.problems())) return new QuestionView(now, d.revision());
        if (!Objects.equals(r.version(), now.version())) {
            throw new ApiException(HttpStatus.CONFLICT, "QUESTION_CHANGED", "Câu này vừa được sửa ở nơi khác", now);
        }
        int version = drafts.bump(id);
        drafts.save(id, sameText ? wanted : wanted.byTutor(), version);
        drafts.syncFiles(d);
        return new QuestionView(drafts.question(id, questionId), version);
    }

    /** The text of now goes to the admins, who decide whether every tutor may use it. The draft stays as it is. */
    @PostMapping("/{id}/questions/{questionId}/suggest-to-bank")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Suggested suggest(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID questionId) {
        Draft d = drafts.lock(id, caller(jwt)); // pressed twice: the second one finds the first
        DraftQuestion q = drafts.question(id, questionId);
        if (q.essay()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "QUESTION_NOT_READY", "Ngân hàng chỉ nhận câu trắc nghiệm");
        List<Issue> issues = DraftRules.check(q, true); // the bank's options are shown in any order
        if (!DraftRules.ready(issues) || DraftRules.sample(q) || q.content().strip().length() < 5) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "QUESTION_NOT_READY", "Câu này chưa đề xuất được: "
                    + issues.stream().filter(i -> i.level() == DraftRules.Level.ERROR || i.code().equals("MOCK")).map(Issue::message).findFirst().orElse("nội dung quá ngắn"));
        }
        UUID suggested = bank.suggest(questionId, d.tutorId());
        if (suggested == null) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_IN_BANK", "Câu này đã có trong ngân hàng chung hoặc đang chờ duyệt");
        return new Suggested(suggested);
    }

    @PostMapping("/{id}/questions/bulk")
    @Transactional
    DraftView bulk(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody BulkRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        List<DraftQuestion> all = drafts.questions(id);
        List<DraftQuestion> chosen = all.stream().filter(q -> r.ids().contains(q.id())).toList();
        if (chosen.size() != new HashSet<>(r.ids()).size()) throw Drafts.noQuestion();
        int version = drafts.bump(id);
        switch (r.action()) {
            case DELETE -> {
                drafts.delete(id, r.ids());
                drafts.arrange(id, all.stream().map(DraftQuestion::id).filter(q -> !r.ids().contains(q)).toList());
            }
            case DUPLICATE -> {
                drafts.requireRoom(id, chosen.size());
                List<UUID> order = new ArrayList<>();
                for (DraftQuestion q : all) {
                    order.add(q.id());
                    if (!chosen.contains(q)) continue;
                    UUID copy = UUID.randomUUID();
                    drafts.save(id, q.copy(copy), version);
                    order.add(copy);
                }
                drafts.arrange(id, order);
            }
            case LOCK, UNLOCK -> jdbc.sql("UPDATE draft_questions SET locked = :locked WHERE draft_id = :draft AND id IN (:ids)")
                    .param("locked", r.action() == Action.LOCK).param("draft", id).param("ids", r.ids()).update();
            case SET_DIFFICULTY -> {
                if (r.value() == null || !r.value().matches("[123]")) throw invalidValue("Độ khó phải là 1, 2 hoặc 3");
                chosen.forEach(q -> drafts.save(id, edited(d, q, QuestionRequest.of(null, Integer.valueOf(r.value()))).byTutor(), version));
            }
            case SET_TOPIC -> {
                UUID topic;
                try {
                    topic = UUID.fromString(String.valueOf(r.value()));
                } catch (IllegalArgumentException e) {
                    throw invalidValue("Chủ đề không hợp lệ");
                }
                topics.require(topic, d.subjectCode(), d.levelCode());
                chosen.forEach(q -> drafts.save(id, edited(d, q, QuestionRequest.of(topic, null)).byTutor(), version));
            }
            case SET_POINTS -> { // without a value: an equal share again
                Double points = r.value() == null || r.value().isBlank() ? null : points(r.value());
                chosen.forEach(q -> drafts.save(id, q.worth(points).byTutor(), version));
            }
            case MARK_READ -> {
                requireSettled(chosen);
                chosen.forEach(q -> drafts.save(id, q.read(true), version));
            }
        }
        drafts.syncFiles(d);
        return view(id, d.tutorId());
    }

    @PutMapping("/{id}/order")
    @Transactional
    DraftView order(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody OrderRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        Map<UUID, DraftQuestion> now = drafts.questions(id).stream().collect(Collectors.toMap(DraftQuestion::id, Function.identity()));
        List<Place> wanted = r.items() != null ? r.items().stream().map(p -> new Place(p.id(), p.sectionId(), p.stimulusId())).toList()
                : r.questionIds() == null ? List.of() : r.questionIds().stream().map(q -> now.get(q) == null ? new Place(q, null, null) : now.get(q).place()).toList();
        if (wanted.size() != now.size() || !now.keySet().equals(wanted.stream().map(Place::id).collect(Collectors.toSet()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ORDER", "Thứ tự mới phải có đủ các câu của đề");
        }
        Layout layout = d.layout();
        if (wanted.stream().anyMatch(p -> p.sectionId() != null && !layout.has(p.sectionId()) || p.stimulusId() != null && layout.stimulus(p.stimulusId()) == null)) throw noSection();
        List<Place> places = wanted.stream().map(p -> new Place(p.id(), layout.sections().get(layout.indexOf(p.sectionId())).id(), p.stimulusId())).toList();
        // Every text with the section and the places of its questions.
        Map<UUID, UUID> sections = new HashMap<>();
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            if (p.stimulusId() == null) continue;
            boolean first = !sections.containsKey(p.stimulusId());
            if (!first && !(p.stimulusId().equals(places.get(i - 1).stimulusId()) && Objects.equals(sections.get(p.stimulusId()), p.sectionId()))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "STIMULUS_SPLIT", "Các câu dùng chung ngữ liệu phải đứng liền nhau trong cùng một phần");
            }
            sections.put(p.stimulusId(), p.sectionId());
        }
        drafts.place(id, places);
        drafts.saveLayout(id, layout.with(layout.stimuli().stream().map(s -> new Stimulus(s.id(), sections.getOrDefault(s.id(), s.sectionId()), s.format(), s.content())).toList()));
        drafts.arrange(id, places.stream().map(Place::id).toList());
        drafts.bump(id);
        return view(id, d.tutorId());
    }

    /** All sections and shared texts. Questions of a section that is gone go to the first one; those of a text that is gone stay. */
    @PutMapping("/{id}/layout")
    @Transactional
    DraftView layout(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody LayoutRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        Layout next = new Layout(r.sections().stream().map(s -> new Section(s.id(), s.title() == null ? "" : s.title().strip(), s.instructions() == null ? "" : s.instructions().strip(),
                s.points() == null ? null : s.points().doubleValue(), !Boolean.FALSE.equals(s.shuffle()))).toList(),
                r.stimuli().stream().map(s -> new Stimulus(s.id(), s.sectionId(), s.format(), s.content())).toList());
        if (next.sections().stream().map(Section::id).distinct().count() < next.sections().size() || next.stimuli().stream().map(Stimulus::id).distinct().count() < next.stimuli().size()
                || next.stimuli().stream().anyMatch(s -> !next.has(s.sectionId()))) throw noSection();
        drafts.arrange(d, next);
        drafts.syncFiles(d);
        drafts.bump(id);
        return view(id, d.tutorId());
    }

    /** The pages the exam is taken on, in order. Without any it is an exam of typed questions again. */
    @PutMapping("/{id}/paper")
    @Transactional
    DraftView pages(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody PagesRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        drafts.pages(d, r.pages().stream().map(PageRequest::fileId).toList(), r.pages().stream().filter(p -> p.replaces() != null)
                .collect(Collectors.toMap(PageRequest::fileId, PageRequest::replaces, (a, b) -> b)));
        return view(id, d.tutorId());
    }

    /** The tutor has looked at the pages as the learner gets them. */
    @PostMapping("/{id}/paper/check")
    @Transactional
    DraftView checkPages(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody RestoreRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        drafts.savePaper(id, new Paper(Drafts.requirePaper(d).pages(), AppTime.now()));
        drafts.bump(id);
        return view(id, d.tutorId());
    }

    /** Adds parts to the answer sheet, each a section with questions that are on the pages. */
    @PostMapping("/{id}/answer-sheet")
    @Transactional
    DraftView sheet(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SheetRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        Paper paper = Drafts.requirePaper(d);
        drafts.requireSpace(id, r.rows().stream().mapToInt(RowRequest::count).sum());
        List<DraftQuestion> before = drafts.questions(id);
        List<Section> sections = new ArrayList<>(before.isEmpty() ? List.of() : d.layout().sections());
        int next = before.isEmpty() ? 1 : before.getLast().body().paper().no() + 1, version = drafts.bump(id);
        List<DraftQuestion> added = new ArrayList<>();
        for (RowRequest row : r.rows()) {
            if (row.topicId() != null) topics.require(row.topicId(), d.subjectCode(), d.levelCode());
            Section part = new Section(UUID.randomUUID(), row.title() == null ? "" : row.title().strip(), "", null, false);
            sections.add(part);
            if (row.first() != null) next = row.first();
            for (int i = 0; i < row.count(); i++) {
                List<String> letters = Collections.nCopies(row.options() == null ? 4 : row.options(), "");
                QuestionBody body = new QuestionBody(Format.RICH, QuestionBody.plain(letters, null).options(), null, null, null, true, null, paper.place(new QuestionBody.Paper(null, row.page(), next++, null)));
                added.add(new DraftQuestion(UUID.randomUUID(), 0, row.type(), row.points().doubleValue(), row.topicId(), null, 2, "", body.checked(row.type()), "", version, false, true,
                        "MANUAL", "TUTOR", null, null, false, part.id(), null, false, null));
            }
        }
        if (sections.size() > 20) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LAYOUT", "Đề có tối đa 20 phần");
        drafts.saveLayout(id, before.isEmpty() ? new Layout(sections, List.of()) : new Layout(sections, d.layout().stimuli()));
        added.forEach(q -> drafts.save(id, q, version));
        return view(id, d.tutorId());
    }

    /** The question cut out of its page, so that it can be read without the page. */
    @PutMapping("/{id}/questions/{questionId}/region")
    @Transactional
    QuestionView region(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID questionId, @Valid @RequestBody RegionRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        Paper paper = Drafts.requirePaper(d);
        DraftQuestion q = drafts.question(id, questionId);
        QuestionBody.Paper at = q.body().paper();
        int version = drafts.bump(id);
        drafts.save(id, q.with(r.fileId() == null ? "" : "![Câu " + at.no() + "](file:" + r.fileId() + ")",
                q.body().at(paper.place(new QuestionBody.Paper(null, at.page(), at.no(), r.fileId() == null ? null : r.box())))).byTutor(), version);
        drafts.syncFiles(d);
        return new QuestionView(drafts.question(id, questionId), version);
    }

    /** Random questions, 30/50/20 easy/medium/hard, never one the draft already has. */
    @PostMapping("/{id}/pick-from-bank")
    @Transactional
    DraftView pick(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody PickRequest r) {
        Draft d = drafts.lock(id, caller(jwt));
        List<UUID> used = drafts.questions(id).stream().map(DraftQuestion::sourceQuestionId).filter(Objects::nonNull).toList();
        List<Candidate> candidates = bank.candidates(d.subjectCode(), d.levelCode(), d.tutorId(), r.topicIds() == null ? List.of() : r.topicIds(), used);
        if (candidates.size() < r.count()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_ENOUGH_QUESTIONS",
                    "Ngân hàng chỉ còn " + candidates.size() + " câu phù hợp, cần " + r.count(), Map.of("available", candidates.size()));
        }
        drafts.copy(d, QuestionBank.pick(candidates, r.count(), ThreadLocalRandom.current()), drafts.bump(id), false);
        drafts.syncFiles(d);
        return view(id, d.tutorId());
    }

    /** shuffle: check for an exam whose options are shown in another order. */
    @GetMapping("/{id}/validation")
    Validation validation(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(defaultValue = "false") boolean shuffle) {
        Draft d = drafts.get(id, caller(jwt));
        List<DraftQuestion> questions = drafts.questions(id);
        List<Issue> issues = drafts.check(d, questions, shuffle);
        return new Validation(DraftRules.ready(issues), issues, Parts.of(d.layout(), questions.stream().map(q -> new Parts.Question(q.id(), q.sectionId(), q.maxPoints(), q.type(), q.body())).toList()));
    }

    /** As it stands now, finished or not. */
    @GetMapping("/{id}/export")
    ExamExport.Export export(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam ExamExport.Kind kind) {
        Draft d = drafts.get(id, caller(jwt));
        return ExamExport.of(d.title(), d.durationMinutes(), d.instructions(), d.layout(), d.paper(), drafts.questions(id).stream()
                .map(q -> new ExamExport.Question(q.id(), q.sectionId(), q.stimulusId(), q.type(), q.maxPoints(), q.content(), q.body(), q.explanation())).toList(), kind);
    }

    @GetMapping("/{id}/versions")
    List<Version> versions(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return drafts.versions(drafts.get(id, caller(jwt)).id()); }

    @PostMapping("/{id}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Version saveVersion(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        drafts.saveVersion(drafts.lock(id, caller(jwt)), "MANUAL", r.note() == null || r.note().isBlank() ? null : r.note().strip());
        return drafts.versions(id).getFirst();
    }

    @PostMapping("/{id}/versions/{no}/restore")
    @Transactional
    DraftView restore(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RestoreRequest r) {
        Draft d = drafts.lock(id, caller(jwt), r.revision());
        drafts.restore(d, no);
        drafts.syncFiles(d);
        return view(id, d.tutorId());
    }

    /**
     * Gives the draft to the learner of one of my periods. The exam gets its own copy of the questions, so later edits never reach it.
     * The draft stays and can be assigned again. A request that was done gets its answer before anything else is checked, because time, the
     * period and the draft may have moved on since; the lock on the draft makes a second one wait for the first.
     */
    @PostMapping("/{id}/assign")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Assigned assign(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AssignRequest r) {
        UUID tutor = caller(jwt);
        drafts.find(id, tutor, " FOR UPDATE");
        Optional<Assigned> done = assigned(tutor, id, r);
        if (done.isPresent()) return done.get();
        Draft d = drafts.lock(id, tutor, r.revision());
        PlanSummary plan = myPlan(tutor, r.planId());
        Exams.requireWindow(r.openAt(), r.dueAt());
        UUID chain = booking.chain(plan.id()).getFirst().id();
        requireSameSubject(d, plan);
        if (!(d.kind().equals("FINAL") ? RUNNING_OR_ENDED : RUNNING).contains(plan.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PLAN_NOT_ACTIVE", "Chỉ giao bài cho kỳ học đã chốt; kỳ đã kết thúc chỉ nhận bài cuối kỳ");
        }
        if (r.dueAt() == null && Stream.of(r.policy(), r.ofScore(), r.ofExplanations()).anyMatch(p -> p == AnswerPolicy.AFTER_DUE)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DUE_MISSING", "Bài không có hạn nộp thì không chọn mở sau hạn được");
        }
        if (r.below() != null && r.ofScore() != AnswerPolicy.AFTER_SUBMIT) { // else whether the exam can be taken again would tell the score
            throw new ApiException(HttpStatus.BAD_REQUEST, "SCORE_HIDDEN", "Chỉ cho thi lại theo điểm khi học sinh xem được điểm ngay sau khi nộp");
        }
        if (d.paper() != null && r.codes() > 0) throw Paper.fixed("Đề làm trên trang đề không có mã đề, vì thứ tự câu đã in trên trang");
        if (d.paper() != null && r.shuffleOptions()) throw Paper.fixed("Đề làm trên trang đề không đảo được, vì thứ tự câu và phương án đã in trên trang");
        List<DraftQuestion> questions = drafts.questions(id);
        List<Issue> errors = drafts.check(d, questions, r.shuffleOptions()).stream().filter(i -> i.level() == DraftRules.Level.ERROR).toList();
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "Đề còn " + errors.size() + " lỗi, chưa giao được", errors);
        if (!Boolean.TRUE.equals(r.acceptMock()) && questions.stream().anyMatch(DraftRules::sample)) {
            throw new ApiException(HttpStatus.CONFLICT, "MOCK_QUESTIONS", "Đề có câu mô phỏng. Xác nhận vẫn giao, hoặc viết lại các câu đó");
        }

        UUID version = drafts.saveVersion(d, "ASSIGNED", null);
        UUID exam = UUID.randomUUID();
        Set<UUID> texts = questions.stream().map(DraftQuestion::stimulusId).collect(Collectors.toSet()); // a text nobody asks about is not for the learner
        Layout layout = d.layout().with(d.layout().stimuli().stream().filter(s -> texts.contains(s.id())).toList());
        int added = jdbc.sql("""
                INSERT INTO exams (id, plan_id, tutor_id, learner_id, kind, subject_code, level_code, title, question_count, duration_minutes, instructions,
                    shuffle_options, open_at, due_at, answer_policy, snapshot_at, chain_id, draft_version_id, client_request_id, client_request, layout, paper,
                    score_policy, explanation_policy, max_attempts, retake_rule, retake_below, retake_wait_minutes, official_rule, watch)
                SELECT :exam, :plan, tutor_id, :learner, kind, subject_code, level_code, title, (SELECT count(*) FROM draft_questions WHERE draft_id = :draft),
                    duration_minutes, instructions, :shuffle, cast(:open AS timestamptz), cast(:due AS timestamptz), :policy, app_now(), :chain, :version, :request,
                    :content, cast(:layout AS jsonb), paper, :score, :explanations, :attempts, :rule, :below, :wait, :official, :watch
                FROM exam_drafts WHERE id = :draft ON CONFLICT (tutor_id, client_request_id) DO NOTHING""")
                .param("exam", exam).param("plan", plan.id()).param("learner", plan.learnerId()).param("draft", id).param("shuffle", r.shuffleOptions())
                .param("open", r.openAt()).param("due", r.dueAt()).param("policy", r.policy().name())
                .param("chain", chain).param("version", version).param("request", r.clientRequestId()).param("content", r.content(id)).param("layout", layout.json())
                .param("score", r.ofScore().name()).param("explanations", r.ofExplanations().name()).param("attempts", r.attempts()).param("rule", r.below() == null ? "ANY" : "BELOW_SCORE")
                .param("below", r.below(), Types.NUMERIC).param("wait", r.waitMinutes()).param("official", r.official().name()).param("watch", r.watched()).update();
        if (added == 0) throw idReused(); // the same id came for another draft at the same moment
        jdbc.sql("""
                INSERT INTO exam_questions (id, exam_id, position, source_question_id, topic_id, topic, difficulty, type, max_points, content, body, explanation,
                    section_id, stimulus_id, pinned, passage, passage_format)
                SELECT gen_random_uuid(), :exam, q.position, coalesce(q.source_question_id, q.id), t.id, t.name, q.difficulty, q.type, q.max_points, q.content, q.body, q.explanation,
                    q.section_id, q.stimulus_id, q.pinned, coalesce(p.content, ''), coalesce(p.format, 'PLAIN')
                FROM draft_questions q JOIN exam_drafts d ON d.id = q.draft_id JOIN topics t ON t.id = q.topic_id
                """ + Drafts.STIMULUS + """

                WHERE q.draft_id = :draft""").param("exam", exam).param("draft", id).update();
        drafts.examFiles(exam, tutor);
        if (r.codes() > 0) variants.create(exam, layout, r.codes(), r.shuffleOptions());
        Map<String, Object> event = new HashMap<>(Map.of("examId", exam, "planId", plan.id(), "learnerId", plan.learnerId(), "tutorId", tutor,
                "kind", d.kind(), "title", d.title()));
        if (r.openAt() != null) event.put("openAt", r.openAt().toInstant());
        if (r.dueAt() != null) event.put("dueAt", r.dueAt().toInstant());
        outbox.add("assessment.events", exam.toString(), "EXAM_ASSIGNED", event);
        return new Assigned(exam);
    }

    /** The exam this request made before, if any. */
    private Optional<Assigned> assigned(UUID tutor, UUID draft, AssignRequest r) {
        return jdbc.sql("SELECT id, client_request FROM exams WHERE tutor_id = ? AND client_request_id = ?").params(tutor, r.clientRequestId()).query(Done.class)
                .optional().map(done -> {
                    if (done.clientRequest() != null && !done.clientRequest().equals(r.content(draft))) throw idReused();
                    return new Assigned(done.id());
                });
    }

    private static ApiException idReused() {
        return new ApiException(HttpStatus.CONFLICT, "REQUEST_ID_REUSED", "Yêu cầu này trùng mã với một lần giao bài khác. Tải lại trang rồi giao lại");
    }

    /** The question with the fields of the request put over it. */
    private DraftQuestion edited(Draft d, DraftQuestion q, QuestionRequest r) {
        boolean newTopic = r.topicId() != null && !r.topicId().equals(q.topicId()); // the present one may be hidden by now, and may stay
        Topic topic = newTopic ? topics.require(r.topicId(), d.subjectCode(), d.levelCode()) : null;
        Set<Clear> clear = r.clear() == null ? Set.of() : r.clear();
        boolean noTopic = clear.contains(Clear.TOPIC);
        Double points = r.maxPoints() != null ? Double.valueOf(r.maxPoints().doubleValue()) : clear.contains(Clear.POINTS) ? null : q.maxPoints();
        QuestionType type = r.type() == null || r.body() == null ? q.type() : r.type();
        return new DraftQuestion(q.id(), q.position(), type, points, newTopic ? topic.id() : noTopic ? null : q.topicId(),
                newTopic ? topic.name() : noTopic ? null : q.topic(),
                r.difficulty() == null ? q.difficulty() : r.difficulty(), r.content() == null ? q.content() : r.content(),
                placed(d, q, type, body(q, r, type, clear)),
                r.explanation() == null ? q.explanation() : r.explanation(), q.version(), q.locked(), r.reviewed() == null ? q.reviewed() : r.reviewed(),
                q.origin(), q.lastChangedBy(), q.sourceQuestionId(), q.aiTaskId(), q.editedByTutor(), q.sectionId(), q.stimulusId(),
                r.pinned() == null ? q.pinned() : r.pinned(), left(q, r, type, clear));
    }

    /** What is still to be settled after this change. */
    private static List<String> left(DraftQuestion q, QuestionRequest r, QuestionType type, Set<Clear> clear) {
        if (q.problems().isEmpty()) return q.problems();
        QuestionBody b = body(q, r, type, clear);
        boolean answered = type.essay() || !b.accepted().isEmpty() && !b.accepted().equals(q.body().accepted())
                || b.correct() != null && !b.correct().equals(q.correct()) && (type != QuestionType.TRUE_FALSE || b.correct().length() == 2 * b.options().size());
        return q.problems().stream().filter(p -> !(r.resolved() != null && r.resolved().contains(p)) && !(answered && p.startsWith("ANSWER_"))).toList();
    }

    private static void requireSettled(List<DraftQuestion> questions) {
        List<Map<String, Object>> open = questions.stream().filter(q -> !q.problems().isEmpty()).map(q -> Map.<String, Object>of("questionId", q.id(), "position", q.position(), "problems", q.problems())).toList();
        if (!open.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "HAS_PROBLEMS", "Còn " + open.size() + " câu có chỗ chưa rõ. Sửa hoặc xác nhận từng câu trước khi đánh dấu đã xem", open);
    }

    private static QuestionBody body(DraftQuestion q, QuestionRequest r, QuestionType type, Set<Clear> clear) {
        if (r.body() != null) return r.body().checked(type);
        boolean shortForm = r.options() != null || r.correct() != null || clear.contains(Clear.CORRECT);
        if (!shortForm || q.essay()) return q.body();
        if (!q.classic()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BODY", "Câu này không còn là câu bốn phương án. Tải lại trang rồi sửa");
        return q.body().with(r.options() == null ? q.options() : r.options(), r.correct() != null ? r.correct() : clear.contains(Clear.CORRECT) ? null : q.correct());
    }

    /** The place on the pages of the exam, or, of a question taken from one, where it was: that does not change any more. */
    private static QuestionBody placed(Draft d, DraftQuestion was, QuestionType type, QuestionBody body) {
        QuestionBody.Paper before = was.body().paper(), at = body.paper() == null ? before : body.paper();
        if (d.paper() != null && at != null) at = d.paper().place(at);
        else if (was.id() != null || at != null && at.fileId() == null) at = before;
        return Objects.equals(at, body.paper()) ? body : body.at(at).checked(type);
    }

    private static DraftQuestion blank(QuestionType type) {
        return type == null || type == QuestionType.MULTIPLE_CHOICE ? BLANK : new DraftQuestion(null, 0, type, null, null, null, 2, "", QuestionBody.EMPTY, "",
                0, false, true, "MANUAL", "TUTOR", null, null, false, null, null, false, null);
    }

    private static ApiException noSection() { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LAYOUT", "Phần hoặc ngữ liệu này không có trong đề"); }

    private PlanSummary myPlan(UUID tutor, UUID planId) {
        PlanSummary plan = booking.plan(planId);
        if (!plan.tutorId().equals(tutor)) throw BookingClient.notFound();
        return plan;
    }

    private static void requireSameSubject(Draft d, PlanSummary plan) {
        if (!plan.subjectCode().equals(d.subjectCode()) || !plan.levelCode().equals(d.levelCode())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PLAN_MISMATCH", "Kỳ học này khác môn hoặc cấp với đề");
        }
    }

    private DraftView view(UUID id, UUID tutor) { return new DraftView(drafts.get(id, tutor), drafts.questions(id)); }

    private static double points(String value) {
        double points = value.matches("\\d{1,3}(\\.\\d{1,2})?") ? Double.parseDouble(value) : 0;
        if (points <= 0 || points > 100) throw invalidValue("Điểm phải lớn hơn 0 và không quá 100, tối đa 2 chữ số thập phân");
        return points;
    }

    private static ApiException invalidValue(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VALUE", message); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
