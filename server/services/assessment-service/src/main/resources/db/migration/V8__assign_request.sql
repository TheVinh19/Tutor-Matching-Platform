-- Made by the browser: the same click sent twice is one exam. Empty for exams assigned before.
ALTER TABLE exams ADD COLUMN client_request_id uuid;
CREATE UNIQUE INDEX exams_request_idx ON exams (tutor_id, client_request_id);
