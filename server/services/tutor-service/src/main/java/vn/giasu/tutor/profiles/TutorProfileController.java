package vn.giasu.tutor.profiles;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Comparator;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.PaymentClient;
import vn.giasu.tutor.experience.ExpLedger;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.tutor.ranks.RankFlags;
import vn.giasu.tutor.ranks.RankRules;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;
import vn.giasu.tutor.profiles.ProfileStore.Status;
import vn.giasu.tutor.profiles.ProfileStore.SubjectLevel;

@RestController
class TutorProfileController {
    record SubjectLevelRequest(@NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode) {}
    record ProfileRequest(@NotBlank @Size(max = 100) String fullName,
                          @NotNull @Size(max = 2000) String bio,
                          @NotNull @Size(max = 2000) String experience,
                          @NotNull Mode teachingMode,
                          @NotNull @Size(max = 30) List<@Valid @NotNull SubjectLevelRequest> subjects,
                          @NotNull @Size(max = 20) List<@NotBlank @Size(max = 32) String> areaCodes) {}

    /**
     * What anyone may see: approved profiles with an approved video, no review notes. P12 public numbers: taught sessions, rank
     * completion rate (null = no data yet), verified tutor-fault failures; "Mới tham gia" for 30 days after the first approval.
     */
    record PublicProfile(UUID accountId, String fullName, String bio, String experience, Mode teachingMode, int rank,
                         List<SubjectLevel> subjects, List<String> areaCodes, int taughtSessions, Double completionRate, int tutorFaultFailed,
                         List<PublicVideo> videos, List<Credential> credentials, boolean newcomer) {}
    record PublicVideo(String url, String title, String subjectCode, String levelCode) {}
    /** Evidence an admin checked, per approved subject. The document link itself is never public. */
    record Credential(String kind, String title, List<String> subjectCodes) {}

    /** VND for one 120-minute session at the tutor's rank today. An estimate: the price that counts is fixed when the tutor accepts (P15). */
    record Tuition(Mode mode, long perSession) {}

    /** For booking-service: is this tutor allowed to take learners. */
    record InternalProfile(UUID accountId, String fullName, Status status, Mode teachingMode, int rank, List<SubjectLevel> subjects,
                           boolean rankUnderReview) {}

    record Card(UUID accountId, String fullName, int rank) {}

    private final ProfileStore store;
    private final ExpLedger ledger;
    private final RankFlags flags;
    private final JdbcClient jdbc;
    private final PaymentClient payment;

    TutorProfileController(ProfileStore store, ExpLedger ledger, RankFlags flags, JdbcClient jdbc, PaymentClient payment) {
        this.store = store;
        this.ledger = ledger;
        this.flags = flags;
        this.jdbc = jdbc;
        this.payment = payment;
    }

    @GetMapping("/api/v1/tutors/me/profile")
    @PreAuthorize("hasRole('TUTOR')")
    Profile myProfile(@AuthenticationPrincipal Jwt jwt) {
        return store.find(id(jwt)).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Chưa có hồ sơ"));
    }

    // shortcut: approved/pending profiles are locked (409); re-review of edits on an approved profile comes later.
    @PutMapping("/api/v1/tutors/me/profile")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Profile saveMyProfile(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProfileRequest request) {
        UUID accountId = id(jwt);
        store.find(accountId).filter(p -> p.status() == Status.PENDING || p.status() == Status.APPROVED).ifPresent(p -> {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_LOCKED", "Hồ sơ đang chờ duyệt hoặc đã duyệt, không sửa được");
        });
        List<SubjectLevel> subjects = request.subjects().stream().map(s -> new SubjectLevel(s.subjectCode(), s.levelCode())).toList();
        List<String> unknown = store.unknownCodes(subjects, request.areaCodes());
        if (!unknown.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATALOG_CODE", "Mã danh mục không tồn tại", unknown);
        }
        List<String> notPrimary = store.notPrimarySchool(subjects);
        if (!notPrimary.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LEVEL_NOT_ALLOWED", "Tiểu học chỉ nhận Toán, Ngữ văn, Tiếng Anh", notPrimary);
        }
        store.upsert(accountId, request.fullName().strip(), request.bio().strip(), request.experience().strip(),
                request.teachingMode(), subjects, request.areaCodes());
        return store.find(accountId).orElseThrow();
    }

