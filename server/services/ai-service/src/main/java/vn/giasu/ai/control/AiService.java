package vn.giasu.ai.control;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.giasu.ai.control.AiClient.Options;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiSettings.Config;
import vn.giasu.common.web.ApiException;

/** The only way to the model: {@link #admit} checks the switch and the daily limit, {@link #ask} sends the masked prompt and logs the call. */
@Service
public class AiService {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final String DISABLED = "AI đang tạm tắt, vui lòng thử lại sau.";
    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    enum Status { OK, ERROR, BLOCKED }

    private final AiSettings settings;
    private final AiClient client;
    private final JdbcClient jdbc;

    AiService(AiSettings settings, AiClient client, JdbcClient jdbc) {
        this.settings = settings;
        this.client = client;
        this.jdbc = jdbc;
    }

    /** Takes one of today's uses and returns how many are left; 503 AI_DISABLED or 429 DAILY_LIMIT, both logged as BLOCKED. */
    public int admit(UUID user, AiFeature feature, String prompt) {
        Config c = settings.current();
        if (!c.enabled()) {
            save(user, feature, c, prompt, null, null, Status.BLOCKED, "AI đang tắt");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_DISABLED", DISABLED);
        }
        int limit = c.dailyLimitPerUser();
        // One statement, so two calls at the same moment cannot both take the last use.
        Optional<Integer> used = jdbc.sql("""
                INSERT INTO ai_usage (user_id, usage_date, used) VALUES (?, ?, 1)
                ON CONFLICT (user_id, usage_date) DO UPDATE SET used = ai_usage.used + 1 WHERE ai_usage.used < ? RETURNING used""")
                .params(user, LocalDate.now(ZONE), limit).query(Integer.class).optional();
        if (used.isEmpty()) {
            save(user, feature, c, prompt, null, null, Status.BLOCKED, "Vượt hạn mức " + limit + " lượt/ngày");
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_LIMIT", "Bạn đã dùng hết " + limit + " lượt AI hôm nay, mai hỏi tiếp nhé");
        }
        return limit - used.get();
    }

    /** Empty when the model fails or times out, so the caller can fall back. */
    public Optional<String> ask(UUID user, AiFeature feature, String prompt) {
        Config c = settings.current();
        long start = System.nanoTime();
        try {
            Reply reply = client.complete(PiiMasker.mask(prompt), new Options(c.provider(), c.model(), c.temperature(), c.maxTokens()));
            if (reply == null || reply.text() == null || reply.text().isBlank()) throw new IllegalStateException("Mô hình trả về rỗng");
            save(user, feature, c, prompt, reply, millisSince(start), Status.OK, null);
            return Optional.of(reply.text().strip());
        } catch (RuntimeException e) {
            log.warn("AI call failed: {}", e.getClass().getSimpleName());
            save(user, feature, c, prompt, null, millisSince(start), Status.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    int usedToday(UUID user) {
        return jdbc.sql("SELECT used FROM ai_usage WHERE user_id = ? AND usage_date = ?").params(user, LocalDate.now(ZONE))
                .query(Integer.class).optional().orElse(0);
    }

    private static int millisSince(long start) { return (int) ((System.nanoTime() - start) / 1_000_000); }

    /** A log that cannot be written must not break the feature. */
    private void save(UUID user, AiFeature feature, Config c, String prompt, Reply reply, Integer millis, Status status, String error) {
        String reason = PiiMasker.mask(error);
        try {
            jdbc.sql("""
                    INSERT INTO ai_logs (user_id, feature, provider, model, prompt_masked, response, tokens_in, tokens_out, latency_ms, status, error_message)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(user, feature.name(), c.provider().name(), c.model(), PiiMasker.mask(prompt), reply == null ? null : PiiMasker.mask(reply.text()),
                            reply == null ? null : reply.tokensIn(), reply == null ? null : reply.tokensOut(), millis, status.name(),
                            reason != null && reason.length() > 500 ? reason.substring(0, 500) : reason)
                    .update();
        } catch (DataAccessException e) {
            log.error("AI log not written", e);
        }
    }
}
