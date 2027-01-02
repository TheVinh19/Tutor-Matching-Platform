-- watch: the tutor asked to see when the learner left the page during an attempt. The learner is told before starting.
ALTER TABLE exams ADD COLUMN watch boolean NOT NULL DEFAULT false;

-- For the tutor to read, nothing is concluded from it. client_id: made by the browser, so sending again adds nothing.
-- device_at: by the clock of the learner's device, empty when that clock is far off.
CREATE TABLE attempt_events (
    attempt_id  uuid        NOT NULL REFERENCES attempts (id),
    client_id   uuid        NOT NULL,
    kind        varchar(16) NOT NULL CHECK (kind IN ('HIDDEN', 'SHOWN', 'FULLSCREEN_LEFT', 'OFFLINE', 'ONLINE')),
    device_at   timestamptz,
    received_at timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (attempt_id, client_id)
);

-- seconds: how long the question stood in the middle of the screen, counted up by each browser tab, so the largest number of a tab is the right one.
CREATE TABLE attempt_times (
    attempt_id uuid        NOT NULL REFERENCES attempts (id),
    tab_id     varchar(40) NOT NULL,
    position   integer     NOT NULL,
    seconds    integer     NOT NULL CHECK (seconds >= 0),
    updated_at timestamptz NOT NULL DEFAULT app_now(),
    PRIMARY KEY (attempt_id, tab_id, position)
);
