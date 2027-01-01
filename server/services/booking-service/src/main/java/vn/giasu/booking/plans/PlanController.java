package vn.giasu.booking.plans;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.IdentityClient;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.TutorClient;
import vn.giasu.booking.cases.Cases;
import vn.giasu.booking.holds.HoldJobs;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Place;

/**
 * Plan lifecycle: learner REQUESTED -> tutor PROPOSED (sessions HELD up to 24h) -> CONFIRMED (sessions SCHEDULED) once the learner
 * has paid and the partner holds the money: PlanPayments, on payment-service's PaymentSucceeded event.
 */
@RestController
class PlanController {
    enum PlanMode { ONLINE, OFFLINE }

    record CreateRequest(@NotNull UUID tutorId, @NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode,
                         @NotNull PlanMode mode, @Size(max = 1000) String note,
                         // Grid flow (all four or none): how often, from when, how long, and which weekly cells suit the learner.
                         @Min(1) @Max(7) Integer sessionsPerWeek, LocalDate startDate, @Min(Schedule.MIN_WEEKS) @Max(26) Integer weeks,
                         @Size(max = 35) List<@Valid @NotNull WeeklySlot> preferredSlots,
                         // In person only, and then required.
                         @Valid Place place) {}
    record WeeklySlot(@NotNull @Min(1) @Max(7) Integer dayOfWeek, @NotNull LocalTime startTime) {
        Plans.Cell cell() { return new Plans.Cell(dayOfWeek, startTime); }
    }
    /** startDate may be omitted when the learner already chose it (grid flow). */
    record ProposeRequest(LocalDate startDate, LocalDate endDate,
                          @NotNull @Size(min = 1, max = 14) List<@Valid @NotNull WeeklySlot> slots,
                          @Size(max = 500) @Pattern(regexp = "https://\\S+", message = "phải là link https") String meetLink) {}
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}
    /** Renewal: same tutor, subject, level and mode as the old period; the learner picks the new weekly slots freely. */
    record RenewRequest(@Size(max = 1000) String note, @NotNull @Min(1) @Max(7) Integer sessionsPerWeek, @NotNull LocalDate startDate,
                        @NotNull @Min(Schedule.MIN_WEEKS) @Max(26) Integer weeks, @NotNull @Size(min = 1, max = 35) List<@Valid @NotNull WeeklySlot> preferredSlots, @Valid Place place) {}
    /** moves and slotChanges: how the calendar came to differ from the one agreed on, so the page need not guess. places: what placeId of the plan, a session or a change names. */
    record PlanDetail(Plan plan, List<Session> sessions, List<Plans.Cell> preferredSlots, SlotChangeController.SlotChange pendingSlotChange,
                      List<Plans.Move> moves, List<SlotChangeController.SlotChange> slotChanges, List<StudyPlaces.PlaceView> places,
                      PlaceChangeController.PlaceChange pendingPlaceChange) {}
    /** periods: the whole course by renewal, oldest first, with the renewals that came to nothing. */
    record PlanPage(@JsonUnwrapped PlanDetail detail, PlanCards.Partner partner, List<PlanCards.Period> periods) {}
    record Waiting(long waiting) {}
    record Conflict(OffsetDateTime startAt, OffsetDateTime endAt, String side) {}
    /** reviewsOpen: see Plan. */
    record Eligibility(UUID planId, UUID learnerId, UUID tutorId, String status, OffsetDateTime closedAt, boolean reviewsOpen) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final TutorClient tutors;
    private final Notifier notifier;
    private final HoldJobs holds;
    private final Cases cases;
    private final PlanCards cards;
    private final IdentityClient identity;
    private final StudyPlaces places;

    PlanController(JdbcClient jdbc, Plans plans, TutorClient tutors, Notifier notifier, HoldJobs holds, Cases cases, PlanCards cards, IdentityClient identity,
                   StudyPlaces places) {
        this.places = places;
        this.jdbc = jdbc;
        this.plans = plans;
        this.tutors = tutors;
        this.notifier = notifier;
        this.holds = holds;
        this.cases = cases;
        this.cards = cards;
        this.identity = identity;
    }

    @PostMapping("/api/v1/bookings/plans")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    PlanDetail request(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest r) {
        releaseExpired();
        return create(jwt, r, null);
    }

    /**
     * P09: the learner asks for the next period early; it is an ordinary request linked to the old one and holds nothing
     * until the tutor proposes and the learner confirms (no priority over other learners).
     */
    @PostMapping("/api/v1/bookings/plans/{id}/renew")
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    PlanDetail renew(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody RenewRequest r) {
        releaseExpired();
        Plan old = plans.getForUpdate(id);
        Plans.require(old.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được gia hạn");
        // A period that only waits for makeups can be renewed; one with an open dispute cannot.
        Plans.requireStatus(List.of("CONFIRMED", "HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN").contains(old.status())
                        || "HET_KY_CON_NGHIA_VU".equals(old.status()) && !plans.disputed(id, plans.sessionsOf(id)),
                "Chỉ gia hạn kỳ đang học hoặc đã kết thúc bình thường");
        requireAfter(old, r.startDate());
        // One live renewal per period: a pending one, or one already confirmed (the index guards the pending case under races).
        boolean exists = jdbc.sql("SELECT count(*) FROM plans WHERE renewed_from = ? AND status NOT IN ('REJECTED', 'CANCELLED', 'EXPIRED')")
                .param(id).query(Long.class).single() > 0;
        if (exists) throw new ApiException(HttpStatus.CONFLICT, "RENEWAL_EXISTS", "Kỳ này đã có yêu cầu gia hạn");
        CreateRequest create = new CreateRequest(old.tutorId(), old.subjectCode(), old.levelCode(), PlanMode.valueOf(old.mode()), r.note(),
                r.sessionsPerWeek(), r.startDate(), r.weeks(), r.preferredSlots(), r.place());
        try {
            return create(jwt, create, id);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "RENEWAL_EXISTS", "Kỳ này đã có yêu cầu gia hạn đang chờ"); // concurrent double click
        }
    }

    private PlanDetail create(Jwt jwt, CreateRequest r, UUID renewedFrom) {
        UUID learnerId = Plans.caller(jwt);
        OffsetDateTime blocked = cases.restrictedUntil(learnerId);
        if (blocked != null) {
            throw new ApiException(HttpStatus.CONFLICT, "LEARNER_RESTRICTED", "Tài khoản bị tạm khóa đặt đơn mới đến "
                    + Schedule.text(blocked) + " (3 vi phạm trong 90 ngày)");
        }
        TutorClient.TutorProfile tutor = TutorBlocks.requireCanTakeNew(jdbc, tutors, r.tutorId());
        if (!tutor.subjects().contains(new TutorClient.SubjectLevel(r.subjectCode(), r.levelCode()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SUBJECT_NOT_OFFERED", "Gia sư chưa được duyệt dạy môn/cấp học này");
        }
        if (!"FLEX".equals(tutor.teachingMode()) && !tutor.teachingMode().equals(r.mode().name())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MODE_NOT_OFFERED", "Gia sư không dạy theo hình thức này");
        }
        TutorClient.Travel travel = r.mode() == PlanMode.OFFLINE ? places.requireReach(r.tutorId(), r.place()) : null;
        boolean grid = r.preferredSlots() != null;
        LocalDate start = r.startDate();
        LocalDate end = null;
        List<WeeklySlot> preferred = grid ? r.preferredSlots().stream().distinct().toList() : List.of();
        if (grid != (r.sessionsPerWeek() != null) || grid != (start != null) || grid != (r.weeks() != null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INCOMPLETE_PREFERENCES", "Cần chọn đủ số buổi/tuần, ngày bắt đầu, số tuần và các ca");
        }
        if (grid) {
            end = start.plusWeeks(r.weeks()).minusDays(1);
            if (!start.isAfter(Schedule.today())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Ngày bắt đầu phải từ ngày mai");
            }
            // The learner picks the exact weekly sessions, at most one per day; the tutor accepts or rejects them as a whole.
            if (preferred.size() != r.sessionsPerWeek()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "WRONG_SLOT_COUNT", "Cần chọn đúng " + r.sessionsPerWeek() + " ca");
            }
            if (preferred.stream().map(WeeklySlot::dayOfWeek).distinct().count() != preferred.size()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ONE_SLOT_PER_DAY", "Mỗi ngày chỉ chọn một ca");
            }
            checkSlotRules(preferred);
            checkInsideAvailability(jdbc, r.tutorId(), r.mode().name(), preferred, start, end);
            // The request still holds nothing: another one for the same time is fine, and propose checks again.
            requireNoConflict(r.tutorId(), learnerId, gridSessions(preferred, start, end, AppTime.now()));
        }
        UUID id = UUID.randomUUID();
        IdentityClient.LearnerSnapshot learner = identity.learnerSnapshot(learnerId);
        jdbc.sql("""
                INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, note, status, sessions_per_week, weeks, start_date, end_date,
                                   renewed_from, learner_name, learner_kind, student_name, grade, goal, area, learner_avatar_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'REQUESTED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, learnerId, r.tutorId(), r.subjectCode(), r.levelCode(), r.mode().name(), r.note() == null ? "" : r.note().strip(),
                        r.sessionsPerWeek(), r.weeks(), start, end, renewedFrom,
                        learner.fullName(), learner.learnerKind(), learner.studentName(), learner.grade(), learner.goal(), learner.area(), learner.avatarId())
                .update();
        if (travel != null) jdbc.sql("UPDATE plans SET place_id = ? WHERE id = ?").params(places.add(id, r.place(), travel), id).update();
        for (WeeklySlot c : preferred) {
            jdbc.sql("INSERT INTO plan_preferred_slots (plan_id, day_of_week, start_time) VALUES (?, ?, ?)").params(id, c.dayOfWeek(), c.startTime()).update();
        }
        notifier.send(r.tutorId(), "PLAN_REQUESTED", "Yêu cầu học mới", "Có Học sinh gửi yêu cầu học " + r.subjectCode() + " " + r.levelCode() + ".", "PLAN", id);
        return detailOf(id, jwt);
    }

    @GetMapping("/api/v1/bookings/plans/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<PlanCards.PlanCard> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String status) {
        return cards.of(Plans.caller(jwt), isTutor(jwt), status);
    }

    /** The number beside "Yêu cầu" in the menu: requests this person has to answer, or to pay for while the time is still held. */
    @GetMapping("/api/v1/bookings/plans/me/waiting-count")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    Waiting waiting(@AuthenticationPrincipal Jwt jwt) {
        String waits = isTutor(jwt) ? "tutor_id = ? AND status = 'REQUESTED'" : "learner_id = ? AND status = 'PROPOSED' AND hold_expires_at > app_now()";
        return new Waiting(jdbc.sql("SELECT count(*) FROM plans WHERE " + waits).param(Plans.caller(jwt)).query(Long.class).single());
    }

    @GetMapping("/api/v1/bookings/plans/{id}")
    PlanPage detail(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.get(id);
        Plans.requireParticipantOrAdmin(jwt, plan.learnerId(), plan.tutorId());
        return new PlanPage(detailOf(id, jwt), cards.partnerOf(plan, Plans.caller(jwt)), cards.periods(id));
    }

    @PostMapping("/api/v1/bookings/plans/{id}/propose")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    PlanDetail propose(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ProposeRequest r) {
        releaseExpired();
        Plan plan = plans.getForUpdate(id);
        Plans.require(plan.tutorId().equals(Plans.caller(jwt)), "NOT_PLAN_TUTOR", "Không phải gia sư của kế hoạch này");
        Plans.requireStatus("REQUESTED".equals(plan.status()), "Chỉ lập kế hoạch cho yêu cầu đang chờ");
        if ("OFFLINE".equals(plan.mode()) && plan.placeId() == null) { // sent before places were kept
            throw new ApiException(HttpStatus.CONFLICT, "PLACE_REQUIRED", "Yêu cầu này chưa có địa điểm học. Hãy từ chối để học sinh gửi lại kèm địa điểm");
        }
        int rank = TutorBlocks.requireCanTakeNew(jdbc, tutors, plan.tutorId()).rank(); // P15: the plan is priced at the rank it was proposed with

        boolean grid = plan.sessionsPerWeek() != null;
        if (grid) {
            List<Plans.Cell> preferred = plans.preferredSlots(id);
            List<WeeklySlot> notPreferred = r.slots().stream().filter(s -> !preferred.contains(s.cell())).toList();
            if (!notPreferred.isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_PREFERRED_SLOT", "Chỉ chọn trong các ca Học sinh đã chọn", notPreferred);
            }
            if (r.slots().stream().distinct().count() != plan.sessionsPerWeek()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "WRONG_SLOT_COUNT", "Cần chọn đúng " + plan.sessionsPerWeek() + " ca/tuần");
            }
        }
        LocalDate start = r.startDate() != null ? r.startDate() : plan.startDate();
        if (start == null) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Cần ngày bắt đầu");
        Period period = period(plan, r.startDate(), r.endDate());
        start = period.start();
        LocalDate end = period.end();
        if (end.isBefore(start.plusWeeks(Schedule.MIN_WEEKS).minusDays(1))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Kỳ học cần ít nhất 4 tuần (28 ngày)");
        }
        if (start.isBefore(Schedule.today()) || end.isBefore(start) || end.isAfter(start.plusWeeks(Schedule.MAX_WEEKS))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Ngày bắt đầu/kết thúc không hợp lệ (tối đa 26 tuần)");
        }
        if (plan.renewedFrom() != null) requireAfter(plans.get(plan.renewedFrom()), start); // the tutor may have sent another date
        checkSlotRules(r.slots());
        checkInsideAvailability(jdbc, plan.tutorId(), plan.mode(), r.slots(), start, end);

        OffsetDateTime now = AppTime.now();
        List<OffsetDateTime[]> generated = sessionsOf(plan, r.slots(), period, now);
        if (generated.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_SESSIONS", "Khoảng ngày không có buổi nào khớp các thứ đã chọn");
        }
        OffsetDateTime cutoff = generated.get(0)[0].minus(Schedule.CUTOFF_BEFORE_FIRST);
        if (!now.isBefore(cutoff)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FIRST_SESSION_TOO_SOON", "Buổi đầu phải cách thời điểm hiện tại hơn 12 giờ");
        }
        requireNoConflict(plan.tutorId(), plan.learnerId(), generated);
        try {
            for (OffsetDateTime[] s : generated) {
                jdbc.sql("INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status, place_id) VALUES (?, ?, ?, ?, ?, ?, ?, 'HELD', ?)")
                        .params(UUID.randomUUID(), id, plan.tutorId(), plan.learnerId(), s[0], s[1], s[1].plus(Schedule.GAP), plan.placeId()).update();
            }
        } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
            // Concurrent inserts into the EXCLUDE constraint can also end in a deadlock; either way this request lost.
            // Lost a race with another proposal between the check above and the insert; the EXCLUDE constraint decided.
            throw new ApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT", "Lịch vừa được người khác giữ, vui lòng chọn lại");
        }
        OffsetDateTime hold = now.plus(Schedule.HOLD).isBefore(cutoff) ? now.plus(Schedule.HOLD) : cutoff;
        jdbc.sql("""
                UPDATE plans SET status = 'PROPOSED', start_date = ?, end_date = ?, hold_expires_at = ?, meet_link = ?, tutor_rank = ?,
                    proposed_at = app_now(), updated_at = app_now() WHERE id = ?""")
                .params(start, end, hold, r.meetLink(), rank, id).update();
        notifier.send(plan.learnerId(), "PLAN_PROPOSED", "Gia sư đã gửi kế hoạch học",
                generated.size() + " buổi, cần xác nhận trước " + Schedule.text(hold) + ".", "PLAN", id);
        return detailOf(id, jwt);
    }

    @PostMapping("/api/v1/bookings/plans/{id}/reject")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    PlanDetail reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Plan plan = plans.getForUpdate(id);
        Plans.require(plan.tutorId().equals(Plans.caller(jwt)), "NOT_PLAN_TUTOR", "Không phải gia sư của kế hoạch này");
        Plans.requireStatus("REQUESTED".equals(plan.status()), "Chỉ từ chối được yêu cầu đang chờ");
        jdbc.sql("UPDATE plans SET status = 'REJECTED', reject_reason = ?, closed_at = app_now(), updated_at = app_now() WHERE id = ?")
                .params(r.reason().strip(), id).update();
        notifier.send(plan.learnerId(), "PLAN_REJECTED", "Gia sư từ chối yêu cầu", r.reason().strip(), "PLAN", id);
        return detailOf(id, jwt);
    }

    @PostMapping("/api/v1/bookings/plans/{id}/cancel")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    PlanDetail cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.getForUpdate(id);
        Plans.require(plan.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được hủy");
        Plans.requireStatus("REQUESTED".equals(plan.status()) || "PROPOSED".equals(plan.status()),
                "Chỉ hủy được kế hoạch chưa chốt; buổi đã chốt dùng báo bận/hủy buổi");
        jdbc.sql("UPDATE sessions SET status = 'RELEASED', updated_at = app_now() WHERE plan_id = ? AND status = 'HELD'").param(id).update();
        jdbc.sql("UPDATE plans SET status = 'CANCELLED', closed_at = app_now(), updated_at = app_now() WHERE id = ?").param(id).update();
        notifier.send(plan.tutorId(), "PLAN_CANCELLED", "Học sinh đã hủy yêu cầu", "Lịch giữ (nếu có) đã được giải phóng.", "PLAN", id);
        return detailOf(id, jwt);
    }

    // shortcut: latest 100 only, add paging/filters for the admin screens later.
    @GetMapping("/api/v1/bookings/admin/plans")
    @PreAuthorize("hasRole('ADMIN')")
    List<Plan> adminList(@RequestParam(required = false) String status) {
        return jdbc.sql(Plans.PLAN_SELECT + " WHERE cast(:status AS varchar) IS NULL OR status = :status ORDER BY created_at DESC LIMIT 100")
                .param("status", status).query(Plan.class).list();
    }

    /** For tutor-service reviews: who owns the plan and whether/when it closed. */
    @GetMapping("/api/v1/bookings/internal/plans/{id}/review-eligibility")
    Eligibility eligibility(@PathVariable UUID id) {
        Plan plan = plans.get(id);
        return new Eligibility(plan.id(), plan.learnerId(), plan.tutorId(), plan.status(), plan.closedAt(), plan.reviewsOpen());
    }

    private static boolean isTutor(Jwt jwt) { return "TUTOR".equals(jwt.getClaimAsString("role")); }

    /** Two periods of one course never overlap. */
    private static void requireAfter(Plan old, LocalDate start) {
        if (old.endDate() != null && !start.isAfter(old.endDate())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Kỳ gia hạn phải bắt đầu sau ngày kết thúc kỳ cũ " + Schedule.text(old.endDate()));
        }
    }

    private PlanDetail detailOf(UUID id, Jwt jwt) {
        Plan plan = plans.get(id);
        return new PlanDetail(plan, plans.sessionsOf(id), plans.preferredSlots(id), SlotChangeController.pending(jdbc, id),
                plans.movesOf(id), SlotChangeController.accepted(jdbc, id), places.of(plan, jwt), PlaceChangeController.pending(jdbc, id));
    }

    static void checkSlotRules(List<WeeklySlot> slots) {
        for (WeeklySlot s : slots) {
            LocalTime endTime = s.startTime().plus(Schedule.SESSION_LENGTH);
            if (s.startTime().isBefore(Schedule.DAY_START) || endTime.isAfter(Schedule.DAY_END) || endTime.isBefore(s.startTime())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SLOT", "Ca 120 phút phải nằm trong 08:00-22:00", s);
            }
        }
        Map<Integer, List<WeeklySlot>> byDay = slots.stream().collect(Collectors.groupingBy(WeeklySlot::dayOfWeek));
        for (List<WeeklySlot> day : byDay.values()) {
            List<WeeklySlot> sorted = day.stream().sorted(Comparator.comparing(WeeklySlot::startTime)).toList();
            for (int i = 1; i < sorted.size(); i++) {
                LocalTime previousEnd = sorted.get(i - 1).startTime().plus(Schedule.SESSION_LENGTH);
                if (Duration.between(previousEnd, sorted.get(i).startTime()).compareTo(Schedule.GAP) < 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "SLOTS_TOO_CLOSE", "Hai ca cùng ngày phải cách nhau ít nhất 60 phút", sorted.get(i));
                }
            }
        }
    }

    static void checkInsideAvailability(JdbcClient jdbc, UUID tutorId, String mode, List<WeeklySlot> slots, LocalDate start, LocalDate end) {
        List<WeeklySlot> outside = slots.stream().filter(s -> jdbc.sql("""
                SELECT count(*) FROM availability_slots
                WHERE tutor_id = :tutor AND day_of_week = :day AND start_time <= :start AND end_time >= :end
                  AND mode IN (:mode, 'FLEX') AND effective_from <= :fromDate AND (effective_to IS NULL OR effective_to >= :toDate)""")
                .param("tutor", tutorId).param("day", s.dayOfWeek()).param("start", s.startTime())
                .param("end", s.startTime().plus(Schedule.SESSION_LENGTH)).param("mode", mode)
                .param("fromDate", start).param("toDate", end)
                .query(Long.class).single() == 0).toList();
        if (!outside.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTSIDE_AVAILABILITY", "Ca nằm ngoài khoảng nhận dạy (thứ, giờ, hình thức hoặc ngày áp dụng)", outside);
        }
    }

    /** All [start, end] pairs for the weekly slots between start and end dates (inclusive), sorted. */
    static List<OffsetDateTime[]> generate(List<WeeklySlot> slots, LocalDate start, LocalDate end) {
        List<OffsetDateTime[]> sessions = new ArrayList<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            for (WeeklySlot s : slots) {
                if (s.dayOfWeek() == date.getDayOfWeek().getValue()) {
                    OffsetDateTime begin = date.atTime(s.startTime()).atZone(Schedule.ZONE).toOffsetDateTime();
                    sessions.add(new OffsetDateTime[] {begin, begin.plus(Schedule.SESSION_LENGTH)});
                }
            }
        }
        sessions.sort(Comparator.comparing(s -> s[0]));
        return sessions;
    }

    record Period(LocalDate start, LocalDate end) {}

    /** The dates a proposal sent now would have. startDate, endDate: what the tutor chose, null for the learner's. One of them has to give a start. */
    static Period period(Plan plan, LocalDate startDate, LocalDate endDate) {
        LocalDate start = startDate != null ? startDate : plan.startDate();
        LocalDate end = endDate != null ? endDate
                : startDate == null && plan.endDate() != null ? plan.endDate() : start.plusWeeks(Schedule.DEFAULT_WEEKS).minusDays(1);
        if (plan.sessionsPerWeek() != null && startDate == null && start.isBefore(Schedule.today())) { // tutor answered late: keep the end date, as long as 28 days are left
            start = Schedule.today();
            LocalDate shortest = start.plusWeeks(Schedule.MIN_WEEKS).minusDays(1);
            if (end.isBefore(shortest)) end = shortest;
        }
        return new Period(start, end);
    }

    /** The sessions a plan would hold. */
    static List<OffsetDateTime[]> sessionsOf(Plan plan, List<WeeklySlot> slots, Period period, OffsetDateTime now) {
        return plan.sessionsPerWeek() != null ? gridSessions(slots, period.start(), period.end(), now) : generate(slots, period.start(), period.end());
    }

    /** The learner picks the start date days ahead: those now too close to confirm are left out. */
    private static List<OffsetDateTime[]> gridSessions(List<WeeklySlot> slots, LocalDate start, LocalDate end, OffsetDateTime now) {
        List<OffsetDateTime[]> sessions = generate(slots, start, end);
        sessions.removeIf(s -> !now.isBefore(s[0].minus(Schedule.CUTOFF_BEFORE_FIRST)));
        return sessions;
    }

    /** Expired holds and unpaid slot changes must not block a new plan. Before any row lock: they run in their own transactions. */
    private void releaseExpired() {
        holds.releaseExpired();
        holds.expireSlotChanges();
    }

    /** The one conflict rule, for requests, renewals and proposals. Says which of the caller's sessions clash, never with whom. */
    private void requireNoConflict(UUID tutorId, UUID learnerId, List<OffsetDateTime[]> sessions) {
        List<Conflict> conflicts = sessions.isEmpty() ? List.of() : conflicts(tutorId, learnerId, sessions);
        if (!conflicts.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT", "Trùng lịch hoặc không đủ 60 phút giữa hai ca", conflicts);
        }
    }

    /** Overlaps with active sessions of the tutor (incl. 60-minute gap) or of the learner, for a readable 409. */
    private List<Conflict> conflicts(UUID tutorId, UUID learnerId, List<OffsetDateTime[]> generated) {
        OffsetDateTime from = generated.get(0)[0].minus(Schedule.GAP.plus(Schedule.SESSION_LENGTH));
        OffsetDateTime to = generated.get(generated.size() - 1)[1].plus(Schedule.GAP);
        List<Session> existing = jdbc.sql(Plans.SESSION_SELECT + " " + """
                 WHERE status NOT IN ('CANCELLED', 'RELEASED') AND (tutor_id = :tutor OR learner_id = :learner)
                   AND start_at < :to AND end_at > :from""")
                .param("tutor", tutorId).param("learner", learnerId).param("from", from).param("to", to)
                .query(Session.class).list();
        List<Conflict> conflicts = new ArrayList<>();
        for (Session e : existing) {
            for (OffsetDateTime[] s : generated) {
                boolean tutorClash = e.tutorId().equals(tutorId)
                        && e.startAt().isBefore(s[1].plus(Schedule.GAP)) && s[0].isBefore(e.endAt().plus(Schedule.GAP));
                boolean learnerClash = e.learnerId().equals(learnerId) && e.startAt().isBefore(s[1]) && s[0].isBefore(e.endAt());
                if (tutorClash || learnerClash) {
                    conflicts.add(new Conflict(s[0], s[1], learnerClash ? "LEARNER" : "TUTOR"));
                }
            }
        }
        return conflicts;
    }
}
