package vn.giasu.assessment.library;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.MaterialRequest;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.ai.AiTasks.Outcome;
import vn.giasu.assessment.ai.AiTasks.Task;
import vn.giasu.common.web.ApiException;

/**
 * Drafts of AI for a template the tutor has open. Nothing here changes the template: the page shows the draft and the tutor takes over what is good.
 * Only what the tutor typed into the request goes out, never the template itself, which may hold private notes.
 */
@RestController
@PreAuthorize("hasRole('TUTOR')")
class LibraryAiController {
    private static final String CODE = "[A-Z0-9_]{2,32}";

    record WriteRequest(@NotNull UUID clientRequestId, @NotNull @Pattern(regexp = "THEORY|LESSON|EXERCISES|SUMMARY|REWRITE") String kind, @NotNull @Pattern(regexp = CODE) String subjectCode,
                        @NotNull @Pattern(regexp = CODE) String levelCode, @Size(max = 200) String topic, @Size(max = 200) String ability, @Size(max = 1000) String goals,
                        @Min(15) @Max(600) Integer minutes, @Pattern(regexp = "ONLINE|OFFLINE") String place, @Pattern(regexp = "MULTIPLE_CHOICE|OPEN|MIXED") String form,
                        @Min(0) @Max(20) Integer easy, @Min(0) @Max(20) Integer medium, @Min(0) @Max(20) Integer hard, @Size(max = 500) String extra, @Size(max = 20000) String sourceText) {}
    record Started(UUID taskId) {}
    /** Null: AI has not been asked for this item. */
    record Latest(Task task) {}
    private record Order(UUID operationId, String kind) {}

    private final Library library;
    private final AiTasks tasks;
    private final AiClient ai;

    LibraryAiController(Library library, AiTasks tasks, AiClient ai) {
        this.library = library;
        this.tasks = tasks;
        this.ai = ai;
    }

    @PostMapping("/api/v1/coursework/library/items/{id}/ai")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    public Started write(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody WriteRequest r) {
        UUID tutor = UUID.fromString(jwt.getSubject());
        if (library.forUse(id, tutor).content() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_A_TEMPLATE", "AI chỉ soạn nháp cho giáo án và bài tập");
        Order order = new Order(UUID.randomUUID(), r.kind()); // not the texts: they are not needed again
        MaterialRequest request = new MaterialRequest(order.operationId(), tutor, "TUTOR", r.kind(), r.subjectCode(), r.levelCode(), r.topic(), r.ability(), r.goals(), r.minutes(), r.place(),
                r.form(), r.easy(), r.medium(), r.hard(), r.extra(), r.sourceText());
        return new Started(tasks.start(tutor, r.clientRequestId(), On.LIBRARY, id, "MATERIAL", order, 1, () -> ai.material(request),
                (task, w) -> new Outcome(1, Map.of("kind", r.kind(), "draft", w), w.provider(), w.model())));
    }

    /** The last one, so that a page that was closed finds its draft again. */
    @GetMapping("/api/v1/coursework/library/items/{id}/ai")
    public Latest latest(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return new Latest(tasks.latest(On.LIBRARY, library.item(id, UUID.fromString(jwt.getSubject())).id()).orElse(null));
    }

    @DeleteMapping("/api/v1/coursework/library/items/{id}/ai/{taskId}")
    public Task cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID taskId) { return tasks.cancel(taskId, UUID.fromString(jwt.getSubject())); }
}
