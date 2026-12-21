-- Rolls back 021_zone_alert_threads: each new identifier of a warning is told again, as before.
drop index if exists zone_alerts_thread;
alter table zone_alerts
	drop column if exists thread,
	drop column if exists seen_at;
alter table zones drop column if exists checked_at;
delete from schema_migrations where id = '021_zone_alert_threads';
