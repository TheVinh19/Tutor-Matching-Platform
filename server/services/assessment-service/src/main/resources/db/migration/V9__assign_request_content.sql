-- What the browser asked for with client_request_id: the same id with other content is refused instead of answered with the old exam. The columns
-- of the exam cannot tell, because the tutor may move the due time later. Empty for exams assigned before.
ALTER TABLE exams ADD COLUMN client_request text;
