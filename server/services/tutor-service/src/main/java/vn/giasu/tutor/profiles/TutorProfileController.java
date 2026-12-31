package vn.giasu.tutor.profiles;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
import vn.giasu.tutor.profiles.ProfileStore.Content;
import vn.giasu.tutor.profiles.ProfileStore.Language;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;
import vn.giasu.tutor.profiles.ProfileStore.Settings;
import vn.giasu.tutor.profiles.ProfileStore.Status;
import vn.giasu.tutor.profiles.ProfileStore.SubjectLevel;
import vn.giasu.tutor.profiles.ProfileStore.TravelRange;
import vn.giasu.tutor.profiles.Revisions.Revision;
import vn.giasu.tutor.travel.Travel;

@RestController
class TutorProfileController {
    record SubjectLevelRequest(@NotBlank @Size(max = 32) String subjectCode, @NotBlank @Size(max = 32) String levelCode) {}
    record ProfileRequest(@NotBlank @Size(max = 100) String fullName,
                          @NotNull @Size(max = 2000) String bio,
                          @NotNull @Size(max = 2000) String experience,
                          @NotNull Mode teachingMode,
                          @NotNull @Size(max = 30) List<@Valid @NotNull SubjectLevelRequest> subjects,
                          @Size(max = 1000) String education, @Size(max = 2000) String teachingMethod, UUID avatarId, UUID coverId,
                          @Size(max = 10) List<@NotNull Language> languages, @Pattern(regexp = COVER) String coverPreset,
                          @Size(max = 120) String headline, @Min(value = 1970, message = "Nhập năm từ 1970") Integer teachingSince,
                          @Valid TravelRangeRequest travelRange) {
        Content content() { return Content.of(fullName, bio, experience, education, teachingMethod, avatarId, coverId, headline, teachingSince); }
        Settings settings() { return new Settings(teachingMode, languages == null ? List.of() : languages, coverPreset); }
    }
    record SettingsRequest(@NotNull Mode teachingMode, @NotNull @Size(max = 10) List<@NotNull Language> languages, @Pattern(regexp = COVER) String coverPreset) {
        Settings settings() { return new Settings(teachingMode, languages, coverPreset); }
    }
    record TravelRangeRequest(@NotNull Double lat, @NotNull Double lng, @NotBlank @Size(max = 100) String ward,
                              @NotBlank @Size(max = 100) String province, @NotNull @Min(2) @Max(20) Integer radiusKm) {
        TravelRange range() {
            Travel.Point p = Travel.point(lat, lng);
            return new TravelRange(p.lat(), p.lng(), ward.strip(), province.strip(), radiusKm);
        }
    }
    private static final String COVER = "cover-[1-4]";

    /** publicVisible: learners can open the page. revision: see {@link Revisions#open}. contentVersion: see {@link Revisions#version}. travelRange: null until set. */
    record MyProfile(@JsonUnwrapped Profile profile, boolean publicVisible, Revision revision, String contentVersion, MyStats stats, TravelRange travelRange) {}
    /** reviewCount: those learners can read. */
    record MyStats(int taughtSessions, int distinctLearners, int reviewCount) {}
    /** What the account menu shows of a tutor; empty while there is no profile. */
    record MyCard(String fullName, UUID avatarId) {}

    /**
     * What anyone may see: approved profiles with an approved video, no review notes. P12 public numbers: taught sessions, rank
     * completion rate (null = no data yet), verified tutor-fault failures; "Mới tham gia" for 30 days after the first approval.
     */
    record PublicProfile(UUID accountId, String fullName, String bio, String experience, Mode teachingMode, int rank,
                         List<SubjectLevel> subjects, String ward, String province, int taughtSessions, Double completionRate, int tutorFaultFailed,
                         List<PublicVideo> videos, List<Credential> credentials, boolean newcomer, String education, String teachingMethod,
                         List<Language> languages, String avatarUrl, String coverUrl, String coverPreset, String headline, Integer teachingSince) {}
    record PublicVideo(String url, String title, String subjectCode, String levelCode) {}
    /** Evidence an admin checked, per approved subject. The document link itself is never public. */
    record Credential(String kind, String title, List<String> subjectCodes) {}

    /** VND for one 120-minute session at the tutor's rank today. An estimate: the price that counts is fixed when the tutor accepts (P15). */
    record Tuition(Mode mode, long perSession) {}

    /** For booking-service: is this tutor allowed to take learners. */
    record InternalProfile(UUID accountId, String fullName, Status status, Mode teachingMode, int rank, List<SubjectLevel> subjects,
                           boolean rankUnderReview) {}

    record Card(UUID accountId, String fullName, int rank, String avatarUrl) {}

    private final ProfileStore store;
    private final ExpLedger ledger;
    private final RankFlags flags;
    private final JdbcClient jdbc;
    private final PaymentClient payment;
    private final Revisions revisions;
    private final Photos photos;

    TutorProfileController(ProfileStore store, ExpLedger ledger, RankFlags flags, JdbcClient jdbc, PaymentClient payment, Revisions revisions, Photos photos) {
        this.store = store;
        this.ledger = ledger;
        this.flags = flags;
        this.jdbc = jdbc;
        this.payment = payment;
        this.revisions = revisions;
        this.photos = photos;
    }

    @GetMapping("/api/v1/tutors/me/profile")
    @PreAuthorize("hasRole('TUTOR')")
    MyProfile myProfile(@AuthenticationPrincipal Jwt jwt) { return mine(id(jwt)); }

