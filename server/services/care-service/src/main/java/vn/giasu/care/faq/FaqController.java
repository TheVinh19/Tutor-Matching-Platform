package vn.giasu.care.faq;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.care.Caller;
import vn.giasu.care.Category;
import vn.giasu.common.web.ApiException;

/**
 * P18 FAQ. What is published is public (/help) and is what the AI assistant answers from (P17), so entries start as drafts, and those on
 * money, penalties, rank and disputes are published, changed or hidden by an admin only (D-10).
 */
@RestController
class FaqController {
    enum Status { DRAFT, PUBLISHED, HIDDEN }
    enum GapReason { NO_ANSWER, UNHELPFUL }

    /** replacesId: a published entry this one takes the place of. privacyChecked: staff looked for personal details; asked for when it comes from a request. */
    record FaqRequest(@NotBlank @Size(max = 500) String question, @NotBlank @Size(max = 4000) String answer, @Size(max = 300) String tags, @NotNull Category category,
                      Status status, UUID sourceTicketId, UUID replacesId, Boolean privacyChecked) {}
    record GapRequest(@NotBlank @Size(max = 2000) String question, @NotNull GapReason reason, UUID accountId) {}
    /** For everybody: not who wrote it, nor the request it came from. */
    record PublicFaq(UUID id, String question, String answer, String tags, String category) {}
    record Faq(UUID id, String question, String answer, String tags, Category category, Status status, UUID sourceTicketId, UUID replacesId, OffsetDateTime createdAt,
               OffsetDateTime updatedAt) {}
    record Gap(long id, String question, String reason, UUID accountId, boolean resolved, OffsetDateTime createdAt) {}

    private static final String SELECT = "SELECT id, question, answer, tags, category, status, source_ticket_id, replaces_id, created_at, updated_at FROM faqs";
    private static final String PUBLIC = "SELECT id, question, answer, tags, category FROM faqs WHERE status = 'PUBLISHED'";

    private final JdbcClient jdbc;

    FaqController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** No sign-in needed. */
    @GetMapping("/api/v1/care/faqs")
    List<PublicFaq> published(@RequestParam(required = false) String q, @RequestParam(required = false) Category category) {
        return jdbc.sql(PUBLIC + " AND (cast(:category AS varchar) IS NULL OR category = :category)"
                        + " AND (question ILIKE :like OR answer ILIKE :like OR tags ILIKE :like) ORDER BY question")
                .param("category", category == null ? null : category.name()).param("like", "%" + (q == null ? "" : q.strip()) + "%").query(PublicFaq.class).list();
    }

    /** Every entry, drafts and hidden ones included. */
    @GetMapping("/api/v1/care/support/faqs")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    List<Faq> all() {
        return jdbc.sql(SELECT + " ORDER BY updated_at DESC, question").query(Faq.class).list();
    }

