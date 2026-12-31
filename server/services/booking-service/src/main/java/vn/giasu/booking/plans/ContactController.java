package vn.giasu.booking.plans;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.IdentityClient;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Pictures;

/**
 * KN01 (revised): no in-app chat. The two parties get each other's phone only once the plan is confirmed,
 * so contact details are not handed out before the booking goes through the platform (CL01).
 */
@RestController
class ContactController {
    record PlanContact(String learnerPhone, String tutorPhone) {}

    private final Plans plans;
    private final IdentityClient identity;

    ContactController(Plans plans, IdentityClient identity) {
        this.plans = plans;
        this.identity = identity;
    }

    @GetMapping("/api/v1/bookings/plans/{id}/contact")
    PlanContact contact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.get(id);
        Plans.requireParticipantOrAdmin(jwt, plan.learnerId(), plan.tutorId());
        Plans.requireStatus(Plans.AGREED.contains(plan.status()), "Chỉ xem được số điện thoại khi kế hoạch đã chốt");
        return new PlanContact(identity.phone(plan.learnerId()), identity.phone(plan.tutorId()));
    }

    /** The learner's picture, often one of a child: for the tutor of this plan only, and like the phone not before it is confirmed.
     * The one they had when asking: a new one may show another child. */
    @GetMapping("/api/v1/bookings/plans/{id}/learner-avatar")
    @PreAuthorize("hasRole('TUTOR')")
    ResponseEntity<byte[]> learnerAvatar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.get(id);
        Plans.require(plan.tutorId().equals(Plans.caller(jwt)), "NOT_PLAN_TUTOR", "Không phải gia sư của kế hoạch này");
        Plans.requireStatus(Plans.AGREED.contains(plan.status()), "Chỉ xem được ảnh khi kế hoạch đã chốt");
        UUID asked = plans.learnerAvatarId(id);
        byte[] jpeg = asked == null ? null : identity.avatar(plan.learnerId(), asked);
        if (jpeg == null) throw new ApiException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "Chưa có ảnh");
        return Pictures.forOwner(jpeg);
    }
}
