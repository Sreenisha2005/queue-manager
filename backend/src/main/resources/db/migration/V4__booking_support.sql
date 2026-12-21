-- What booking needs beyond the plan: a timeline of who did what, and keys that stop a
-- double-tap or a retried request from making two bookings.

-- Who did what and when. Only ever added to: an UPDATE is refused by the trigger below.
-- DELETE stays possible, because expired demo salons must be removable as a whole.
CREATE TABLE history_entry (
  id            uuid PRIMARY KEY,
  org_id        uuid NOT NULL REFERENCES organization,
  occurred_at   timestamptz NOT NULL,
  actor_kind    text NOT NULL CHECK (actor_kind IN ('CUSTOMER', 'EMPLOYEE', 'OWNER', 'SYSTEM')),
  -- A login is not owned by one salon (see V1), so this reference has no org_id.
  actor_user_id uuid REFERENCES app_user,
  action        text NOT NULL,
  -- What the entry is about: an appointment, a ticket, ... Any kind, so no foreign key.
  subject_id    uuid NOT NULL,
  details       jsonb NOT NULL DEFAULT '{}',
  UNIQUE (org_id, id),
  CHECK ((actor_kind IN ('EMPLOYEE', 'OWNER')) = (actor_user_id IS NOT NULL))
);

CREATE INDEX history_entry_subject ON history_entry (org_id, subject_id, occurred_at);

CREATE FUNCTION history_entry_is_append_only() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'history entries are never changed';
END $$;

CREATE TRIGGER history_entry_no_update
  BEFORE UPDATE ON history_entry
  FOR EACH ROW EXECUTE FUNCTION history_entry_is_append_only();

-- One row per request key. Inserted first in a booking's transaction, so a simultaneous request
-- with the same key waits for the first one and then returns its booking. The appointment is
-- inserted later in the same transaction, so its foreign key is checked at commit.
CREATE TABLE idempotency_key (
  org_id         uuid NOT NULL REFERENCES organization,
  key            uuid NOT NULL,
  -- A hash of the request's details, so a key reused for a different request is refused.
  request_hash   text NOT NULL,
  appointment_id uuid NOT NULL,
  created_at     timestamptz NOT NULL,
  PRIMARY KEY (org_id, key),
  CONSTRAINT idempotency_key_appointment_fk FOREIGN KEY (org_id, appointment_id)
    REFERENCES appointment (org_id, id) DEFERRABLE INITIALLY DEFERRED
);

-- The same lock as V2_1, for these new tables: row-level security with no policies, and no
-- privileges at all for Supabase's public roles (which exist only on Supabase).
ALTER TABLE history_entry ENABLE ROW LEVEL SECURITY;
ALTER TABLE idempotency_key ENABLE ROW LEVEL SECURITY;

DO $$
DECLARE
  r text;
BEGIN
  FOREACH r IN ARRAY ARRAY['anon', 'authenticated'] LOOP
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) THEN
      EXECUTE format('REVOKE ALL ON queue.history_entry, queue.idempotency_key FROM %I', r);
      EXECUTE format('REVOKE ALL ON FUNCTION queue.history_entry_is_append_only() FROM %I', r);
    END IF;
  END LOOP;
END $$;
