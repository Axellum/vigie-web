-- Alerts on criteria (rainAlerts.ts): calculated by Vigie from a forecast, never an official warning. A rule belongs to an
-- account or to a device of the app, and watches one of its zones; the first kind is the rain that is about to start
-- ('rain_soon'). What a rule keeps between two runs is what tells a new shower from the same one: since when the place
-- has been read dry, the start of the last shower told, and when the rain was last read (an unread place is paused).
create table alert_rules (
	id uuid primary key,
	user_id uuid references users (id) on delete cascade,
	device_id uuid references app_devices (id) on delete cascade,
	zone_id uuid not null references zones (id) on delete cascade,
	kind text not null check (kind in ('rain_soon')),
	-- How long before the rain starts it is told.
	lead_minutes integer not null default 15 check (lead_minutes between 5 and 60),
	created_at timestamptz not null default now(),
	-- The last run that looked at the rule, what it read ('ok', 'outside', 'unknown': never dry), and the time of the last
	-- reading that was 'ok'.
	checked_at timestamptz,
	status text check (status in ('ok', 'outside', 'unknown')),
	read_at timestamptz,
	-- Since when every reading said there was no rain in sight; null while it rains, while rain is in sight, or after a
	-- reading that was not 'ok' (unknown is not dry).
	dry_since timestamptz,
	-- The start of the last shower told (or kept quiet), so that a forecast that moves is not told again.
	last_event_utc timestamptz,
	last_sent_at timestamptz,
	check ((user_id is null) <> (device_id is null)),
	unique (zone_id, kind)
);
create index alert_rules_user on alert_rules (user_id);
create index alert_rules_device on alert_rules (device_id);

-- What the rules told, 30 days: one row per rule and event. Rows told together to one owner share `told_at`: they are one
-- notification (the ceiling of a day counts notifications).
create table alert_events (
	id bigserial primary key,
	rule_id uuid not null references alert_rules (id) on delete cascade,
	user_id uuid references users (id) on delete cascade,
	device_id uuid references app_devices (id) on delete cascade,
	kind text not null,
	-- The start of the rain told, the source of the reading and when it was read (the API's `generated_utc`).
	event_utc timestamptz not null,
	source text,
	read_utc timestamptz,
	max_mm_h real,
	told_at timestamptz not null,
	-- 'sent' (to at least one device), 'quiet' (quiet hours), 'capped' (the ceiling of the day reached), 'none' (no device
	-- or no push service), 'failed' (every device failed).
	outcome text not null check (outcome in ('sent', 'quiet', 'capped', 'none', 'failed')),
	unique (rule_id, event_utc)
);
create index alert_events_user on alert_events (user_id, told_at desc);
create index alert_events_device on alert_events (device_id, told_at desc);
