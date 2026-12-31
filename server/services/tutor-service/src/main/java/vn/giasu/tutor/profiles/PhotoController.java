package vn.giasu.tutor.profiles;

import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Pictures;

@RestController
class PhotoController {
    record Uploaded(UUID id) {}

    private final Photos photos;

    PhotoController(Photos photos) { this.photos = photos; }

    @PostMapping("/api/v1/tutors/me/photos")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Uploaded upload(@AuthenticationPrincipal Jwt jwt, @RequestParam Photos.Kind kind, @RequestParam MultipartFile file) throws IOException {
        return new Uploaded(photos.add(TutorProfileController.id(jwt), kind, Pictures.jpegOf(file.getBytes())));
    }

    @DeleteMapping("/api/v1/tutors/me/photos/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!photos.delete(TutorProfileController.id(jwt), id)) {
            throw new ApiException(HttpStatus.CONFLICT, "PHOTO_IN_USE", "Ảnh đang được dùng hoặc không còn");
        }
    }

    /** Anyone once an approved profile shows it; until then the tutor and the admins, and for others it does not exist. */
    @GetMapping("/api/v1/tutors/photos/{id}")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return Pictures.forOwner(photos.find(id).filter(p -> p.isPublic() || jwt != null
                        && (p.accountId().toString().equals(jwt.getSubject()) || "ADMIN".equals(jwt.getClaimAsString("role"))))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "Không tìm thấy ảnh")).data());
    }
}
