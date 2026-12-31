-- The picture the learner had when the request was sent. The tutor sees it only while it is still the learner's picture: after a change
-- it may show another child. Plans from before this migration keep null, so their tutors see initials.
ALTER TABLE plans ADD COLUMN learner_avatar_id uuid;
