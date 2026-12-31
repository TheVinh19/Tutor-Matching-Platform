-- What became of a notice, told to the service that asked for it: deadlines are counted from the delivery (P04, P11, P14).
CREATE TABLE outbox (
    id          uuid        PRIMARY KEY,
    topic       varchar(64) NOT NULL,
    event_key   varchar(64) NOT NULL,
    body        text        NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    sent_at     timestamptz
);
CREATE INDEX outbox_unsent ON outbox (created_at) WHERE sent_at IS NULL;

-- The mail server took the email, and later it came back: an admin saw it in the mailbox. Kept when the email is sent again.
ALTER TABLE deliveries ADD COLUMN returned_at   timestamptz;
ALTER TABLE deliveries ADD COLUMN returned_by   uuid;
ALTER TABLE deliveries ADD COLUMN return_reason varchar(500);
