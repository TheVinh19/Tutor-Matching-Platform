package vn.giasu.identity.accounts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Pictures;
import vn.giasu.identity.accounts.LearnerProfiles.LearnerKind;
import vn.giasu.identity.accounts.LearnerProfiles.Look;
import vn.giasu.identity.accounts.LearnerProfiles.Mode;
import vn.giasu.identity.accounts.LearnerProfiles.PhotoKind;
import vn.giasu.identity.accounts.LearnerProfiles.Profile;
import vn.giasu.identity.accounts.LearnerProfiles.Snapshot;

/**
 * A learner reads and changes only their own profile and pictures. Others get them through booking-service, which knows who teaches whom;
 * the internal addresses are for it alone.
 */
@RestController
@RequestMapping("/api/v1/identity")
class LearnerProfileController {
    static final int MAX_IDS = 100;

    record PeopleRequest(@NotNull @Size(max = 1000) List<@NotNull UUID> ids) {}

    record ProfileRequest(@Size(max = 500) String bio, @Size(max = 100) String area, LearnerKind learnerKind, @Size(max = 100) String studentName,
                          @Min(1) @Max(12) Integer grade, @Size(max = 500) String goal,
                          @Size(max = 10) List<@NotNull @Pattern(regexp = "[A-Z0-9_]{1,30}") String> interests, Mode preferredMode,
                          @Pattern(regexp = "cover-[1-4]") String coverPreset, @Size(max = 200) String hobbies, @Size(max = 120) String school) {
        /** The name of a student is that of a child: a learner who studies is the account holder. The headline is not saved from here. */
        Profile clean() {
            return new Profile(null, text(bio), text(area), learnerKind, learnerKind == LearnerKind.CHILD ? text(studentName) : null, grade, text(goal),
                    interests == null ? List.of() : interests.stream().distinct().toList(), preferredMode, coverPreset, text(hobbies), text(school));
        }

        private static String text(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    }

    private final LearnerProfiles profiles;

    LearnerProfileController(LearnerProfiles profiles) { this.profiles = profiles; }

    @GetMapping("/me/learner-profile")
    @PreAuthorize("hasRole('LEARNER')")
    Profile mine(@AuthenticationPrincipal Jwt jwt) { return profiles.get(id(jwt)); }

    @PutMapping("/me/learner-profile")
    @PreAuthorize("hasRole('LEARNER')")
    Profile save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProfileRequest request) {
        profiles.save(id(jwt), request.clean());
        return profiles.get(id(jwt));
    }

    @GetMapping("/me/photos/{kind:avatar|cover}")
    @PreAuthorize("hasRole('LEARNER')")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt, @PathVariable String kind) {
        return Pictures.forOwner(profiles.photo(id(jwt), kind(kind)).orElseThrow(LearnerProfileController::noPhoto));
    }

    @PutMapping("/me/photos/{kind:avatar|cover}")
    @PreAuthorize("hasRole('LEARNER')")
    Look putPhoto(@AuthenticationPrincipal Jwt jwt, @PathVariable String kind, @RequestParam MultipartFile file) throws IOException {
        profiles.putPhoto(id(jwt), kind(kind), Pictures.jpegOf(file.getBytes()));
        return profiles.look(id(jwt));
    }

    @DeleteMapping("/me/photos/{kind:avatar|cover}")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePhoto(@AuthenticationPrincipal Jwt jwt, @PathVariable String kind) { profiles.removePhoto(id(jwt), kind(kind)); }

    @GetMapping("/internal/accounts/{id}/learner-snapshot")
    Snapshot snapshot(@PathVariable UUID id) {
        return profiles.snapshot(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản"));
    }

    /** photo: answers only while the learner still has this picture. Without it, whichever they have now: a booking-service from before asks so. */
    @GetMapping("/internal/accounts/{id}/avatar")
    ResponseEntity<byte[]> avatar(@PathVariable UUID id, @RequestParam(required = false) UUID photo) {
        return Pictures.forOwner((photo == null ? profiles.photo(id, PhotoKind.AVATAR) : profiles.avatar(id, photo)).orElseThrow(LearnerProfileController::noPhoto));
    }

    @GetMapping("/internal/accounts/avatars")
    Map<UUID, UUID> avatars(@RequestParam List<UUID> ids) {
        if (ids.size() > MAX_IDS) throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_IDS", "Tối đa " + MAX_IDS + " id mỗi lần");
        return profiles.avatars(ids);
    }

    /** For tutor-service, signs of cheating (P13): who among these accounts has the same phone number. Only who, never the number. */
    @PostMapping("/internal/accounts/shared-phones")
    List<List<UUID>> sharedPhones(@Valid @RequestBody PeopleRequest r) { return r.ids().isEmpty() ? List.of() : profiles.sharedPhones(r.ids()); }

    private static UUID id(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
    private static PhotoKind kind(String path) { return PhotoKind.valueOf(path.toUpperCase(Locale.ROOT)); }
    private static ApiException noPhoto() { return new ApiException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "Chưa có ảnh"); }
}
