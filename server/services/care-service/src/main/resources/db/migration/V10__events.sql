-- booking.events already applied (common-core ProcessedEvents). care-service only consumes, so there is no outbox table.
CREATE TABLE processed_events (
    event_id     uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);
