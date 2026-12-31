-- What a learner tells about the person who studies, who may be a child: no birth date, school or street address on purpose.
-- Every column is optional; an account without a row has an empty profile.
CREATE TABLE learner_profiles (
    account_id     uuid PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    bio            varchar(500),
    area           varchar(100),
    learner_kind   varchar(8) CHECK (learner_kind IN ('SELF', 'CHILD')),
    student_name   varchar(100),
    grade          smallint CHECK (grade BETWEEN 1 AND 12),
    goal           varchar(500),
    interests      text[] NOT NULL DEFAULT '{}',
    preferred_mode varchar(8) CHECK (preferred_mode IN ('ONLINE', 'OFFLINE')),
    cover_preset   varchar(16),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    CHECK (learner_kind = 'CHILD' OR student_name IS NULL)
);
-- One picture of each kind. A new upload gets a new id, so a browser never shows the old one from its cache.
CREATE TABLE account_photos (
    id         uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    kind       varchar(8) NOT NULL CHECK (kind IN ('AVATAR', 'COVER')),
    data       bytea NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (account_id, kind)
);
