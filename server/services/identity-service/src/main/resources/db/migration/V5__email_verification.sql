ALTER TABLE accounts ADD COLUMN email_verified_at timestamptz;
UPDATE accounts SET email_verified_at = now() WHERE email IS NOT NULL;

CREATE TABLE email_codes (
    account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    purpose varchar(16) NOT NULL CHECK (purpose IN ('VERIFY', 'RESET')),
    code_hash varchar(100) NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    attempts int NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5),
    PRIMARY KEY (account_id, purpose)
);
