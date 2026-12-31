package vn.giasu.tutor.profiles;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.tutor.profiles.ProfileStore.Content;

@RestController
@ResponseStatus(HttpStatus.NO_CONTENT)
class RevisionController {
    record RevisionRequest(@NotBlank @Size(max = 100) String fullName, @NotNull @Size(max = 2000) String bio, @NotNull @Size(max = 2000) String experience,
                           @Size(max = 1000) String education, @Size(max = 2000) String teachingMethod, UUID avatarId, UUID coverId) {
        Content content() { return Content.of(fullName, bio, experience, education, teachingMethod, avatarId, coverId); }
    }
    record RejectRequest(@NotBlank @Size(max = 1000) String reason) {}

    private final Revisions revisions;

    RevisionController(Revisions revisions) { this.revisions = revisions; }

    @PutMapping("/api/v1/tutors/me/profile/revision")
    @PreAuthorize("hasRole('TUTOR')")
    void send(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RevisionRequest request) {
        revisions.send(TutorProfileController.id(jwt), request.content());
    }

    @DeleteMapping("/api/v1/tutors/me/profile/revision")
    @PreAuthorize("hasRole('TUTOR')")
    void withdraw(@AuthenticationPrincipal Jwt jwt) { revisions.withdraw(TutorProfileController.id(jwt)); }

    @PostMapping("/api/v1/tutors/admin/revisions/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    void approve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) { revisions.decide(jwt, id, null); }

    @PostMapping("/api/v1/tutors/admin/revisions/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    void reject(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody RejectRequest request) {
        revisions.decide(jwt, id, request.reason().strip());
    }
}
