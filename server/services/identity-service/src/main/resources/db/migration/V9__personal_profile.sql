-- More to say on a personal profile. Birth date and school were left out of V8 on purpose; since 2026-12-31 people may enter them,
-- always optional, and no address gives them to anyone but the account holder (WORKSPACE-REDESIGN-PLAN.md, 16.5 and 16.6).
-- birth_date: of the account holder, never of the child they rent a tutor for.
ALTER TABLE accounts ADD COLUMN birth_date date CHECK (birth_date >= DATE '1900-01-01');
-- school: of the person who studies, like grade.
ALTER TABLE learner_profiles
    ADD COLUMN headline varchar(120),
    ADD COLUMN hobbies  varchar(200),
    ADD COLUMN school   varchar(120);
