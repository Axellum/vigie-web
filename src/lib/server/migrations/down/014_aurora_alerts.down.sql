-- Rolls back 014_aurora_alerts: the alerts on the aurora go with what they told; the other alerts stay. Take a dump first
-- (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/014_aurora_alerts.down.sql
-- The site then runs the previous version, which knows the rain soon, the slots, the fresh snow, the gusts and the hail.
delete from alert_rules where kind = 'aurora_visible';
alter table alert_rules drop constraint if exists alert_rules_place;
alter table alert_rules
	add constraint alert_rules_place check (
		(kind = 'rain_soon' and zone_id is not null and target_id is null)
		or (kind = 'activity_slot' and zone_id is null and target_id is not null and target_name is not null
			and activity is not null and evening is not null and morning is not null and (evening or morning))
		or (kind = 'fresh_snow' and zone_id is null and target_id is not null and target_name is not null
			and threshold_cm is not null)
		or (kind = 'gusts_soon' and zone_id is not null and target_id is null and threshold_kmh is not null)
		or (kind = 'hail_soon' and zone_id is not null and target_id is null)
	);
alter table alert_rules drop column if exists aurora_level, drop column if exists aurora_night;
alter table alert_rules drop constraint alert_rules_kind_check;
alter table alert_rules
	add constraint alert_rules_kind_check check (
		kind in ('rain_soon', 'activity_slot', 'fresh_snow', 'gusts_soon', 'hail_soon')
	);
delete from schema_migrations where id = '014_aurora_alerts';
