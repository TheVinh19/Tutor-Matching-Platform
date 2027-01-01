package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.holds.HoldJobs;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Place;

/**
 * MAP04: the learner asks to study somewhere else in a period already paid, also to add the place of one agreed before places were kept.
 * The tutor alone decides, whatever the distance; saying no costs nothing and the old place stays, as it does when nobody answers.
 */
@RestController
class PlaceChangeController {
    record ChangeRequest(@NotNull @Valid Place place, @NotNull LocalDate effectiveFrom) {}
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}
    /** The place itself is in the places of the plan. */
    record PlaceChange(UUID id, UUID planId, UUID requestedBy, UUID toPlaceId, LocalDate effectiveFrom, String status, String declineReason,
                       OffsetDateTime expiresAt, OffsetDateTime createdAt, OffsetDateTime decidedAt) {}

    private static final String SELECT = """
            SELECT id, plan_id, requested_by, to_place_id, effective_from, status, decline_reason, expires_at, created_at, decided_at FROM place_changes""";
    /** Not on the calendar now, but they will be taught: their old time may be past, so no date applies to them. */
    private static final Set<String> TO_REARRANGE = Set.of("CANCEL_REPORTED", "MAKEUP_PENDING", "LOCKED");

    private final JdbcClient jdbc;
    private final Plans plans;
    private final StudyPlaces places;
    private final Notifier notifier;
    private final HoldJobs holds;

    PlaceChangeController(JdbcClient jdbc, Plans plans, StudyPlaces places, Notifier notifier, HoldJobs holds) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.places = places;
        this.notifier = notifier;
        this.holds = holds;
    }

    /** One the job has not swept yet is hidden. */
    static PlaceChange pending(JdbcClient jdbc, UUID planId) {
        return jdbc.sql(SELECT + " WHERE plan_id = ? AND status = 'PENDING' AND expires_at > app_now()").param(planId).query(PlaceChange.class).optional().orElse(null);
    }

    /** Every request still open in the caller's plans, for the list of things to do. */
    @GetMapping("/api/v1/bookings/place-changes/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<PlaceChange> open(@AuthenticationPrincipal Jwt jwt) {
        return jdbc.sql(SELECT + " " + """
                WHERE status = 'PENDING' AND expires_at > app_now()
                   AND plan_id IN (SELECT id FROM plans WHERE learner_id = :me OR tutor_id = :me) ORDER BY expires_at""")
                .param("me", Plans.caller(jwt)).query(PlaceChange.class).list();
    }

    @PostMapping("/api/v1/bookings/plans/{id}/place-changes")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    PlaceChange request(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ChangeRequest r) {
        holds.expirePlaceChanges(); // ones that have run out must not block this request
        holds.expireSlotChanges();
        Plan plan = plans.getForUpdate(id);
        Plans.require(plan.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được đổi địa điểm");
        requireRunning(plan);
        requireNoChange(jdbc, id);
        if (r.effectiveFrom().isBefore(Schedule.today())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Ngày áp dụng không được ở quá khứ");
        }
        List<Session> affected = affected(plans, id, r.effectiveFrom());
        if (affected.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "NO_SESSIONS", "Không còn buổi học trực tiếp nào từ ngày này");
        OffsetDateTime expires = AppTime.now().plus(Schedule.SLOT_CHANGE_WINDOW);
        for (Session s : affected) {
            if ("SCHEDULED".equals(s.status()) && s.startAt().isBefore(expires)) expires = s.startAt();
        }
        UUID changeId = UUID.randomUUID();
        jdbc.sql("INSERT INTO place_changes (id, plan_id, requested_by, to_place_id, effective_from, status, expires_at) VALUES (?, ?, ?, ?, ?, 'PENDING', ?)")
                .params(changeId, id, plan.learnerId(), places.add(plan, r.place()), r.effectiveFrom(), expires).update();
        notifier.send(plan.tutorId(), "PLACE_CHANGE_REQUESTED", "Đề nghị đổi địa điểm học",
                affected.size() + " buổi học trực tiếp. Trả lời trước " + Schedule.text(expires) + ", quá hạn thì giữ nơi cũ.", "PLAN", id);
        return get(changeId);
    }

    @PostMapping("/api/v1/bookings/place-changes/{id}/accept")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    PlaceChange accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.getForUpdate(get(id).planId());
        PlaceChange c = requireTutorOfOpen(plan, id, jwt);
        requireRunning(plan);
        // Locked one by one and read again: a lesson may have started or been called off since.
        affected(plans, plan.id(), c.effectiveFrom()).forEach(s -> plans.session(s.id(), true));
        List<Session> affected = affected(plans, plan.id(), c.effectiveFrom());
        for (Session s : affected) {
            jdbc.sql("INSERT INTO place_change_items (change_id, session_id, old_place_id) VALUES (?, ?, ?)").params(id, s.id(), s.placeId()).update();
            jdbc.sql("UPDATE sessions SET place_id = ?, updated_at = app_now() WHERE id = ?").params(c.toPlaceId(), s.id()).update();
        }
        jdbc.sql("UPDATE plans SET place_id = ?, updated_at = app_now() WHERE id = ?").params(c.toPlaceId(), plan.id()).update();
        decided(id, "ACCEPTED", null);
        notifier.send(plan.learnerId(), "PLACE_CHANGE_ACCEPTED", "Đã đồng ý đổi địa điểm học", affected.size() + " buổi học trực tiếp chuyển sang nơi mới.", "PLAN", plan.id());
        return get(id);
    }

    @PostMapping("/api/v1/bookings/place-changes/{id}/decline")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    PlaceChange decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Plan plan = plans.getForUpdate(get(id).planId());
        requireTutorOfOpen(plan, id, jwt);
        decided(id, "DECLINED", r.reason().strip());
        notifier.send(plan.learnerId(), "PLACE_CHANGE_DECLINED", "Gia sư không đổi địa điểm học", "Các buổi vẫn học ở nơi cũ. Lý do: " + r.reason().strip(), "PLAN", plan.id());
        return get(id);
    }

    @PostMapping("/api/v1/bookings/place-changes/{id}/cancel")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    PlaceChange cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.getForUpdate(get(id).planId());
        Plans.require(plan.learnerId().equals(Plans.caller(jwt)), "NOT_REQUESTER", "Chỉ người đề nghị được hủy");
        requireOpen(get(id));
        decided(id, "CANCELLED", null);
        return get(id);
    }

    /** One open request per period, of time or of place: a top-up paid late would otherwise bring the old place back. Under the plan's lock. */
    static void requireNoChange(JdbcClient jdbc, UUID planId) {
        if (pending(jdbc, planId) != null || SlotChangeController.pending(jdbc, planId) != null) {
            throw new ApiException(HttpStatus.CONFLICT, "CHANGE_PENDING", "Kỳ học đang có một đề nghị đổi chờ trả lời hoặc chờ đóng tiền");
        }
    }

    /** Lessons in person still to be taught that move with the change. */
    static List<Session> affected(Plans plans, UUID planId, LocalDate from) {
        OffsetDateTime now = AppTime.now();
        return plans.sessionsOf(planId).stream().filter(s -> "OFFLINE".equals(s.mode())).filter(s -> TO_REARRANGE.contains(s.status())
                || "SCHEDULED".equals(s.status()) && s.startAt().isAfter(now) && !s.startAt().atZoneSameInstant(Schedule.ZONE).toLocalDate().isBefore(from)).toList();
    }

    private PlaceChange requireTutorOfOpen(Plan plan, UUID id, Jwt jwt) {
        Plans.require(plan.tutorId().equals(Plans.caller(jwt)), "NOT_PLAN_TUTOR", "Không phải gia sư của kế hoạch này");
        PlaceChange c = get(id);
        requireOpen(c);
        return c;
    }

    private static void requireRunning(Plan plan) {
        Plans.requireStatus(Set.of("CONFIRMED", "HET_KY_CON_NGHIA_VU").contains(plan.status()), "Chỉ đổi địa điểm của kỳ đang học");
    }

    private static void requireOpen(PlaceChange c) {
        Plans.requireStatus("PENDING".equals(c.status()) && c.expiresAt().isAfter(AppTime.now()), "Đề nghị đã được trả lời hoặc hết hạn");
    }

    private void decided(UUID id, String status, String reason) {
        jdbc.sql("UPDATE place_changes SET status = ?, decline_reason = ?, decided_at = app_now() WHERE id = ?").params(status, reason, id).update();
    }

    private PlaceChange get(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(PlaceChange.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PLACE_CHANGE_NOT_FOUND", "Không tìm thấy đề nghị đổi địa điểm"));
    }
}
