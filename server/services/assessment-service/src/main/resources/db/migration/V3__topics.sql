-- Topic catalogue (T-01). Questions keep the topic name for display; topic_id is what scores and comparisons group by.

-- Two spellings of one name are the same topic: "Hình học", " hình  HỌC".
CREATE FUNCTION topic_key(text) RETURNS text LANGUAGE sql IMMUTABLE AS $$
    SELECT lower(normalize(regexp_replace(btrim($1), '\s+', ' ', 'g'), NFC))
$$;

-- grade empty = fits every grade of the level. A merged topic is HIDDEN and points straight at the topic that replaced it.
CREATE TABLE topics (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_code varchar(32)  NOT NULL,
    level_code   varchar(32)  NOT NULL,
    grade        smallint     CHECK (grade BETWEEN 1 AND 12),
    name         varchar(100) NOT NULL CHECK (btrim(name) <> ''),
    status       varchar(8)   NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'HIDDEN')),
    merged_into  uuid         REFERENCES topics (id),
    created_at   timestamptz  NOT NULL DEFAULT app_now(),
    CHECK (merged_into IS NULL OR status = 'HIDDEN')
);
CREATE UNIQUE INDEX topics_name_idx ON topics (subject_code, level_code, coalesce(grade, 0), topic_key(name));

ALTER TABLE questions ADD COLUMN topic_id uuid REFERENCES topics (id), ADD COLUMN grade smallint CHECK (grade BETWEEN 1 AND 12);
CREATE INDEX questions_topic_idx ON questions (topic_id);

-- One topic per distinct old name, spelled like the oldest question that used it.
INSERT INTO topics (subject_code, level_code, name)
SELECT DISTINCT ON (subject_code, level_code, topic_key(topic)) subject_code, level_code, regexp_replace(btrim(topic), '\s+', ' ', 'g')
FROM questions ORDER BY subject_code, level_code, topic_key(topic), created_at;
UPDATE questions q SET topic_id = t.id, topic = t.name FROM topics t
WHERE t.subject_code = q.subject_code AND t.level_code = q.level_code AND topic_key(t.name) = topic_key(q.topic);
