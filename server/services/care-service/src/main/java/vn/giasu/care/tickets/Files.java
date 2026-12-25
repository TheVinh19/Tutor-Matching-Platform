package vn.giasu.care.tickets;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.LongConsumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.giasu.care.Caller;
import vn.giasu.care.RateLimits;
import vn.giasu.care.tickets.Tickets.Message;
import vn.giasu.care.tickets.Tickets.Row;
import vn.giasu.common.web.ApiException;

/** Files of a conversation, stored in the database (D-06). No public address: every download checks who may read the request. */
@RestController
public class Files {
    static final int MAX_BYTES = 10 * 1024 * 1024;
    static final int MAX_PER_TICKET = 20;

    private record Stored(UUID ticketId, String name, String mime, byte[] data) {}

    private final Tickets tickets;
    private final TicketDesk desk;
    private final RateLimits limits;
    private final JdbcClient jdbc;
    private final long maxTotal;

    Files(Tickets tickets, TicketDesk desk, RateLimits limits, JdbcClient jdbc, @Value("${care.files.max-total-bytes:2147483648}") long maxTotal) {
        this.tickets = tickets;
        this.desk = desk;
        this.limits = limits;
        this.jdbc = jdbc;
        this.maxTotal = maxTotal;
    }

    /** One file is one message. The same clientId again gives the message already stored. */
    @PostMapping("/api/v1/care/tickets/{id}/files")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR', 'SUPPORT')")
    Message upload(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam UUID clientId, @RequestParam MultipartFile file) throws IOException {
        Caller caller = Caller.of(jwt);
        String name = cleanName(file.getOriginalFilename());
        if (file.getSize() > MAX_BYTES) throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", "Mỗi tệp tối đa 10 MB");
        byte[] data = file.getBytes();
        FileKind kind = FileKind.of(name, data).orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "FILE_TYPE", "Chỉ nhận tệp PDF, JPG hoặc PNG đúng định dạng"));
        LongConsumer store = message -> store(id, caller, message, name, kind, data);
        return tickets.message(caller.support() ? desk.answer(id, caller, clientId, name, false, store) : desk.say(id, caller, clientId, name, store));
    }

    /** Pictures show in the page; a PDF is always a download, so that nothing in it runs under our address. */
    @GetMapping("/api/v1/care/files/{fileId}")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR', 'SUPPORT', 'ADMIN')")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID fileId) {
        Caller caller = Caller.of(jwt);
        UUID ticket = jdbc.sql("SELECT ticket_id FROM ticket_files WHERE id = ?").param(fileId).query(UUID.class).optional().orElseThrow(Files::notFound);
        Row t = tickets.get(ticket);
        if (caller.admin() || caller.support()) TicketDesk.readable(t, caller);
        else if (!t.authorId().equals(caller.id())) throw notFound();
        Stored f = jdbc.sql("SELECT ticket_id, name, mime, data FROM ticket_files WHERE id = ? AND data IS NOT NULL").param(fileId)
                .query((rs, n) -> new Stored(rs.getObject("ticket_id", UUID.class), rs.getString("name"), rs.getString("mime"), rs.getBytes("data"))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.GONE, "FILE_PURGED", "Tệp đã được xóa sau thời hạn lưu"));
        boolean picture = f.mime().startsWith("image/");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.mime())).cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, (picture ? ContentDisposition.inline() : ContentDisposition.attachment()).filename(f.name(), StandardCharsets.UTF_8).build().toString())
                .body(f.data());
    }

    public long usedBytes() { return jdbc.sql("SELECT coalesce(sum(size), 0) FROM ticket_files WHERE purged_at IS NULL").query(Long.class).single(); }

    public long maxTotalBytes() { return maxTotal; }

    /** Inside the transaction that wrote the message, with the request locked. Uploads at the same moment may pass the total by one file each. */
    private void store(UUID ticket, Caller by, long message, String name, FileKind kind, byte[] data) {
        if (jdbc.sql("SELECT count(*) FROM ticket_files WHERE ticket_id = ?").param(ticket).query(Long.class).single() >= MAX_PER_TICKET) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_IN_TICKET", "Mỗi yêu cầu chỉ nhận tối đa " + MAX_PER_TICKET + " tệp");
        }
        if (usedBytes() + data.length > maxTotal) {
            throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "STORAGE_FULL", "Hệ thống tạm hết chỗ lưu tệp. Bạn vẫn nhắn tin được, vui lòng gửi tệp sau.");
        }
        if (!by.support()) limits.hit(RateLimits.Kind.FILE, by.id());
        jdbc.sql("INSERT INTO ticket_files (id, ticket_id, message_id, name, mime, size, data) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), ticket, message, name, kind.mime, data.length, data).update();
    }

    /** The last part of a path, without control characters, at most 150 characters with its ending kept. */
    static String cleanName(String original) {
        String name = original == null ? "" : original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).replaceAll("\\p{C}", "").strip();
        if (name.length() > 150) name = name.substring(0, 140) + name.substring(name.length() - 10);
        return name.isEmpty() ? "tep" : name;
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "Không tìm thấy tệp"); }
}
