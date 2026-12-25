-- What the author thinks of the support given. Unrelated to tutor reviews; only the admin reads the comments and attitude reports.
CREATE TABLE ticket_ratings (
    ticket_id    uuid          PRIMARY KEY REFERENCES tickets (id),
    stars        smallint      NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment      varchar(1000) NOT NULL DEFAULT '',
    bad_attitude boolean       NOT NULL DEFAULT false,
    unresolved   boolean       NOT NULL DEFAULT false,
    created_at   timestamptz   NOT NULL DEFAULT app_now(),
    updated_at   timestamptz   NOT NULL DEFAULT app_now()
);
