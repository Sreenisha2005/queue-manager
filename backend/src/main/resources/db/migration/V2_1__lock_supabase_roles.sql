-- Keep Supabase's public roles out, even if its Data API is switched on by mistake.
--
-- 1. Row-level security on every table in the queue schema, with no policies: a role that is
--    granted access by accident still sees no rows. The app's own database user owns the tables,
--    so it is not affected. Tables added later must switch it on too; SchemaRulesTest checks.
-- 2. Supabase's anon and authenticated roles lose every privilege on the schema. They exist on
--    Supabase but not in the test database, so this runs only where they exist.
--
-- Safe to run again: SchemaRulesTest re-runs this file against a test database that has the roles.

DO $$
DECLARE
  t text;
  r text;
BEGIN
  -- Flyway's own flyway_schema_history is left out: Flyway holds it locked from another
  -- connection while this runs, so altering it here would wait forever. afterMigrate.sql
  -- switches it on once Flyway is done.
  FOR t IN SELECT tablename FROM pg_tables WHERE schemaname = 'queue' AND tablename <> 'flyway_schema_history' LOOP
    EXECUTE format('ALTER TABLE queue.%I ENABLE ROW LEVEL SECURITY', t);
  END LOOP;

  FOREACH r IN ARRAY ARRAY['anon', 'authenticated'] LOOP
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) THEN
      EXECUTE format('REVOKE ALL ON ALL TABLES IN SCHEMA queue FROM %I', r);
      EXECUTE format('REVOKE ALL ON ALL SEQUENCES IN SCHEMA queue FROM %I', r);
      EXECUTE format('REVOKE ALL ON ALL FUNCTIONS IN SCHEMA queue FROM %I', r);
      EXECUTE format('REVOKE ALL ON SCHEMA queue FROM %I', r);
    END IF;
  END LOOP;
END $$;
