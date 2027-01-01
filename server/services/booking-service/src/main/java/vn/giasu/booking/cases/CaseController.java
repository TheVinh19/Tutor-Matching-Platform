package vn.giasu.booking.cases;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.giasu.booking.IdentityClient;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.deadlines.Deadlines.Purpose;
import vn.giasu.booking.deadlines.Deadlines;
import vn.giasu.booking.makeup.Incidents;
import vn.giasu.booking.money.MoneyOutcomes;
import vn.giasu.booking.plans.Plans;
import vn.giasu.booking.plans.StudyPlaces;
import vn.giasu.booking.reports.Reports;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/**
 * P07/P12/P14 cases. Both parties see the case and add evidence links; only the admin decides. Without tutor evidence after 72h the
 * suggested outcome follows the learner (scope of the complaint only); with evidence the admin compares both sides. Appeals reopen
 * the case with no limit on count or total duration.
 */
@RestController
class CaseController {
    /** TUTOR_SHORT: taught, but minutes were missing by the tutor's fault and never made up; only they are refunded (P08). */
    enum Outcome { TUTOR_FAULT, LEARNER_WRONG, NO_FAULT, TUTOR_SHORT }
    enum StrikeKind { SELF_CANCEL, NO_SHOW }

    record Case(UUID id, UUID sessionId, UUID planId, UUID learnerId, UUID tutorId, String kind, String status, String reason,
                OffsetDateTime evidenceDeadline, String outcome, String decisionReason, UUID decidedBy, OffsetDateTime decidedAt,
                OffsetDateTime createdAt, OffsetDateTime updatedAt,
                String proposedOutcome, String proposalReason, UUID proposedBy, OffsetDateTime proposedAt,
                UUID openedBy, String beforeStatus, UUID incidentId,
                /* P11, only when the tutor was reported missing: the end of the first 24 hours, and how often staff tried to reach the tutor in them */
                OffsetDateTime contactUntil, Integer tutorContacts,
                /* P07: 14 days after the period ended the admin looks at what is still open; nothing closes by itself */
                LocalDate reviewOn) {}
    /** Either a link (url) or a file; purgedAt: the file is no longer kept. */
    record Evidence(long id, UUID submittedBy, String party, String url, String note, OffsetDateTime createdAt,
                    UUID fileId, String fileName, String mime, Integer size, OffsetDateTime purgedAt) {}
    record Event(String action, UUID actorId, String note, OffsetDateTime createdAt) {}
    record Contact(long id, UUID actorId, String party, String channel, boolean reached, String note, OffsetDateTime createdAt) {}
    /** tutorNotice: what became of the notice the 72 hours count from, null for a case from before it was followed. places: where the period is or was studied, oldest first; the address itself for an admin only. */
    record Detail(Case caseInfo, Plans.Session session, List<Evidence> evidence, List<Event> events, String suggestedOutcome,
                  List<Contact> contacts, List<StudyPlaces.PlaceView> places, String tutorNotice) {}
    /** What the learner and the tutor get: nothing the staff wrote for the admin (contacts, proposal). */
    record PartyCase(UUID id, UUID sessionId, UUID planId, UUID learnerId, UUID tutorId, String kind, String status, String reason,
                     OffsetDateTime evidenceDeadline, String outcome, String decisionReason, OffsetDateTime decidedAt,
                     OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        static PartyCase of(Case c) {
            return new PartyCase(c.id(), c.sessionId(), c.planId(), c.learnerId(), c.tutorId(), c.kind(), c.status(), c.reason(),
                    c.evidenceDeadline(), c.outcome(), c.decisionReason(), c.decidedAt(), c.createdAt(), c.updatedAt());
        }
    }
    /** The rest is between staff: a proposal, and what a mail server said about someone's address. */
    private static final Set<String> FOR_PARTIES = Set.of("OPENED", "DECIDED", "APPEALED", "TICKET");
    record PartyDetail(PartyCase caseInfo, Plans.Session session, List<Evidence> evidence, List<Event> events, String suggestedOutcome) {
        static PartyDetail of(Detail d) {
            return new PartyDetail(PartyCase.of(d.caseInfo()), d.session(), d.evidence(),
                    d.events().stream().filter(e -> FOR_PARTIES.contains(e.action())).toList(), d.suggestedOutcome());
        }
    }
    enum Party { LEARNER, TUTOR }
    enum Channel { PHONE, MESSAGE, EMAIL, OTHER }
    record ContactRequest(@NotNull Party party, @NotNull Channel channel, @NotNull Boolean reached, @NotBlank @Size(max = 2000) String note) {}
    record PhoneView(String party, String phone) {}
    record EvidenceRequest(@NotNull @Size(min = 1, max = 5) List<@NotBlank @Size(max = 500) @Pattern(regexp = "https://\\S+", message = "phải là link https") String> urls,
                           @Size(max = 1000) String note) {}
    /** noticeReviewed: the admin saw that the tutor may not know of the case and decides against them all the same. missingMinutes: with TUTOR_SHORT, as the admin found them. */
    record DecideRequest(@NotNull Outcome outcome, @NotBlank @Size(max = 2000) String reason, Boolean noticeReviewed,
                         @Min(1) @Max(119) Integer missingMinutes) {}
    record ProposalRequest(@NotNull Outcome outcome, @NotBlank @Size(max = 2000) String reason) {}
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}
    record StrikeRequest(@NotNull StrikeKind kind, @NotBlank @Size(max = 1000) String reason, UUID sessionId) {}
    record Strike(long id, String kind, UUID caseId, UUID sessionId, String reason, OffsetDateTime restrictedUntil, OffsetDateTime revokedAt,
                  OffsetDateTime createdAt) {}
    record Restriction(long activeStrikes, OffsetDateTime restrictedUntil, List<Strike> strikes) {}

    private static final String SELECT = """
            SELECT id, session_id, plan_id, learner_id, tutor_id, kind, status, reason, evidence_deadline, outcome, decision_reason,
                   decided_by, decided_at, created_at, updated_at, proposed_outcome, proposal_reason, proposed_by, proposed_at,
                   opened_by, before_status, incident_id,
                   CASE WHEN kind = 'TUTOR_ABSENT' THEN %1$s + interval '24 hours' END AS contact_until,
                   CASE WHEN kind = 'TUTOR_ABSENT' THEN (SELECT count(*)::int FROM case_contacts k WHERE k.case_id = cases.id AND k.party = 'TUTOR'
                       AND k.created_at BETWEEN %1$s AND %1$s + interval '24 hours') END AS tutor_contacts,
                   CASE WHEN status <> 'DECIDED' THEN (SELECT p.end_date + 14 FROM plans p WHERE p.id = cases.plan_id) END AS review_on
            FROM cases""".formatted("(SELECT max(e.created_at) FROM case_events e WHERE e.case_id = cases.id AND e.action = 'OPENED')");
    /** Statuses a complaint or an earlier decision put on the session; before_status is what it was. */
    private static final Set<String> SET_BY_CASE = Set.of("DISPUTED", "TUTOR_ABSENT_REPORTED", "FAILED_TUTOR", "CANCELLED", "PARTIAL_REFUND");

    private static final Set<Outcome> AGAINST_TUTOR = Set.of(Outcome.TUTOR_FAULT, Outcome.TUTOR_SHORT);

    private final JdbcClient jdbc;
    private final Plans plans;
    private final Cases cases;
    private final Notifier notifier;
    private final IdentityClient identity;
    private final Incidents incidents;
    private final MoneyOutcomes money;
    private final StudyPlaces places;
    private final Deadlines deadlines;
    private final Reports reports;
    private final CaseFiles files;

    CaseController(JdbcClient jdbc, Plans plans, Cases cases, Notifier notifier, IdentityClient identity, Incidents incidents, MoneyOutcomes money,
                   StudyPlaces places, Deadlines deadlines, Reports reports, CaseFiles files) {
        this.files = files;
        this.reports = reports;
        this.deadlines = deadlines;
        this.places = places;
        this.incidents = incidents;
        this.money = money;
        this.jdbc = jdbc;
        this.plans = plans;
        this.cases = cases;
        this.notifier = notifier;
        this.identity = identity;
    }

    /** P18: customer care staff read every case to take it in; they never decide it. */
    static boolean isSupport(Jwt jwt) { return "SUPPORT".equals(jwt.getClaimAsString("role")); }

    /** Staff and admin see the whole case; anyone else gets the party view, so a new role never sees staff notes by accident. */
    private static Record viewFor(Jwt jwt, Detail d) {
        return isSupport(jwt) || "ADMIN".equals(jwt.getClaimAsString("role")) ? d : PartyDetail.of(d);
    }

    private static void requireCaseReader(Jwt jwt, Case c) {
        if (!isSupport(jwt)) Plans.requireParticipantOrAdmin(jwt, c.learnerId(), c.tutorId());
    }

    @GetMapping("/api/v1/bookings/cases/me")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    List<PartyCase> mine(@AuthenticationPrincipal Jwt jwt) {
        String column = "TUTOR".equals(jwt.getClaimAsString("role")) ? "tutor_id" : "learner_id";
        return jdbc.sql(SELECT + " WHERE " + column + " = ? ORDER BY created_at DESC").param(Plans.caller(jwt)).query(Case.class).list()
                .stream().map(PartyCase::of).toList();
    }

    @GetMapping("/api/v1/bookings/cases/{id}")
    Record detail(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        Case c = get(id, false);
        requireCaseReader(jwt, c);
        return viewFor(jwt, detailOf(c, jwt));
    }

    /** The latest case of a session, for the session card. */
    @GetMapping("/api/v1/bookings/sessions/{sessionId}/case")
    Record ofSession(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        Case c = jdbc.sql(SELECT + " WHERE session_id = ? ORDER BY created_at DESC LIMIT 1").param(sessionId).query(Case.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Buổi này chưa có vụ việc"));
        requireCaseReader(jwt, c);
        return viewFor(jwt, detailOf(c, jwt));
    }

    @PostMapping("/api/v1/bookings/cases/{id}/evidence")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    PartyDetail addEvidence(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody EvidenceRequest r) {
        UUID me = Plans.caller(jwt);
        String party = submitter(get(id, true), me);
        String note = r.note() == null || r.note().isBlank() ? null : r.note().strip();
        for (String url : r.urls()) {
            jdbc.sql("INSERT INTO case_evidence (case_id, submitted_by, party, url, note) VALUES (?, ?, ?, ?, ?)").params(id, me, party, url.strip(), note).update();
        }
        return submitted(id, jwt);
    }

    /** One file at a time; files with the same batchId are one submission. The same clientId again is the same file. */
    @PostMapping("/api/v1/bookings/cases/{id}/files")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    PartyDetail addFile(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam UUID batchId, @RequestParam UUID clientId,
                        @RequestParam(required = false) String note, @RequestParam MultipartFile file) {
        if (note != null && note.length() > 1000) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Ghi chú tối đa 1000 ký tự");
        UUID me = Plans.caller(jwt);
        String party = submitter(get(id, true), me);
        files.store(id, me, party, batchId, clientId, note == null || note.isBlank() ? null : note.strip(), PrivateFile.of(file));
        return submitted(id, jwt);
    }

    /** LEARNER or TUTOR, once it is sure that this person may add evidence now. */
    private static String submitter(Case c, UUID me) {
        boolean tutor = me.equals(c.tutorId());
        Plans.require(tutor || me.equals(c.learnerId()), "NOT_CASE_PARTY", "Không phải bên trong vụ việc");
        Plans.requireStatus(!"DECIDED".equals(c.status()), "Vụ việc đã có kết luận; hãy kháng nghị để bổ sung căn cứ");
        if (tutor && "OPEN".equals(c.status()) && c.evidenceDeadline() != null && AppTime.now().isAfter(c.evidenceDeadline())) {
            throw new ApiException(HttpStatus.CONFLICT, "EVIDENCE_WINDOW_CLOSED", "Đã quá hạn 72 giờ nộp bằng chứng");
        }
        return tutor ? "TUTOR" : "LEARNER";
    }

    private PartyDetail submitted(UUID id, Jwt jwt) {
        jdbc.sql("UPDATE cases SET updated_at = app_now() WHERE id = ?").param(id).update();
        return PartyDetail.of(detailOf(get(id, false), jwt));
    }

    @PostMapping("/api/v1/bookings/cases/{id}/appeal")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    PartyDetail appeal(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        Case c = lockWithSession(id);
        UUID me = Plans.caller(jwt);
        Plans.require(me.equals(c.tutorId()) || me.equals(c.learnerId()), "NOT_CASE_PARTY", "Không phải bên trong vụ việc");
        Plans.requireStatus("DECIDED".equals(c.status()), "Chỉ kháng nghị vụ việc đã có kết luận");
        Plans.requireStatus(!plans.underReview(c.sessionId()), "Buổi này đang có vụ việc khác chờ kết luận");
        cases.appeal(id, c.sessionId(), me, r.reason().strip());
        notifier.send(me.equals(c.tutorId()) ? c.learnerId() : c.tutorId(), "CASE_APPEALED", "Vụ việc bị kháng nghị", r.reason().strip(), "CASE", id);
        return PartyDetail.of(detailOf(get(id, false), jwt));
    }

    @GetMapping("/api/v1/bookings/admin/cases")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
    List<Case> adminList(@RequestParam(required = false) String status) {
        return jdbc.sql(SELECT + " WHERE cast(:status AS varchar) IS NULL OR status = :status ORDER BY updated_at DESC LIMIT 100")
                .param("status", status).query(Case.class).list();
    }

    /** P18/P11: staff log each call or message to a party (a silent tutor needs at least 2 attempts within 24h). */
    @PostMapping("/api/v1/bookings/support/cases/{id}/contacts")
    @PreAuthorize("hasRole('SUPPORT')")
    @Transactional
    Detail logContact(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ContactRequest r) {
        get(id, true);
        jdbc.sql("INSERT INTO case_contacts (case_id, actor_id, party, channel, reached, note) VALUES (?, ?, ?, ?, ?, ?)")
                .params(id, Plans.caller(jwt), r.party().name(), r.channel().name(), r.reached(), r.note().strip()).update();
        jdbc.sql("UPDATE cases SET updated_at = app_now() WHERE id = ?").param(id).update();
        return detailOf(get(id, false), jwt);
    }

    /** Option B: staff propose; the admin's decision (below) stays the only thing that changes the session. */
    @PostMapping("/api/v1/bookings/support/cases/{id}/proposal")
    @PreAuthorize("hasRole('SUPPORT')")
    @Transactional
    Detail propose(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ProposalRequest r) {
        Case c = get(id, true);
        Plans.requireStatus(!"DECIDED".equals(c.status()), "Vụ việc đã có kết luận");
        UUID me = Plans.caller(jwt);
        String reason = r.reason().strip();
        jdbc.sql("""
                UPDATE cases SET proposed_outcome = ?, proposal_reason = ?, proposed_by = ?, proposed_at = app_now(), updated_at = app_now()
                WHERE id = ?""").params(r.outcome().name(), reason, me, id).update();
        jdbc.sql("INSERT INTO case_events (case_id, action, actor_id, note) VALUES (?, 'PROPOSED', ?, ?)")
                .params(id, me, r.outcome().name() + ": " + reason).update();
        return detailOf(get(id, false), jwt);
    }

    /** Phone of one party of an undecided case, for staff to call; every read is logged (P18). */
    @GetMapping("/api/v1/bookings/support/cases/{id}/phone")
    @PreAuthorize("hasRole('SUPPORT')")
    @Transactional
    PhoneView phone(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam Party party) {
        Case c = get(id, false);
        Plans.requireStatus(!"DECIDED".equals(c.status()), "Chỉ xem liên hệ khi vụ việc đang xử lý");
        UUID account = party == Party.TUTOR ? c.tutorId() : c.learnerId();
        jdbc.sql("INSERT INTO contact_views (actor_id, account_id, case_id) VALUES (?, ?, ?)").params(Plans.caller(jwt), account, id).update();
        return new PhoneView(party.name(), identity.phone(account));
    }

    /** The session follows the outcome; a re-decision after appeal reverses the previous one (strike revoked, session and money updated). */
    @PostMapping("/api/v1/bookings/admin/cases/{id}/decide")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Detail decide(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody DecideRequest r) {
        Case c = lockWithSession(id);
        Plans.requireStatus(!"DECIDED".equals(c.status()), "Vụ việc đã có kết luận");
        UUID admin = Plans.caller(jwt);
        String reason = r.reason().strip();
        OffsetDateTime now = AppTime.now();
        // P14: silence counts against the tutor only when the notice reached them.
        if (AGAINST_TUTOR.contains(r.outcome()) && noTutorEvidence(id) && !deadlines.tutorTold(id, c.evidenceDeadline())) {
            if (!Boolean.TRUE.equals(r.noticeReviewed())) {
                throw new ApiException(HttpStatus.CONFLICT, "NOTICE_NOT_DELIVERED",
                        "Gia sư chưa nhận được thông báo về vụ việc và chưa nộp bằng chứng. Hãy xem lỗi gửi trước khi kết luận");
            }
            jdbc.sql("INSERT INTO case_events (case_id, action, actor_id, note) VALUES (?, 'NOTICE_REVIEWED', ?, ?)")
                    .params(id, admin, "Đã xem: gia sư chưa nhận được thông báo và chưa nộp bằng chứng").update();
        }
        Plans.Session s = plans.session(c.sessionId(), false);
        boolean refunded = money.refunded(s.id());
        if (r.outcome() == Outcome.TUTOR_SHORT) requireShort(c, s, r.missingMinutes());
        cases.revokeStrikesOf(id);
        jdbc.sql("""
                UPDATE cases SET status = 'DECIDED', outcome = ?, decision_reason = ?, decided_by = ?, decided_at = app_now(), updated_at = app_now()
                WHERE id = ?""").params(r.outcome().name(), reason, admin, id).update();
        jdbc.sql("INSERT INTO case_events (case_id, action, actor_id, note) VALUES (?, 'DECIDED', ?, ?)")
                .params(id, admin, r.outcome().name() + ": " + (r.outcome() == Outcome.TUTOR_SHORT ? "thiếu " + r.missingMinutes() + " phút. " : "") + reason).update();
        switch (r.outcome()) {
            case TUTOR_FAULT -> {
                jdbc.sql("UPDATE sessions SET status = 'FAILED_TUTOR', updated_at = app_now() WHERE id = ?").param(s.id()).update();
                reports.refunded(s.id());
                incidents.settledByCase(s.id(), true, c.incidentId(), now);
            }
            case TUTOR_SHORT -> {
                jdbc.sql("UPDATE sessions SET status = 'PARTIAL_REFUND', refund_minutes = ?, updated_at = app_now() WHERE id = ?")
                        .params(r.missingMinutes(), s.id()).update();
                reports.refunded(s.id());
                incidents.keepPenalties(s.id(), now);
            }
            case NO_FAULT -> {
                jdbc.sql("UPDATE sessions SET status = 'CANCELLED', cancelled_by = NULL, updated_at = app_now() WHERE id = ?").param(s.id()).update();
                incidents.settledByCase(s.id(), false, c.incidentId(), now);
            }
            case LEARNER_WRONG -> {
                learnerWrong(c, s, refunded, reason, now);
                // Only a complaint the learner made can be a false one (P14). That minutes were missing is what the tutor reported.
                if (c.learnerId().equals(c.openedBy()) && !Set.of("MAKEUP", "SHORT").contains(c.kind())) {
                    cases.strike(c.learnerId(), "FALSE_COMPLAINT", id, s.id(), "Khiếu nại sai đã xác minh: " + reason, admin);
                }
            }
        }
        // Those of an earlier decision, now overturned; the case keeps the history.
        jdbc.sql("UPDATE sessions SET refund_minutes = NULL WHERE id = ? AND status <> 'PARTIAL_REFUND' AND refund_minutes IS NOT NULL").param(s.id()).update();
        money.session(s.id(), now);
        plans.closeIfDone(c.planId());
        cases.changed(id, "CaseDecided");
        for (UUID party : List.of(c.learnerId(), c.tutorId())) {
            notifier.send(party, "CASE_DECIDED", "Vụ việc đã có kết luận", reason, "CASE", id);
        }
        return detailOf(get(id, false), jwt);
    }

    /** Only a taught session can be short, and minutes the learner confirmed as made up are not refunded as well. */
    private void requireShort(Case c, Plans.Session s, Integer minutes) {
        if (minutes == null) throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_MINUTES_REQUIRED", "Hãy nhập số phút thiếu đã xác minh");
        String state = SET_BY_CASE.contains(s.status()) ? c.beforeStatus() : s.status();
        Plans.requireStatus(Set.of("COMPLETED_PENDING_CONFIRM", "CONFIRMED").contains(state), "Chỉ hoàn theo phút thiếu cho buổi đã dạy");
        if (minutes > reports.refundable(s.id())) {
            throw new ApiException(HttpStatus.CONFLICT, "MINUTES_MADE_UP", "Học viên đã xác nhận được bù một phần, chỉ hoàn được tối đa "
                    + reports.refundable(s.id()) + " phút");
        }
    }

    /** The complaint changes nothing: the session goes on from where it was, by what the complaint was about. */
    private void learnerWrong(Case c, Plans.Session s, boolean refunded, String reason, OffsetDateTime now) {
        String state = SET_BY_CASE.contains(s.status()) ? c.beforeStatus() : s.status();
        incidents.keepPenalties(s.id(), now);
        // The lesson was not taught because of the address the learner gave; there is nothing to go back to.
        if ("PLACE".equals(c.kind())) {
            incidents.forfeit(s, "vụ việc kết luận: " + reason + ".", now);
            return;
        }
        if ("COMPLETED_PENDING_CONFIRM".equals(state) || "TUTOR_ABSENT".equals(c.kind()) && "SCHEDULED".equals(state)) {
            jdbc.sql("UPDATE sessions SET status = 'CONFIRMED', confirmed_at = coalesce(confirmed_at, app_now()), updated_at = app_now() WHERE id = ?")
                    .param(s.id()).update();
        } else if ("MAKEUP".equals(c.kind()) && "MAKEUP_PENDING".equals(state)
                || refunded && Set.of("SCHEDULED", "LEARNER_ABSENT_PENDING", "LOCKED", "MAKEUP_PENDING", "CANCEL_REPORTED").contains(state)) {
            // After a refund there is no money left for a makeup; the tutor's share is settled by hand (TASK 6.6).
            incidents.forfeit(s, "vụ việc kết luận: " + reason + ".", now);
        } else if ("LEARNER_ABSENT_PENDING".equals(state)) {
            incidents.absenceStands(s, now);
        } else {
            jdbc.sql("UPDATE sessions SET status = ?, updated_at = app_now() WHERE id = ?").params(state, s.id()).update();
            incidents.resume(plans.session(s.id(), false), now);
        }
    }

    @PostMapping("/api/v1/bookings/admin/learners/{learnerId}/strikes")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Restriction addStrike(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID learnerId, @Valid @RequestBody StrikeRequest r) {
        cases.strike(learnerId, r.kind().name(), null, r.sessionId(), r.reason().strip(), Plans.caller(jwt));
        return restriction(learnerId);
    }

    @GetMapping("/api/v1/bookings/admin/learners/{learnerId}/strikes")
    @PreAuthorize("hasRole('ADMIN')")
    Restriction strikes(@PathVariable UUID learnerId) {
        return restriction(learnerId);
    }

    @GetMapping("/api/v1/bookings/me/restriction")
    @PreAuthorize("hasRole('LEARNER')")
    Restriction myRestriction(@AuthenticationPrincipal Jwt jwt) {
        return restriction(Plans.caller(jwt));
    }

    private Restriction restriction(UUID learnerId) {
        List<Strike> strikes = jdbc.sql("""
                SELECT id, kind, case_id, session_id, reason, restricted_until, revoked_at, created_at FROM learner_strikes
                WHERE learner_id = ? ORDER BY created_at DESC""").param(learnerId).query(Strike.class).list();
        OffsetDateTime since = AppTime.now().minus(Cases.STRIKE_WINDOW);
        long active = strikes.stream().filter(s -> s.revokedAt() == null && s.createdAt().isAfter(since)).count();
        return new Restriction(active, cases.restrictedUntil(learnerId), strikes);
    }

    private Detail detailOf(Case c, Jwt jwt) {
        List<Evidence> evidence = jdbc.sql("""
                SELECT e.id, e.submitted_by, e.party, e.url, e.note, e.created_at, f.id AS file_id, f.name AS file_name, f.mime, f.size, f.purged_at
                FROM case_evidence e LEFT JOIN case_files f ON f.evidence_id = e.id WHERE e.case_id = ? ORDER BY e.id""")
                .param(c.id()).query(Evidence.class).list();
        List<Event> events = jdbc.sql("SELECT action, actor_id, note, created_at FROM case_events WHERE case_id = ? ORDER BY id")
                .param(c.id()).query(Event.class).list();
        boolean noTutorEvidence = evidence.stream().noneMatch(e -> "TUTOR".equals(e.party()));
        String suggested = !"DECIDED".equals(c.status()) && Set.of("DISPUTE", "TUTOR_ABSENT", "SHORT").contains(c.kind()) && noTutorEvidence
                && c.evidenceDeadline() != null && AppTime.now().isAfter(c.evidenceDeadline())
                ? ("SHORT".equals(c.kind()) ? Outcome.TUTOR_SHORT : Outcome.TUTOR_FAULT).name() : null;
        List<Contact> contacts = jdbc.sql("SELECT id, actor_id, party, channel, reached, note, created_at FROM case_contacts WHERE case_id = ? ORDER BY id")
                .param(c.id()).query(Contact.class).list();
        return new Detail(c, plans.session(c.sessionId(), false), evidence, events, suggested, contacts, places.of(plans.get(c.planId()), jwt),
                deadlines.status(Purpose.EVIDENCE, c.id()).orElse(null));
    }

    private boolean noTutorEvidence(UUID id) {
        return jdbc.sql("SELECT count(*) FROM case_evidence WHERE case_id = ? AND party = 'TUTOR'").param(id).query(Long.class).single() == 0;
    }

    /** Session first, then the case: the order every other path locks them in. */
    private Case lockWithSession(UUID id) {
        plans.session(get(id, false).sessionId(), true);
        return get(id, true);
    }

    private Case get(UUID id, boolean forUpdate) {
        return jdbc.sql(SELECT + " WHERE id = ?" + (forUpdate ? " FOR UPDATE" : "")).param(id).query(Case.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "Không tìm thấy vụ việc"));
    }
}
