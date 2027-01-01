package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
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
import vn.giasu.booking.PaymentClient;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.TutorClient;
import vn.giasu.booking.holds.HoldJobs;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.booking.plans.SlotChanges.Item;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Place;

/**
 * DOI05: move one weekly slot of a confirmed period (e.g. Tue 18:00 -> Thu 19:00) for every remaining session from a date on, also to
 * the other study mode (toMode), which may change the price. Either party asks, the other accepts within 24h or before the first affected session; otherwise the old schedule stays (P12).
 * Free weekly windows for the new slot come from GET /availability/tutors/{tutorId}/free.
 */
@RestController
class SlotChangeController {
    /** toMode: empty keeps the mode. expectedAmount: the price difference of all sessions the page showed, empty when none. place: from the learner, to study in person in a period that has no place yet. */
    record ChangeRequest(@NotNull @Min(1) @Max(7) Integer fromDay, @NotNull LocalTime fromTime,
                         @NotNull @Min(1) @Max(7) Integer toDay, @NotNull LocalTime toTime, @NotNull LocalDate effectiveFrom,
                         PlanController.PlanMode toMode, Long expectedAmount, @Valid Place place) {}
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}
    record SlotChange(UUID id, UUID planId, UUID requestedBy, int fromDay, LocalTime fromTime, int toDay, LocalTime toTime,
                      String toMode, long amount, LocalDate effectiveFrom, String status, String declineReason, OffsetDateTime expiresAt, OffsetDateTime createdAt,
                      OffsetDateTime decidedAt, UUID toPlaceId) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Notifier notifier;
    private final SlotChanges changes;
    private final PaymentClient payments;
    private final TutorClient tutors;
    private final HoldJobs holds;
    private final StudyPlaces places;

    SlotChangeController(JdbcClient jdbc, Plans plans, Notifier notifier, SlotChanges changes, PaymentClient payments, TutorClient tutors, HoldJobs holds,
                         StudyPlaces places) {
        this.places = places;
        this.changes = changes;
        this.payments = payments;
        this.tutors = tutors;
        this.holds = holds;
        this.jdbc = jdbc;
        this.plans = plans;
        this.notifier = notifier;
    }

    /** Request of a plan still waiting for an answer or for the money, shown on the plan detail; an expired one the job has not swept yet is hidden. */
    static SlotChange pending(JdbcClient jdbc, UUID planId) {
        return jdbc.sql(SlotChanges.SELECT + " WHERE plan_id = ? AND status IN ('PENDING', 'AWAITING_PAYMENT') AND expires_at > app_now()").param(planId)
                .query(SlotChange.class).optional().orElse(null);
    }

    /** The changes in force, oldest first. */
    static List<SlotChange> accepted(JdbcClient jdbc, UUID planId) {
        return jdbc.sql(SlotChanges.SELECT + " WHERE plan_id = ? AND status = 'ACCEPTED' ORDER BY decided_at").param(planId).query(SlotChange.class).list();
    }

    /** Every request still open in the caller's plans, for the list of things to do. */
    @GetMapping("/api/v1/bookings/slot-changes/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<SlotChange> open(@AuthenticationPrincipal Jwt jwt) {
        return jdbc.sql(SlotChanges.SELECT + " " + """
                WHERE status IN ('PENDING', 'AWAITING_PAYMENT') AND expires_at > app_now()
                   AND plan_id IN (SELECT id FROM plans WHERE learner_id = :me OR tutor_id = :me) ORDER BY expires_at""")
                .param("me", Plans.caller(jwt)).query(SlotChange.class).list();
    }

    @PostMapping("/api/v1/bookings/plans/{id}/slot-changes")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    SlotChange request(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ChangeRequest r) {
        holds.expireSlotChanges(); // one that has run out must not block this request
        holds.expirePlaceChanges();
        Plan plan = plans.getForUpdate(id);
        UUID me = Plans.caller(jwt);
        Plans.require(me.equals(plan.learnerId()) || me.equals(plan.tutorId()), "NOT_PLAN_PARTY", "Không phải người tham gia kế hoạch này");
        Plans.requireStatus("CONFIRMED".equals(plan.status()), "Chỉ đổi giờ học của kỳ đang học");
        if (pending(jdbc, id) != null) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_CHANGE_PENDING", "Đang có một đề nghị đổi giờ chờ trả lời");
        }
        PlaceChangeController.requireNoChange(jdbc, id);
        if (!r.effectiveFrom().isAfter(Schedule.today())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Ngày áp dụng phải từ ngày mai");
        }
        List<Session> affected = affected(plans, id, r.fromDay(), r.fromTime(), r.effectiveFrom());
        String toMode = r.toMode() == null || affected.stream().allMatch(s -> r.toMode().name().equals(s.mode())) ? null : r.toMode().name();
        if (toMode == null && r.fromDay().equals(r.toDay()) && r.fromTime().equals(r.toTime())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_SLOT", "Ca mới trùng ca cũ");
        }
        if ("OFFLINE".equals(toMode)) requirePlace(plan, me, r.place());
        PlanController.WeeklySlot target = new PlanController.WeeklySlot(r.toDay(), r.toTime());
        PlanController.checkSlotRules(List.of(target));
        List<Item> moves = moves(affected, r.toDay(), r.toTime());
        LocalDate lastDate = moves.get(moves.size() - 1).newStart().atZoneSameInstant(Schedule.ZONE).toLocalDate();
        for (String mode : toMode != null ? List.of(toMode) : affected.stream().map(Session::mode).distinct().toList()) {
            PlanController.checkInsideAvailability(jdbc, plan.tutorId(), mode, List.of(target), r.effectiveFrom(), lastDate);
        }
        List<Item> items = toMode == null ? List.of() : priced(plan, moves, toMode);
        long amount = items.stream().mapToLong(Item::amount).sum();
        if (amount != (r.expectedAmount() == null ? 0 : r.expectedAmount())) {
            throw new ApiException(HttpStatus.CONFLICT, "PRICE_CHANGED", "Đổi hình thức làm thay đổi học phí, cần xác nhận số tiền chênh", Map.of("amount", amount));
        }

        OffsetDateTime now = AppTime.now();
        OffsetDateTime expires = now.plus(Schedule.SLOT_CHANGE_WINDOW);
        for (Item m : moves) {
            OffsetDateTime earliest = m.oldStart().isBefore(m.newStart()) ? m.oldStart() : m.newStart();
            if (earliest.isBefore(expires)) expires = earliest;
        }
        if (!expires.isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Buổi bị ảnh hưởng quá gần, hãy chọn ngày áp dụng muộn hơn");
        }
        UUID changeId = UUID.randomUUID();
        UUID toPlace = !"OFFLINE".equals(toMode) ? null : plan.placeId() != null ? plan.placeId() : places.add(plan, r.place());
        jdbc.sql("""
                INSERT INTO slot_changes (id, plan_id, requested_by, from_day, from_time, to_day, to_time, to_mode, amount, effective_from, status, expires_at, to_place_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)""")
                .params(changeId, id, me, r.fromDay(), r.fromTime(), r.toDay(), r.toTime(), toMode, amount, r.effectiveFrom(), expires, toPlace).update();
        for (Item i : items) {
            jdbc.sql("INSERT INTO slot_change_items (change_id, session_id, old_start, new_start, amount) VALUES (?, ?, ?, ?, ?)")
                    .params(changeId, i.sessionId(), i.oldStart(), i.newStart(), i.amount()).update();
        }
        notifier.send(other(plan, me), "SLOT_CHANGE_REQUESTED", "Đề nghị đổi giờ học",
                moves.size() + " buổi từ " + Schedule.text(r.effectiveFrom()) + " chuyển sang " + (r.toDay() == 7 ? "Chủ nhật" : "thứ " + (r.toDay() + 1))
                        + " " + r.toTime() + (toMode == null ? "" : "ONLINE".equals(toMode) ? ", học trực tuyến" : ", học trực tiếp")
                        + (amount == 0 ? "." : amount > 0 ? ". Học viên đóng thêm phần chênh." : ". Học viên được hoàn phần chênh."), "PLAN", id);
        return changes.get(changeId);
    }

    /** Sessions move in one transaction; any clash rolls everything back (EXCLUDE constraints decide). A higher price is paid first. */
    @PostMapping("/api/v1/bookings/slot-changes/{id}/accept")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    SlotChange accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        holds.releaseExpired(); // expired holds of others must not block the new times
        holds.expireSlotChanges();
        Plan plan = plans.getForUpdate(changes.get(id).planId());
        SlotChange c = changes.lock(id);
        requireOtherParty(plan, c, Plans.caller(jwt));
        requireOpen(c, "PENDING");
        Plans.requireStatus("CONFIRMED".equals(plan.status()), "Kỳ học không còn đang học");
        if ("OFFLINE".equals(c.toMode()) && c.toPlaceId() == null) { // asked before places were kept
            throw new ApiException(HttpStatus.CONFLICT, "PLACE_REQUIRED", "Đề nghị này chưa có địa điểm học, hãy từ chối và gửi đề nghị mới");
        }
        List<Item> items = c.toMode() != null ? changes.items(id)
                : moves(affected(plans, plan.id(), c.fromDay(), c.fromTime(), c.effectiveFrom()), c.toDay(), c.toTime());
        if (!changes.intact(items)) {
            throw new ApiException(HttpStatus.CONFLICT, "SCHEDULE_CHANGED", "Lịch học đã thay đổi từ lúc gửi đề nghị, hãy từ chối và gửi đề nghị mới");
        }
        if (c.amount() > 0) {
            changes.hold(c, plan, items);
            return changes.get(id);
        }
        changes.apply(c, plan, items);
        notifier.send(c.requestedBy(), "SLOT_CHANGE_ACCEPTED", "Đã đồng ý đổi giờ học", items.size() + " buổi đã chuyển sang giờ mới.", "PLAN", plan.id());
        return changes.get(id);
    }

    @PostMapping("/api/v1/bookings/slot-changes/{id}/decline")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    SlotChange decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Plan plan = plans.getForUpdate(changes.get(id).planId());
        SlotChange c = changes.lock(id);
        requireOtherParty(plan, c, Plans.caller(jwt));
        requireOpen(c, "PENDING");
        jdbc.sql("UPDATE slot_changes SET status = 'DECLINED', decline_reason = ?, decided_at = app_now() WHERE id = ?").params(r.reason().strip(), id).update();
        notifier.send(c.requestedBy(), "SLOT_CHANGE_DECLINED", "Đề nghị đổi giờ học bị từ chối", r.reason().strip(), "PLAN", plan.id());
        return changes.get(id);
    }

    /** Whoever asked; once agreed also the learner, who may decide not to pay. Money already on its way comes back by itself. */
    @PostMapping("/api/v1/bookings/slot-changes/{id}/cancel")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    SlotChange cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Plan plan = plans.getForUpdate(changes.get(id).planId());
        SlotChange c = changes.lock(id);
        UUID me = Plans.caller(jwt);
        boolean unpaid = "AWAITING_PAYMENT".equals(c.status());
        Plans.require(c.requestedBy().equals(me) || unpaid && plan.learnerId().equals(me), "NOT_REQUESTER", "Chỉ người đề nghị được hủy");
        requireOpen(c, "PENDING", "AWAITING_PAYMENT");
        changes.release(id);
        if (unpaid) notifier.send(other(plan, me), "SLOT_CHANGE_CANCELLED", "Đã hủy đổi lịch học", "Lịch cũ giữ nguyên.", "PLAN", plan.id());
        jdbc.sql("UPDATE slot_changes SET status = 'CANCELLED', decided_at = app_now() WHERE id = ?").param(id).update();
        return changes.get(id);
    }

    /** A period has one place at a time: the one it has, or the one the learner now names. Moving it is a change of place, not of time. */
    private static void requirePlace(Plan plan, UUID me, Place place) {
        if (plan.placeId() == null && !me.equals(plan.learnerId())) {
            throw new ApiException(HttpStatus.CONFLICT, "PLACE_REQUIRED", "Kỳ học chưa có địa điểm. Hãy nhờ học sinh gửi đề nghị kèm địa điểm học");
        }
        if (plan.placeId() == null && place == null) throw StudyPlaces.required("Chọn địa điểm học trực tiếp");
        if (plan.placeId() != null && place != null) {
            throw new ApiException(HttpStatus.CONFLICT, "PLACE_ALREADY_SET", "Kỳ học đã có địa điểm. Muốn học nơi khác, hãy gửi đề nghị đổi địa điểm");
        }
    }

    /** Scheduled sessions of the old weekly slot from the date on, in start order. */
    static List<Session> affected(Plans plans, UUID planId, int fromDay, LocalTime fromTime, LocalDate effectiveFrom) {
        return plans.sessionsOf(planId).stream().filter(s -> {
            LocalDateTime local = s.startAt().atZoneSameInstant(Schedule.ZONE).toLocalDateTime();
            return "SCHEDULED".equals(s.status()) && local.getDayOfWeek().getValue() == fromDay && local.toLocalTime().equals(fromTime)
                    && !local.toLocalDate().isBefore(effectiveFrom);
        }).toList();
    }

    /** The new date is the target weekday of the same Monday-Sunday week. The price stays (amount 0). */
    static List<Item> moves(List<Session> affected, int toDay, LocalTime toTime) {
        if (affected.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_SESSIONS", "Không có buổi nào của ca này từ ngày áp dụng");
        }
        OffsetDateTime now = AppTime.now();
        return affected.stream().map(s -> {
            LocalDate date = s.startAt().atZoneSameInstant(Schedule.ZONE).toLocalDate().with(DayOfWeek.of(toDay));
            OffsetDateTime start = date.atTime(toTime).atZone(Schedule.ZONE).toOffsetDateTime();
            if (!start.isAfter(now)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Giờ mới của buổi " + Schedule.text(date) + " đã qua, hãy chọn ngày áp dụng muộn hơn");
            }
            return new Item(s.id(), s.startAt(), start, 0);
        }).toList();
    }

    /** The same moves with what each session costs more or less in the new mode; payment-service owns the prices. */
    private List<Item> priced(Plan plan, List<Item> moves, String toMode) {
        String offered = tutors.requireApproved(plan.tutorId()).teachingMode();
        if (!"FLEX".equals(offered) && !toMode.equals(offered)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MODE_NOT_OFFERED", "Gia sư không dạy theo hình thức này");
        }
        Map<UUID, PaymentClient.ModePrice> prices = payments.modePrices(plan.id(), toMode).stream()
                .collect(Collectors.toMap(PaymentClient.ModePrice::sessionId, p -> p));
        return moves.stream().map(m -> {
            PaymentClient.ModePrice p = prices.get(m.sessionId());
            if (p == null) throw new ApiException(HttpStatus.CONFLICT, "SESSION_NOT_PAID", "Có buổi chưa thanh toán qua Lumi nên không đổi được hình thức học");
            // Booking's own price: payment may not have refunded an earlier drop yet, and its held money would make this change look free.
            Long price = jdbc.sql("SELECT price FROM sessions WHERE id = ?").param(m.sessionId()).query(Long.class).optional().orElse(null);
            return new Item(m.sessionId(), m.oldStart(), m.newStart(), p.price() - (price == null ? p.paid() : price));
        }).toList();
    }

    private static void requireOtherParty(Plan plan, SlotChange c, UUID me) {
        Plans.require(!me.equals(c.requestedBy()) && (me.equals(plan.learnerId()) || me.equals(plan.tutorId())),
                "NOT_OTHER_PARTY", "Chỉ bên còn lại được trả lời đề nghị");
    }

    private static void requireOpen(SlotChange c, String... statuses) {
        Plans.requireStatus(List.of(statuses).contains(c.status()) && c.expiresAt().isAfter(AppTime.now()),
                "Đề nghị đã được trả lời hoặc hết hạn");
    }

    private static UUID other(Plan plan, UUID me) { return me.equals(plan.learnerId()) ? plan.tutorId() : plan.learnerId(); }
}
