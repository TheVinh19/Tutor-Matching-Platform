ALTER TABLE accounts ADD COLUMN facebook_subject varchar(128) UNIQUE;
ALTER TABLE email_codes DROP CONSTRAINT email_codes_purpose_check;
ALTER TABLE email_codes ADD CONSTRAINT email_codes_purpose_check CHECK (purpose IN ('VERIFY', 'RESET', 'FACEBOOK'));
