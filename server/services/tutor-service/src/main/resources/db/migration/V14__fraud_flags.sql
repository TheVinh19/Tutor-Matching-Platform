-- P13: signs of cheating with EXP. A flag only asks an admin to look: while it is REVIEWING the EXP of its periods stands still and the tutor's
-- rank does not go up; CONFIRMED takes that EXP back, DISMISSED gives what was held. Money is never touched.
CREATE TABLE fraud_flags (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tutor_id    uuid NOT NULL REFERENCES tutor_profiles (account_id) ON DELETE CASCADE,
    kind        varchar(24) NOT NULL CHECK (kind IN ('SHARED_PHONE', 'SHARED_ACCOUNT', 'DENSE_RENEWALS', 'MANUAL')),
    -- What the sign is about, so that the same one is not raised again after it was dismissed: the kind and the learners. A manual flag has its own id.
    sign        text NOT NULL,
    basis       varchar(1000) NOT NULL,
    status      varchar(12) NOT NULL DEFAULT 'REVIEWING' CHECK (status IN ('REVIEWING', 'CONFIRMED', 'DISMISSED')),
    -- Empty when the system raised it.
    raised_by   uuid,
    created_at  timestamptz NOT NULL DEFAULT app_now()
);
CREATE UNIQUE INDEX fraud_flags_one_review ON fraud_flags (tutor_id, sign) WHERE status = 'REVIEWING';
CREATE INDEX fraud_flags_tutor ON fraud_flags (tutor_id, status);

CREATE TABLE fraud_flag_plans (
    flag_id     uuid NOT NULL REFERENCES fraud_flags (id) ON DELETE CASCADE,
    plan_id     uuid NOT NULL,
    PRIMARY KEY (flag_id, plan_id)
);

-- Every decision, also one that changes an earlier one.
CREATE TABLE fraud_decisions (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    flag_id     uuid NOT NULL REFERENCES fraud_flags (id) ON DELETE CASCADE,
    outcome     varchar(12) NOT NULL CHECK (outcome IN ('CONFIRMED', 'DISMISSED')),
    reason      varchar(1000) NOT NULL,
    actor_id    uuid NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT app_now()
);
CREATE INDEX fraud_decisions_flag ON fraud_decisions (flag_id);

-- The review is of a test period or of one found to be cheating: kept, but not public and not counted. Follows booking and the flags at every sync.
ALTER TABLE reviews ADD COLUMN excluded boolean NOT NULL DEFAULT false;
