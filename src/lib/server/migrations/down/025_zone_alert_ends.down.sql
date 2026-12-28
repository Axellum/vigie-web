-- Rolls back 025_zone_alert_ends: a warning missing from a list that was not read is told again when it comes back, as before.
alter table zone_alerts drop column if exists ends_at;
delete from schema_migrations where id = '025_zone_alert_ends';
