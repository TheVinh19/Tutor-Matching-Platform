-- Demo clock: business time = now() + shift. Shift stays 0 outside profile demo (spec 2026-12-10, mục 8).
CREATE TABLE demo_clock (
    id    boolean PRIMARY KEY DEFAULT true CHECK (id),
    shift interval NOT NULL DEFAULT interval '0'
);
INSERT INTO demo_clock DEFAULT VALUES;

CREATE FUNCTION app_now() RETURNS timestamptz LANGUAGE sql STABLE AS $$
    SELECT now() + (SELECT shift FROM demo_clock)
$$;

-- Rows inserted without an explicit time get the business time too.
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT table_name, column_name FROM information_schema.columns
             WHERE table_schema = current_schema() AND column_default = 'now()'
               AND table_name <> 'flyway_schema_history' LOOP -- Flyway holds a lock on its own table while migrating
        EXECUTE format('ALTER TABLE %I ALTER COLUMN %I SET DEFAULT app_now()', c.table_name, c.column_name);
    END LOOP;
END $$;
