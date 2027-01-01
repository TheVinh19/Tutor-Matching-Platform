-- P14: evidence can be a file as well as a link. The bytes are private, are removed 90 days after the period and its cases are over,
-- and every download is on record. One submission holds up to 5 files, each sent on its own.
ALTER TABLE case_evidence ALTER COLUMN url DROP NOT NULL;
CREATE TABLE case_files (
    id           uuid         PRIMARY KEY,
    evidence_id  bigint       NOT NULL UNIQUE REFERENCES case_evidence (id),
    case_id      uuid         NOT NULL REFERENCES cases (id),
    submitted_by uuid         NOT NULL,
    batch_id     uuid         NOT NULL,
    client_id    uuid         NOT NULL,
    name         varchar(150) NOT NULL,
    mime         varchar(40)  NOT NULL,
    size         integer      NOT NULL CHECK (size > 0),
    data         bytea,
    purged_at    timestamptz,
    CHECK ((data IS NULL) = (purged_at IS NOT NULL)),
    UNIQUE (submitted_by, client_id)
);
CREATE INDEX case_files_case_idx ON case_files (case_id, batch_id);

CREATE TABLE case_file_reads (
    id       bigserial   PRIMARY KEY,
    file_id  uuid        NOT NULL REFERENCES case_files (id),
    actor_id uuid        NOT NULL,
    read_at  timestamptz NOT NULL DEFAULT app_now()
);

-- P11: an admin stops a tutor at risk from taking new periods. Running periods and all money go on.
CREATE TABLE tutor_blocks (
    id          uuid        PRIMARY KEY,
    tutor_id    uuid        NOT NULL,
    reason      text        NOT NULL,
    blocked_by  uuid        NOT NULL,
    blocked_at  timestamptz NOT NULL DEFAULT app_now(),
    lifted_by   uuid,
    lifted_at   timestamptz,
    lift_reason text,
    CHECK ((lifted_at IS NULL) = (lifted_by IS NULL) AND (lifted_at IS NULL) = (lift_reason IS NULL))
);
CREATE UNIQUE INDEX tutor_blocks_open_idx ON tutor_blocks (tutor_id) WHERE lifted_at IS NULL;
