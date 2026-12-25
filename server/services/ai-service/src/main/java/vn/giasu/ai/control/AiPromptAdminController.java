package vn.giasu.ai.control;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.control.AiPrompts.Version;

/** The versions of the content guidance. Trying one before it is in use: /admin/config/test-prompt with its text. */
@RestController
@RequestMapping("/api/v1/ai/admin/prompts")
@PreAuthorize("hasRole('ADMIN')")
class AiPromptAdminController {
    record VersionRequest(@NotNull AiFeature feature, @NotBlank @Size(max = 4000) String guidance, @Size(max = 500) String note) {}

    private final AiPrompts prompts;

    AiPromptAdminController(AiPrompts prompts) { this.prompts = prompts; }

    /** Newest first within each feature. */
    @GetMapping
    List<Version> list() { return prompts.list(); }

    /** A draft; it changes nothing until it is activated. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Version create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VersionRequest r) {
        return prompts.create(r.feature(), r.guidance(), r.note(), UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/{id}/activate")
    Version activate(@PathVariable UUID id) { return prompts.activate(id); }
}
