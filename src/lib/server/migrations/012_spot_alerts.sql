-- Alerts on a surf spot or a ski area (spotAlerts.ts, plan of the alerts, lot 4): the good slot of an activity at a spot
-- ('activity_slot'), told the evening before at 19:00 and in the morning at 07:00 (Paris), and the fresh snow coming at the
-- top of a ski area ('fresh_snow'). Their place is not a zone of the person: it is a spot or a ski area of the API, by its
-- id, with the name and the point the app sent (the spot's or the area's, never the person's).
alter table alert_rules drop constraint alert_rules_kind_check;
alter table alert_rules
	add constraint alert_rules_kind_check check (kind in ('rain_soon', 'activity_slot', 'fresh_snow'));
alter table alert_rules alter column zone_id drop not null;
alter table alert_rules
	add column target_id text,
	add column target_name text,
	add column target_lat double precision,
	add column target_lon double precision,
	-- The activity of a slot rule, and the rounds it asked for.
	add column activity text check (activity in ('surf', 'kite', 'boat', 'shore_fishing')),
	add column evening boolean,
	add column morning boolean,
	-- The fresh snow told, in cm in 48 hours at the top of the area.
	add column threshold_cm integer check (threshold_cm in (10, 15, 20, 30)),
	-- The last round of the slots a rule was decided in (19:00 or 07:00, Paris): a round is done once per rule.
	add column last_round_at timestamptz;
alter table alert_rules
	add constraint alert_rules_place check (
		(kind = 'rain_soon' and zone_id is not null and target_id is null)
		or (kind = 'activity_slot' and zone_id is null and target_id is not null and target_name is not null
			and activity is not null and evening is not null and morning is not null and (evening or morning))
		or (kind = 'fresh_snow' and zone_id is null and target_id is not null and target_name is not null
			and threshold_cm is not null)
	);
create unique index alert_rules_device_target on alert_rules (device_id, kind, target_id, coalesce(activity, ''))
	where device_id is not null and target_id is not null;
create unique index alert_rules_user_target on alert_rules (user_id, kind, target_id, coalesce(activity, ''))
	where user_id is not null and target_id is not null;

-- What a slot or a snowfall told: its end (the slot's, or the last hour with snow) and its amount (the cm of snow).
alter table alert_events add column event_end_utc timestamptz, add column amount real;
