package vn.giasu.booking.reports;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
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
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.cases.Cases;
import vn.giasu.booking.deadlines.Checks;
import vn.giasu.booking.deadlines.Checks.Reason;
import vn.giasu.booking.deadlines.Deadlines;
import vn.giasu.booking.deadlines.Deadlines.Purpose;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.booking.reports.Reports.Draft;
import vn.giasu.booking.reports.Reports.Promise;
import vn.giasu.booking.reports.Reports.Report;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** The report of a taught session, its versions, and what the two agreed about missing minutes (P04, P08). */
@RestController
@RequestMapping("/api/v1/bookings")
class ReportController {
    private static final List<String> TAUGHT = List.of("COMPLETED_PENDING_CONFIRM", "CONFIRMED");

    /** reports: newest first. missing: minutes short of 120 that nobody made up. mayAsk: the learner can ask an admin to look at them. */
    record View(List<Report> reports, List<Promise> promises, int missing, boolean mayAsk) {}
    record PromiseRequest(@NotNull UUID toSession, @NotNull @Min(1) @Max(119) Integer minutes, @Size(max = 500) String note) {}
    record AnswerRequest(@NotNull Boolean accept, @Size(max = 500) String note) {}
    record DoneRequest(@NotNull @Min(1) @Max(119) Integer minutes) {}
    record AskRequest(@NotBlank @Size(max = 1000) String reason) {}

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Reports reports;
    private final Deadlines deadlines;
    private final Checks checks;
    private final Incidents incidents;
    private final Cases cases;
    private final Notifier notifier;

