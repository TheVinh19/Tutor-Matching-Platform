package vn.giasu.tutor.approval;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.experience.ExpLedger;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.HistoryEntry;
import vn.giasu.tutor.profiles.ProfileStore.Profile;
import vn.giasu.tutor.profiles.ProfileStore.Status;
import vn.giasu.tutor.profiles.Revisions;
import vn.giasu.tutor.profiles.Revisions.Revision;

@RestController
@RequestMapping("/api/v1/tutors/admin/profiles")
@PreAuthorize("hasRole('ADMIN')")
class AdminProfileController {
    record RejectRequest(@NotBlank @Size(max = 1000) String reason) {}
    /** entryRank2: P09 entry exception, the admin places the tutor at rank 2 with 1,200 starting EXP (evidence checked by the admin). */
    record ApproveRequest(@Size(max = 1000) String note, Boolean entryRank2) {}
    /** revision: the edit waiting for a decision, next to the profile as it is public now. */
    record ProfileDetail(Profile profile, List<HistoryEntry> history, Revision revision) {}

    private final ProfileStore store;
    private final JdbcClient jdbc;
    private final ExpLedger ledger;
    private final Revisions revisions;

    AdminProfileController(ProfileStore store, JdbcClient jdbc, ExpLedger ledger, Revisions revisions) {
        this.store = store;
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.revisions = revisions;
    }

    @GetMapping
    ProfileStore.QueuePage list(@RequestParam(defaultValue = "TODO") ProfileStore.View view, @RequestParam(defaultValue = "") @Size(max = 100) String name,
                                @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return store.queue(view, name.strip(), page, size);
    }

    @GetMapping("/{accountId}")
    ProfileDetail detail(@PathVariable UUID accountId) {
        Profile profile = store.find(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ"));
        return new ProfileDetail(profile, store.history(accountId), revisions.open(accountId).filter(r -> "PENDING".equals(r.status())).orElse(null));
    }

    @PostMapping("/{accountId}/approve")
    @Transactional
    ProfileDetail approve(@PathVariable UUID accountId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody(required = false) ApproveRequest request) {
        boolean entryRank2 = request != null && Boolean.TRUE.equals(request.entryRank2());
        // The status change locks the profile row; a failed check below rolls it back.
        ProfileDetail approved = decide(accountId, Status.APPROVED, jwt, request == null ? null : request.note());
        if (store.hasPendingSubjects(accountId)) throw new ApiException(HttpStatus.CONFLICT, "SUBJECTS_PENDING", "Cần duyệt hoặc yêu cầu sửa từng môn trước");
        if (approved.profile().subjects().isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "NO_APPROVED_SUBJECT", "Cần ít nhất một môn được duyệt");
        if (entryRank2) store.requireRank2Evidence(accountId, approved.profile().subjects().stream().map(ProfileStore.SubjectLevel::subjectCode).toList());
        if (entryRank2 && approved.profile().rank() == 1) {
            UUID admin = UUID.fromString(jwt.getSubject());
            jdbc.sql("UPDATE tutor_profiles SET rank = 2, entry_rank2 = true, rank_since = app_now(), updated_at = app_now() WHERE account_id = ?")
                    .param(accountId).update();
            ledger.add(accountId, "initial", "INITIAL", 1200, null, null, "Hạng 2 đầu vào", admin, null);
            jdbc.sql("INSERT INTO rank_decisions (account_id, from_rank, to_rank, reason, actor_id) VALUES (?, 1, 2, ?, ?)")
                    .params(accountId, request.note() == null || request.note().isBlank() ? "Hạng 2 đầu vào" : request.note().strip(), admin).update();
            return detail(accountId);
        }
        return approved;
    }

    @PostMapping("/{accountId}/reject")
    @Transactional
    ProfileDetail reject(@PathVariable UUID accountId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RejectRequest request) {
        return decide(accountId, Status.REJECTED, jwt, request.reason().strip());
    }

    private ProfileDetail decide(UUID accountId, Status to, Jwt jwt, String reason) {
        detail(accountId); // 404 before 409
        if (!store.transition(accountId, List.of(Status.PENDING), to, UUID.fromString(jwt.getSubject()), reason)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Chỉ duyệt/từ chối được hồ sơ đang chờ duyệt");
        }
        store.announce(accountId, "PROFILE", null, to.name(), reason);
        return detail(accountId);
    }
}
