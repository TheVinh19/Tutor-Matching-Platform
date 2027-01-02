package vn.giasu.assessment.imports;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

/** A tutor turns a file with an exam into a draft, and checks it beside the original. */
@RestController
@RequestMapping("/api/v1/assessments")
@PreAuthorize("hasRole('TUTOR')")
class ImportController {
    /** clientRequestId: made by the browser, the same click sent twice is one import. blocks: of PAGES, what the browser read from them. topicId: for every question. */
    record CreateRequest(@NotNull UUID clientRequestId, @NotNull @Size(min = 1, max = 30) List<@NotNull UUID> fileIds, @NotNull Imports.Kind kind, @NotNull @Pattern(regexp = "[A-Z0-9_]{2,32}") String subject,
                         @NotNull @Pattern(regexp = "[A-Z0-9_]{2,32}") String level, UUID topicId, @Size(max = MAX_BLOCKS) List<@NotNull Block> blocks) {}
    record RetryRequest(@Size(max = MAX_BLOCKS) List<@NotNull Block> blocks) {}
    record ApplyRequest(@NotNull Integer revision, @NotNull Integer readNo, @NotNull @Size(max = 200) Set<@NotNull String> accept) {}
    record ConfirmRequest(@NotNull Integer revision, @NotNull @Size(min = 1, max = 50) Set<@NotNull UUID> questionIds) {}
    /** offset: so much more is the number in the table than that of the question. map: the place in the table, counted from 0, and the ref of the question, as keyTable names it. */
    record KeysRequest(@NotNull Integer revision, @Min(-200) @Max(200) Integer offset, @Size(max = 200) Map<@NotNull Integer, @NotNull String> map) {}
    record SplitRequest(@NotNull Integer revision, @NotBlank String blockId) {}
    record MergeRequest(@NotNull Integer revision) {}
    record ImportRef(UUID id) {}

    static final int MAX_BLOCKS = 5_000;
    private static final int MAX_CHARS = 400_000;

    private final Imports imports;

    ImportController(Imports imports) { this.imports = imports; }

    @PostMapping("/imports")
    @ResponseStatus(HttpStatus.CREATED)
    Imports.View create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest r) {
        if ((r.kind() == Imports.Kind.PAGES) != (r.blocks() != null)) throw invalid();
        check(r.blocks(), r.fileIds());
        return imports.view(imports.create(caller(jwt), r.clientRequestId(), r.fileIds(), r.kind(), r.subject(), r.level(), r.topicId(), r.blocks()), caller(jwt));
    }

    /** The import that made this draft: one or none. */
    @GetMapping("/imports")
    List<ImportRef> ofDraft(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID draftId) { return imports.ofDraft(draftId, caller(jwt)).stream().map(ImportRef::new).toList(); }

    @GetMapping("/imports/{id}")
    Imports.View get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return imports.view(id, caller(jwt)); }

    @PostMapping("/imports/{id}/retry")
    Imports.View retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody RetryRequest r) {
        Imports.View now = imports.view(id, caller(jwt));
        check(r.blocks(), now.files().stream().map(f -> f.id()).toList());
        imports.retry(id, caller(jwt), now.kind() == Imports.Kind.PAGES ? r.blocks() : null);
        return imports.view(id, caller(jwt));
    }

    /** What the last reading would change in the draft. */
    @GetMapping("/imports/{id}/changes")
    Imports.Changes changes(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return imports.changes(id, caller(jwt)); }

    @PostMapping("/imports/{id}/apply")
    Imports.View apply(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ApplyRequest r) {
        imports.apply(id, caller(jwt), r.revision(), r.readNo(), r.accept());
        return imports.view(id, caller(jwt));
    }

    @PostMapping("/imports/{id}/confirm-emphasis")
    Imports.View confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ConfirmRequest r) {
        imports.confirm(id, caller(jwt), r.revision(), r.questionIds());
        return imports.view(id, caller(jwt));
    }

    @PostMapping("/imports/{id}/keys")
    Imports.View keys(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody KeysRequest r) {
        imports.keys(id, caller(jwt), r.revision(), new ExamSplitter.Pairing(r.offset() == null ? 0 : r.offset(), r.map()));
        return imports.view(id, caller(jwt));
    }

    @PostMapping("/drafts/{draftId}/questions/{questionId}/split")
    Imports.View split(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID draftId, @PathVariable UUID questionId, @Valid @RequestBody SplitRequest r) {
        return imports.view(imports.split(draftId, questionId, caller(jwt), r.revision(), r.blockId()), caller(jwt));
    }

    @PostMapping("/drafts/{draftId}/questions/{questionId}/merge")
    Imports.View merge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID draftId, @PathVariable UUID questionId, @Valid @RequestBody MergeRequest r) {
        return imports.view(imports.merge(draftId, questionId, caller(jwt), r.revision()), caller(jwt));
    }

    /** The browser may send anything. */
    private static void check(List<Block> blocks, List<UUID> files) {
        if (blocks == null) return;
        Set<String> ids = new HashSet<>();
        long chars = 0;
        for (Block b : blocks) {
            chars += b.text() == null ? 0 : b.text().length();
            boolean good = b.id() != null && !b.id().isBlank() && b.id().length() <= 100 && !b.id().contains("~") && ids.add(b.id()) && b.kind() != null && b.text() != null && plain(b.id()) && plain(b.text())
                    && (b.note() == null || b.note().length() <= 200 && plain(b.note())) && b.page() != null && files.contains(b.page().fileId()) && b.page().index() >= 0
                    && b.box() != null && b.box().size() == 4 && b.box().stream().allMatch(v -> v != null && v >= 0 && v <= 1)
                    && b.marks() != null && b.marks().size() <= 1000 && b.marks().stream().allMatch(m -> m != null && m.style() != null && m.from() >= 0 && m.from() < m.to() && m.to() <= b.text().length());
            if (!good) throw invalid();
        }
        if (chars > MAX_CHARS) throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "BLOCKS_TOO_LARGE", "Nội dung đọc được quá dài. Chia tệp rồi nhập từng phần");
    }

    private static boolean plain(String s) { return s.indexOf('\0') < 0; }

    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BLOCKS", "Nội dung đọc từ trang không hợp lệ. Đọc lại rồi thử lại"); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
