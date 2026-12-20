-- Salons, the people who work in them, and their customers.
--
-- Every table except organization and app_user carries org_id and UNIQUE (org_id, id), and every
-- reference to another business table includes org_id, so a row can never point into another salon.
-- Row-level security is switched on for all of them in V2_1.

CREATE TABLE organization (
  id       uuid PRIMARY KEY,
  slug     text NOT NULL UNIQUE,
  name     text NOT NULL,
  currency char(3) NOT NULL
);

CREATE TABLE branch (
  id        uuid PRIMARY KEY,
  org_id    uuid NOT NULL REFERENCES organization,
  name      text NOT NULL,
  time_zone text NOT NULL,
  UNIQUE (org_id, id)
);

CREATE TABLE opening_hours (
  id        uuid PRIMARY KEY,
  org_id    uuid NOT NULL REFERENCES organization,
  branch_id uuid NOT NULL,
  weekday   smallint NOT NULL CHECK (weekday BETWEEN 1 AND 7),
  opens     time NOT NULL,
  closes    time NOT NULL,
  UNIQUE (org_id, id),
  FOREIGN KEY (org_id, branch_id) REFERENCES branch (org_id, id),
  CHECK (closes > opens)
);

-- A login. Not owned by one salon: the same person could work for two.
CREATE TABLE app_user (
  id            uuid PRIMARY KEY,
  email         text NOT NULL,
  password_hash text NOT NULL
);
CREATE UNIQUE INDEX app_user_email_unique ON app_user (lower(email));

CREATE TABLE membership (
  id      uuid PRIMARY KEY,
  org_id  uuid NOT NULL REFERENCES organization,
  user_id uuid NOT NULL REFERENCES app_user,
  role    text NOT NULL CHECK (role IN ('OWNER', 'EMPLOYEE')),
  UNIQUE (org_id, id),
  UNIQUE (org_id, user_id)
);

CREATE TABLE staff_member (
  id           uuid PRIMARY KEY,
  org_id       uuid NOT NULL REFERENCES organization,
  branch_id    uuid NOT NULL,
  user_id      uuid,
  display_name text NOT NULL,
  active       boolean NOT NULL DEFAULT true,
  UNIQUE (org_id, id),
  FOREIGN KEY (org_id, branch_id) REFERENCES branch (org_id, id),
  -- A stylist who signs in must be a member of the same salon.
  FOREIGN KEY (org_id, user_id) REFERENCES membership (org_id, user_id)
);

CREATE TABLE service (
  id           uuid PRIMARY KEY,
  org_id       uuid NOT NULL REFERENCES organization,
  name         text NOT NULL,
  duration_min integer NOT NULL CHECK (duration_min > 0),
  buffer_min   integer NOT NULL DEFAULT 0 CHECK (buffer_min >= 0),
  price_minor  bigint NOT NULL CHECK (price_minor >= 0),
  active       boolean NOT NULL DEFAULT true,
  UNIQUE (org_id, id)
);

CREATE TABLE staff_skill (
  org_id     uuid NOT NULL REFERENCES organization,
  staff_id   uuid NOT NULL,
  service_id uuid NOT NULL,
  PRIMARY KEY (org_id, staff_id, service_id),
  FOREIGN KEY (org_id, staff_id) REFERENCES staff_member (org_id, id),
  FOREIGN KEY (org_id, service_id) REFERENCES service (org_id, id)
);

CREATE TABLE shift (
  id       uuid PRIMARY KEY,
  org_id   uuid NOT NULL REFERENCES organization,
  staff_id uuid NOT NULL,
  weekday  smallint NOT NULL CHECK (weekday BETWEEN 1 AND 7),
  starts   time NOT NULL,
  ends     time NOT NULL,
  UNIQUE (org_id, id),
  FOREIGN KEY (org_id, staff_id) REFERENCES staff_member (org_id, id),
  CHECK (ends > starts)
);

CREATE TABLE customer (
  id     uuid PRIMARY KEY,
  org_id uuid NOT NULL REFERENCES organization,
  name   text NOT NULL,
  email  text,
  phone  text,
  UNIQUE (org_id, id)
);

CREATE TABLE appointment (
  id                 uuid PRIMARY KEY,
  org_id             uuid NOT NULL REFERENCES organization,
  branch_id          uuid NOT NULL,
  customer_id        uuid NOT NULL,
  service_id         uuid NOT NULL,
  requested_staff_id uuid,
  price_minor        bigint NOT NULL CHECK (price_minor >= 0),
  currency           char(3) NOT NULL,
  duration_min       integer NOT NULL CHECK (duration_min > 0),
  buffer_min         integer NOT NULL CHECK (buffer_min >= 0),
  status             text NOT NULL DEFAULT 'CONFIRMED' CHECK (status IN ('CONFIRMED', 'CANCELLED', 'NO_SHOW')),
  checked_in_at      timestamptz,
  version            integer NOT NULL DEFAULT 0,
  created_at         timestamptz NOT NULL,
  UNIQUE (org_id, id),
  FOREIGN KEY (org_id, branch_id) REFERENCES branch (org_id, id),
  FOREIGN KEY (org_id, customer_id) REFERENCES customer (org_id, id),
  FOREIGN KEY (org_id, service_id) REFERENCES service (org_id, id),
  FOREIGN KEY (org_id, requested_staff_id) REFERENCES staff_member (org_id, id)
);
