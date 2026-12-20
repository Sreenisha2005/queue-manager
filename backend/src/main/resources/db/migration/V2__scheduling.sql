-- The plan: reserved staff time. Only the scheduling module writes here.
--
-- no_double_booking is the real guard against double booking: two active reservations for one
-- stylist can never overlap, whatever the application code does. Ranges include their start and
-- exclude their end, so 14:00-15:00 and 15:00-15:45 do not clash.

-- Supabase keeps extensions in the extensions schema; the connection's search path is
-- "queue, extensions". The embedded test database creates that schema before migrating.
CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA extensions;

CREATE TABLE time_block (
  id             uuid PRIMARY KEY,
  org_id         uuid NOT NULL REFERENCES organization,
  staff_id       uuid NOT NULL,
  during         tstzrange NOT NULL,
  kind           text NOT NULL CHECK (kind IN ('APPOINTMENT', 'TICKET', 'WAIT_LIMIT', 'BREAK')),
  appointment_id uuid,
  active         boolean NOT NULL DEFAULT true,
  UNIQUE (org_id, id),
  CONSTRAINT time_block_staff_fk FOREIGN KEY (org_id, staff_id) REFERENCES staff_member (org_id, id),
  CONSTRAINT time_block_appointment_fk FOREIGN KEY (org_id, appointment_id) REFERENCES appointment (org_id, id),
  CHECK ((kind = 'APPOINTMENT') = (appointment_id IS NOT NULL)),
  CHECK (NOT isempty(during) AND lower_inc(during) AND NOT upper_inc(during)
         AND NOT lower_inf(during) AND NOT upper_inf(during)),
  CONSTRAINT no_double_booking
    EXCLUDE USING gist (staff_id WITH =, during WITH &&) WHERE (active)
);

CREATE UNIQUE INDEX one_active_block_per_appointment
  ON time_block (appointment_id) WHERE active;
