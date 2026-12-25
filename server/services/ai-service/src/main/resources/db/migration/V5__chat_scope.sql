-- Assistant (plan T-13): what kind of answer each question got, and every source it was answered from.
-- ANSWERED: from a source. NO_DATA: about the platform, nothing to answer from. OUT_OF_SCOPE: not about the platform. UNSURE: could not be told apart.
ALTER TABLE chat_turns
    ADD COLUMN scope   varchar(12) CHECK (scope IN ('ANSWERED', 'NO_DATA', 'OUT_OF_SCOPE', 'UNSURE')),
    ADD COLUMN sources jsonb NOT NULL DEFAULT '[]';
UPDATE chat_turns SET scope = CASE WHEN matched THEN 'ANSWERED' ELSE 'NO_DATA' END,
    sources = CASE WHEN matched THEN jsonb_build_array(jsonb_build_object('type', source_type, 'ref', source_ref, 'title', source_ref)) ELSE '[]' END;
ALTER TABLE chat_turns ALTER COLUMN scope SET NOT NULL, DROP COLUMN matched, DROP COLUMN source_type, DROP COLUMN source_ref, DROP COLUMN score;
