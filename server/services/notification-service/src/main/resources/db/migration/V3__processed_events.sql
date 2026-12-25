-- Kafka may deliver an event more than once. Its id is saved here in the transaction that makes the notice, so a copy does nothing.
CREATE TABLE processed_events (
    event_id     uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);
