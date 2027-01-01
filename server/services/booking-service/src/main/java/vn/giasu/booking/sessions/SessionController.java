package vn.giasu.booking.sessions;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.cases.Cases;
import vn.giasu.booking.deadlines.Checks.Result;
import vn.giasu.booking.deadlines.Checks;
import vn.giasu.booking.deadlines.Deadlines.Purpose;
import vn.giasu.booking.deadlines.Deadlines;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.reports.Reports;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/**
 * Session lifecycle: SCHEDULED -> (tutor start) IN_PROGRESS -> (tutor end) COMPLETED_PENDING_CONFIRM -> (learner, 24h) CONFIRMED | DISPUTED.
 * Absence: the tutor reports LEARNER_ABSENT_PENDING (learner may object in 24h, else LEARNER_ABSENT); the learner reports TUTOR_ABSENT_REPORTED.
 * Calling it off keeps the slot until the session is moved to a new time (back to SCHEDULED, see RescheduleController). The tutor's
 * report (CANCEL_REPORTED) runs out after 24h and is refunded; the learner's leads to MAKEUP_PENDING or LOCKED, see Incidents.
 */
@RestController
class SessionController {
    enum Party { LEARNER, TUTOR }
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}
    /** expectedKind: what the page told the learner before they confirmed. */
    record CancelRequest(@NotBlank @Size(max = 1000) String reason,
                         @Pattern(regexp = "LEARNER_EARLY|LEARNER_LATE|LEARNER_REPEAT") String expectedKind) {}
    /** The session's last cancellation or absence, and what calling it off now would mean for the learner. */
    record Obligation(Incidents.Incident incident, Long penaltyAmount, Incidents.CancelPreview cancel) {}
    enum ContactChannel { PHONE, MESSAGE, EMAIL, OTHER }
    /** contactChannel, contactedAt: how and when the tutor tried to reach the learner; without them the absence is never confirmed by itself. */
    record AbsentRequest(@NotBlank @Size(max = 1000) String reason, ContactChannel contactChannel, OffsetDateTime contactedAt) {}
    /** report: may come later (PUT .../report), but without one the session is never accepted by itself. */
    record CompleteRequest(Party earlyEndBy, @Size(max = 1000) String earlyEndNote, @Valid Reports.Draft report) {}
    enum PlaceProblem { NOT_FOUND, UNSAFE }
    record PlaceProblemRequest(@NotNull PlaceProblem problem, @NotBlank @Size(max = 1000) String note) {}
    record MeetLinkRequest(@NotBlank @Size(max = 500) @Pattern(regexp = "https://\\S+", message = "phải là link https") String meetLink) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Notifier notifier;
    private final Cases cases;
    private final Incidents incidents;
    private final MoneyOutcomes money;
    private final Deadlines deadlines;
    private final Checks checks;
    private final Reports reports;
    private final Attendance attendance;

    SessionController(JdbcClient jdbc, Plans plans, Notifier notifier, Cases cases, Incidents incidents, MoneyOutcomes money, Deadlines deadlines,
                      Checks checks, Reports reports, Attendance attendance) {
        this.attendance = attendance;
        this.reports = reports;
        this.deadlines = deadlines;
        this.checks = checks;
        this.incidents = incidents;
        this.money = money;
        this.jdbc = jdbc;
        this.plans = plans;
        this.notifier = notifier;
        this.cases = cases;
    }

    @GetMapping("/api/v1/bookings/sessions/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<Session> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "false") boolean includeHeld,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate start = from != null ? from : Schedule.today().minusDays(7);
        LocalDate end = to != null ? to : Schedule.today().plusDays(60);
        String column = "TUTOR".equals(jwt.getClaimAsString("role")) ? "tutor_id" : "learner_id";
        return jdbc.sql(Plans.SESSION_SELECT + " WHERE " + column + " = :me AND plan_id IS NOT NULL AND status NOT IN ('RELEASED', 'CHANGE_HELD')"
                        + " AND (:held OR status <> 'HELD')"
                        + " AND start_at >= :from AND start_at < :to ORDER BY start_at")
                .param("me", Plans.caller(jwt))
                .param("held", includeHeld)
                .param("from", start.atStartOfDay(Schedule.ZONE).toOffsetDateTime())
                .param("to", end.plusDays(1).atStartOfDay(Schedule.ZONE).toOffsetDateTime())
                .query(Session.class).list();
    }

    /** Where the caller's sessions were before they were moved one by one; the calendar asks once for all of them. */
    @GetMapping("/api/v1/bookings/sessions/me/moves")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<Plans.Move> myMoves(@AuthenticationPrincipal Jwt jwt) {
        return plans.movesOf(Plans.caller(jwt), "TUTOR".equals(jwt.getClaimAsString("role")));
    }

    @GetMapping("/api/v1/bookings/sessions/{id}")
    Session detail(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Session session = plans.session(id, false);
        Plans.requireParticipantOrAdmin(jwt, session.learnerId(), session.tutorId());
        return session;
    }

    @GetMapping("/api/v1/bookings/sessions/{id}/obligation")
    Obligation obligation(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Session s = detail(jwt, id);
        boolean mayCancel = "SCHEDULED".equals(s.status()) && s.learnerId().equals(Plans.caller(jwt)) && AppTime.now().isBefore(s.startAt());
        return new Obligation(incidents.latest(id).orElse(null), Incidents.penaltyOf(s), mayCancel ? incidents.preview(s) : null);
    }

    /** ON06: changing one session's link updates only that session and tells the learner. */
    @PutMapping("/api/v1/bookings/sessions/{id}/meet-link")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Session meetLink(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody MeetLinkRequest r) {
        Session s = tutorSession(jwt, id);
        Plans.requireStatus(List.of("HELD", "SCHEDULED", "IN_PROGRESS").contains(s.status()), "Chỉ đổi link cho buổi chưa kết thúc");
        jdbc.sql("UPDATE sessions SET meet_link = ?, updated_at = app_now() WHERE id = ?").params(r.meetLink(), id).update();
        notifier.send(s.learnerId(), "MEET_LINK_CHANGED", "Link học đã thay đổi", "Buổi " + Schedule.text(s.startAt()) + " có link mới.", "SESSION", id);
        return plans.session(id, false);
    }

    @PostMapping("/api/v1/bookings/sessions/{id}/cancel")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    Session reportCancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody CancelRequest r) {
        Session s = plans.session(id, true);
        UUID me = Plans.caller(jwt);
        Plans.require(me.equals(s.learnerId()) || me.equals(s.tutorId()), "NOT_SESSION_PARTY", "Không phải người tham gia buổi này");
        Plans.requireStatus("SCHEDULED".equals(s.status()), "Chỉ báo bận/hủy được buổi đã chốt chưa diễn ra");
        if (me.equals(s.learnerId())) {
            incidents.learnerCancels(s, r.reason().strip(), r.expectedKind());
        } else {
            incidents.tutorCancels(s, r.reason().strip());
        }
        return plans.session(id, false);
    }

    /** The tutor presses "start": server time, once, never edited (P04). More than 10 minutes late is recorded; penalty comes later. */
    @PostMapping("/api/v1/bookings/sessions/{id}/start")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Session start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Session s = tutorSession(jwt, id);
        Plans.requireStatus("SCHEDULED".equals(s.status()), "Buổi không ở trạng thái đã chốt");
        OffsetDateTime now = AppTime.now();
        if (now.isBefore(s.startAt().minus(Schedule.START_EARLY))) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_NOT_STARTED", "Chỉ bắt đầu được từ 15 phút trước giờ học");
        }
        if (now.isAfter(s.endAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_OVER", "Đã hết giờ của buổi này nên không bắt đầu được nữa");
        }
        long late = Duration.between(s.startAt(), now).toMinutes();
        Integer lateMinutes = late > Schedule.LATE_GRACE.toMinutes() ? (int) late : null;
        jdbc.sql("UPDATE sessions SET status = 'IN_PROGRESS', started_at = app_now(), late_minutes = ?, updated_at = app_now() WHERE id = ?")
                .params(lateMinutes, id).update();
        attendance.mark(s, Attendance.Party.TUTOR, Attendance.Kind.PRESENT, s.tutorId());
        return plans.session(id, false);
    }

    /**
     * Ending before the planned end needs who wanted to stop and why; the end time is the server time of the click. A lesson whose start the
     * tutor forgot can be handed in after its planned end, if both said they were present, with a report that explains it: it keeps no start
     * time, so it earns no on-time EXP and is never accepted by itself (HoldJobs.autoConfirm).
     */
    @PostMapping("/api/v1/bookings/sessions/{id}/complete")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Session complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody(required = false) CompleteRequest r) {
        Session s = tutorSession(jwt, id);
        OffsetDateTime now = AppTime.now();
        boolean forgotten = "SCHEDULED".equals(s.status()) && !now.isBefore(s.endAt()) && attendance.bothPresent(s);
        Plans.requireStatus(forgotten || "IN_PROGRESS".equals(s.status()), "Cần bấm bắt đầu buổi học trước");
        if (forgotten && (r == null || r.report() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LATE_REPORT_REQUIRED", "Buổi chưa bấm bắt đầu: hãy nộp báo cáo kèm giải thích");
        }
        boolean early = now.isBefore(s.endAt());
        String note = r == null || r.earlyEndNote() == null ? "" : r.earlyEndNote().strip();
        if (early && (r == null || r.earlyEndBy() == null || note.isEmpty())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EARLY_END_NOTE_REQUIRED", "Kết thúc sớm cần ghi ai muốn nghỉ sớm và lý do");
        }
        jdbc.sql("""
                UPDATE sessions SET status = 'COMPLETED_PENDING_CONFIRM', completed_at = app_now(),
                    started_at = CASE WHEN status = 'IN_PROGRESS' THEN started_at END, late_minutes = CASE WHEN status = 'IN_PROGRESS' THEN late_minutes END,
                    early_end_by = ?, early_end_note = ?, updated_at = app_now() WHERE id = ?""")
                .params(early ? r.earlyEndBy().name() : null, early ? note : null, id).update();
        if (r != null && r.report() != null) reports.write(plans.session(id, false), r.report(), s.tutorId());
        deadlines.confirm(s);
        return plans.session(id, false);
    }

    /** P11: the tutor started, waited 15 minutes and tried to reach the learner; the learner may object within 24h. */
    @PostMapping("/api/v1/bookings/sessions/{id}/learner-absent")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Session learnerAbsent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AbsentRequest r) {
        Session s = tutorSession(jwt, id);
        Plans.requireStatus("IN_PROGRESS".equals(s.status()), "Cần bấm bắt đầu buổi học trước");
        requireWaited(s.startedAt().isAfter(s.startAt()) ? s.startedAt() : s.startAt());
        if ((r.contactChannel() == null) != (r.contactedAt() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONTACT_LOG_INCOMPLETE", "Ghi cả cách liên hệ và giờ liên hệ");
        }
        if (r.contactedAt() != null && (r.contactedAt().isAfter(AppTime.now()) || r.contactedAt().isBefore(s.startAt().minus(Schedule.START_EARLY)))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONTACT_TIME_INVALID", "Giờ liên hệ phải từ 15 phút trước buổi học tới bây giờ");
        }
        jdbc.sql("UPDATE sessions SET status = 'LEARNER_ABSENT_PENDING', absent_note = ?, updated_at = app_now() WHERE id = ?")
                .params(r.reason().strip(), id).update();
        incidents.absenceReported(s, r.reason().strip(), r.contactChannel() == null ? null : r.contactChannel().name(), r.contactedAt());
        deadlines.absent(s, r.reason().strip());
        return plans.session(id, false);
    }

    /**
     * AT01: the tutor cannot find the address (after starting and waiting 15 minutes, like an absence) or it is not safe there (at once). An
     * admin judges it; the money stays where it is and nobody is penalised before that.
     */
    @PostMapping("/api/v1/bookings/sessions/{id}/place-problem")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Session placeProblem(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody PlaceProblemRequest r) {
        Session s = tutorSession(jwt, id);
        Plans.requireStatus("OFFLINE".equals(s.mode()), "Chỉ báo được cho buổi học trực tiếp");
        boolean started = "IN_PROGRESS".equals(s.status());
        if (r.problem() == PlaceProblem.NOT_FOUND) {
            Plans.requireStatus(started, "Cần bấm bắt đầu buổi học trước");
            requireWaited(s.startedAt().isAfter(s.startAt()) ? s.startedAt() : s.startAt());
        } else {
            Plans.requireStatus(started || "SCHEDULED".equals(s.status()) && AppTime.now().isBefore(s.endAt()), "Chỉ báo được buổi chưa kết thúc");
        }
        incidents.requireNoCase(id);
        jdbc.sql("UPDATE sessions SET status = 'DISPUTED', updated_at = app_now() WHERE id = ?").param(id).update();
        cases.open(s, "PLACE", (r.problem() == PlaceProblem.NOT_FOUND ? "Không tìm được địa chỉ: " : "Nơi học không an toàn: ") + r.note().strip(), s.tutorId());
        plans.closeIfDone(s.planId());
        return plans.session(id, false);
    }

    /** The tutor never started: the learner reports it; the session waits for the case module and is never auto-accepted. */
    @PostMapping("/api/v1/bookings/sessions/{id}/tutor-absent")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    Session tutorAbsent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Session s = plans.session(id, true);
        Plans.require(s.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được báo");
        Plans.requireStatus("SCHEDULED".equals(s.status()), "Chỉ báo được buổi gia sư chưa bắt đầu");
        requireWaited(s.startAt());
        jdbc.sql("UPDATE sessions SET status = 'TUTOR_ABSENT_REPORTED', absent_note = ?, updated_at = app_now() WHERE id = ?")
                .params(r.reason().strip(), id).update();
        notifier.send(s.tutorId(), "SESSION_TUTOR_ABSENT", "Học sinh báo bạn không dạy buổi học",
                "Buổi " + Schedule.text(s.startAt()) + ": " + r.reason().strip(), "SESSION", id);
        cases.open(s, "TUTOR_ABSENT", r.reason().strip(), s.learnerId());
        plans.closeIfDone(s.planId());
        return plans.session(id, false);
    }

    /**
     * Accepts a taught session, or agrees to the tutor's absence report: then the penalty or the session is next. reportVersion: the report
     * the learner read, left out or 0 for none; one they did not read has to be read before the money moves.
     */
    @PostMapping("/api/v1/bookings/sessions/{id}/confirm")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    Session confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(required = false) Integer reportVersion) {
        Session s = learnerPending(jwt, id);
        if ("LEARNER_ABSENT_PENDING".equals(s.status())) {
            incidents.requireNoCase(id);
            answered(s, Purpose.ABSENT);
            incidents.absenceStands(s, AppTime.now());
        } else {
            List<Reports.Report> written = reports.of(id);
            if ((reportVersion == null ? 0 : reportVersion) != (written.isEmpty() ? 0 : written.getFirst().version())) {
                throw new ApiException(HttpStatus.CONFLICT, "REPORT_CHANGED", "Gia sư đã nộp hoặc sửa báo cáo, hãy đọc bản mới nhất trước khi xác nhận");
            }
            answered(s, Purpose.CONFIRM);
            jdbc.sql("UPDATE sessions SET status = 'CONFIRMED', confirmed_at = app_now(), updated_at = app_now() WHERE id = ?").param(id).update();
            money.session(id, AppTime.now());
        }
        plans.closeIfDone(s.planId());
        return plans.session(id, false);
    }

    /** The learner gives the session up instead of paying the penalty or picking a makeup; nothing is refunded. */
    @PostMapping("/api/v1/bookings/sessions/{id}/forfeit")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    Session forfeit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Session s = plans.session(id, true);
        Plans.require(s.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được bỏ buổi");
        Plans.requireStatus("LOCKED".equals(s.status()) || "MAKEUP_PENDING".equals(s.status()), "Chỉ bỏ được buổi tạm khóa hoặc chờ xếp bù");
        incidents.requireNoCase(id);
        answered(s, Purpose.ABSENT);
        incidents.forfeit(s, "bạn đã chọn bỏ buổi.", AppTime.now());
        return plans.session(id, false);
    }

    @PostMapping("/api/v1/bookings/sessions/{id}/dispute")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    Session dispute(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Session s = learnerPending(jwt, id);
        boolean absence = "LEARNER_ABSENT_PENDING".equals(s.status());
        OffsetDateTime deadline = absence ? s.absentDeadline() : s.confirmDeadline();
        if (deadline != null && AppTime.now().isAfter(deadline)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFIRM_WINDOW_CLOSED", "Đã quá 24 giờ để phản đối");
        }
        answered(s, absence ? Purpose.ABSENT : Purpose.CONFIRM);
        jdbc.sql("UPDATE sessions SET status = 'DISPUTED', dispute_reason = ?, updated_at = app_now() WHERE id = ?").params(r.reason().strip(), id).update();
        notifier.send(s.tutorId(), "SESSION_DISPUTED", "Học sinh phản đối buổi học", r.reason().strip(), "SESSION", id);
        cases.open(s, "DISPUTE", r.reason().strip(), s.learnerId());
        plans.closeIfDone(s.planId());
        return plans.session(id, false);
    }

    /** The learner knows and has spoken: their notice and what an admin still had to check no longer matter. */
    private void answered(Session s, Purpose purpose) {
        deadlines.close(purpose, s.id());
        checks.close(s.id(), Result.LEARNER, s.learnerId(), null);
    }

    /** Only the account that owns the plan accepts or disputes; admins never confirm on its behalf (P01/P04). */
    private Session learnerPending(Jwt jwt, UUID id) {
        Session s = plans.session(id, true);
        Plans.require(s.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được xác nhận/phản đối");
        Plans.requireStatus("COMPLETED_PENDING_CONFIRM".equals(s.status()) || "LEARNER_ABSENT_PENDING".equals(s.status()),
                "Buổi không ở trạng thái chờ xác nhận");
        return s;
    }

    private Session tutorSession(Jwt jwt, UUID id) {
        Session s = plans.session(id, true);
        Plans.require(s.tutorId().equals(Plans.caller(jwt)), "NOT_SESSION_TUTOR", "Không phải gia sư của buổi này");
        return s;
    }

    /** Absence reports open after 15 minutes of waiting (P11): from the planned start, or from when the tutor was there if later. */
    private static void requireWaited(OffsetDateTime from) {
        if (AppTime.now().isBefore(from.plus(Schedule.ABSENT_WAIT))) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_EARLY_TO_REPORT_ABSENT", "Chỉ báo vắng sau khi đã đợi 15 phút");
        }
    }
}
