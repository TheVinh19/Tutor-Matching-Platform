-- TL-04: AI that drafts lessons and exercises for a tutor. Like PRACTICE, its texts never reach the log (AiService.save).

ALTER TABLE ai_features
    DROP CONSTRAINT ai_features_feature_check,
    ADD CONSTRAINT ai_features_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN', 'MATERIAL',
        'SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ'));
INSERT INTO ai_features (feature, role, daily_limit, max_output_tokens) VALUES ('MATERIAL', 'TUTOR', 20, 8192);

ALTER TABLE ai_logs
    DROP CONSTRAINT ai_logs_feature_check,
    ADD CONSTRAINT ai_logs_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN', 'TEST', 'MATERIAL',
        'SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ'));

ALTER TABLE ai_prompts
    DROP CONSTRAINT ai_prompts_feature_check,
    ADD CONSTRAINT ai_prompts_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN', 'MATERIAL',
        'SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ'));
INSERT INTO ai_prompts (feature, version, guidance, status, note) VALUES ('MATERIAL', 1, '', 'ACTIVE', 'Mặc định, không thêm hướng dẫn');
