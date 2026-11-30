- An alert on the aurora visible at a place, calculated by Vigie (`src/lib/server/auroraAlerts.ts`, migration
  `014_aurora_alerts`): the API's estimate of the coming night (`/v1/sky/aurora?lat&lon`, its ADR 0013) told when the
  chance at the best hour reaches the rule's level (possible, 20 % or more, by default; or likely, 50 % or more), once per
  night and while half an hour of the best hours is left; never from an estimate that could not be made, not in the
  quiet hours of the night unless the rule asks to wake the person (`night`, « Me réveiller la nuit », off by default).
  The notification gives the best hours, the chance and the sky, and says that it is Vigie's estimate from NOAA's
  forecast Kp, not an official forecast. The places are read once per cell of 0.05° every 15 minutes
  (`VIGIE_AURORA_ALERTS_INTERVAL_S`), from a share of their own (`VIGIE_AURORA_LOOKUPS_PER_DAY`, 2,000 a day by default);
  the app sets them at `/account/app/alerts` (`{kind: "aurora_visible", lat, lon, auroraLevel?, night?}`). The French
  records of processing now list the gusts and the hail too.
