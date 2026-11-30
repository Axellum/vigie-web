- Alerts on a spot or a ski area, calculated by Vigie (`src/lib/server/spotAlerts.ts`, migration `012_spot_alerts`): the
  good slot of an activity at a surf spot (surf, kite, boat, shore fishing: a "good" verdict of 2 hours or more of daylight),
  told the evening before at 19:00 and in the morning at 07:00, Paris time, each round chosen by the rule, once per slot;
  and the fresh snow coming at the top of a ski area (10 to 30 cm in 48 hours, 15 by default), once per snowfall, never
  at night. One request reads every spot (`/v1/activities/overview`), one every ski area (`/v1/ski/snowfall`, vigie-api
  ADR 0074), whatever the number of rules; a stale, old or unread forecast pauses the rule. The app sets them at
  `/account/app/alerts` and gets the spot or area to open (`VIGIE_SPOT_ALERTS_INTERVAL_S`, 300 s by default).
