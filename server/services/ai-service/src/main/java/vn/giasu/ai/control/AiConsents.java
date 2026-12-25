package vn.giasu.ai.control;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Each person's own word on the AI terms, needed once a real provider is open to everyone. Consents taken back are kept as evidence. */
@Component
class AiConsents {
    /** Changes with the text: a consent holds only for the text the person read. */
    static final String TEXT_VERSION = "2026-12";
    static final List<String> TEXT = List.of(
            "Một số chức năng của Lumi gửi nội dung bạn nhập, câu hỏi trong đề và số liệu học tập theo chủ đề tới dịch vụ AI bên ngoài: Google Gemini, OpenAI hoặc Anthropic Claude.",
            "Email, số điện thoại và số CCCD được che trước khi gửi. Bạn không ghi tên thật, trường học hay địa chỉ của học sinh vào nội dung.",
            "Câu trả lời của AI có thể sai. Gia sư kiểm tra nội dung trước khi dùng cho bài kiểm tra; câu hỏi tự luyện không có người duyệt.",
            "Bạn rút lại đồng ý được bất cứ lúc nào trong trang Hồ sơ. Khi đó các chức năng AI dừng, phần còn lại của Lumi vẫn dùng bình thường.");

    /** GUARDIAN: a parent or guardian agrees for the child who uses the account. */
    enum Kind { ADULT, GUARDIAN }
    record Consent(Kind kind, OffsetDateTime agreedAt) {}

    private final JdbcClient jdbc;

    AiConsents(JdbcClient jdbc) { this.jdbc = jdbc; }

    Optional<Consent> find(UUID account) {
        return jdbc.sql("SELECT kind, agreed_at FROM ai_consents WHERE account_id = ? AND text_version = ? AND revoked_at IS NULL").params(account, TEXT_VERSION)
                .query(Consent.class).optional();
    }

    @Transactional
    void agree(UUID account, Kind kind) {
        // One at a time per account, so that two clicks do not meet the unique index.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 2))").param(account.toString()).query((rs, i) -> 0).single();
        revoke(account);
        jdbc.sql("INSERT INTO ai_consents (account_id, kind, text_version) VALUES (?, ?, ?)").params(account, kind.name(), TEXT_VERSION).update();
    }

    void revoke(UUID account) {
        jdbc.sql("UPDATE ai_consents SET revoked_at = now() WHERE account_id = ? AND revoked_at IS NULL").param(account).update();
    }
}
