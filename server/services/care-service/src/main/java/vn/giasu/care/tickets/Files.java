package vn.giasu.care.tickets;

import java.util.UUID;
import java.util.function.LongConsumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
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
import vn.giasu.common.web.PrivateFile;

/** Files of a conversation, stored in the database (D-06). No public address: every download checks who may read the request. */
@RestController
public class Files {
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
    Message upload(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestParam UUID clientId, @RequestParam MultipartFile file) {
        Caller caller = Caller.of(jwt);
        PrivateFile f = PrivateFile.of(file);
        LongConsumer store = message -> store(id, caller, message, f);
        return tickets.message(caller.support() ? desk.answer(id, caller, clientId, f.name(), false, store) : desk.say(id, caller, clientId, f.name(), store));
    }

    @GetMapping("/api/v1/care/files/{fileId}")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR', 'SUPPORT', 'ADMIN')")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID fileId) {
        Caller caller = Caller.of(jwt);
        UUID ticket = jdbc.sql("SELECT ticket_id FROM ticket_files WHERE id = ?").param(fileId).query(UUID.class).optional().orElseThrow(PrivateFile::notFound);
        Row t = tickets.get(ticket);
        if (caller.admin() || caller.support()) TicketDesk.readable(t, caller);
        else if (!t.authorId().equals(caller.id())) throw PrivateFile.notFound();
        Stored f = jdbc.sql("SELECT ticket_id, name, mime, data FROM ticket_files WHERE id = ? AND data IS NOT NULL").param(fileId)
                .query((rs, n) -> new Stored(rs.getObject("ticket_id", UUID.class), rs.getString("name"), rs.getString("mime"), rs.getBytes("data"))).optional()
                .orElseThrow(PrivateFile::purged);
        return new PrivateFile(f.name(), f.mime(), f.data()).response();
    }

    public long usedBytes() { return jdbc.sql("SELECT coalesce(sum(size), 0) FROM ticket_files WHERE purged_at IS NULL").query(Long.class).single(); }

    public long maxTotalBytes() { return maxTotal; }

    /** Inside the transaction that wrote the message, with the request locked. Uploads at the same moment may pass the total by one file each. */
    private void store(UUID ticket, Caller by, long message, PrivateFile f) {
        if (jdbc.sql("SELECT count(*) FROM ticket_files WHERE ticket_id = ?").param(ticket).query(Long.class).single() >= MAX_PER_TICKET) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_IN_TICKET", "Mỗi yêu cầu chỉ nhận tối đa " + MAX_PER_TICKET + " tệp");
        }
        if (usedBytes() + f.data().length > maxTotal) {
            throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "STORAGE_FULL", "Hệ thống tạm hết chỗ lưu tệp. Bạn vẫn nhắn tin được, vui lòng gửi tệp sau.");
        }
        if (!by.support()) limits.hit(RateLimits.Kind.FILE, by.id());
        jdbc.sql("INSERT INTO ticket_files (id, ticket_id, message_id, name, mime, size, data) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), ticket, message, f.name(), f.mime(), f.data().length, f.data()).update();
    }
}
