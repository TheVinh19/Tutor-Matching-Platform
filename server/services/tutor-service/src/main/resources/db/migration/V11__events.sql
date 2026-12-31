-- Events for other services (topic tutor.events), written with the change they report and sent by common-core OutboxRelay.
-- Times here are real, not demo-clock, times: they only say whether and when Kafka got the event.
-- tutor-service only sends, so there is no processed_events table.
CREATE TABLE outbox (
    id         uuid        PRIMARY KEY,
    topic      varchar(64) NOT NULL,
    event_key  varchar(64) NOT NULL,
    body       text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    sent_at    timestamptz
);
CREATE INDEX outbox_unsent ON outbox (created_at) WHERE sent_at IS NULL;
