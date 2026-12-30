-- What the learner's profile said when the request was sent: the tutor reads this copy, never the profile itself, so a later change
-- (another child, another name) does not reach old plans. Plans from before this migration stay empty: their learners were promised
-- that nobody else sees the name they typed.
ALTER TABLE plans
    ADD COLUMN learner_name text,
    ADD COLUMN learner_kind varchar(10),
    ADD COLUMN student_name text,
    ADD COLUMN grade        int,
    ADD COLUMN goal         text,
    ADD COLUMN area         text;
