-- Every time staff look up business data of the author of a request, also when it is refused (P18).
CREATE TABLE support_access_log (
    id         bigserial   PRIMARY KEY,
    staff_id   uuid        NOT NULL,
    staff_role varchar(8)  NOT NULL,
    ticket_id  uuid        NOT NULL REFERENCES tickets (id),
    resource   varchar(16) NOT NULL,
    target     varchar(100),
    allowed    boolean     NOT NULL,
    created_at timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX support_access_log_ticket_idx ON support_access_log (ticket_id, id);
CREATE INDEX support_access_log_staff_idx ON support_access_log (staff_id, id);