    @PostMapping("/api/v1/care/support/faqs")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Faq create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FaqRequest r) {
        Status status = r.status() == null ? Status.DRAFT : r.status();
        if (r.sourceTicketId() != null && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM tickets WHERE id = ?)").param(r.sourceTicketId()).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "Không tìm thấy yêu cầu nguồn");
        }
        Faq replaced = r.replacesId() == null ? null : lock(r.replacesId());
        if (status != Status.DRAFT) requireMayPublish(Caller.of(jwt), r.category(), replaced);
        if (status == Status.PUBLISHED) requireChecked(r.sourceTicketId(), r);
        UUID id = UUID.randomUUID();
        UUID by = UUID.fromString(jwt.getSubject());
        jdbc.sql("INSERT INTO faqs (id, question, answer, tags, category, status, source_ticket_id, replaces_id, created_by, updated_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(id, r.question().strip(), r.answer().strip(), r.tags() == null ? "" : r.tags().strip(), r.category().name(), status.name(), r.sourceTicketId(),
                        r.replacesId(), by, by).update();
        if (status == Status.PUBLISHED) hide(replaced);
        return get(id);
    }

    /** sourceTicketId and replacesId stay as they were created. */
    @PutMapping("/api/v1/care/support/faqs/{id}")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    @Transactional
    Faq update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody FaqRequest r) {
        Faq old = lock(id);
        Faq replaced = old.replacesId() == null ? null : lock(old.replacesId());
        Status status = r.status() == null ? old.status() : r.status();
        // Moving a draft out of a guarded category would be a way around the admin, so that counts as publishing too.
        boolean draftOnly = old.status() == Status.DRAFT && status == Status.DRAFT && !(old.category().adminFaq() && !r.category().adminFaq());
        if (!draftOnly) {
            requireMayPublish(Caller.of(jwt), old.category(), replaced);
            requireMayPublish(Caller.of(jwt), r.category(), replaced);
        }
        if (status == Status.PUBLISHED && old.status() != Status.PUBLISHED) requireChecked(old.sourceTicketId(), r);
        jdbc.sql("UPDATE faqs SET question = ?, answer = ?, tags = ?, category = ?, status = ?, updated_by = ?, updated_at = app_now() WHERE id = ?")
                .params(r.question().strip(), r.answer().strip(), r.tags() == null ? "" : r.tags().strip(), r.category().name(), status.name(),
                        UUID.fromString(jwt.getSubject()), id).update();
        if (status == Status.PUBLISHED && old.status() != Status.PUBLISHED) hide(replaced);
        return get(id);
    }

    private static void requireMayPublish(Caller caller, Category category, Faq replaced) {
        if (!caller.admin() && (category.adminFaq() || replaced != null && replaced.category().adminFaq())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FAQ_NEEDS_ADMIN", "Nội dung về tiền, vi phạm, Hạng và tranh chấp phải do Admin xuất bản. Bạn lưu bản nháp để Admin duyệt.");
        }
    }

    private static void requireChecked(UUID sourceTicketId, FaqRequest r) {
        if (sourceTicketId != null && !Boolean.TRUE.equals(r.privacyChecked())) {
            throw new ApiException(HttpStatus.CONFLICT, "PRIVACY_CHECK", "Xác nhận đã bỏ tên, số tiền, mã giao dịch và chi tiết riêng trước khi xuất bản");
        }
    }

    private void hide(Faq replaced) {
        if (replaced != null) jdbc.sql("UPDATE faqs SET status = 'HIDDEN', updated_at = app_now() WHERE id = ?").param(replaced.id()).update();
    }

    private Faq lock(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ? FOR UPDATE").param(id).query(Faq.class).optional().orElseThrow(FaqController::notFound);
    }

    @GetMapping("/api/v1/care/support/faq-gaps")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    List<Gap> gaps(@RequestParam(defaultValue = "false") boolean resolved) {
        return jdbc.sql("SELECT id, question, reason, account_id, resolved, created_at FROM faq_gaps WHERE resolved = ? ORDER BY created_at DESC LIMIT 200")
                .param(resolved).query(Gap.class).list();
    }

    @PostMapping("/api/v1/care/support/faq-gaps/{id}/resolve")
    @PreAuthorize("hasRole('SUPPORT')")
    void resolveGap(@PathVariable long id) {
        if (jdbc.sql("UPDATE faq_gaps SET resolved = true WHERE id = ?").param(id).update() == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "GAP_NOT_FOUND", "Không tìm thấy câu hỏi cần bổ sung");
        }
    }

    @GetMapping("/api/v1/care/internal/faqs")
    List<PublicFaq> forAssistant() {
        return jdbc.sql(PUBLIC).query(PublicFaq.class).list();
    }

    @PostMapping("/api/v1/care/internal/faq-gaps")
    @ResponseStatus(HttpStatus.CREATED)
    void gapFromAssistant(@Valid @RequestBody GapRequest r) {
        jdbc.sql("INSERT INTO faq_gaps (question, reason, account_id) VALUES (?, ?, ?)").params(r.question().strip(), r.reason().name(), r.accountId())
                .update();
    }

    private Faq get(UUID id) { return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(Faq.class).optional().orElseThrow(FaqController::notFound); }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "FAQ_NOT_FOUND", "Không tìm thấy câu hỏi thường gặp"); }
}
