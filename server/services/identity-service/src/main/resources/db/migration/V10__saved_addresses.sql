-- Places a learner studies at, to choose from when looking for a tutor or asking for lessons. A plan keeps its own copy (booking study_places),
-- so changing or removing one here changes no plan.
CREATE TABLE saved_addresses (
    id         uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    name       varchar(50) NOT NULL,
    line       varchar(200) NOT NULL,
    detail     varchar(300) NOT NULL DEFAULT '',
    ward       varchar(100) NOT NULL,
    province   varchar(100) NOT NULL,
    lat        double precision NOT NULL CHECK (lat BETWEEN 8 AND 23.5),
    lng        double precision NOT NULL CHECK (lng BETWEEN 102 AND 109.6),
    is_default boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX saved_addresses_by_account ON saved_addresses (account_id, created_at);
CREATE UNIQUE INDEX one_default_address ON saved_addresses (account_id) WHERE is_default;
