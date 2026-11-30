-- Rolls back 012_spot_alerts: the alerts on spots and ski areas go with what they told; the rain soon stays. Take a dump first
-- (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/012_spot_alerts.down.sql
-- The site then runs the previous version, which knows only the rain soon.
delete from alert_rules where kind <> 'rain_soon';
alter table alert_events drop column if exists event_end_utc, drop column if exists amount;
drop index if exists alert_rules_device_target;
drop index if exists alert_rules_user_target;
alter table alert_rules drop constraint if exists alert_rules_place;
alter table alert_rules
	drop column if exists target_id,
	drop column if exists target_name,
	drop column if exists target_lat,
	drop column if exists target_lon,
	drop column if exists activity,
	drop column if exists evening,
	drop column if exists morning,
	drop column if exists threshold_cm,
	drop column if exists last_round_at;
alter table alert_rules alter column zone_id set not null;
alter table alert_rules drop constraint alert_rules_kind_check;
alter table alert_rules add constraint alert_rules_kind_check check (kind in ('rain_soon'));
delete from schema_migrations where id = '012_spot_alerts';
