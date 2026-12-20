-- What the apps show after sign-in: the person's own name. A stylist's staff_member row has a
-- name too, but an owner who doesn't cut hair has only this one. No logins existed before
-- staff sign-in, so the column can be required straight away.
ALTER TABLE app_user ADD COLUMN display_name text NOT NULL;
