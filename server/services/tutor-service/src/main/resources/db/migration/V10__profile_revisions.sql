-- More to say on a profile, pictures, and edits of an approved profile that wait for review while the approved version stays public.
CREATE TABLE tutor_photos (
    id         uuid        PRIMARY KEY, -- new for every upload, so a picture in use is never overwritten
    account_id uuid        NOT NULL,    -- no foreign key: a new tutor may upload before the first save of the profile
    kind       varchar(8)  NOT NULL CHECK (kind IN ('AVATAR', 'COVER')),
    data       bytea       NOT NULL,
    created_at timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX tutor_photos_account_idx ON tutor_photos (account_id);

ALTER TABLE tutor_profiles
    ADD COLUMN education       text   NOT NULL DEFAULT '',
    ADD COLUMN teaching_method text   NOT NULL DEFAULT '',
    ADD COLUMN languages       text[] NOT NULL DEFAULT '{}',
    ADD COLUMN cover_preset    varchar(16),
    ADD COLUMN avatar_id       uuid REFERENCES tutor_photos (id),
    ADD COLUMN cover_id        uuid REFERENCES tutor_photos (id);

-- Only the fields an admin has to approve; whatever a tutor may change at once is not here, so approving never brings back an old value.
CREATE TABLE profile_revisions (
    id              bigserial    PRIMARY KEY,
    account_id      uuid         NOT NULL REFERENCES tutor_profiles (account_id) ON DELETE CASCADE,
    full_name       varchar(100) NOT NULL,
    bio             text         NOT NULL,
    experience      text         NOT NULL,
    education       text         NOT NULL,
    teaching_method text         NOT NULL,
    avatar_id       uuid         REFERENCES tutor_photos (id) ON DELETE SET NULL,
    cover_id        uuid         REFERENCES tutor_photos (id) ON DELETE SET NULL,
    status          varchar(16)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    reject_reason   text,
    reviewed_by     uuid,
    reviewed_at     timestamptz,
    created_at      timestamptz  NOT NULL DEFAULT app_now()
);
CREATE UNIQUE INDEX profile_revisions_one_pending ON profile_revisions (account_id) WHERE status = 'PENDING';
CREATE INDEX profile_revisions_account_idx ON profile_revisions (account_id, id);

-- item_id of a REVISION: profile_revisions.id.
ALTER TABLE item_decisions DROP CONSTRAINT item_decisions_item_type_check;
ALTER TABLE item_decisions ADD CONSTRAINT item_decisions_item_type_check CHECK (item_type IN ('SUBJECT', 'EVIDENCE', 'VIDEO', 'REVISION'));
