-- Rolls back 013_gust_hail_alerts: the alerts on gusts and hail go with what they told; the rain soon, the slots and the fresh
-- snow stay. Take a dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/013_gust_hail_alerts.down.sql
-- The site then runs the previous version, which knows only the rain soon, the slots and the fresh snow.
delete from alert_rules where kind in ('gusts_soon', 'hail_soon');
alter table alert_rules drop constraint if exists alert_rules_place;
alter table alert_rules
	add constraint alert_rules_place check (
		(kind = 'rain_soon' and zone_id is not null and target_id is null)
		or (kind = 'activity_slot' and zone_id is null and target_id is not null and target_name is not null
			and activity is not null and evening is not null and morning is not null and (evening or morning))
		or (kind = 'fresh_snow' and zone_id is null and target_id is not null and target_name is not null
			and threshold_cm is not null)
	);
alter table alert_rules drop column if exists threshold_kmh, drop column if exists calm_since;
alter table alert_rules drop constraint alert_rules_kind_check;
alter table alert_rules
	add constraint alert_rules_kind_check check (kind in ('rain_soon', 'activity_slot', 'fresh_snow'));
delete from schema_migrations where id = '013_gust_hail_alerts';
