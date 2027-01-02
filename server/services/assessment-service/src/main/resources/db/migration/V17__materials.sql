-- Library items given to a class (phase 5.2). COURSE: the class with its renewals, PLAN: one period, SESSION: one lesson.
-- due_at: when it is to be released, worked out from mode and the lesson, and again whenever the lesson changes. Empty: nobody knows yet.
CREATE TABLE material_shares (
    id             uuid        PRIMARY KEY,
    batch_id       uuid        NOT NULL, -- made by the browser: the same click sent twice shares once
    tutor_id       uuid        NOT NULL,
    learner_id     uuid        NOT NULL,
    item_id        uuid        NOT NULL REFERENCES library_items (id),
    version_id     uuid        NOT NULL REFERENCES item_versions (id),
    scope          varchar(8)  NOT NULL CHECK (scope IN ('COURSE', 'PLAN', 'SESSION')),
    course_id      uuid        NOT NULL,
    plan_id        uuid        REFERENCES class_plans (plan_id),
    session_id     uuid        REFERENCES class_sessions (session_id),
    mode           varchar(16) NOT NULL CHECK (mode IN ('PRIVATE', 'NOW', 'AT', 'BEFORE_SESSION', 'ON_START', 'AFTER_SESSION')),
    release_at     timestamptz,
    offset_minutes int         NOT NULL DEFAULT 0 CHECK (offset_minutes BETWEEN 0 AND 43200),
    can_download   boolean     NOT NULL,
    due_at         timestamptz,
    released_at    timestamptz,
    stopped_reason varchar(20) CHECK (stopped_reason IN ('CLASS_ENDED', 'SESSION_CANCELLED')),
    revoked_at     timestamptz,
    created_at     timestamptz NOT NULL DEFAULT app_now(),
    CHECK ((scope = 'COURSE') = (plan_id IS NULL)),
    CHECK ((scope = 'SESSION') = (session_id IS NOT NULL)),
    CHECK (mode IN ('PRIVATE', 'NOW', 'AT') OR scope = 'SESSION'),
    CHECK ((mode = 'AT') = (release_at IS NOT NULL)),
    UNIQUE NULLS NOT DISTINCT (batch_id, item_id, course_id, plan_id, session_id)
);
CREATE INDEX material_shares_course_idx ON material_shares (course_id);
CREATE INDEX material_shares_learner_idx ON material_shares (learner_id) WHERE released_at IS NOT NULL AND revoked_at IS NULL;
CREATE INDEX material_shares_version_idx ON material_shares (version_id);
CREATE INDEX material_shares_item_idx ON material_shares (item_id);
CREATE INDEX material_shares_due_idx ON material_shares (due_at) WHERE released_at IS NULL AND stopped_reason IS NULL AND due_at IS NOT NULL;

CREATE TABLE material_views (
    share_id        uuid        PRIMARY KEY REFERENCES material_shares (id),
    learner_id      uuid        NOT NULL,
    opens           int         NOT NULL DEFAULT 0,
    downloads       int         NOT NULL DEFAULT 0,
    first_opened_at timestamptz,
    last_opened_at  timestamptz,
    read_at         timestamptz, -- the learner said so; nothing is concluded from opening
    starred         boolean     NOT NULL DEFAULT false
);