    private MyProfile mine(UUID accountId) {
        String version = revisions.version(accountId); // read first: a change right after makes it too old, which is noticed, never too new
        Profile profile = store.find(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Chưa có hồ sơ"));
        ExpLedger.Stats s = ledger.stats(accountId);
        int reviews = jdbc.sql("SELECT count(*) FROM reviews WHERE tutor_id = ? AND NOT hidden AND NOT excluded").param(accountId).query(Integer.class).single();
        return new MyProfile(profile, store.isPublic(accountId), revisions.open(accountId).orElse(null), version, new MyStats(s.taughtSessions(), s.distinctLearners(), reviews),
                store.travelRange(accountId).orElse(null));
    }

    @GetMapping("/api/v1/tutors/me/card")
    @PreAuthorize("hasRole('TUTOR')")
    MyCard myCard(@AuthenticationPrincipal Jwt jwt) {
        return store.find(id(jwt)).map(p -> new MyCard(p.fullName(), p.content().avatarId())).orElse(new MyCard(null, null));
    }

    /** Before approval only. Afterwards: a revision for what an admin approves, teaching-settings for the rest. */
    @PutMapping("/api/v1/tutors/me/profile")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    MyProfile saveMyProfile(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProfileRequest request) {
        UUID accountId = id(jwt);
        store.find(accountId).filter(p -> p.status() == Status.PENDING || p.status() == Status.APPROVED).ifPresent(p -> {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_LOCKED", "Hồ sơ đang chờ duyệt hoặc đã duyệt, không sửa được");
        });
        List<SubjectLevel> subjects = request.subjects().stream().map(s -> new SubjectLevel(s.subjectCode(), s.levelCode())).toList();
        requireKnown(subjects);
        List<String> notPrimary = store.notPrimarySchool(subjects);
        if (!notPrimary.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LEVEL_NOT_ALLOWED", "Tiểu học chỉ nhận Toán, Ngữ văn, Tiếng Anh", notPrimary);
        }
        photos.requireOwn(accountId, request.avatarId(), request.coverId());
        store.upsert(accountId, request.content(), request.settings(), subjects);
        photos.deleteUnused(accountId);
        if (request.travelRange() != null) store.saveTravelRange(accountId, request.travelRange().range());
        return mine(accountId);
    }

    /** In any state of the profile: it says where the tutor goes, not what an admin checked. */
    @PutMapping("/api/v1/tutors/me/travel-range")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    MyProfile saveTravelRange(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TravelRangeRequest request) {
        UUID accountId = id(jwt);
        if (!store.saveTravelRange(accountId, request.range())) throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Chưa có hồ sơ");
        return mine(accountId);
    }

    /** Plans already agreed keep their mode and place. */
    @PutMapping("/api/v1/tutors/me/teaching-settings")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    MyProfile saveSettings(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SettingsRequest request) {
        UUID accountId = id(jwt);
        if (store.lock(accountId) != Status.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_NOT_APPROVED", "Hồ sơ chưa được duyệt: sửa trong hồ sơ giảng dạy");
        }
        store.saveSettings(accountId, request.settings());
        return mine(accountId);
    }

    private void requireKnown(List<SubjectLevel> subjects) {
        List<String> unknown = store.unknownCodes(subjects);
        if (!unknown.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATALOG_CODE", "Mã danh mục không tồn tại", unknown);
        }
    }

    @PostMapping("/api/v1/tutors/me/profile/submit")
    @PreAuthorize("hasRole('TUTOR')")
    @Transactional
    MyProfile submit(@AuthenticationPrincipal Jwt jwt) {
        UUID accountId = id(jwt);
        Profile profile = mine(accountId).profile();
        if (profile.subjects().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROFILE_INCOMPLETE", "Cần chọn ít nhất một môn/cấp học");
        }
        if (profile.teachingMode() != Mode.ONLINE && profile.reach() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TRAVEL_RANGE_NOT_SET", "Dạy trực tiếp cần có vị trí xuất phát và bán kính nhận dạy");
        }
        if (!store.transition(accountId, List.of(Status.DRAFT, Status.REJECTED), Status.PENDING, accountId, null)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Hồ sơ không ở trạng thái nháp hoặc bị từ chối");
        }
        jdbc.sql("UPDATE tutor_subjects SET status = 'PENDING' WHERE account_id = ? AND status = 'REJECTED'").param(accountId).update();
        store.approveCoveredLevels(accountId);
        return mine(accountId);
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
        Content c = p.content();
        return new PublicProfile(p.accountId(), c.fullName(), c.bio(), c.experience(), p.teachingMode(), p.rank(), p.subjects(),
                p.reach() == null ? null : p.reach().ward(), p.reach() == null ? null : p.reach().province(),
                s.taughtSessions(), RankRules.completionRate(s.taughtSessions(), s.tutorFaultFailed()), s.tutorFaultFailed(), videos, credentials, newcomer,
                c.education(), c.teachingMethod(), p.languages(), ProfileStore.photoUrl(c.avatarId()), ProfileStore.photoUrl(c.coverId()), p.coverPreset(),
                c.headline(), c.teachingSince());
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

    /** Names for the lists of booking-service, whatever the state of the profile, and the picture if it is public; unknown ids are left out. */
    @GetMapping("/api/v1/tutors/internal/cards")
    List<Card> cards(@RequestParam List<UUID> ids) {
        if (ids.size() > 100) throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_IDS", "Tối đa 100 id mỗi lần");
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT * FROM tutor_profiles WHERE account_id IN (:ids)").param("ids", ids).query(store::row).list().stream()
                .map(p -> new Card(p.accountId(), p.fullName(), p.rank(), p.status() == Status.APPROVED ? ProfileStore.photoUrl(p.content().avatarId()) : null)).toList();
    }

    static UUID id(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
