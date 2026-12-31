-- One line a tutor writes about themselves, and the year they began to teach: a year stays right, a number of years does not.
-- Both are shown to everyone, so they are part of what an admin approves.
ALTER TABLE tutor_profiles
    ADD COLUMN headline       varchar(120) NOT NULL DEFAULT '',
    ADD COLUMN teaching_since smallint CHECK (teaching_since >= 1970);
ALTER TABLE profile_revisions
    ADD COLUMN headline       varchar(120) NOT NULL DEFAULT '',
    ADD COLUMN teaching_since smallint CHECK (teaching_since >= 1970);
