package vn.giasu.tutor.profiles;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.profiles.ProfileStore.Evidence;
import vn.giasu.tutor.profiles.ProfileStore.Profile;
import vn.giasu.tutor.profiles.ProfileStore.Status;
import vn.giasu.tutor.profiles.ProfileStore.SubjectLevel;

/**
 * Parts of a tutor profile reviewed one by one: subjects (P09), teaching videos (P12, YouTube links, at most 3, ≥1 approved to be
 * public) and evidence links (degree, ≥1 year experience). Evidence names the subjects it proves, a video its subject and level.
 */
@RestController
class ProfileExtrasController {
    enum EvidenceKind { DEGREE, EXPERIENCE }

    record VideoRequest(@NotBlank @Size(max = 300)
                        @Pattern(regexp = "https://(www\\.|m\\.)?(youtube\\.com/watch\\?v=|youtu\\.be/)[\\w-]{11}\\S*", message = "phải là link YouTube")
                        String url,
                        @NotBlank @Size(max = 150) String title, @NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode) {}
    record SubjectRequest(@NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode) {}
    /** One decision per subject. levelCodes: the waiting levels the admin saw, so one added meanwhile is not decided unseen. */
    record SubjectDecision(@NotNull UUID accountId, @NotBlank String subjectCode, @NotEmpty List<@NotBlank String> levelCodes, @Size(max = 1000) String reason) {}
    /** title is what learners see once approved ("Cử nhân Sư phạm Toán"); url and note are for the admin only. */
    record EvidenceRequest(@NotNull EvidenceKind kind, @NotBlank @Size(max = 150) String title,
                           @NotEmpty @Size(max = 30) List<@NotBlank String> subjectCodes, @NotBlank @Size(max = 500) @Pattern(regexp = "https://\\S+", message = "phải là link https") String url,
                           @Size(max = 1000) String note) {}
    record DecidedEvidence(UUID accountId, String title) {}
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}

    record Video(UUID id, UUID accountId, String url, String title, String subjectCode, String levelCode, String status, String rejectReason, OffsetDateTime reviewedAt, OffsetDateTime createdAt) {}
    record SubjectItem(UUID accountId, String subjectCode, String levelCode, String status, String rejectReason) {}
    /** pendingRevision: an edit of the profile itself waits too, see {@link Revisions}. */
    record Extras(List<Video> videos, List<SubjectItem> subjects, List<Evidence> evidence, boolean pendingRevision) {}
    /** itemId: evidence id, video id, or subject code. */
    record ItemDecision(String itemType, String itemId, String status, String reason, String actorEmail, OffsetDateTime createdAt) {}
    record ReviewState(String status, boolean entryRank2) {}

    static final int MAX_VIDEOS = 3;
    private static final String VIDEO = "SELECT id, account_id, url, title, subject_code, level_code, status, reject_reason, reviewed_at, created_at FROM tutor_videos";
    private static final String SUBJECT = "SELECT account_id, subject_code, level_code, status, reject_reason FROM tutor_subjects";

    private final JdbcClient jdbc;
    private final ProfileStore store;

    ProfileExtrasController(JdbcClient jdbc, ProfileStore store) {
        this.jdbc = jdbc;
        this.store = store;
    }

    @GetMapping("/api/v1/tutors/me/extras")
    @PreAuthorize("hasRole('TUTOR')")
    Extras mine(@AuthenticationPrincipal Jwt jwt) {
        return extras(profile(TutorProfileController.id(jwt)).accountId());
    }

    @PostMapping("/api/v1/tutors/me/videos")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Extras addVideo(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VideoRequest r) {
        UUID me = lockedProfile(TutorProfileController.id(jwt));
        checkVideo(me, null, r);
        jdbc.sql("INSERT INTO tutor_videos (id, account_id, url, title, subject_code, level_code) VALUES (?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), me, r.url().strip(), r.title().strip(), r.subjectCode(), r.levelCode()).update();
        return extras(me);
    }

    /**
     * Fixes a video the admin sent back, or replaces one so old videos never block the limit. It always waits for review again.
     * A video an admin may be looking at (pending on a submitted profile) cannot change.
     */
    @PutMapping("/api/v1/tutors/me/videos/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Extras replaceVideo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody VideoRequest r) {
        UUID me = lockedProfile(TutorProfileController.id(jwt));
        checkVideo(me, id, r);
        int updated = jdbc.sql("""
                UPDATE tutor_videos v SET url = ?, title = ?, subject_code = ?, level_code = ?, status = 'PENDING'
                WHERE id = ? AND account_id = ? AND (status <> 'PENDING' OR EXISTS (
                    SELECT 1 FROM tutor_profiles p WHERE p.account_id = v.account_id AND p.status IN ('DRAFT', 'REJECTED')))""")
                .params(r.url().strip(), r.title().strip(), r.subjectCode(), r.levelCode(), id, me).update();
        if (updated == 0) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Video đang chờ admin duyệt, chưa thay được");
        return extras(me);
    }

    /** Only once the profile is approved; before that, subjects are edited in the profile and approved with it. */
    @PostMapping("/api/v1/tutors/me/subjects")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Extras requestSubject(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SubjectRequest r) {
        UUID me = lockedProfile(TutorProfileController.id(jwt));
        if (profile(me).status() != Status.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_NOT_APPROVED", "Hồ sơ chưa duyệt: thêm môn trong phần hồ sơ");
        }
        List<SubjectLevel> subject = List.of(new SubjectLevel(r.subjectCode(), r.levelCode()));
        if (!store.unknownCodes(subject, List.of()).isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATALOG_CODE", "Mã danh mục không tồn tại");
        if (!store.notPrimarySchool(subject).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LEVEL_NOT_ALLOWED", "Tiểu học chỉ nhận Toán, Ngữ văn, Tiếng Anh");
        }
        String current = jdbc.sql("SELECT status FROM tutor_subjects WHERE account_id = ? AND subject_code = ? AND level_code = ?")
                .params(me, r.subjectCode(), r.levelCode()).query(String.class).optional().orElse(null);
        if ("APPROVED".equals(current) || "PENDING".equals(current)) {
            throw new ApiException(HttpStatus.CONFLICT, "SUBJECT_EXISTS", "Môn/cấp này đã có hoặc đang chờ duyệt");
        }
        jdbc.sql("""
                INSERT INTO tutor_subjects (account_id, subject_code, level_code, status) VALUES (?, ?, ?, 'PENDING')
                ON CONFLICT (account_id, subject_code, level_code) DO UPDATE SET status = 'PENDING'""")
                .params(me, r.subjectCode(), r.levelCode()).update();
        store.approveCoveredLevels(me);
        return extras(me);
    }

    @PostMapping("/api/v1/tutors/me/evidence")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Extras addEvidence(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody EvidenceRequest r) {
        UUID me = lockedProfile(TutorProfileController.id(jwt));
        requireDeclared(me, r.subjectCodes());
        long id = jdbc.sql("INSERT INTO tutor_evidence (account_id, kind, title, url, note) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(me, r.kind().name(), r.title().strip(), r.url().strip(), note(r)).query(Long.class).single();
        linkSubjects(id, r.subjectCodes());
        return extras(me);
    }

    /** Fixes evidence the admin sent back; the last reason stays for the admin to see. */
    @PutMapping("/api/v1/tutors/me/evidence/{id}")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Extras resubmitEvidence(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody EvidenceRequest r) {
        UUID me = lockedProfile(TutorProfileController.id(jwt));
        requireDeclared(me, r.subjectCodes());
        int updated = jdbc.sql("""
                UPDATE tutor_evidence SET kind = ?, title = ?, url = ?, note = ?, status = 'PENDING'
                WHERE id = ? AND account_id = ? AND status = 'REJECTED'""")
                .params(r.kind().name(), r.title().strip(), r.url().strip(), note(r), id, me).update();
        if (updated == 0) throw notRejected();
        jdbc.sql("DELETE FROM evidence_subjects WHERE evidence_id = ?").param(id).update();
        linkSubjects(id, r.subjectCodes());
        return extras(me);
    }

    @GetMapping("/api/v1/tutors/admin/profiles/{accountId}/extras")
    @PreAuthorize("hasRole('ADMIN')")
    Extras ofTutor(@PathVariable UUID accountId) {
        return extras(profile(accountId).accountId());
    }

    @GetMapping("/api/v1/tutors/admin/profiles/{accountId}/decisions")
    @PreAuthorize("hasRole('ADMIN')")
    List<ItemDecision> decisions(@PathVariable UUID accountId) {
        return jdbc.sql("SELECT item_type, item_id, status, reason, actor_email, created_at FROM item_decisions WHERE account_id = ? ORDER BY id DESC")
                .param(accountId).query(ItemDecision.class).list();
    }

    @GetMapping("/api/v1/tutors/admin/review-queue")
    @PreAuthorize("hasRole('ADMIN')")
    List<Profile> queue() {
        return store.findWithPendingItems();
    }

    @PostMapping("/api/v1/tutors/admin/evidence/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Extras approveEvidence(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return decideEvidence(jwt, id, "APPROVED", null);
    }

    @PostMapping("/api/v1/tutors/admin/evidence/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Extras rejectEvidence(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody ReasonRequest r) {
        return decideEvidence(jwt, id, "REJECTED", r.reason().strip());
    }

    @PostMapping("/api/v1/tutors/admin/videos/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Extras approveVideo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return decideVideo(jwt, id, "APPROVED", null);
    }

    @PostMapping("/api/v1/tutors/admin/videos/{id}/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Extras rejectVideo(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return decideVideo(jwt, id, "REJECTED", r.reason().strip());
    }

    @PostMapping("/api/v1/tutors/admin/subjects/approve")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Extras approveSubject(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SubjectDecision r) {
        return decideSubject(jwt, r, "APPROVED", null);
    }

    @PostMapping("/api/v1/tutors/admin/subjects/reject")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    Extras rejectSubject(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SubjectDecision r) {
        if (r.reason() == null || r.reason().isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "REASON_REQUIRED", "Cần lý do từ chối");
        return decideSubject(jwt, r, "REJECTED", r.reason().strip());
    }

    private Extras decideVideo(Jwt jwt, UUID id, String to, String reason) {
        Video v = jdbc.sql(VIDEO + " WHERE id = ? FOR UPDATE").param(id).query(Video.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "VIDEO_NOT_FOUND", "Không tìm thấy video"));
        if (!"PENDING".equals(v.status())) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Video đã được xử lý");
        jdbc.sql("UPDATE tutor_videos SET status = ?, reject_reason = ?, reviewed_by = ?, reviewed_at = app_now() WHERE id = ?")
                .params(to, reason, UUID.fromString(jwt.getSubject()), id).update();
        store.logDecision(jwt, v.accountId(), "VIDEO", id.toString(), v.title(), to, reason);
        return extras(v.accountId());
    }

    private Extras decideEvidence(Jwt jwt, long id, String to, String reason) {
        // Evidence from before subjects were linked: approving it would show nothing to learners and lock it for the tutor.
        boolean incomplete = "APPROVED".equals(to) && jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM tutor_evidence e WHERE id = ?
                    AND (title = '' OR NOT EXISTS (SELECT 1 FROM evidence_subjects s WHERE s.evidence_id = e.id)))""")
                .param(id).query(Boolean.class).single();
        if (incomplete) throw new ApiException(HttpStatus.CONFLICT, "EVIDENCE_INCOMPLETE", "Minh chứng thiếu tiêu đề hoặc môn, hãy yêu cầu gia sư sửa");
        DecidedEvidence decided = jdbc.sql("""
                UPDATE tutor_evidence SET status = ?, reject_reason = ?, reviewed_by = ?, reviewed_at = app_now()
                WHERE id = ? AND status = 'PENDING' RETURNING account_id, title""")
                .params(to, reason, UUID.fromString(jwt.getSubject()), id).query(DecidedEvidence.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Không có minh chứng đang chờ duyệt này"));
        store.logDecision(jwt, decided.accountId(), "EVIDENCE", String.valueOf(id), decided.title(), to, reason);
        return extras(decided.accountId());
    }

    private Extras decideSubject(Jwt jwt, SubjectDecision r, String to, String reason) {
        ReviewState profile = jdbc.sql("SELECT status, entry_rank2 FROM tutor_profiles WHERE account_id = ? FOR UPDATE")
                .param(r.accountId()).query(ReviewState.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ"));
        if (!"PENDING".equals(profile.status()) && !"APPROVED".equals(profile.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Hồ sơ chưa được gửi duyệt");
        }
        if ("APPROVED".equals(to) && profile.entryRank2()) {
            store.requireRank2Evidence(r.accountId(), List.of(r.subjectCode()));
        }
        int updated = jdbc.sql("""
                UPDATE tutor_subjects SET status = ?, reject_reason = ?, reviewed_by = ?, reviewed_at = app_now()
                WHERE account_id = ? AND subject_code = ? AND level_code = ANY (?) AND status = 'PENDING'""")
                .params(to, reason, UUID.fromString(jwt.getSubject()), r.accountId(), r.subjectCode(), r.levelCodes().toArray(String[]::new)).update();
        if (updated == 0) throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Không có môn đang chờ duyệt này");
        store.approveCoveredLevels(r.accountId());
        String title = jdbc.sql("SELECT (SELECT name FROM subjects WHERE code = ?) || ' ' || string_agg(name, ', ' ORDER BY sort_order) FROM levels WHERE code = ANY (?)")
                .params(r.subjectCode(), r.levelCodes().toArray(String[]::new)).query(String.class).single();
        store.logDecision(jwt, r.accountId(), "SUBJECT", r.subjectCode(), title, to, reason);
        return extras(r.accountId());
    }

    private Extras extras(UUID accountId) {
        return new Extras(jdbc.sql(VIDEO + " WHERE account_id = ? ORDER BY created_at").param(accountId).query(Video.class).list(),
                jdbc.sql(SUBJECT + " WHERE account_id = ? ORDER BY subject_code, level_code").param(accountId).query(SubjectItem.class).list(),
                store.evidence(accountId),
                jdbc.sql("SELECT EXISTS (SELECT 1 FROM profile_revisions WHERE account_id = ? AND status = 'PENDING')").param(accountId).query(Boolean.class).single());
    }

    /** replaced: the video being replaced, null when adding. */
    private void checkVideo(UUID me, UUID replaced, VideoRequest r) {
        List<SubjectRequest> declared = jdbc.sql("SELECT subject_code, level_code FROM tutor_subjects WHERE account_id = ?")
                .param(me).query(SubjectRequest.class).list();
        if (!declared.contains(new SubjectRequest(r.subjectCode(), r.levelCode()))) throw notDeclared();
        long live = jdbc.sql("SELECT count(*) FROM tutor_videos WHERE account_id = ? AND status <> 'REJECTED' AND id IS DISTINCT FROM ?::uuid").params(me, replaced).query(Long.class).single();
        if (live >= MAX_VIDEOS) throw new ApiException(HttpStatus.CONFLICT, "VIDEO_LIMIT", "Tối đa 3 video");
    }

    /** Evidence (like videos) is only about subjects the tutor declared, whatever their review status. */
    private void requireDeclared(UUID me, List<String> subjectCodes) {
        List<String> declared = jdbc.sql("SELECT DISTINCT subject_code FROM tutor_subjects WHERE account_id = ?").param(me).query(String.class).list();
        if (!declared.containsAll(subjectCodes)) throw notDeclared();
    }

    private static ApiException notDeclared() {
        return new ApiException(HttpStatus.BAD_REQUEST, "SUBJECT_NOT_DECLARED", "Chỉ chọn được môn/cấp đã khai trong hồ sơ");
    }

    private void linkSubjects(long evidenceId, List<String> subjectCodes) {
        subjectCodes.stream().distinct().forEach(code -> jdbc.sql("INSERT INTO evidence_subjects (evidence_id, subject_code) VALUES (?, ?)")
                .params(evidenceId, code).update());
    }

    private static String note(EvidenceRequest r) {
        return r.note() == null || r.note().isBlank() ? null : r.note().strip();
    }

    private static ApiException notRejected() {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Chỉ sửa được mục bị yêu cầu sửa");
    }

    private Profile profile(UUID accountId) {
        return store.find(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Chưa có hồ sơ"));
    }

    /** Serializes concurrent adds for one tutor so the 3-video limit holds. */
    private UUID lockedProfile(UUID accountId) {
        return jdbc.sql("SELECT account_id FROM tutor_profiles WHERE account_id = ? FOR UPDATE").param(accountId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Chưa có hồ sơ"));
    }
}
