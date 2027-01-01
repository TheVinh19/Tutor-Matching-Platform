package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.plans.PlanController.PlanMode;
import vn.giasu.booking.plans.PlanController.WeeklySlot;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.booking.plans.SlotChangeController.SlotChange;
import vn.giasu.booking.plans.Travels.Leg;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** What a tutor is warned about before they agree to a time or a place. Reads only, and only for the tutor of that period or lesson. */
@RestController
@RequestMapping("/api/v1/bookings")
@PreAuthorize("hasRole('TUTOR')")
class TravelController {
    /** A weekly change the tutor is about to ask for. */
    record SlotMove(@NotNull @Min(1) @Max(7) Integer fromDay, @NotNull LocalTime fromTime, @NotNull @Min(1) @Max(7) Integer toDay, @NotNull LocalTime toTime,
                    @NotNull LocalDate effectiveFrom, PlanMode toMode) {}
    /** slots, startDate: of an answer being written, else what the learner asked for. change: not sent yet. Nothing: whatever waits for an answer. */
    record CheckRequest(@Size(max = 14) List<@Valid @NotNull WeeklySlot> slots, LocalDate startDate, @Valid SlotMove change) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Travels travels;

    TravelController(JdbcClient jdbc, Plans plans, Travels travels) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.travels = travels;
    }

    @PostMapping("/plans/{id}/travel")
    List<Leg> plan(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody CheckRequest r) {
        Plan plan = plans.get(id);
        Plans.require(plan.tutorId().equals(Plans.caller(jwt)), "NOT_PLAN_TUTOR", "Không phải gia sư của kế hoạch này");
        if ("REQUESTED".equals(plan.status())) return requested(plan, r);
        if (r.change() != null) return change(plan, r.change(), plan.placeId());
        SlotChange slot = SlotChangeController.pending(jdbc, id);
        if (slot != null) {
            return change(plan, new SlotMove(slot.fromDay(), slot.fromTime(), slot.toDay(), slot.toTime(), slot.effectiveFrom(),
                    slot.toMode() == null ? null : PlanMode.valueOf(slot.toMode())), slot.toPlaceId() == null ? plan.placeId() : slot.toPlaceId());
        }
        PlaceChangeController.PlaceChange place = PlaceChangeController.pending(jdbc, id);
        if (place == null) return List.of();
        List<Session> sessions = PlaceChangeController.affected(plans, id, place.effectiveFrom()).stream().filter(s -> "SCHEDULED".equals(s.status())).toList();
        return travels.moved(plan.tutorId(), sessions, sessions.stream().map(Session::startAt).toList(), null, place.toPlaceId());
    }

    /** The same lesson at another time: a makeup, or one that is moved. */
    @GetMapping("/sessions/{id}/travel")
    List<Leg> session(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startAt) {
        Session s = plans.session(id, false);
        Plans.require(s.tutorId().equals(Plans.caller(jwt)), "NOT_SESSION_TUTOR", "Không phải gia sư của buổi này");
        return travels.moved(s, startAt);
    }

    /** For the timetable. */
    @GetMapping("/travel/me")
    List<Leg> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (to.isBefore(from) || to.isAfter(from.plusDays(62))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Khoảng ngày không hợp lệ (tối đa 62 ngày)");
        }
        return travels.between(Plans.caller(jwt), from, to);
    }

    private List<Leg> requested(Plan plan, CheckRequest r) {
        List<WeeklySlot> slots = r.slots() != null ? r.slots()
                : plans.preferredSlots(plan.id()).stream().map(c -> new WeeklySlot(c.dayOfWeek(), c.startTime())).toList();
        if (r.startDate() == null && plan.startDate() == null) return List.of();
        PlanController.Period period = PlanController.period(plan, r.startDate(), null);
        LocalDate longest = period.start().plusWeeks(Schedule.MAX_WEEKS);
        if (period.end().isAfter(longest)) period = new PlanController.Period(period.start(), longest);
        return travels.planned(plan, PlanController.sessionsOf(plan, slots, period, AppTime.now()).stream().map(s -> s[0]).toList(), plan.mode(), plan.placeId());
    }

    private List<Leg> change(Plan plan, SlotMove c, UUID place) {
        List<Session> sessions = SlotChangeController.affected(plans, plan.id(), c.fromDay(), c.fromTime(), c.effectiveFrom());
        if (sessions.isEmpty()) return List.of();
        List<OffsetDateTime> starts = SlotChangeController.moves(sessions, c.toDay(), c.toTime()).stream().map(SlotChanges.Item::newStart).toList();
        return travels.moved(plan.tutorId(), sessions, starts, c.toMode() == null ? null : c.toMode().name(), c.toMode() == null ? null : place);
    }
}
