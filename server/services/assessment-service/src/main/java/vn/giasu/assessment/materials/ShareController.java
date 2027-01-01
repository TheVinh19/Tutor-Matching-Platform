package vn.giasu.assessment.materials;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.assessment.library.Library;
import vn.giasu.assessment.library.Library.Item;
import vn.giasu.assessment.materials.Release.Mode;
import vn.giasu.assessment.materials.Shares.NewShare;
import vn.giasu.assessment.materials.Shares.Result;
import vn.giasu.assessment.materials.Shares.Scope;
import vn.giasu.assessment.materials.Shares.Share;
import vn.giasu.assessment.materials.Shares.Target;

/** Materials of a class: the tutor gives and takes back, the learner reads. */
@RestController
class ShareController {
    record TargetRequest(@NotNull UUID planId, UUID sessionId) {}
    record ShareRequest(@NotNull UUID batchId, @NotEmpty @Size(max = 20) List<@NotNull UUID> itemIds, @NotNull Scope scope, @NotEmpty @Size(max = 30) List<@Valid @NotNull TargetRequest> targets,
                        @NotNull Mode mode, OffsetDateTime releaseAt, @Min(0) @Max(43_200) Integer offsetMinutes, Boolean canDownload) {}
    /** What is left out stays. */
    record SharePatch(Mode mode, OffsetDateTime releaseAt, @Min(0) @Max(43_200) Integer offsetMinutes, Boolean canDownload) {}
    record Move(@NotNull UUID sessionId) {}
    record Keep(UUID folderId) {}
    record Star(@NotNull Boolean starred) {}

    private final Shares shares;
    private final Library library;

    ShareController(Shares shares, Library library) {
        this.shares = shares;
        this.library = library;
    }

    @PostMapping("/api/v1/coursework/shares")
    @PreAuthorize("hasRole('TUTOR')")
    List<Result> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ShareRequest r) {
        return shares.create(caller(jwt), new NewShare(r.batchId(), r.itemIds(), r.scope(), r.targets().stream().map(t -> new Target(t.planId(), t.sessionId())).toList(),
                r.mode(), r.releaseAt(), r.offsetMinutes() == null ? 0 : r.offsetMinutes(), !Boolean.FALSE.equals(r.canDownload())));
    }

    @GetMapping("/api/v1/coursework/shares")
    @PreAuthorize("hasRole('TUTOR')")
    List<Share> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID itemId, @RequestParam(required = false) UUID courseId, @RequestParam(required = false) UUID sessionId) {
        return shares.ofTutor(caller(jwt), itemId, courseId, sessionId);
    }

    @PatchMapping("/api/v1/coursework/shares/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    Share change(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody SharePatch r) {
        return shares.change(id, caller(jwt), r.mode(), r.releaseAt(), r.offsetMinutes(), r.canDownload());
    }

    @PostMapping("/api/v1/coursework/shares/{id}/release")
    @PreAuthorize("hasRole('TUTOR')")
    Share release(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return shares.release(id, caller(jwt)); }

    @DeleteMapping("/api/v1/coursework/shares/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { shares.revoke(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/shares/{id}/version")
    @PreAuthorize("hasRole('TUTOR')")
    Share version(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return shares.newest(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/shares/{id}/move")
    @PreAuthorize("hasRole('TUTOR')")
    Share move(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Move r) { return shares.move(id, caller(jwt), r.sessionId()); }

    /** Puts a file that was given to the class directly into the library. */
    @PostMapping("/api/v1/coursework/shares/{id}/keep")
    @PreAuthorize("hasRole('TUTOR')")
    Item keep(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody Keep r) {
        return library.keep(shares.get(id, caller(jwt)).itemId(), caller(jwt), r.folderId());
    }

    @GetMapping("/api/v1/coursework/materials")
    @PreAuthorize("hasRole('LEARNER')")
    List<Share> materials(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) UUID courseId, @RequestParam(required = false) UUID sessionId) {
        return shares.ofLearner(caller(jwt), courseId, sessionId);
    }

    @PostMapping("/api/v1/coursework/materials/{id}/opened")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void opened(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { shares.opened(id, caller(jwt)); }

    /** The learner says they have read it. */
    @PostMapping("/api/v1/coursework/materials/{id}/read")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { shares.read(id, caller(jwt)); }

    @PutMapping("/api/v1/coursework/materials/{id}/star")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void star(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Star r) { shares.star(id, caller(jwt), r.starred()); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
