package vn.giasu.booking.trials;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.IdentityClient;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.TutorClient;
import vn.giasu.booking.availability.FreeTime;
import vn.giasu.booking.cases.Cases;
import vn.giasu.booking.holds.HoldJobs;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.StudyPlaces;
import vn.giasu.booking.plans.TutorBlocks;
import vn.giasu.booking.trials.Trials.Row;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Place;

/**
 * A free hour to try a tutor: REQUESTED (holds nothing) -> ACCEPTED (the time is taken) -> DONE, or DECLINED, CANCELLED, EXPIRED. The tutor
 * turned trials on; a pair tries once, a learner three times in 30 days. Nothing here pays, fines, rates or earns EXP.
 */
@RestController
@RequestMapping("/api/v1/bookings/trials")
class TrialController {
    enum TrialMode { ONLINE, OFFLINE }
    /** barredBy: for a signed-in learner, why they cannot ask now: ALREADY_LEARNING, TRIAL_USED, TRIAL_LIMIT. */
    record Offer(boolean open, int minutes, String barredBy) {}
    record Setting(@NotNull Boolean open) {}
    record CreateRequest(@NotNull UUID tutorId, @NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode,
                         @NotNull TrialMode mode, @NotNull OffsetDateTime startAt, @Size(max = 1000) String note, @Valid Place place) {}
    record AcceptRequest(@Size(max = 500) @Pattern(regexp = "https://\\S+", message = "phải là link https") String meetLink) {}
    record LinkRequest(@NotBlank @Size(max = 500) @Pattern(regexp = "https://\\S+", message = "phải là link https") String meetLink) {}
    record ReasonRequest(@NotBlank @Size(max = 500) String reason) {}
    /** expectedStatus: what the page showed. Withdrawing a request costs nothing, letting an accepted trial go uses it up. */
    record CancelRequest(@NotBlank @Size(max = 500) String reason, @NotBlank String expectedStatus) {}
    record FeedbackRequest(@NotBlank @Size(max = 1000) String text) {}
    enum Choice { CONTINUE, STOP }
    record ChoiceRequest(@NotNull Choice choice) {}
    record Contact(String learnerPhone, String tutorPhone) {}
    record Student(String kind, String studentName, Integer grade, String goal) {}
    /** partnerName: null when unknown. student: for the tutor. ward, km: always; address, meetLink: see mayReach. */
    record Trial(UUID id, UUID learnerId, UUID tutorId, String partnerName, String partnerAvatarUrl, Student student, String subjectCode, String levelCode,
                 String mode, OffsetDateTime startAt, OffsetDateTime endAt, String note, String status, OffsetDateTime expiresAt, String ward, String province,
                 Integer km, Place address, String meetLink, String reason, UUID cancelledBy, String learnerFeedback, String tutorFeedback, String choice,
                 OffsetDateTime createdAt) {}
    private record PlaceRow(String line, String detail, String ward, String province, double lat, double lng, Integer straightKm) {
        Place place() { return new Place(line, detail, ward, province, lat, lng); }
    }
    private record Window(int dayOfWeek, LocalTime startTime, LocalTime endTime) {}

    static final Duration LENGTH = Duration.ofMinutes(60);
    /** Starts are offered every so many minutes inside the tutor's free time. */
    private static final int STEP = 30;
    private static final int DAYS = 7;
    private static final int MAX_DAYS_AHEAD = 30;
    private static final Map<String, String> BARRED = Map.of(
            "ALREADY_LEARNING", "Đã học chính thức với gia sư này nên không cần học thử",
            "TRIAL_USED", "Đã dùng lượt học thử với gia sư này",
            "TRIAL_LIMIT", "Đã dùng đủ " + Trials.PER_MONTH + " lượt học thử trong 30 ngày");

    private final JdbcClient jdbc;
    private final Trials trials;
    private final TutorClient tutors;
    private final IdentityClient identity;
    private final StudyPlaces places;
    private final Cases cases;
    private final HoldJobs holds;
    private final Notifier notifier;

    TrialController(JdbcClient jdbc, Trials trials, TutorClient tutors, IdentityClient identity, StudyPlaces places, Cases cases, HoldJobs holds, Notifier notifier) {
        this.jdbc = jdbc;
        this.trials = trials;
        this.tutors = tutors;
        this.identity = identity;
        this.places = places;
        this.cases = cases;
        this.holds = holds;
        this.notifier = notifier;
    }

