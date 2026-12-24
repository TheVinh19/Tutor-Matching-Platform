-- Name of the account holder, for learners only: a tutor's name lives in tutor-service, where an admin reviews it. Empty for older accounts.
ALTER TABLE accounts ADD COLUMN full_name varchar(100);
