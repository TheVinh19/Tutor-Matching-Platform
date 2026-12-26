-- Chat and ticket are one support request: a numbered conversation with a status, a person in charge and a reply deadline (P18).

-- Real time under its own name, for signs of connection and lost calls: moving the demo clock must not disconnect everybody.
CREATE FUNCTION real_now() RETURNS timestamptz LANGUAGE sql STABLE AS $$ SELECT now() $$;

ALTER TABLE tickets
    ADD COLUMN no                 bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    ADD COLUMN author_name        varchar(120),
    ADD COLUMN priority           varchar(8) NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('NORMAL', 'HIGH', 'URGENT')),
    ADD COLUMN charge_id          uuid,
    ADD COLUMN case_draft         varchar(2000),
    ADD COLUMN case_confirming_at timestamptz, -- real_now()
    ADD COLUMN case_status        varchar(16),
    ADD COLUMN admin_wait         varchar(8) CHECK (admin_wait IN ('ANSWER', 'CASE')),
    ADD COLUMN resolved_by        uuid,
    ADD COLUMN previous_id        uuid REFERENCES tickets (id),
    ADD COLUMN client_id          uuid UNIQUE,
    ADD COLUMN first_due_at       timestamptz,
    ADD COLUMN reply_due_at       timestamptz,
    ADD COLUMN waiting_since      timestamptz,
    ADD COLUMN closed_at          timestamptz,
    ADD COLUMN author_seen_at     timestamptz, -- real_now()
    ADD COLUMN author_read_id     bigint NOT NULL DEFAULT 0,
    ADD COLUMN staff_read_id      bigint NOT NULL DEFAULT 0,
    ADD COLUMN reopen_count       int NOT NULL DEFAULT 0,
    ADD COLUMN version            int NOT NULL DEFAULT 0;

ALTER TABLE tickets DROP CONSTRAINT tickets_status_check, DROP CONSTRAINT tickets_source_check, DROP CONSTRAINT tickets_category_check;
ALTER TABLE tickets
    ADD CONSTRAINT tickets_status_check CHECK (status IN ('NEW', 'IN_PROGRESS', 'WAITING_USER', 'WAITING_ADMIN', 'RESOLVED', 'CLOSED')),
    ADD CONSTRAINT tickets_source_check CHECK (source IN ('WEB', 'CHAT', 'CHATBOT')),
    -- TUTOR and FEEDBACK are old codes: still read, no longer offered.
    ADD CONSTRAINT tickets_category_check CHECK (category IN ('ACCOUNT', 'PROFILE', 'TUTOR_APPROVAL', 'TUTOR_BOOKING', 'STUDY_PLAN', 'SCHEDULE',
        'CANCEL', 'ABSENCE', 'EXAM', 'PAYMENT', 'REFUND', 'PAYOUT', 'PLATFORM_FEE', 'RANK_EXP', 'DISPUTE', 'VIOLATION', 'AI', 'TECHNICAL', 'OTHER',
        'TUTOR', 'FEEDBACK'));

ALTER TABLE ticket_messages
    ALTER COLUMN author_id DROP NOT NULL, -- empty for SYSTEM
    ADD COLUMN client_id uuid UNIQUE;

-- Internal notes and the audit trail. Kept apart from ticket_messages so that no query for the author can return them.
CREATE TABLE ticket_events (
    id         bigserial   PRIMARY KEY,
    ticket_id  uuid        NOT NULL REFERENCES tickets (id),
    actor_id   uuid,
    action     varchar(16) NOT NULL,
    note       text,
    created_at timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX ticket_events_ticket_idx ON ticket_events (ticket_id, id);

CREATE TABLE support_staff (
    account_id   uuid         PRIMARY KEY,
    name         varchar(254) NOT NULL,
    accepting    boolean      NOT NULL DEFAULT false,
    last_seen_at timestamptz  NOT NULL DEFAULT real_now()
);

CREATE INDEX tickets_queue_idx ON tickets (status, priority, created_at);
CREATE INDEX tickets_assignee_idx ON tickets (assignee_id, status);
CREATE INDEX tickets_case_idx ON tickets (case_id) WHERE case_id IS NOT NULL;
CREATE INDEX ticket_messages_after_idx ON ticket_messages (ticket_id, id);

-- Requests from before. first_due_at stays empty: they do not count towards the late rate.
-- One working day from the upgrade for those waiting for staff, so they are not all late at once.
UPDATE tickets t SET reply_due_at = app_now()
        + CASE extract(isodow FROM app_now() AT TIME ZONE 'Asia/Ho_Chi_Minh') WHEN 6 THEN interval '2 days' ELSE interval '1 day' END
WHERE t.status IN ('NEW', 'IN_PROGRESS')
  AND (SELECT m.author_role FROM ticket_messages m WHERE m.ticket_id = t.id ORDER BY m.id DESC LIMIT 1) IN ('LEARNER', 'TUTOR');
UPDATE tickets SET resolved_by = assignee_id WHERE status = 'RESOLVED';
UPDATE tickets t SET
    author_read_id = coalesce((SELECT max(m.id) FROM ticket_messages m WHERE m.ticket_id = t.id), 0),
    staff_read_id = coalesce((SELECT max(m.id) FROM ticket_messages m WHERE m.ticket_id = t.id AND m.author_role = 'SUPPORT'), 0);
