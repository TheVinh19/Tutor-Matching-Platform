package vn.giasu.assessment.ai;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.web.ApiException;

/**
 * Work for AI that takes longer than a request may. AI is asked after the caller's commit and with no transaction open; the answer is written in
 * one transaction, and only while the task still runs and is not overdue, so a cancelled or late one changes nothing. Locks: first the task, then the draft.
 */
@Component
public class AiTasks {
    /** What a task works on. At most one runs for each. */
    public enum On {
        DRAFT("draft_id", "đề này"), REPORT("report_id", "báo cáo này"), PRACTICE("practice_id", "đề luyện này"), LIBRARY("library_item_id", "mục này"),
        MISTAKE("analysis_id", "câu này");

        private final String column;
        private final String name;

        On(String column, String name) {
            this.column = column;
            this.name = name;
        }
    }
    /** simulated: sample text, no real model was asked. */
    public record Task(UUID id, UUID draftId, String kind, String status, int requested, int produced, JsonNode result, String errorCode, String message,
                       boolean simulated, OffsetDateTime createdAt, OffsetDateTime finishedAt) {}
    /** produced: how many of the questions asked for. result: what the page shows besides them. */
    public record Outcome(int produced, Map<String, ?> result, String provider, String model) {}

    public record Earlier(UUID task, UUID target) {}

    private static final Logger log = LoggerFactory.getLogger(AiTasks.class);

