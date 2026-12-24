-- Rolls back 023_rule_alert_outbox: the alerts of the rules still waiting in the outbox go, as failed. To run when the version of
-- the site from before it is put back: it works on this schema, but would leave these alerts as waiting for good.
-- Take a dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/023_rule_alert_outbox.down.sql
drop index if exists alert_events_delivery;
alter table alert_events drop column if exists delivery_id;
update alert_events set outcome = 'failed' where outcome = 'pending';
alter table alert_events drop constraint if exists alert_events_outcome_check;
alter table alert_events
	add constraint alert_events_outcome_check check (outcome in ('sent', 'quiet', 'capped', 'none', 'failed'));
delete from notification_deliveries where from_rule;
alter table notification_deliveries drop column if exists from_rule;
delete from schema_migrations where id = '023_rule_alert_outbox';
