-- Every kind of question (phase 6): one right option, several, true or false, a short answer, an essay. What depends on the kind is in body;
-- see QuestionBody. The columns option_a to option_d and correct stay as they were for reference: only the demo seed still writes them.

-- Two questions have the same key when they ask the same. Upper and lower case differ: 5 mW is not 5 MW. The order of options does not count, except
-- for statements and where the order is fixed. A question on paper has no text here: its place on the page is the key.
CREATE FUNCTION question_key(type text, content text, body jsonb, passage text) RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
    SELECT md5(CASE WHEN jsonb_typeof(body -> 'paper') = 'object'
        THEN concat_ws(chr(31), type, body -> 'paper' ->> 'fileId', body -> 'paper' ->> 'page', body -> 'paper' ->> 'no')
        ELSE concat_ws(chr(31), type, btrim(regexp_replace(normalize(content, NFC), '\s+', ' ', 'g')), btrim(regexp_replace(normalize(passage, NFC), '\s+', ' ', 'g')),
            (SELECT string_agg(o.text, chr(31) ORDER BY CASE WHEN type = 'TRUE_FALSE' OR (body ->> 'fixedOrder')::boolean THEN o.n END, o.text COLLATE "C")
             FROM (SELECT btrim(regexp_replace(normalize(x.value ->> 'text', NFC), '\s+', ' ', 'g')) AS text, x.ordinality AS n
                   FROM jsonb_array_elements(body -> 'options') WITH ORDINALITY x) o)) END)
$$;

CREATE FUNCTION classic_body(a text, b text, c text, d text, correct text) RETURNS jsonb LANGUAGE sql IMMUTABLE AS $$
    SELECT jsonb_build_object('format', 'PLAIN', 'correct', correct, 'fixedOrder', false, 'options', CASE WHEN a IS NULL THEN '[]' ELSE jsonb_build_array(
        jsonb_build_object('id', 'A', 'text', a), jsonb_build_object('id', 'B', 'text', b), jsonb_build_object('id', 'C', 'text', c),
        jsonb_build_object('id', 'D', 'text', d)) END)
$$;

ALTER TABLE questions ADD COLUMN type varchar(16) NOT NULL DEFAULT 'MULTIPLE_CHOICE', ADD COLUMN body jsonb;
ALTER TABLE practice_questions ADD COLUMN type varchar(16) NOT NULL DEFAULT 'MULTIPLE_CHOICE', ADD COLUMN body jsonb;
ALTER TABLE draft_questions ADD COLUMN body jsonb, DROP CONSTRAINT draft_questions_type_check;
ALTER TABLE exam_questions ADD COLUMN body jsonb, DROP CONSTRAINT exam_questions_type_check;

UPDATE questions SET body = classic_body(option_a, option_b, option_c, option_d, correct);
UPDATE practice_questions SET body = classic_body(option_a, option_b, option_c, option_d, correct);
UPDATE draft_questions SET body = CASE type WHEN 'ESSAY' THEN classic_body(NULL, NULL, NULL, NULL, NULL)
    ELSE classic_body(option_a, option_b, option_c, option_d, correct) END;
UPDATE exam_questions SET body = classic_body(option_a, option_b, option_c, option_d, correct);

ALTER TABLE questions ALTER COLUMN body SET NOT NULL,
    ALTER COLUMN option_a DROP NOT NULL, ALTER COLUMN option_b DROP NOT NULL, ALTER COLUMN option_c DROP NOT NULL, ALTER COLUMN option_d DROP NOT NULL,
    ALTER COLUMN correct DROP NOT NULL, DROP CONSTRAINT questions_correct_check,
    ADD CONSTRAINT questions_type_check CHECK (type IN ('MULTIPLE_CHOICE', 'MULTI_SELECT', 'TRUE_FALSE', 'SHORT_ANSWER', 'ESSAY'));
ALTER TABLE practice_questions ALTER COLUMN body SET NOT NULL,
    ALTER COLUMN option_a DROP NOT NULL, ALTER COLUMN option_b DROP NOT NULL, ALTER COLUMN option_c DROP NOT NULL, ALTER COLUMN option_d DROP NOT NULL,
    ALTER COLUMN correct DROP NOT NULL, DROP CONSTRAINT practice_questions_correct_check, DROP CONSTRAINT practice_questions_answer_check,
    ADD CONSTRAINT practice_questions_type_check CHECK (type IN ('MULTIPLE_CHOICE', 'MULTI_SELECT', 'TRUE_FALSE', 'SHORT_ANSWER', 'ESSAY'));
