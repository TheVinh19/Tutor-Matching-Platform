-- The browser names every choice. After a lost reply this tells its own earlier choice from the same letter chosen on another device.
-- Empty for answers saved before.
ALTER TABLE attempt_items ADD COLUMN answer_id varchar(40);
