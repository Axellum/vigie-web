-- Alerts on the gusts and the hail of the next hours at a saved place (gustAlerts.ts, plan of the alerts, lot 6), from
-- Météo-France's AROME-PI model read through vigie-api `GET /v1/gusts-hail/soon` (ADR 0075 of the API): strong gusts from the
-- threshold the rule asks ('gusts_soon') and hail possible ('hail_soon'). Their place is one of the person's zones, as the rain
-- soon. `last_event_utc` keeps the start of the episode told; `calm_since`, since when the whole forecast has been calm, which
-- arms the rule again after an hour.
alter table alert_rules drop constraint alert_rules_kind_check;
alter table alert_rules
	add constraint alert_rules_kind_check check (
		kind in ('rain_soon', 'activity_slot', 'fresh_snow', 'gusts_soon', 'hail_soon')
	);
alter table alert_rules
	-- The gust told, in km/h (a 15-minute gust of AROME-PI at or above it).
	add column threshold_kmh integer check (threshold_kmh in (60, 70, 80, 90, 100)),
	add column calm_since timestamptz;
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
	);
