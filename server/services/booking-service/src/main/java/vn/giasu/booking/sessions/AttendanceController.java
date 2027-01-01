package vn.giasu.booking.sessions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.booking.sessions.Attendance.Channel;
import vn.giasu.booking.sessions.Attendance.Contact;
import vn.giasu.booking.sessions.Attendance.Kind;
import vn.giasu.booking.sessions.Attendance.Mark;
import vn.giasu.booking.sessions.Attendance.Party;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** What each side says for itself around a lesson. Nobody presses it for the other side, and the server alone tells the time. */
@RestController
@RequestMapping("/api/v1/bookings/sessions/{id}")
class AttendanceController {
    /** startAt: when the lesson starts on the page of the one who pressed it; a page from before a move says nothing about the new time. */
    record MarkRequest(@NotNull Kind kind, @NotNull OffsetDateTime startAt) {}
    record ContactRequest(@NotNull Channel channel, @Size(max = 500) String note) {}
    /** session: as it is now, so a page that asks again sees a new link, a move or a cancellation too. */
    record View(Session session, List<Mark> marks, List<Contact> contacts) {}

    private final Plans plans;
    private final Attendance attendance;

    AttendanceController(Plans plans, Attendance attendance) {
        this.plans = plans;
        this.attendance = attendance;
    }

    /** The two of the lesson, and staff who judge it. */
    @GetMapping("/attendance")
    View view(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Session s = plans.session(id, false);
        if (!"SUPPORT".equals(jwt.getClaimAsString("role"))) Plans.requireParticipantOrAdmin(jwt, s.learnerId(), s.tutorId());
        return view(s);
    }

    @PostMapping("/attendance")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    View mark(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody MarkRequest r) {
        Session s = plans.session(id, true);
        Party party = party(jwt, s);
        if (!r.startAt().isEqual(s.startAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_MOVED", "Buổi học đã đổi giờ, hãy xem lại giờ mới");
        }
        Plans.requireStatus("SCHEDULED".equals(s.status()) || "IN_PROGRESS".equals(s.status()), "Buổi này không còn điểm danh được");
        OffsetDateTime now = AppTime.now();
        if (now.isBefore(s.startAt().minus(r.kind() == Kind.READY ? Schedule.READY_EARLY : Schedule.START_EARLY))) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_EARLY", r.kind() == Kind.READY
                    ? "Chỉ báo sẵn sàng được từ 60 phút trước giờ học" : "Chỉ báo đã có mặt được từ 15 phút trước giờ học");
        }
        if (now.isAfter(s.endAt())) throw new ApiException(HttpStatus.CONFLICT, "SESSION_OVER", "Đã hết giờ của buổi này");
        attendance.mark(s, party, r.kind(), Plans.caller(jwt));
        return view(s);
    }

    @PostMapping("/contacts")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    View contact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ContactRequest r) {
        Session s = plans.session(id, true);
        Party party = party(jwt, s);
        OffsetDateTime now = AppTime.now();
        Plans.requireStatus(!"HELD".equals(s.status()) && !"RELEASED".equals(s.status()) && !"CHANGE_HELD".equals(s.status()), "Buổi này chưa chốt");
        if (now.isBefore(s.startAt().minus(Schedule.READY_EARLY)) || now.isAfter(s.endAt().plus(Schedule.CONFIRM_WINDOW))) {
            throw new ApiException(HttpStatus.CONFLICT, "CONTACT_TIME_INVALID", "Chỉ ghi liên hệ từ 60 phút trước giờ học tới 24 giờ sau buổi học");
        }
        if (!attendance.contact(s, party, r.channel(), r.note() == null ? "" : r.note().strip())) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_CONTACTS", "Mỗi bên ghi tối đa " + Attendance.MAX_CONTACTS + " lần liên hệ cho một buổi");
        }
        return view(s);
    }

    private View view(Session s) { return new View(s, attendance.marks(s), attendance.contacts(s)); }

    private static Party party(Jwt jwt, Session s) {
        UUID me = Plans.caller(jwt);
        Plans.require(me.equals(s.learnerId()) || me.equals(s.tutorId()), "NOT_SESSION_PARTY", "Không phải người tham gia buổi này");
        return me.equals(s.tutorId()) ? Party.TUTOR : Party.LEARNER;
    }
}
