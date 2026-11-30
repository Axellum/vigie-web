-- Alerts on the aurora visible at a saved place (auroraAlerts.ts, plan of the alerts, lot 6), from Vigie's estimate of the
-- coming night read through vigie-api `GET /v1/sky/aurora?lat&lon` (the API's ADR 0013): the chance at the best hour of the
-- night, clouds included when they are known, at or above the level the rule asks ('possible': 20 % or more; 'likely': 50 %
-- or more). Its place is one of the person's zones, as the rain, the gusts and the hail. `last_event_utc` keeps the end of the
-- night told: a night is told once. `aurora_night`: the rule may ring in the quiet hours of the night (« Me réveiller la
-- nuit »); otherwise it waits for the morning, as the other alerts.
alter table alert_rules drop constraint alert_rules_kind_check;
alter table alert_rules
	add constraint alert_rules_kind_check check (
		kind in ('rain_soon', 'activity_slot', 'fresh_snow', 'gusts_soon', 'hail_soon', 'aurora_visible')
	);
alter table alert_rules
	-- The level told, in the API's words.
	add column aurora_level text check (aurora_level in ('possible', 'likely')),
	add column aurora_night boolean;
alter table alert_rules drop constraint alert_rules_place;
alter table alert_rules
	add constraint alert_rules_place check (
		(kind = 'rain_soon' and zone_id is not null and target_id is null)
		or (kind = 'activity_slot' and zone_id is null and target_id is not null and target_name is not null
			and activity is not null and evening is not null and morning is not null and (evening or morning))
		or (kind = 'fresh_snow' and zone_id is null and target_id is not null and target_name is not null
			and threshold_cm is not null)
		or (kind = 'gusts_soon' and zone_id is not null and target_id is null and threshold_kmh is not null)
		or (kind = 'hail_soon' and zone_id is not null and target_id is null)
		or (kind = 'aurora_visible' and zone_id is not null and target_id is null and aurora_level is not null
			and aurora_night is not null)
	);
