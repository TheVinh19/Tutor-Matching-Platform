-- Notices this service asks notification-service for (common-core Outbox), saved in the transaction of the change they are about.
CREATE TABLE outbox (
    id          uuid        PRIMARY KEY,
    topic       varchar(64) NOT NULL,
    event_key   varchar(64) NOT NULL,
    body        text        NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    sent_at     timestamptz
);
CREATE INDEX outbox_unsent ON outbox (created_at) WHERE sent_at IS NULL;
