- Alerts on strong gusts and hail possible at a place, calculated by Vigie (`src/lib/server/gustAlerts.ts`, migration
  `013_gust_hail_alerts`): a gust at or above the rule's threshold (60 to 100 km/h, 70 by default) or the model's small
  hail in the next 6 hours, from Météo-France's AROME-PI model (metropolitan France and Corsica), told once per episode and
  again only after an hour of calm forecast; never from an unread place or a run older than 2 h 30, never at night (the
  morning tells an episode still ahead). The places are read 100 cells of 0.05° per request (`/v1/gusts-hail/soon`,
  vigie-api ADR 0075); the notification gives the peak, the period, the run of the model and that Vigie calculated it.
  The app sets them at `/account/app/alerts` (`VIGIE_GUST_ALERTS_INTERVAL_S`, 300 s by default).
