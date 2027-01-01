package vn.giasu.booking.plans;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.Notifier;
import vn.giasu.booking.TutorClient;
import vn.giasu.common.web.ApiException;

/**
 * P11: an admin stops a tutor at risk from taking new periods, at once and without judging any case. A plan already sent can still be paid,
 * running periods go on and no money is held by it.
 */
@RestController
@PreAuthorize("hasRole('ADMIN')")
public class TutorBlocks {
    record Block(UUID id, String reason, UUID blockedBy, OffsetDateTime blockedAt, UUID liftedBy, OffsetDateTime liftedAt, String liftReason) {}
    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {}

    private static final String URL = "/api/v1/bookings/admin/tutors/{tutorId}/blocks";

    private final JdbcClient jdbc;
    private final Notifier notifier;

    TutorBlocks(JdbcClient jdbc, Notifier notifier) {
        this.jdbc = jdbc;
        this.notifier = notifier;
    }

    /** Newest first; the one without liftedAt is in force. */
    @GetMapping(URL)
    List<Block> list(@PathVariable UUID tutorId) {
        return jdbc.sql("""
                SELECT id, reason, blocked_by, blocked_at, lifted_by, lifted_at, lift_reason FROM tutor_blocks
                WHERE tutor_id = ? ORDER BY blocked_at DESC, lifted_at DESC NULLS FIRST""").param(tutorId).query(Block.class).list();
    }

    @PostMapping(URL)
    @Transactional
    List<Block> block(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID tutorId, @Valid @RequestBody ReasonRequest r) {
        int made = jdbc.sql("INSERT INTO tutor_blocks (id, tutor_id, reason, blocked_by) VALUES (?, ?, ?, ?) ON CONFLICT (tutor_id) WHERE lifted_at IS NULL DO NOTHING")
                .params(UUID.randomUUID(), tutorId, r.reason().strip(), Plans.caller(jwt)).update();
        if (made == 0) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_BLOCKED", "Gia sư này đang bị tạm chặn đơn mới");
        notifier.send(tutorId, "TUTOR_BLOCKED", "Tạm dừng nhận đơn mới",
                "Lumi đang xác minh nên bạn chưa nhận được yêu cầu mới. Các kỳ đang học và thu nhập không thay đổi.", null, null);
        return list(tutorId);
    }

    @PostMapping(URL + "/lift")
    @Transactional
    List<Block> lift(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID tutorId, @Valid @RequestBody ReasonRequest r) {
        int lifted = jdbc.sql("UPDATE tutor_blocks SET lifted_by = ?, lifted_at = app_now(), lift_reason = ? WHERE tutor_id = ? AND lifted_at IS NULL")
                .params(Plans.caller(jwt), r.reason().strip(), tutorId).update();
        if (lifted == 0) throw new ApiException(HttpStatus.CONFLICT, "NOT_BLOCKED", "Gia sư này không bị chặn");
        notifier.send(tutorId, "TUTOR_UNBLOCKED", "Bạn nhận đơn mới được rồi", "Lumi đã xác minh xong. Học viên gửi yêu cầu mới cho bạn được như trước.", null, null);
        return list(tutorId);
    }

    static boolean blocked(JdbcClient jdbc, UUID tutorId) {
        return jdbc.sql("SELECT count(*) FROM tutor_blocks WHERE tutor_id = ? AND lifted_at IS NULL").param(tutorId).query(Long.class).single() > 0;
    }

    /** P09: a tutor who lost a rank condition takes nobody new until the admin decides; confirmed periods go on. */
    public static TutorClient.TutorProfile requireCanTakeNew(JdbcClient jdbc, TutorClient tutors, UUID tutorId) {
        TutorClient.TutorProfile tutor = tutors.requireApproved(tutorId);
        if (tutor.rankUnderReview()) {
            throw new ApiException(HttpStatus.CONFLICT, "RANK_UNDER_REVIEW", "Gia sư đang chờ admin xét lại Hạng, tạm dừng nhận kế hoạch mới");
        }
        if (blocked(jdbc, tutorId)) throw new ApiException(HttpStatus.CONFLICT, "TUTOR_BLOCKED", "Gia sư đang tạm dừng nhận đơn mới");
        return tutor;
    }
}
