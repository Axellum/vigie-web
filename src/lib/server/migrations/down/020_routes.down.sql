-- Rolls back 020_routes: drops route tables, outbox columns, and route plan limits/modules.
-- Take a dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/020_routes.down.sql
alter table notification_deliveries
	drop column if exists route_occurrence_id,
	drop column if exists payload;

drop table if exists route_alert_occurrences;
drop table if exists route_schedules;
drop table if exists routes;

update plans set limits = limits - 'routes' where code = 'free';
update plans
set modules = array_remove(array_remove(modules, 'route_alerts'), 'route_window_30m')
where code = 'member';

delete from schema_migrations where id = '020_routes';
