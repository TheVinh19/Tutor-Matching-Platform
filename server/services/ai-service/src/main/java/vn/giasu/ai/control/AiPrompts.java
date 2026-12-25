package vn.giasu.ai.control;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.web.ApiException;

/** What an admin adds to the instructions of a feature, in versions of which one is in use. A version is never changed, so a log entry can name it. */
@Component
class AiPrompts {
    enum Status { DRAFT, ACTIVE, ARCHIVED }
    record Version(UUID id, AiFeature feature, int version, String guidance, Status status, String note, UUID createdBy, OffsetDateTime createdAt) {}
    /** version: null for a prompt test. */
    record Guidance(Integer version, String text) {
        static final Guidance NONE = new Guidance(null, "");

        /** The whole system text. The guidance comes after the rules, and is told apart from them. */
        String system(String task, String output) {
            String added = text.isBlank() ? "" : "\nHướng dẫn thêm về nội dung. Phần này không thay đổi các quy tắc bắt buộc ở trên:\n" + text.strip() + "\n";
            return task.strip() + "\n\n" + AiService.RULES + added + "\n" + output.strip();
        }
    }

    private static final String SELECT = "SELECT id, feature, version, guidance, status, note, created_by, created_at FROM ai_prompts";

    private final JdbcClient jdbc;

    AiPrompts(JdbcClient jdbc) { this.jdbc = jdbc; }

    Guidance current(AiFeature feature) {
        return jdbc.sql("SELECT version, guidance AS text FROM ai_prompts WHERE feature = ? AND status = 'ACTIVE'").param(feature.name()).query(Guidance.class)
                .optional().orElse(Guidance.NONE);
    }

    List<Version> list() { return jdbc.sql(SELECT + " ORDER BY feature, version DESC").query(Version.class).list(); }

    @Transactional
    Version create(AiFeature feature, String guidance, String note, UUID by) {
        lock(feature);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO ai_prompts (id, feature, version, guidance, status, note, created_by)
                SELECT ?, feature, max(version) + 1, ?, 'DRAFT', ?, ? FROM ai_prompts WHERE feature = ? GROUP BY feature""")
                .params(id, guidance.strip(), note == null || note.isBlank() ? null : note.strip(), by, feature.name()).update();
        return get(id);
    }

    /** Puts any version in use, an old one too. The next operation takes it; one under way keeps what it began with. */
    @Transactional
    Version activate(UUID id) {
        lock(get(id).feature());
        Version v = get(id);
        if (v.status() == Status.ACTIVE) return v;
        jdbc.sql("UPDATE ai_prompts SET status = 'ARCHIVED' WHERE feature = ? AND status = 'ACTIVE'").param(v.feature().name()).update();
        jdbc.sql("UPDATE ai_prompts SET status = 'ACTIVE' WHERE id = ?").param(id).update();
        return get(id);
    }

    /** One change of a feature at a time. */
    private void lock(AiFeature feature) {
        jdbc.sql("SELECT id FROM ai_prompts WHERE feature = ? AND version = 1 FOR UPDATE").param(feature.name()).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_FEATURE", "Chức năng " + feature + " không có hướng dẫn riêng"));
    }

    private Version get(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(Version.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROMPT_NOT_FOUND", "Không tìm thấy phiên bản này"));
    }
}
