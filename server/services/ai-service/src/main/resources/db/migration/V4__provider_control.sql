-- Who reaches a real provider and what it costs (plan T-17). A real provider that is already set keeps running for test accounts only.

-- has_minors: some users are under 18, which the terms of most providers restrict. daily_cost_limit_usd empty = no limit.
ALTER TABLE ai_config
    ADD COLUMN rollout              varchar(13)  NOT NULL DEFAULT 'TEST_ACCOUNTS' CHECK (rollout IN ('TEST_ACCOUNTS', 'EVERYONE')),
    ADD COLUMN has_minors           boolean      NOT NULL DEFAULT true,
    ADD COLUMN daily_cost_limit_usd numeric(8,2) CHECK (daily_cost_limit_usd > 0);

-- One row for each save by an admin. Never holds an API key: those are not in the database.
CREATE TABLE ai_config_history (
    id         bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    snapshot   jsonb       NOT NULL,
    changed_by uuid        NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now()
);

-- What the terms of a provider say about users under 18, as an admin read them. Confirmed: an admin says Lumi meets them.
CREATE TABLE ai_provider_rules (
    provider     varchar(20)   PRIMARY KEY CHECK (provider IN ('OPENAI', 'GEMINI', 'CLAUDE', 'MOCK')),
    minors_rule  varchar(16)   NOT NULL CHECK (minors_rule IN ('NOT_ALLOWED', 'GUARDIAN_CONSENT', 'SAFEGUARDS', 'NONE')),
    terms_url    varchar(500),
    reviewed_on  date,
    note         varchar(1000),
    confirmed_by uuid,
    confirmed_at timestamptz,
    CHECK ((confirmed_by IS NULL) = (confirmed_at IS NULL))
);
INSERT INTO ai_provider_rules (provider, minors_rule, terms_url, reviewed_on, note) VALUES
    ('GEMINI', 'NOT_ALLOWED', 'https://aistudio.google.com/docs/terms', '2026-12-25',
     'Người dùng API từ 18 tuổi; không dùng trong ứng dụng hướng tới hoặc có thể được người dưới 18 tuổi truy cập. Gói miễn phí dùng nội dung để cải thiện sản phẩm.'),
    ('OPENAI', 'GUARDIAN_CONSENT', 'https://openai.com/policies/services-agreement/', '2026-12-25',
     'Mục 3.3(c): người chưa thành niên chỉ được dùng khi cha mẹ hoặc người giám hộ đồng ý.'),
    ('CLAUDE', 'SAFEGUARDS', 'https://support.claude.com/en/articles/9307344-responsible-use-of-anthropic-s-models-guidelines-for-organizations-serving-minors',
     '2026-12-25', 'Được phục vụ người dưới 18 tuổi khi có xác minh tuổi, lọc nội dung, giám sát và báo rõ đang nói chuyện với AI.'),
    ('MOCK', 'NONE', NULL, NULL, NULL);

-- Accounts that reach the real provider while it is not open to everyone. The admin who adds one confirms it belongs to an adult.
CREATE TABLE ai_test_accounts (
    account_id uuid        PRIMARY KEY,
    added_by   uuid        NOT NULL,
    added_at   timestamptz NOT NULL DEFAULT now()
);

-- ADULT: is 18 or older. GUARDIAN: a parent or guardian agrees for the child who uses the account.
CREATE TABLE ai_consents (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id   uuid        NOT NULL,
    kind         varchar(8)  NOT NULL CHECK (kind IN ('ADULT', 'GUARDIAN')),
    text_version varchar(20) NOT NULL,
    agreed_at    timestamptz NOT NULL DEFAULT now(),
    revoked_at   timestamptz
);
CREATE UNIQUE INDEX ai_consents_open_idx ON ai_consents (account_id) WHERE revoked_at IS NULL;

-- Entered by an admin. The price of a call is the newest one in force on its day.
CREATE TABLE ai_model_prices (
    provider               varchar(20)   NOT NULL CHECK (provider IN ('OPENAI', 'GEMINI', 'CLAUDE')),
    model                  varchar(100)  NOT NULL,
    input_usd_per_million  numeric(10,4) NOT NULL CHECK (input_usd_per_million >= 0),
    output_usd_per_million numeric(10,4) NOT NULL CHECK (output_usd_per_million >= 0),
    effective_from         date          NOT NULL,
    PRIMARY KEY (provider, model, effective_from)
);

-- Added up after each call and not from ai_logs, because a log row can be lost and the daily limit must still hold.
CREATE TABLE ai_daily_cost (
    usage_date date          PRIMARY KEY,
    cost_usd   numeric(14,8) NOT NULL
);
