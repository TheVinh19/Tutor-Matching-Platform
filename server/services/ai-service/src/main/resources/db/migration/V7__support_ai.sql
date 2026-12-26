-- P18 (CS-14, CS-17): AI for customer care staff. Four features of the role SUPPORT, each with its own switch, limit and guidance.
-- They always run on the mock provider (AiFeature.mockOnly), whatever ai_config says.

ALTER TABLE ai_features
    DROP CONSTRAINT ai_features_feature_check,
    DROP CONSTRAINT ai_features_role_check,
    ADD CONSTRAINT ai_features_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN',
        'SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ')),
    ADD CONSTRAINT ai_features_role_check CHECK (role IN ('LEARNER', 'TUTOR', 'SUPPORT'));
INSERT INTO ai_features (feature, role, daily_limit, max_output_tokens) VALUES
    ('SUPPORT_REPLY',   'SUPPORT', 100, 2048),
    ('SUPPORT_SUMMARY', 'SUPPORT', 50,  2048),
    ('SUPPORT_TRIAGE',  'SUPPORT', 50,  1024),
    ('SUPPORT_FAQ',     'SUPPORT', 20,  4096);

ALTER TABLE ai_logs
    DROP CONSTRAINT ai_logs_feature_check,
    ADD CONSTRAINT ai_logs_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN', 'TEST',
        'SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ'));

ALTER TABLE ai_prompts
    DROP CONSTRAINT ai_prompts_feature_check,
    ADD CONSTRAINT ai_prompts_feature_check CHECK (feature IN ('CHAT', 'GENERATE', 'EDIT', 'REVIEW', 'REPORT', 'PRACTICE', 'EXPLAIN',
        'SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ'));
INSERT INTO ai_prompts (feature, version, guidance, status, note)
SELECT f, 1, '', 'ACTIVE', 'Mặc định, không thêm hướng dẫn'
FROM unnest(ARRAY['SUPPORT_REPLY', 'SUPPORT_SUMMARY', 'SUPPORT_TRIAGE', 'SUPPORT_FAQ']) f;

-- CS-13 renamed the button that answers kept from before point to.
UPDATE chat_turns SET answer = replace(answer, '"Chuyển CSKH"', '"Gặp nhân viên"') WHERE answer LIKE '%"Chuyển CSKH"%';
