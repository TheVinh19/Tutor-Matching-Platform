-- Where a period is studied in person. Rows are only added, never changed, so each one is the copy both parties agreed to.
CREATE TABLE study_places (
    id           uuid             PRIMARY KEY,
    plan_id      uuid             NOT NULL REFERENCES plans (id) ON DELETE CASCADE,
    line         varchar(200)     NOT NULL,
    detail       varchar(300)     NOT NULL DEFAULT '',
    ward         varchar(100)     NOT NULL,
    province     varchar(100)     NOT NULL,
    lat          double precision NOT NULL,
    lng          double precision NOT NULL,
    -- How far the tutor was from it, and whether they said they travel that far, when it was sent. Empty: the tutor had set no range.
    straight_km  int,
    within_range boolean,
    created_at   timestamptz      NOT NULL DEFAULT app_now()
);
CREATE INDEX study_places_plan_idx ON study_places (plan_id, created_at);

-- place_id of a plan: where its lessons in person are from now on. A session keeps its own, so a lesson already taught stays where it was.
-- Empty in person: agreed before places were kept; the learner can add one like a change of place.
ALTER TABLE plans ADD COLUMN place_id uuid REFERENCES study_places (id);
ALTER TABLE sessions ADD COLUMN place_id uuid REFERENCES study_places (id);
ALTER TABLE slot_changes ADD COLUMN to_place_id uuid REFERENCES study_places (id);

-- The learner asks to study somewhere else, the tutor answers within 24 hours or before the first lesson it changes (MAP04).
CREATE TABLE place_changes (
    id             uuid        PRIMARY KEY,
    plan_id        uuid        NOT NULL REFERENCES plans (id),
    requested_by   uuid        NOT NULL,
    to_place_id    uuid        NOT NULL REFERENCES study_places (id),
    effective_from date        NOT NULL,
    status         varchar(16) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'CANCELLED')),
    decline_reason text,
    expires_at     timestamptz NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT app_now(),
    decided_at     timestamptz
);
CREATE UNIQUE INDEX place_changes_one_pending_idx ON place_changes (plan_id) WHERE status = 'PENDING';
CREATE INDEX place_changes_plan_idx ON place_changes (plan_id, created_at);

-- What an accepted change did, with where each lesson was before (MAP05).
CREATE TABLE place_change_items (
    change_id    uuid NOT NULL REFERENCES place_changes (id),
    session_id   uuid NOT NULL REFERENCES sessions (id),
    old_place_id uuid REFERENCES study_places (id),
    PRIMARY KEY (change_id, session_id)
);

-- PLACE: the tutor could not find the address or it was not safe there. Nobody is penalised until an admin has judged it (AT01).
ALTER TABLE cases DROP CONSTRAINT cases_kind_check;
ALTER TABLE cases ADD CONSTRAINT cases_kind_check CHECK (kind IN ('DISPUTE', 'TUTOR_ABSENT', 'MAKEUP', 'PLACE'));