ALTER TABLE draft_questions ALTER COLUMN body SET NOT NULL,
    ALTER COLUMN option_a DROP NOT NULL, ALTER COLUMN option_b DROP NOT NULL, ALTER COLUMN option_c DROP NOT NULL, ALTER COLUMN option_d DROP NOT NULL,
    ALTER COLUMN option_a DROP DEFAULT, ALTER COLUMN option_b DROP DEFAULT, ALTER COLUMN option_c DROP DEFAULT, ALTER COLUMN option_d DROP DEFAULT,
    DROP CONSTRAINT draft_questions_correct_check,
    ADD CONSTRAINT draft_questions_type_check CHECK (type IN ('MULTIPLE_CHOICE', 'MULTI_SELECT', 'TRUE_FALSE', 'SHORT_ANSWER', 'ESSAY'));
ALTER TABLE exam_questions ALTER COLUMN body SET NOT NULL,
    ADD CONSTRAINT exam_questions_type_check CHECK (type IN ('MULTIPLE_CHOICE', 'MULTI_SELECT', 'TRUE_FALSE', 'SHORT_ANSWER', 'ESSAY'));

-- passage: a copy of the text several questions share, so that each can be understood alone.
ALTER TABLE questions ADD COLUMN passage text NOT NULL DEFAULT '', ADD COLUMN passage_format varchar(8) NOT NULL DEFAULT 'PLAIN' CHECK (passage_format IN ('PLAIN', 'RICH'));
ALTER TABLE practice_questions ADD COLUMN passage text NOT NULL DEFAULT '', ADD COLUMN passage_format varchar(8) NOT NULL DEFAULT 'PLAIN' CHECK (passage_format IN ('PLAIN', 'RICH'));
ALTER TABLE exam_questions ADD COLUMN passage text NOT NULL DEFAULT '', ADD COLUMN passage_format varchar(8) NOT NULL DEFAULT 'PLAIN' CHECK (passage_format IN ('PLAIN', 'RICH'));
ALTER TABLE questions ADD COLUMN text_key text GENERATED ALWAYS AS (question_key(type, content, body, passage)) STORED;
ALTER TABLE practice_questions ADD COLUMN text_key text GENERATED ALWAYS AS (question_key(type, content, body, passage)) STORED;
ALTER TABLE exam_questions ADD COLUMN text_key text GENERATED ALWAYS AS (question_key(type, content, body, passage)) STORED;

-- The seeds of the demo bank were written before body.
CREATE FUNCTION questions_classic_body() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.option_a IS NOT NULL THEN NEW.body := classic_body(NEW.option_a, NEW.option_b, NEW.option_c, NEW.option_d, NEW.correct); END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER questions_classic_body BEFORE INSERT OR UPDATE OF option_a, option_b, option_c, option_d, correct ON questions
    FOR EACH ROW EXECUTE FUNCTION questions_classic_body();

-- An answer is one text for every kind, in the letters of the question: 'B', 'AC', 'A1B0', or what was typed.
ALTER TABLE attempt_items ALTER COLUMN answer TYPE text, ALTER COLUMN option_order TYPE varchar(26),
    ADD COLUMN credit  double precision CHECK (credit BETWEEN 0 AND 1), -- what it was worth by itself, empty for an essay
    ADD COLUMN outcome varchar(8) CHECK (outcome IN ('RIGHT', 'PARTIAL', 'WRONG', 'BLANK', 'WAITING'));
ALTER TABLE practice_questions ALTER COLUMN answer TYPE text, ALTER COLUMN option_order TYPE varchar(26);
ALTER TABLE answer_explanations ALTER COLUMN chosen TYPE text;

UPDATE attempt_items i SET credit = CASE WHEN q.type = 'ESSAY' THEN NULL WHEN i.correct THEN 1 ELSE 0 END,
    outcome = CASE WHEN q.type <> 'ESSAY' THEN CASE WHEN i.correct THEN 'RIGHT' WHEN i.answer IS NULL THEN 'BLANK' ELSE 'WRONG' END
        WHEN i.essay_points IS NULL THEN 'WAITING' WHEN i.essay_points = q.max_points THEN 'RIGHT' WHEN i.essay_points > 0 THEN 'PARTIAL'
        WHEN i.answer_text IS NULL THEN 'BLANK' ELSE 'WRONG' END
FROM exam_questions q, attempts a WHERE q.id = i.exam_question_id AND a.id = i.attempt_id AND a.submitted_at IS NOT NULL;
