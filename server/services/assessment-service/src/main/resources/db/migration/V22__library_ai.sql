-- TL-04: AI writes a draft for a template of the library. The draft stays in the task; the template changes only when the tutor saves it.
ALTER TABLE ai_tasks DROP CONSTRAINT ai_tasks_kind_check;
ALTER TABLE ai_tasks ADD CONSTRAINT ai_tasks_kind_check CHECK (kind IN ('GENERATE', 'ADD', 'REPLACE', 'ADJUST', 'DISTRACTORS', 'EXPLANATION', 'METADATA', 'REVIEW',
    'REPORT', 'PRACTICE', 'MATERIAL'));
ALTER TABLE ai_tasks ADD COLUMN library_item_id uuid REFERENCES library_items (id);
CREATE UNIQUE INDEX ai_tasks_one_running_item_idx ON ai_tasks (library_item_id) WHERE status = 'RUNNING';
CREATE INDEX ai_tasks_item_idx ON ai_tasks (library_item_id, created_at DESC);