    @PostMapping("/api/v1/tutors/me/profile/submit")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    Profile submit(@AuthenticationPrincipal Jwt jwt) {
        UUID accountId = id(jwt);
        Profile profile = myProfile(jwt);
        if (profile.subjects().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROFILE_INCOMPLETE", "Cần chọn ít nhất một môn/cấp học");
        }
        if (!store.transition(accountId, List.of(Status.DRAFT, Status.REJECTED), Status.PENDING, accountId, null)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Hồ sơ không ở trạng thái nháp hoặc bị từ chối");
        }
        jdbc.sql("UPDATE tutor_subjects SET status = 'PENDING' WHERE account_id = ? AND status = 'REJECTED'").param(accountId).update();
        store.approveCoveredLevels(accountId);
        return store.find(accountId).orElseThrow();
    }

    @GetMapping("/api/v1/tutors/{accountId}")
    PublicProfile publicProfile(@PathVariable UUID accountId) {
        Profile p = store.find(accountId).filter(x -> x.status() == Status.APPROVED)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TUTOR_NOT_FOUND", "Không tìm thấy gia sư"));
        List<PublicVideo> videos = jdbc.sql("SELECT url, title, subject_code, level_code FROM tutor_videos v WHERE account_id = ? AND "
                        + ProfileStore.PUBLIC_VIDEO + " ORDER BY created_at")
                .param(accountId).query(PublicVideo.class).list();
        if (videos.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "TUTOR_NOT_FOUND", "Không tìm thấy gia sư"); // P12: not public yet
        boolean newcomer = jdbc.sql("""
                SELECT coalesce(min(created_at) > app_now() - interval '30 days', false) FROM approval_history WHERE account_id = ? AND action = 'APPROVE'""")
                .param(accountId).query(Boolean.class).single();
        List<Credential> credentials = store.evidence(accountId).stream().filter(e -> "APPROVED".equals(e.status()))
                .map(e -> new Credential(e.kind(), e.title(), e.subjectCodes().stream()
                        .filter(code -> p.subjects().stream().anyMatch(x -> x.subjectCode().equals(code))).toList()))
                .filter(c -> !c.subjectCodes().isEmpty()).toList();
        ExpLedger.Stats s = ledger.stats(accountId);
        return new PublicProfile(p.accountId(), p.fullName(), p.bio(), p.experience(), p.teachingMode(), p.rank(), p.subjects(), p.areaCodes(),
                s.taughtSessions(), RankRules.completionRate(s.taughtSessions(), s.tutorFaultFailed()), s.tutorFaultFailed(), videos, credentials, newcomer);
    }

    /** One row per mode the tutor teaches. The rank comes from the profile, never from the caller; a missing price is an error, not 0. */
    @GetMapping("/api/v1/tutors/{accountId}/tuition")
    List<Tuition> tuition(@PathVariable UUID accountId) {
        PublicProfile tutor = publicProfile(accountId);
        boolean both = tutor.teachingMode() == Mode.FLEX;
        List<Tuition> prices = payment.rankPrices().stream().filter(p -> p.rank() == tutor.rank() && (both || p.mode() == tutor.teachingMode()))
                .map(p -> new Tuition(p.mode(), p.perSession())).sorted(Comparator.comparing(Tuition::mode)).toList();
        if (prices.size() != (both ? 2 : 1)) throw PaymentClient.unavailable();
        return prices;
    }

    @GetMapping("/api/v1/tutors/internal/profiles/{accountId}")
    InternalProfile internalProfile(@PathVariable UUID accountId) {
        return store.find(accountId)
                .map(p -> new InternalProfile(p.accountId(), p.fullName(), p.status(), p.teachingMode(), p.rank(), p.subjects(),
                        flags.underReview(accountId)))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TUTOR_NOT_FOUND", "Không tìm thấy gia sư"));
    }

    /** Names for the lists of booking-service, whatever the state of the profile; unknown ids are left out. */
    @GetMapping("/api/v1/tutors/internal/cards")
    List<Card> cards(@RequestParam List<UUID> ids) {
        if (ids.size() > 100) throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_IDS", "Tối đa 100 id mỗi lần");
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT account_id, full_name, rank FROM tutor_profiles WHERE account_id IN (:ids)").param("ids", ids).query(Card.class).list();
    }

    static UUID id(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
