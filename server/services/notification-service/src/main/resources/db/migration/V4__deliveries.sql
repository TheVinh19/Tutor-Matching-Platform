-- Real time asked for by name, so no code reads it by mistake where business time is meant.
CREATE FUNCTION real_now() RETURNS timestamptz LANGUAGE sql STABLE AS $$ SELECT now() $$;

-- One row per notice and channel. WEB is delivered the moment the notice is stored. EMAIL waits for the mail server to take it.
-- next_try_at is real_now(), like every wait for another system: when to try again, and while a worker holds the row, until when it does.
-- sent_at is business time, because deadlines are counted from it.
CREATE TABLE deliveries (
    notice_id    uuid        NOT NULL REFERENCES notifications (id) ON DELETE CASCADE,
    channel      varchar(8)  NOT NULL CHECK (channel IN ('WEB', 'EMAIL')),
    recipient_id uuid        NOT NULL,
    status       varchar(8)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempts     int         NOT NULL DEFAULT 0,
    next_try_at  timestamptz,
    sent_at      timestamptz,
    error        varchar(32),
    created_at   timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (notice_id, channel),
    CHECK ((status = 'PENDING') = (next_try_at IS NOT NULL)),
    CHECK ((status = 'SENT') = (sent_at IS NOT NULL))
);
CREATE INDEX deliveries_waiting_idx ON deliveries (next_try_at) WHERE status = 'PENDING';
CREATE INDEX deliveries_status_idx ON deliveries (status, created_at DESC) WHERE channel = 'EMAIL';
