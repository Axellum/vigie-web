-- When the warnings of a country could not be read, whole or at all, a warning told before is not over for being missing from the
-- list: its thread (021) is seen again until its own end, `ends_at`, the latest its bulletins gave. Null for a row from before.
-- Rolling back: migrations/down/025_zone_alert_ends.down.sql.
alter table zone_alerts add column ends_at timestamptz;
