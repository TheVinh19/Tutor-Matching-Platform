-- Private files of a support request (P14: PDF, JPG, PNG up to 10 MB). One file is one message, written in the same transaction.
CREATE TABLE ticket_files (
    id         uuid         PRIMARY KEY,
    ticket_id  uuid         NOT NULL REFERENCES tickets (id),
    message_id bigint       NOT NULL UNIQUE REFERENCES ticket_messages (id),
    name       varchar(200) NOT NULL,
    mime       varchar(32)  NOT NULL CHECK (mime IN ('application/pdf', 'image/jpeg', 'image/png')),
    size       int          NOT NULL,
    data       bytea,
    purged_at  timestamptz, -- content removed after the retention period, name and size kept
    created_at timestamptz  NOT NULL DEFAULT app_now()
);
CREATE INDEX ticket_files_ticket_idx ON ticket_files (ticket_id);