    private static final String FAIL_OVERDUE = """
            UPDATE ai_tasks SET status = 'FAILED', error_code = 'AI_TIMEOUT', message = 'AI không trả lời kịp. Bạn thử lại nhé', finished_at = clock_timestamp()
            WHERE status = 'RUNNING' AND created_at < clock_timestamp() - interval '5 minutes'""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    /** Not a bean: Spring Boot would then leave out its own executor. */
    private final ExecutorService pool;

    AiTasks(JdbcClient jdbc, JsonMapper json, PlatformTransactionManager txManager, @Value("${assessment.ai.threads:8}") int threads) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = new TransactionTemplate(txManager);
        this.pool = Executors.newFixedThreadPool(threads);
    }

    /** Part of the caller's transaction. The same request sent twice is one task, and `target` has at most one running. */
    public <T> UUID start(UUID owner, UUID clientRequestId, On on, UUID target, String kind, Object request, int requested, Supplier<T> ask,
                          BiFunction<UUID, T, Outcome> write) {
        return startAs(owner, clientRequestId, on, target, kind, request, requested, id -> ask.get(), write);
    }

    /** As start; ask gets the id of the task, which is the operation ai-service counts and logs. */
    public <T> UUID startAs(UUID owner, UUID clientRequestId, On on, UUID target, String kind, Object request, int requested, Function<UUID, T> ask,
                            BiFunction<UUID, T, Outcome> write) {
        UUID id = UUID.randomUUID();
        int added = jdbc.sql("""
                INSERT INTO ai_tasks (id, owner_id, %s, kind, client_request_id, request, requested) VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT DO NOTHING""".formatted(on.column)).params(id, owner, target, kind, clientRequestId, json.writeValueAsString(request), requested).update();
        if (added == 0) {
            return jdbc.sql("SELECT id FROM ai_tasks WHERE owner_id = ? AND client_request_id = ?").params(owner, clientRequestId).query(UUID.class).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "TASK_RUNNING", "AI đang làm một việc cho " + on.name + ". Chờ xong hoặc hủy rồi thử lại"));
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() { pool.execute(() -> run(id, () -> ask.apply(id), write)); }
        });
        return id;
    }

    /** What the request sent under this id works on, if there was one. Something else sent under the same id is refused. */
    public Optional<Earlier> earlier(UUID owner, UUID clientRequestId, On on, Object request) {
        record Found(UUID task, UUID target, boolean same) {}
        return jdbc.sql("SELECT id AS task, " + on.column + " AS target, request = ?::jsonb AS same FROM ai_tasks WHERE owner_id = ? AND client_request_id = ?")
                .params(json.writeValueAsString(request), owner, clientRequestId).query(Found.class).optional().map(f -> {
                    if (!f.same() || f.target() == null) throw new ApiException(HttpStatus.CONFLICT, "REQUEST_ID_REUSED", "Mã yêu cầu này đã dùng cho nội dung khác. Tải lại trang rồi gửi lại nhé");
                    return new Earlier(f.task(), f.target());
                });
    }

    public Task get(UUID id, UUID owner) {
        return jdbc.sql("SELECT * FROM ai_tasks WHERE id = ? AND owner_id = ?").params(id, owner).query((rs, n) -> task(rs)).optional().orElseThrow(AiTasks::notFound);
    }

    public Optional<Task> latest(On on, UUID target) {
        return jdbc.sql("SELECT * FROM ai_tasks WHERE " + on.column + " = ? ORDER BY created_at DESC LIMIT 1").param(target).query((rs, n) -> task(rs)).optional();
    }

    /** The last one of this kind that brought something. */
    public Optional<Task> lastDone(UUID draft, String kind) {
        return jdbc.sql("SELECT * FROM ai_tasks WHERE draft_id = ? AND kind = ? AND status IN ('SUCCEEDED', 'PARTIAL') ORDER BY created_at DESC LIMIT 1")
                .params(draft, kind).query((rs, n) -> task(rs)).optional();
    }

    /** Drops what is still to come; a call already sent counts as a use. A task that is over stays as it is. */
    public Task cancel(UUID id, UUID owner) {
        jdbc.sql("UPDATE ai_tasks SET status = 'CANCELLED', finished_at = clock_timestamp() WHERE id = ? AND owner_id = ? AND status = 'RUNNING'")
                .params(id, owner).update();
        return get(id, owner);
    }

    /** For the tasks nobody works on any more, for example because the service was restarted; run() looks at the time itself. */
    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void failOverdue() { jdbc.sql(FAIL_OVERDUE).update(); }

    /** What tutors wrote to AI and what they took or refused goes after 90 days; the numbers stay, and so do proposals that still wait. */
    @Scheduled(fixedDelayString = "${assessment.retention.delay:3600000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void removeOldTexts() {
        jdbc.sql("DELETE FROM ai_proposals WHERE status <> 'PENDING' AND decided_at < app_now() - interval '90 days'").update();
        jdbc.sql("""
                UPDATE ai_tasks t SET request = '{}' WHERE finished_at < clock_timestamp() - interval '90 days' AND request <> '{}'
                  AND NOT EXISTS (SELECT 1 FROM ai_proposals p WHERE p.task_id = t.id)""").update();
        // The draft for a template: what the tutor wanted of it is in the template by now.
        jdbc.sql("UPDATE ai_tasks SET result = '{}' WHERE library_item_id IS NOT NULL AND finished_at < clock_timestamp() - interval '90 days' AND result <> '{}'").update();
    }

    public static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "Không tìm thấy yêu cầu này"); }

    private <T> void run(UUID id, Supplier<T> ask, BiFunction<UUID, T, Outcome> write) {
        try {
            if (!live(id, "")) return; // cancelled or overdue while it waited for its turn: AI is not asked and no use is taken
            T answer = ask.get();
            tx.executeWithoutResult(t -> {
                if (live(id, " FOR UPDATE")) finish(id, write.apply(id, answer));
            });
        } catch (ApiException e) {
            fail(id, e.code(), e.getMessage(), e.details());
        } catch (RuntimeException e) {
            log.error("AI task {} failed", id, e);
            fail(id, "INTERNAL_ERROR", "Có lỗi khi lưu kết quả của AI. Bạn thử lại nhé", null);
        }
    }

    /** Still running and in time; one that is overdue fails here. The time is read after the lock, which may have had to wait. */
    private boolean live(UUID id, String lock) {
        return jdbc.sql("SELECT status FROM ai_tasks WHERE id = ?" + lock).param(id).query(String.class).single().equals("RUNNING")
                && jdbc.sql(FAIL_OVERDUE + " AND id = ?").param(id).update() == 0;
    }

    private void finish(UUID id, Outcome o) {
        jdbc.sql("""
                UPDATE ai_tasks SET status = CASE WHEN :produced < requested THEN 'PARTIAL' ELSE 'SUCCEEDED' END, produced = :produced, result = :result::jsonb,
                    provider = :provider, model = :model, finished_at = clock_timestamp() WHERE id = :id""")
                .param("produced", o.produced()).param("result", json.writeValueAsString(o.result())).param("provider", o.provider()).param("model", o.model())
                .param("id", id).update();
    }

    private void fail(UUID id, String code, String message, Object details) {
        if (jdbc.sql(FAIL_OVERDUE + " AND id = ?").param(id).update() > 0) return; // too late, whatever went wrong after that
        jdbc.sql("""
                UPDATE ai_tasks SET status = 'FAILED', error_code = ?, message = left(?, 500), result = ?::jsonb, finished_at = clock_timestamp()
                WHERE id = ? AND status = 'RUNNING'""")
                .params(code, message, json.writeValueAsString(details instanceof Map ? details : Map.of()), id).update();
    }

    private Task task(ResultSet rs) throws SQLException {
        return new Task(rs.getObject("id", UUID.class), rs.getObject("draft_id", UUID.class), rs.getString("kind"), rs.getString("status"), rs.getInt("requested"),
                rs.getInt("produced"), json.readTree(rs.getString("result")), rs.getString("error_code"), rs.getString("message"), "MOCK".equals(rs.getString("provider")),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("finished_at", OffsetDateTime.class));
    }
}
