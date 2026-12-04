-- Durable outbox for official zone and app-place notifications (notify.ts): decouples alert matching
-- from FCM and Web Push network I/O, retries transient failures with Retry-After and backoff until the
-- alert expires, and recovers pending or interrupted sends after a restart.

alter table zone_alerts drop constraint zone_alerts_outcome_check;
alter table zone_alerts
	add constraint zone_alerts_outcome_check
	check (outcome in ('sent', 'quiet', 'baseline', 'none', 'failed', 'pending'));

create index if not exists zone_alerts_device
	on zone_alerts (device_id, matched_at desc)
	where device_id is not null;

create table notification_deliveries (
	id uuid primary key default gen_random_uuid(),
	user_id uuid references users (id) on delete cascade,
	device_id uuid references app_devices (id) on delete cascade,
	-- Stable recipient key ('u:<user_id>' or 'd:<device_id>') for unique constraint and upserts.
	recipient_key text not null,
	alert_key text not null,
	level text not null check (level in ('YELLOW', 'ORANGE', 'RED')),
	title text not null,
	body text not null,
	url text not null,
	tag text not null,
	place text,
	-- push_subscriptions.id values that already succeeded for this delivery, skipped on retry.
	succeeded_targets uuid[] not null default '{}',
	status text not null default 'pending'
		check (status in ('pending', 'sending', 'sent', 'failed', 'expired', 'cancelled')),
	attempts integer not null default 0 check (attempts >= 0),
	next_retry_at timestamptz not null default now(),
	expires_at timestamptz not null,
	claimed_at timestamptz,
	last_error text,
	created_at timestamptz not null default now(),
	updated_at timestamptz not null default now(),
	sent_at timestamptz,
	check ((user_id is null) <> (device_id is null)),
	unique (recipient_key, alert_key, level)
);

create index notification_deliveries_due
	on notification_deliveries (next_retry_at, created_at)
	where status in ('pending', 'sending');

create index notification_deliveries_expires
	on notification_deliveries (expires_at)
	where status in ('pending', 'sending');

create index notification_deliveries_cleanup
	on notification_deliveries (updated_at)
	where status in ('sent', 'failed', 'expired', 'cancelled');
