-- Runs after every Flyway migrate, once the migrations are done and Flyway has let go of its
-- own table. V2_1 cannot switch row-level security on here: Flyway holds this table locked
-- from another connection while migrations run. Switching it on again is harmless.
ALTER TABLE flyway_schema_history ENABLE ROW LEVEL SECURITY;
