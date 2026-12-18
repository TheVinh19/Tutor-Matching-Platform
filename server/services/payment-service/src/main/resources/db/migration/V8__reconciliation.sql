-- Daily comparison of Lumi's book with the partner and SePay (spec 2026-12-10, mục 4.3).

-- One row per day and source, replaced when the day is compared again. FAILED: the other side did not answer, tried again by itself.
CREATE TABLE reconciliations (
    day      date NOT NULL,
    source   varchar(16) NOT NULL CHECK (source IN ('PARTNER', 'SEPAY', 'LEDGER')),
    status   varchar(16) NOT NULL CHECK (status IN ('OK', 'MISMATCH', 'FAILED', 'SKIPPED')),
    checked  int NOT NULL DEFAULT 0,
    ran_at   timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (day, source)
);

-- What does not match. Closed by a later comparison that finds nothing, or by an admin with a note.
CREATE TABLE reconciliation_issues (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    day          date NOT NULL,
    source       varchar(16) NOT NULL CHECK (source IN ('PARTNER', 'SEPAY', 'LEDGER')),
    -- MISSING_HERE: they have it, Lumi does not. BALANCE: the ledger and the records differ, ref is the state.
    kind         varchar(16) NOT NULL CHECK (kind IN ('MISSING_HERE', 'MISSING_THERE', 'AMOUNT', 'STATUS', 'BALANCE')),
    ref          varchar(64) NOT NULL,
    ours         bigint,
    theirs       bigint,
    detail       text NOT NULL DEFAULT '',
    found_at     timestamptz NOT NULL DEFAULT app_now(),
    resolved_at  timestamptz,
    resolved_by  uuid,
    note         text NOT NULL DEFAULT ''
);
CREATE UNIQUE INDEX reconciliation_issues_open ON reconciliation_issues (source, kind, ref) WHERE resolved_at IS NULL;

-- The finance pages read by time and by person.
CREATE INDEX ledger_entries_at ON ledger_entries (at);
CREATE INDEX receipts_paid_at ON receipts (paid_at);
CREATE INDEX refunds_created_at ON refunds (created_at);