    ReportController(JdbcClient jdbc, Plans plans, Reports reports, Deadlines deadlines, Checks checks, Incidents incidents, Cases cases, Notifier notifier) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.reports = reports;
        this.deadlines = deadlines;
        this.checks = checks;
        this.incidents = incidents;
        this.cases = cases;
        this.notifier = notifier;
    }

    /** The two people of the session, and staff who judge it. */
    @GetMapping("/sessions/{id}/report")
    View report(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Session s = plans.session(id, false);
        if (!"SUPPORT".equals(jwt.getClaimAsString("role"))) Plans.requireParticipantOrAdmin(jwt, s.learnerId(), s.tutorId());
        return view(s);
    }

    /** First version or a correction, until the session is accepted. New times ask the learner again and the 24 hours start over (C2). */
    @PutMapping("/sessions/{id}/report")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    View write(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Draft r) {
        Session s = tutorSession(jwt, id);
        Plans.requireStatus("COMPLETED_PENDING_CONFIRM".equals(s.status()), "Chỉ nộp hoặc sửa báo cáo khi buổi đang chờ xác nhận");
        incidents.requireNoCase(id);
        List<Report> before = reports.of(id);
        Report now = reports.write(s, r, s.tutorId());
        checks.settle(s, Reason.NO_REPORT, AppTime.now());
        if (before.isEmpty() || !now.sameTimes(before.getFirst())) deadlines.confirm(s);
        return view(plans.session(id, false));
    }

    /** The tutor offers to teach the missing minutes on top of a later session. */
    @PostMapping("/sessions/{id}/promises")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    View propose(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody PromiseRequest r) {
        Session s = tutorSession(jwt, id);
        Plans.requireStatus(TAUGHT.contains(s.status()) || "DISPUTED".equals(s.status()), "Chỉ hẹn bù cho buổi đã dạy");
        Session to = plans.session(r.toSession(), false);
        reports.propose(s, to, r.minutes(), r.note() == null ? "" : r.note().strip());
        if ("COMPLETED_PENDING_CONFIRM".equals(s.status()) && !plans.underReview(id)) deadlines.confirm(s);
        notifier.send(s.learnerId(), "MINUTES_PROMISED", "Gia sư hẹn bù " + r.minutes() + " phút",
                "Buổi " + Schedule.text(s.startAt()) + " còn thiếu giờ. Gia sư hẹn dạy bù vào buổi " + Schedule.text(to.startAt()) + ".", "SESSION", id);
        return view(plans.session(id, false));
    }

    @PostMapping("/promises/{id}/answer")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    View answer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AnswerRequest r) {
        Promise p = reports.promise(id);
        Session s = learnerSession(jwt, p.fromSession());
        reports.answer(p, r.accept(), r.note() == null || r.note().isBlank() ? null : r.note().strip());
        notifier.send(s.tutorId(), "MINUTES_ANSWERED", r.accept() ? "Học viên đồng ý lịch bù giờ" : "Học viên không đồng ý lịch bù giờ",
                "Bù " + p.minutes() + " phút của buổi " + Schedule.text(p.fromStart()) + " vào buổi " + Schedule.text(p.toStart()) + ".", "SESSION", p.fromSession());
        return view(s);
    }

    /** Silence never counts as made up: only the learner says so. */
    @PostMapping("/promises/{id}/done")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    View done(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DoneRequest r) {
        Promise p = reports.promise(id);
        Stream.of(p.fromSession(), p.toSession()).sorted().forEach(s -> plans.session(s, true)); // one order, or two promises crossing would deadlock
        Session s = learnerSession(jwt, p.fromSession());
        Plans.requireStatus(TAUGHT.contains(plans.session(p.toSession(), false).status()), "Buổi học bù giờ chưa dạy xong");
        reports.done(p, r.minutes());
        notifier.send(s.tutorId(), "MINUTES_DONE", "Học viên xác nhận đã được bù " + r.minutes() + " phút",
                "Phần thiếu của buổi " + Schedule.text(p.fromStart()) + " đã dạy trong buổi " + Schedule.text(p.toStart()) + ".", "SESSION", p.fromSession());
        return view(s);
    }

    /** P08: a short session is nobody's fault until the learner asks for the rest. Then an admin compares the promise with what was taught. */
    @PostMapping("/sessions/{id}/length-check")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    View ask(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AskRequest r) {
        Session s = learnerSession(jwt, id);
        incidents.requireNoCase(id);
        if (!mayAsk(s, reports.missing(id))) {
            throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_CHECK", "Buổi này không còn thiếu giờ hoặc đã được kết luận");
        }
        if ("COMPLETED_PENDING_CONFIRM".equals(s.status())) {
            deadlines.close(Purpose.CONFIRM, id);
            jdbc.sql("UPDATE sessions SET status = 'DISPUTED', dispute_reason = ?, updated_at = app_now() WHERE id = ?").params(r.reason().strip(), id).update();
        }
        cases.open(s, "SHORT", r.reason().strip(), s.learnerId());
        plans.closeIfDone(s.planId());
        return view(plans.session(id, false));
    }

    private View view(Session s) {
        int missing = reports.missing(s.id());
        return new View(reports.of(s.id()), reports.promises(s.id()), missing, mayAsk(s, missing) && !plans.underReview(s.id()));
    }

    /** Once: after a decision there is the appeal. */
    private boolean mayAsk(Session s, int missing) {
        return missing > 0 && TAUGHT.contains(s.status())
                && jdbc.sql("SELECT count(*) FROM cases WHERE session_id = ? AND kind IN ('SHORT', 'DISPUTE') AND status = 'DECIDED'").param(s.id()).query(Long.class).single() == 0;
    }

    private Session tutorSession(Jwt jwt, UUID id) {
        Session s = plans.session(id, true);
        Plans.require(s.tutorId().equals(Plans.caller(jwt)), "NOT_SESSION_TUTOR", "Không phải gia sư của buổi này");
        return s;
    }

    private Session learnerSession(Jwt jwt, UUID id) {
        Session s = plans.session(id, true);
        Plans.require(s.learnerId().equals(Plans.caller(jwt)), "NOT_PLAN_OWNER", "Chỉ tài khoản đứng tên đơn được làm việc này");
        return s;
    }
}
