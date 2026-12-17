-- Mock escrow partner. Charges: what the learner pays on the partner's page. Commands: hold / refund orders from the platform.
CREATE TABLE charges (
    charge_id        uuid PRIMARY KEY,
    amount           bigint NOT NULL CHECK (amount > 0),
    expires_at       timestamptz NOT NULL,
    return_url       text NOT NULL,
    webhook_url      text NOT NULL,
    status           varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PAID', 'FAILED')),
    provider_ref     varchar(32) UNIQUE,
    paid_amount      bigint,
    paid_at          timestamptz,
    -- What the partner does with the next hold order of this charge: confirm it, refuse it, or hold but confirm late.
    hold_mode        varchar(8) NOT NULL DEFAULT 'OK' CHECK (hold_mode IN ('OK', 'REJECT', 'LATE')),
    -- Paid, but the payment webhook is held back until "Gửi xác nhận" on the page.
    webhook_held     boolean NOT NULL DEFAULT false,
    created_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE commands (
    command_id   uuid PRIMARY KEY,
    kind         varchar(16) NOT NULL CHECK (kind IN ('HOLD', 'REFUND_CHARGE')),
    charge_id    uuid NOT NULL REFERENCES charges (charge_id),
    amount       bigint NOT NULL,
    result       varchar(16) NOT NULL CHECK (result IN ('OK', 'REJECTED')),
    webhook_url  text NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- Demo clock of the platform, mirrored so paid_at is on the same time line as the app (spec mục 8).
CREATE TABLE demo_clock (id boolean PRIMARY KEY DEFAULT true CHECK (id), shift_ms bigint NOT NULL DEFAULT 0);
INSERT INTO demo_clock DEFAULT VALUES;
