-- The alerts Vigie calculates (the rain soon, the gusts and the hail, the aurora, the spots and the ski areas) leave through the
-- outbox of 018 too (ruleAlerts.ts): the notification is queued in the transaction that decides it and pushed after it, so a
-- database lost in between neither sends it twice nor loses it.
-- Rolling back: migrations/down/023_rule_alert_outbox.down.sql.

alter table notification_deliveries
	-- True for the alert of a rule: the matcher of the zones (notify.ts) does not judge whether it is still in force.
	add column from_rule boolean not null default false;

alter table alert_events drop constraint alert_events_outcome_check;
alter table alert_events
	-- 'pending': queued, not sent yet.
	add constraint alert_events_outcome_check
		check (outcome in ('sent', 'quiet', 'capped', 'none', 'failed', 'pending')),
	-- The notification that tells it; none once the outbox forgot it.
	add column delivery_id uuid references notification_deliveries (id) on delete set null;
create index alert_events_delivery on alert_events (delivery_id) where delivery_id is not null;
