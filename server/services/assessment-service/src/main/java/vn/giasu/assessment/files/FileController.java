package vn.giasu.assessment.files;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.giasu.assessment.files.Blobs.StoredFile;
import vn.giasu.assessment.files.Quotas.Usage;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/** Files of coursework. No public address: every read checks the caller. */
@RestController
class FileController {
    record QuotaRequest(@NotNull @Min(0) @Max(10_737_418_240L) Long maxBytes) {}

    /** Whole files are held in memory, and the service has little of it. */
    private final Semaphore busy = new Semaphore(6, true);

    private final Blobs blobs;
    private final FileAccess access;
    private final Quotas quotas;
    private final JdbcClient jdbc;

    FileController(Blobs blobs, FileAccess access, Quotas quotas, JdbcClient jdbc) {
        this.blobs = blobs;
        this.access = access;
        this.quotas = quotas;
        this.jdbc = jdbc;
    }

    @PostMapping("/api/v1/coursework/files")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    @ResponseStatus(HttpStatus.CREATED)
    StoredFile upload(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID clientId, @RequestParam MultipartFile file) {
        return limited(() -> blobs.store(caller(jwt), jwt.getClaimAsString("role"), clientId, PrivateFile.document(file)));
    }

    /** To be shown in the page. share: the place in the class it is opened from. Admins see pictures of the shared bank. */
    @GetMapping("/api/v1/coursework/files/{id}")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER', 'ADMIN')")
    ResponseEntity<byte[]> view(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(required = false) UUID share) {
        access.requireRead(id, caller(jwt), jwt.getClaimAsString("role"), share);
        return limited(() -> {
            PrivateFile f = content(id);
            if (!f.mime().startsWith("image/") && !f.mime().equals("application/pdf")) {
                throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "NO_PREVIEW", "Loại tệp này chỉ tải về, không xem trực tiếp được");
            }
            return f.response();
        });
    }

    @GetMapping("/api/v1/coursework/files/{id}/download")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam(required = false) UUID share) {
        access.requireDownload(id, caller(jwt), jwt.getClaimAsString("role"), share);
        ResponseEntity<byte[]> file = limited(() -> content(id).download());
        if (share != null) {
            jdbc.sql("""
                    INSERT INTO material_views (share_id, learner_id, downloads) SELECT id, learner_id, 1 FROM material_shares WHERE id = ? AND learner_id = ?
                    ON CONFLICT (share_id) DO UPDATE SET downloads = material_views.downloads + 1""").params(share, caller(jwt)).update();
        }
        return file;
    }

    @GetMapping("/api/v1/coursework/storage")
    @PreAuthorize("hasAnyRole('TUTOR', 'LEARNER')")
    Usage storage(@AuthenticationPrincipal Jwt jwt) { return quotas.usage(caller(jwt), jwt.getClaimAsString("role")); }

    /** How much an account stores, never what. */
    @GetMapping("/api/v1/coursework/admin/quotas/{accountId}")
    @PreAuthorize("hasRole('ADMIN')")
    Usage quota(@PathVariable UUID accountId, @RequestParam(defaultValue = "TUTOR") String role) { return quotas.usage(accountId, role); }

    @PutMapping("/api/v1/coursework/admin/quotas/{accountId}")
    @PreAuthorize("hasRole('ADMIN')")
    Usage setQuota(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId, @Valid @RequestBody QuotaRequest r) {
        quotas.set(accountId, r.maxBytes(), caller(jwt));
        return quotas.usage(accountId, "TUTOR");
    }

    private PrivateFile content(UUID id) {
        return jdbc.sql("SELECT name, mime, data FROM files WHERE id = ? AND data IS NOT NULL").param(id)
                .query((rs, n) -> new PrivateFile(rs.getString("name"), rs.getString("mime"), rs.getBytes("data"))).optional().orElseThrow(PrivateFile::purged);
    }

    /** shortcut: covers the work with the file, not the time the network takes after it; stream from the database if memory ever runs short. */
    private <T> T limited(Supplier<T> work) {
        try {
            if (!busy.tryAcquire(10, TimeUnit.SECONDS)) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "FILES_BUSY", "Đang có nhiều tệp được gửi. Bạn thử lại sau ít giây");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        try {
            return work.get();
        } finally {
            busy.release();
        }
    }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
