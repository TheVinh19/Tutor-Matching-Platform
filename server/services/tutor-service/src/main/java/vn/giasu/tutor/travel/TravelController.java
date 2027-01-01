package vn.giasu.tutor.travel;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.travel.Travel.Distance;

/** Does this tutor come to this place? The tutor's own range is set in TutorProfileController. */
@RestController
class TravelController {
    record PlaceRequest(@NotNull Double lat, @NotNull Double lng) {}

    private final Travel travel;
    private final ProfileStore store;

    TravelController(Travel travel, ProfileStore store) {
        this.travel = travel;
        this.store = store;
    }

    /** Public, like the page of the tutor. A form, as for search, so that the place stays out of the URL. */
    @PostMapping("/api/v1/tutors/{accountId}/travel")
    Distance travel(HttpServletRequest request, @PathVariable UUID accountId, @RequestParam Double lat, @RequestParam Double lng) {
        Travel.refuseInUrl(request);
        if (!store.isPublic(accountId)) throw notFound();
        Distance d = distance(accountId, new PlaceRequest(lat, lng));
        return new Distance(d.set(), d.within(), d.km(), null); // the radius is the tutor's own business
    }

    /** For booking-service, which keeps the answer with the place of the plan. */
    @PostMapping("/api/v1/tutors/internal/{accountId}/travel")
    Distance internal(@PathVariable UUID accountId, @Valid @RequestBody PlaceRequest r) { return distance(accountId, r); }

    private Distance distance(UUID accountId, PlaceRequest r) {
        return travel.of(accountId, Travel.point(r.lat(), r.lng())).orElseThrow(TravelController::notFound);
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "TUTOR_NOT_FOUND", "Không tìm thấy gia sư"); }
}
