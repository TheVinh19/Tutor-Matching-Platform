package vn.giasu.ai.control;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.control.AiConsents.Consent;
import vn.giasu.ai.control.AiConsents.Kind;
import vn.giasu.common.web.ApiException;

/** The caller reads the AI terms, agrees to them or takes that back. Only a learner's account may belong to a child, so only there a guardian agrees. */
@RestController
@RequestMapping("/api/v1/ai/consent")
@PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
class AiConsentController {
    /** kind and agreedAt are null when the caller has not agreed to this text. */
    record ConsentView(String textVersion, List<String> text, Kind kind, OffsetDateTime agreedAt) {}
    /** textVersion: of the text the caller has read. */
    record ConsentRequest(@NotNull Kind kind, @NotBlank String textVersion) {}

    private final AiConsents consents;

    AiConsentController(AiConsents consents) { this.consents = consents; }

    @GetMapping
    ConsentView mine(@AuthenticationPrincipal Jwt jwt) {
        Consent c = consents.find(caller(jwt)).orElse(new Consent(null, null));
        return new ConsentView(AiConsents.TEXT_VERSION, AiConsents.TEXT, c.kind(), c.agreedAt());
    }

    @PutMapping
    ConsentView agree(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ConsentRequest r) {
        if (!r.textVersion().equals(AiConsents.TEXT_VERSION)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONSENT_TEXT_CHANGED", "Điều khoản AI vừa có bản mới. Hãy đọc lại rồi xác nhận.");
        }
        if (r.kind() == Kind.GUARDIAN && !"LEARNER".equals(jwt.getClaimAsString("role"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONSENT_KIND_NOT_ALLOWED", "Gia sư chỉ đồng ý cho chính mình, không thay cho người khác.");
        }
        consents.agree(caller(jwt), r.kind());
        return mine(jwt);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void takeBack(@AuthenticationPrincipal Jwt jwt) { consents.revoke(caller(jwt)); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
