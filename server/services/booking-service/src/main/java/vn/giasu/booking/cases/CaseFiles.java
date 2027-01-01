package vn.giasu.booking.cases;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.booking.plans.Plans;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.PrivateFile;

/** Files handed in as evidence (P14), stored in the database: read by the two parties and staff only, removed 90 days after everything is over. */
@RestController
class CaseFiles {
    private static final Logger log = LoggerFactory.getLogger(CaseFiles.class);
    static final int PER_SUBMISSION = 5;
    static final int PER_PARTY = 30;
    private static final int KEEP_DAYS = 90;

    private record Owner(UUID caseId, UUID learnerId, UUID tutorId) {}
    private record Stored(String name, String mime, byte[] data) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final long maxTotal;

    CaseFiles(JdbcClient jdbc, TransactionTemplate tx, @Value("${booking.files.max-total-bytes:2147483648}") long maxTotal) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.maxTotal = maxTotal;
    }

    /** With the case locked. The same clientId again changes nothing. Uploads to other cases at the same moment may pass the total by one file each. */
    void store(UUID caseId, UUID by, String party, UUID batch, UUID clientId, String note, PrivateFile f) {
        if (count("SELECT count(*) FROM case_files WHERE submitted_by = ? AND client_id = ?", by, clientId) > 0) return;
        if (count("SELECT count(*) FROM case_files WHERE case_id = ? AND submitted_by = ? AND batch_id = ?", caseId, by, batch) >= PER_SUBMISSION) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_FILES", "Mỗi lần nộp tối đa " + PER_SUBMISSION + " tệp");
        }
        if (count("SELECT count(*) FROM case_files WHERE case_id = ? AND submitted_by = ?", caseId, by) >= PER_PARTY) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_IN_CASE", "Mỗi bên nộp tối đa " + PER_PARTY + " tệp cho một vụ việc");
        }
        if (count("SELECT coalesce(sum(size), 0) FROM case_files WHERE purged_at IS NULL") + f.data().length > maxTotal) {
            throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "STORAGE_FULL", "Hệ thống tạm hết chỗ lưu tệp. Bạn vẫn nộp được liên kết");
        }
        long evidence = jdbc.sql("INSERT INTO case_evidence (case_id, submitted_by, party, note, created_at) VALUES (?, ?, ?, ?, app_now()) RETURNING id")
                .params(caseId, by, party, note).query(Long.class).single();
        jdbc.sql("INSERT INTO case_files (id, evidence_id, case_id, submitted_by, batch_id, client_id, name, mime, size, data) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), evidence, caseId, by, batch, clientId, f.name(), f.mime(), f.data().length, f.data()).update();
    }

    @GetMapping("/api/v1/bookings/cases/files/{fileId}")
    @Transactional
    ResponseEntity<byte[]> download(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID fileId) {
        Owner c = jdbc.sql("SELECT c.id AS case_id, c.learner_id, c.tutor_id FROM case_files f JOIN cases c ON c.id = f.case_id WHERE f.id = ?").param(fileId)
                .query(Owner.class).optional().orElseThrow(PrivateFile::notFound);
        String role = jwt.getClaimAsString("role");
        UUID me = Plans.caller(jwt);
        // Not "forbidden": whether a file exists is nobody else's business.
        if (!List.of("ADMIN", "SUPPORT").contains(role) && !me.equals(c.learnerId()) && !me.equals(c.tutorId())) throw PrivateFile.notFound();
        Stored f = jdbc.sql("SELECT name, mime, data FROM case_files WHERE id = ? AND data IS NOT NULL").param(fileId)
                .query((rs, n) -> new Stored(rs.getString("name"), rs.getString("mime"), rs.getBytes("data"))).optional().orElseThrow(PrivateFile::purged);
        jdbc.sql("INSERT INTO case_file_reads (file_id, actor_id) VALUES (?, ?)").params(fileId, me).update();
        return new PrivateFile(f.name(), f.mime(), f.data()).response();
    }

    /** The name, the size and the day stay. Every case of the period is locked first, so an appeal either comes before and keeps the files, or after. */
    @Scheduled(fixedDelayString = "${booking.files.purge-delay:3600000}", initialDelayString = "${booking.files.purge-delay:3600000}")
    void purge() {
        OffsetDateTime over = AppTime.now().minusDays(KEEP_DAYS);
        for (UUID plan : jdbc.sql("SELECT DISTINCT c.plan_id FROM case_files f JOIN cases c ON c.id = f.case_id WHERE f.data IS NOT NULL").query(UUID.class).list()) {
            Integer files = tx.execute(t -> {
                jdbc.sql("SELECT id FROM cases WHERE plan_id = ? ORDER BY id FOR UPDATE").param(plan).query(UUID.class).list();
                return jdbc.sql("""
                        UPDATE case_files SET data = NULL, purged_at = app_now()
                        WHERE data IS NOT NULL AND case_id IN (SELECT id FROM cases WHERE plan_id = :plan)
                          AND EXISTS (SELECT 1 FROM plans p WHERE p.id = :plan AND p.closed_at <= :over
                              AND p.status NOT IN ('REQUESTED', 'PROPOSED', 'CONFIRMED', 'HET_KY_CON_NGHIA_VU'))
                          AND NOT EXISTS (SELECT 1 FROM cases c WHERE c.plan_id = :plan AND (c.status <> 'DECIDED' OR c.decided_at > :over))""")
                        .param("plan", plan).param("over", over).update();
            });
            if (files != null && files > 0) log.info("Removed the content of {} evidence files of plan {}", files, plan);
        }
    }

    private long count(String sql, Object... params) { return jdbc.sql(sql).params(params).query(Long.class).single(); }
}
