-- Private saved regular routes (is_private = true), pre-departure schedules, alert occurrences,
-- notification outbox payload/route link, and plan limits/modules for route weather alerts.
-- Rolling back: migrations/down/020_routes.down.sql (kept out of the loader on purpose: it deletes data).

create table routes (
	id uuid primary key default gen_random_uuid(),
	user_id uuid references users (id) on delete cascade,
	device_id uuid references app_devices (id) on delete cascade,
	name text not null check (length(name) between 1 and 60),
	profile text not null check (profile in ('car', 'bike', 'foot')),
	waypoints jsonb not null check (jsonb_typeof(waypoints) = 'array' and jsonb_array_length(waypoints) between 2 and 7),
	geom geography(LineString, 4326) not null,
	corridor geography(Polygon, 4326) not null,
	distance_m integer not null check (distance_m > 0),
	nominal_duration_s integer not null check (nominal_duration_s > 0),
	samples jsonb not null check (jsonb_typeof(samples) = 'array' and jsonb_array_length(samples) between 2 and 80),
	is_private boolean not null default true check (is_private = true),
	created_at timestamptz not null default now(),
	updated_at timestamptz not null default now(),
	check ((user_id is null) <> (device_id is null))
);
create index routes_user on routes (user_id) where user_id is not null;
create index routes_device on routes (device_id) where device_id is not null;
create index routes_corridor on routes using gist (corridor);

create table route_schedules (
	id uuid primary key default gen_random_uuid(),
	route_id uuid not null references routes (id) on delete cascade,
	direction text not null check (direction in ('outbound', 'return')),
	enabled boolean not null default true,
	weekdays smallint[] not null check (weekdays <@ array[1,2,3,4,5,6,7]::smallint[] and cardinality(weekdays) >= 1),
	skip_fr_holidays boolean not null default false,
	departure_local_time time not null,
	time_zone text not null default 'Europe/Paris',
	lead_minutes integer not null default 45 check (lead_minutes between 15 and 180),
	rain_enabled boolean not null default true,
	gust_threshold_kmh integer check (gust_threshold_kmh is null or gust_threshold_kmh between 20 and 150),
	hail_enabled boolean not null default true,
	vigilance_min_level text check (vigilance_min_level in ('YELLOW', 'ORANGE', 'RED')),
	suggest_window_30m boolean not null default true,
	allow_during_quiet_hours boolean not null default false,
	created_at timestamptz not null default now(),
	unique (route_id, direction)
);
create index route_schedules_enabled on route_schedules (route_id) where enabled = true;

create table route_alert_occurrences (
	id bigserial primary key,
	schedule_id uuid not null references route_schedules (id) on delete cascade,
	route_id uuid not null references routes (id) on delete cascade,
	direction text not null check (direction in ('outbound', 'return')),
	local_date date not null,
	departure_utc timestamptz not null,
	evaluated_at timestamptz not null default now(),
	attempts integer not null default 1 check (attempts >= 1),
	status text not null check (
		status in ('clear', 'alerted', 'unknown', 'outside', 'quiet', 'capped', 'none', 'failed', 'pending')
	),
	recommended_offset_min smallint,
	summary text,
	unique (route_id, direction, local_date)
);
create index route_alert_occurrences_route on route_alert_occurrences (route_id, evaluated_at desc);

alter table notification_deliveries
	add column if not exists payload jsonb not null default '{}'::jsonb,
	add column if not exists route_occurrence_id bigint references route_alert_occurrences (id) on delete set null;

update plans
set limits = jsonb_set(limits, '{routes}', '1'::jsonb)
where code = 'free' and not (limits ? 'routes');

update plans
set modules = array(select distinct unnest(modules || array['route_alerts', 'route_window_30m']))
where code = 'member';