    /** Public: shown on the tutor's profile. */
    @GetMapping("/tutors/{tutorId}")
    Offer offer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID tutorId) {
        boolean open = trials.open(tutorId);
        boolean learner = jwt != null && "LEARNER".equals(jwt.getClaimAsString("role"));
        return new Offer(open, (int) LENGTH.toMinutes(), open && learner ? trials.barredBy(Plans.caller(jwt), tutorId, null) : null);
    }

    @GetMapping("/settings")
    @PreAuthorize("hasRole('TUTOR')")
    Setting setting(@AuthenticationPrincipal Jwt jwt) { return new Setting(trials.open(Plans.caller(jwt))); }

    /** Off stops new requests; the ones sent already can still be answered. */
    @PutMapping("/settings")
    @PreAuthorize("hasRole('TUTOR')")
    Setting set(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Setting r) {
        UUID me = Plans.caller(jwt);
        if (r.open()) tutors.requireApproved(me);
        jdbc.sql("INSERT INTO trial_settings (tutor_id, open) VALUES (?, ?) ON CONFLICT (tutor_id) DO UPDATE SET open = excluded.open, updated_at = app_now()")
                .params(me, r.open()).update();
        return r;
    }

    /** Starts of a free hour in the 7 days from fromDate: inside the tutor's windows, clear of both people's lessons and the tutor's gap. */
    @GetMapping("/tutors/{tutorId}/free")
    @PreAuthorize("hasRole('LEARNER')")
    List<OffsetDateTime> free(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID tutorId, @RequestParam TrialMode mode,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate) {
        return starts(tutorId, Plans.caller(jwt), mode, fromDate);
    }

    @PostMapping
    @PreAuthorize("hasRole('LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Trial request(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest r) {
        holds.releaseExpired();
        UUID me = Plans.caller(jwt);
        trials.lockLearner(me);
        if (!trials.open(r.tutorId())) throw new ApiException(HttpStatus.CONFLICT, "TRIAL_CLOSED", "Gia sư này chưa nhận học thử");
        requireMayTry(me, r.tutorId(), null);
        TutorClient.TutorProfile tutor = TutorBlocks.requireCanTakeNew(jdbc, tutors, r.tutorId());
        requireOffered(tutor, r.subjectCode(), r.levelCode(), r.mode().name());
        TutorClient.Travel travel = r.mode() == TrialMode.OFFLINE ? places.requireReach(r.tutorId(), r.place()) : null;
        LocalDate day = r.startAt().atZoneSameInstant(Schedule.ZONE).toLocalDate();
        if (starts(r.tutorId(), me, r.mode(), day).stream().noneMatch(t -> t.isEqual(r.startAt()))) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_NOT_AVAILABLE", "Giờ này không còn trống, hãy chọn giờ khác");
        }
        OffsetDateTime expires = AppTime.now().plus(Schedule.HOLD);
        if (r.startAt().isBefore(expires)) expires = r.startAt();
        IdentityClient.LearnerSnapshot learner = identity.learnerSnapshot(me);
        UUID id = UUID.randomUUID();
        UUID place = travel == null ? null : places.add(null, r.place(), travel);
        jdbc.sql("""
                INSERT INTO trials (id, learner_id, tutor_id, subject_code, level_code, mode, start_at, end_at, note, place_id, expires_at,
                                    learner_name, learner_kind, student_name, grade, goal)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, me, r.tutorId(), r.subjectCode(), r.levelCode(), r.mode().name(), r.startAt(), r.startAt().plus(LENGTH),
                        r.note() == null ? "" : r.note().strip(), place, expires, learner.fullName(), learner.learnerKind(), learner.studentName(),
                        learner.grade(), learner.goal()).update();
        notifier.send(r.tutorId(), "TRIAL_REQUESTED", "Yêu cầu học thử mới", "Học thử 60 phút lúc " + Schedule.text(r.startAt())
                + ". Trả lời trước " + Schedule.text(expires) + ".", "TRIAL", id);
        return view(trial(id, false), me);
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<Trial> mine(@AuthenticationPrincipal Jwt jwt) {
        UUID me = Plans.caller(jwt);
        boolean tutor = "TUTOR".equals(jwt.getClaimAsString("role"));
        List<Row> rows = trials.of(me, tutor);
        Map<UUID, TutorClient.Card> cards = tutor || rows.isEmpty() ? Map.of() : tutors.cards(rows.stream().map(Row::tutorId).collect(Collectors.toSet()));
        return rows.stream().map(t -> view(t, me, cards)).toList();
    }

    @GetMapping("/{id}")
    Trial detail(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return view(party(jwt, id, false), Plans.caller(jwt)); }

    /** Phone numbers, for as long as the two have to find each other. */
    @GetMapping("/{id}/contact")
    Contact contact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Row t = party(jwt, id, false);
        Plans.requireStatus("ACCEPTED".equals(t.status()), "Chỉ xem được số điện thoại khi buổi học thử đã được nhận");
        return new Contact(identity.phone(t.learnerId()), identity.phone(t.tutorId()));
    }

    /** Checked again from the start: other requests, lessons and what the tutor offers may have changed since. Only the switch may be off by now. */
    @PostMapping("/{id}/accept")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Trial accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody(required = false) AcceptRequest r) {
        holds.releaseExpired();
        trials.lockLearner(party(jwt, id, false).learnerId());
        Row t = open(jwt, id);
        requireOffered(TutorBlocks.requireCanTakeNew(jdbc, tutors, t.tutorId()), t.subjectCode(), t.levelCode(), t.mode());
        requireMayTry(t.learnerId(), t.tutorId(), id);
        if (t.placeId() != null) places.requireReach(t.tutorId(), place(t.placeId()).place());
        LocalDateTime start = t.startAt().atZoneSameInstant(Schedule.ZONE).toLocalDateTime();
        if (windows(t.tutorId(), t.mode(), start.toLocalDate()).stream().noneMatch(w -> !start.toLocalTime().isBefore(w.startTime())
                && !start.toLocalTime().plus(LENGTH).isAfter(w.endTime()))) {
            throw new ApiException(HttpStatus.CONFLICT, "OUTSIDE_AVAILABILITY", "Giờ này không còn trong lịch rảnh của bạn. Thêm lại giờ đó hoặc từ chối yêu cầu");
        }
        UUID session = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO sessions (id, tutor_id, learner_id, start_at, end_at, block_until, status, mode, place_id, report_required)
                    VALUES (?, ?, ?, ?, ?, ?, 'TRIAL', ?, ?, false)""")
                    .params(session, t.tutorId(), t.learnerId(), t.startAt(), t.endAt(), t.endAt().plus(Schedule.GAP), t.mode(), t.placeId()).update();
        } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT", "Giờ này vừa trùng với một buổi khác của hai bên");
        }
        jdbc.sql("UPDATE trials SET status = 'ACCEPTED', session_id = ?, meet_link = ?, updated_at = app_now() WHERE id = ?")
                .params(session, r == null || "OFFLINE".equals(t.mode()) ? null : r.meetLink(), id).update();
        notifier.send(t.learnerId(), "TRIAL_ACCEPTED", "Gia sư đã nhận buổi học thử", "Hẹn bạn lúc " + Schedule.text(t.startAt()) + ".", "TRIAL", id);
        return view(trial(id, false), t.tutorId());
    }

    @PostMapping("/{id}/decline")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Trial decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Row t = open(jwt, id);
        end(id, "DECLINED", false, r.reason(), t.tutorId());
        notifier.send(t.learnerId(), "TRIAL_DECLINED", "Gia sư không nhận buổi học thử", "Yêu cầu này không tính vào số lần học thử của bạn.", "TRIAL", id);
        return view(trial(id, false), t.tutorId());
    }

    /** Either side until it starts; the time is free at once. Only a learner who lets an accepted trial go has used it up. */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    Trial cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody CancelRequest r) {
        Row t = party(jwt, id, true);
        UUID me = Plans.caller(jwt);
        boolean learner = me.equals(t.learnerId());
        boolean accepted = "ACCEPTED".equals(t.status());
        Plans.requireStatus(accepted || learner && "REQUESTED".equals(t.status()), "Buổi học thử này không còn hủy được");
        if (!r.expectedStatus().equals(t.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "TRIAL_CHANGED", "Gia sư vừa nhận buổi học thử. Hủy lúc này vẫn tính là đã dùng lượt học thử, hãy xem lại trước khi hủy");
        }
        Plans.requireStatus(AppTime.now().isBefore(t.startAt()), "Buổi học thử đã bắt đầu nên không hủy được nữa");
        end(id, "CANCELLED", learner && accepted, r.reason(), me);
        if (t.sessionId() != null) jdbc.sql("DELETE FROM sessions WHERE id = ? AND status = 'TRIAL'").param(t.sessionId()).update();
        notifier.send(learner ? t.tutorId() : t.learnerId(), "TRIAL_CANCELLED", "Buổi học thử đã hủy", "Buổi học thử lúc " + Schedule.text(t.startAt())
                + " không diễn ra nữa." + (learner ? "" : " Lần này không tính vào số lần học thử của bạn."), "TRIAL", id);
        return view(trial(id, false), me);
    }

    @PutMapping("/{id}/meet-link")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Trial meetLink(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody LinkRequest r) {
        Row t = party(jwt, id, true);
        Plans.requireStatus("ACCEPTED".equals(t.status()) && "ONLINE".equals(t.mode()), "Chỉ đổi link cho buổi học thử online đã nhận");
        jdbc.sql("UPDATE trials SET meet_link = ?, updated_at = app_now() WHERE id = ?").params(r.meetLink(), id).update();
        notifier.send(t.learnerId(), "TRIAL_LINK_CHANGED", "Link học thử đã thay đổi", "Buổi học thử lúc " + Schedule.text(t.startAt()) + " có link mới.", "TRIAL", id);
        return view(trial(id, false), t.tutorId());
    }

    /** Between the two only; it can be written again. */
    @PostMapping("/{id}/feedback")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    Trial feedback(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody FeedbackRequest r) {
        Row t = over(jwt, id);
        UUID me = Plans.caller(jwt);
        boolean learner = me.equals(t.learnerId());
        jdbc.sql("UPDATE trials SET " + (learner ? "learner_feedback" : "tutor_feedback") + " = ?, updated_at = app_now() WHERE id = ?").params(r.text().strip(), id).update();
        if ((learner ? t.learnerFeedback() : t.tutorFeedback()) == null) {
            notifier.send(learner ? t.tutorId() : t.learnerId(), "TRIAL_FEEDBACK", "Có phản hồi về buổi học thử", "Mở buổi học thử để đọc. Phản hồi này chỉ hai bên thấy.", "TRIAL", id);
        }
        return view(trial(id, false), me);
    }

    /** Only remembered: to go on, the learner sends an ordinary request with its own price and calendar. */
    @PostMapping("/{id}/choice")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    Trial choose(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ChoiceRequest r) {
        Row t = over(jwt, id);
        jdbc.sql("UPDATE trials SET choice = ?, updated_at = app_now() WHERE id = ?").params(r.choice().name(), id).update();
        return view(trial(id, false), t.learnerId());
    }

    // ----

    private static void requireOffered(TutorClient.TutorProfile tutor, String subject, String level, String mode) {
        if (!tutor.subjects().contains(new TutorClient.SubjectLevel(subject, level))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SUBJECT_NOT_OFFERED", "Gia sư chưa được duyệt dạy môn/cấp học này");
        }
        if (!"FLEX".equals(tutor.teachingMode()) && !tutor.teachingMode().equals(mode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MODE_NOT_OFFERED", "Gia sư không dạy theo hình thức này");
        }
    }

    private void requireMayTry(UUID learner, UUID tutor, UUID except) {
        OffsetDateTime blocked = cases.restrictedUntil(learner);
        if (blocked != null) {
            throw new ApiException(HttpStatus.CONFLICT, "LEARNER_RESTRICTED", "Tài khoản người học đang bị tạm khóa đặt đơn mới đến " + Schedule.text(blocked));
        }
        String barred = trials.barredBy(learner, tutor, except);
        if (barred != null) throw new ApiException(HttpStatus.CONFLICT, barred, BARRED.get(barred));
    }

    private void end(UUID id, String status, boolean counts, String reason, UUID by) {
        jdbc.sql("UPDATE trials SET status = ?, counts = ?, reason = ?, cancelled_by = ?, session_id = NULL, updated_at = app_now() WHERE id = ?")
                .params(status, counts, reason.strip(), by, id).update();
    }

    private Row trial(UUID id, boolean forUpdate) {
        return trials.find(id, forUpdate).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TRIAL_NOT_FOUND", "Không tìm thấy buổi học thử"));
    }

    /** The two of it and nobody else: there is no money or case for staff to look into. */
    private Row party(Jwt jwt, UUID id, boolean forUpdate) {
        Row t = trial(id, forUpdate);
        UUID me = Plans.caller(jwt);
        Plans.require(me.equals(t.learnerId()) || me.equals(t.tutorId()), "NOT_TRIAL_PARTY", "Không phải người tham gia buổi học thử này");
        return t;
    }

    /** Still waiting for the tutor's answer; the deadline counts by the clock, not by when the job runs. */
    private Row open(Jwt jwt, UUID id) {
        Row t = party(jwt, id, true);
        Plans.require(t.tutorId().equals(Plans.caller(jwt)), "NOT_TRIAL_TUTOR", "Chỉ gia sư được trả lời yêu cầu này");
        Plans.requireStatus("REQUESTED".equals(t.status()) && t.expiresAt().isAfter(AppTime.now()), "Yêu cầu học thử đã được trả lời hoặc hết hạn");
        return t;
    }

    private Row over(Jwt jwt, UUID id) {
        Row t = party(jwt, id, true);
        Plans.requireStatus("DONE".equals(t.status()) || "ACCEPTED".equals(t.status()) && !AppTime.now().isBefore(t.endAt()), "Chờ buổi học thử kết thúc");
        return t;
    }

    private List<OffsetDateTime> starts(UUID tutor, UUID learner, TrialMode mode, LocalDate fromDate) {
        LocalDate tomorrow = Schedule.today().plusDays(1);
        LocalDate to = fromDate.plusDays(DAYS);
        Map<Integer, List<int[]>> busy = FreeTime.byWeekday(FreeTime.busy(jdbc, tutor, learner, fromDate.atStartOfDay(Schedule.ZONE).toOffsetDateTime(),
                to.atStartOfDay(Schedule.ZONE).toOffsetDateTime()), tutor);
        List<OffsetDateTime> starts = new ArrayList<>();
        for (LocalDate date = fromDate; date.isBefore(to); date = date.plusDays(1)) {
            if (date.isBefore(tomorrow) || date.isAfter(tomorrow.plusDays(MAX_DAYS_AHEAD))) continue;
            int day = date.getDayOfWeek().getValue();
            for (Window w : windows(tutor, mode.name(), date)) {
                for (FreeTime.Window f : FreeTime.remaining(day, w.startTime(), w.endTime(), busy.getOrDefault(day, List.of()), LENGTH)) {
                    // On the half hour by the clock, so that a gap ending at 10:45 offers 11:00.
                    int last = FreeTime.minutes(f.endTime()) - (int) LENGTH.toMinutes();
                    for (int m = Math.ceilDiv(FreeTime.minutes(f.startTime()), STEP) * STEP; m <= last; m += STEP) {
                        starts.add(date.atTime(m / 60, m % 60).atZone(Schedule.ZONE).toOffsetDateTime());
                    }
                }
            }
        }
        return starts;
    }

    private List<Window> windows(UUID tutor, String mode, LocalDate date) {
        return jdbc.sql("""
                SELECT day_of_week, start_time, end_time FROM availability_slots WHERE tutor_id = :tutor AND day_of_week = :day AND mode IN (:mode, 'FLEX')
                  AND effective_from <= :date AND (effective_to IS NULL OR effective_to >= :date) ORDER BY start_time""")
                .param("tutor", tutor).param("day", date.getDayOfWeek().getValue()).param("mode", mode).param("date", date).query(Window.class).list();
    }

    private PlaceRow place(UUID id) {
        return jdbc.sql("SELECT line, detail, ward, province, lat, lng, straight_km FROM study_places WHERE id = ?").param(id).query(PlaceRow.class).single();
    }

    private Trial view(Row t, UUID me) {
        return view(t, me, me.equals(t.tutorId()) ? Map.of() : tutors.cards(Set.of(t.tutorId())));
    }

    /** The door and the link only while the two have to meet; the learner always reads what they wrote themself. */
    private Trial view(Row t, UUID me, Map<UUID, TutorClient.Card> cards) {
        boolean tutor = me.equals(t.tutorId());
        boolean meeting = "ACCEPTED".equals(t.status());
        PlaceRow p = t.placeId() == null ? null : place(t.placeId());
        TutorClient.Card card = cards.get(t.tutorId());
        return new Trial(t.id(), t.learnerId(), t.tutorId(), tutor ? t.learnerName() : card == null ? null : card.fullName(), card == null ? null : card.avatarUrl(),
                tutor ? new Student(t.learnerKind(), t.studentName(), t.grade(), t.goal()) : null, t.subjectCode(), t.levelCode(), t.mode(), t.startAt(), t.endAt(),
                t.note(), t.status(), t.expiresAt(), p == null ? null : p.ward(), p == null ? null : p.province(), p == null ? null : p.straightKm(),
                p == null || tutor && !meeting ? null : p.place(), meeting ? t.meetLink() : null, t.reason(), t.cancelledBy(),
                t.learnerFeedback(), t.tutorFeedback(), t.choice(), t.createdAt());
    }
}
