-- Rolls back 018_notification_outbox: the delivery outbox goes, and pending zone alerts revert to failed.
-- Take a dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/018_notification_outbox.down.sql
drop table if exists notification_deliveries;
drop index if exists zone_alerts_device;
update zone_alerts set outcome = 'failed' where outcome = 'pending';
alter table zone_alerts drop constraint if exists zone_alerts_outcome_check;
alter table zone_alerts
	add constraint zone_alerts_outcome_check
	check (outcome in ('sent', 'quiet', 'baseline', 'none', 'failed'));
delete from schema_migrations where id = '018_notification_outbox';
