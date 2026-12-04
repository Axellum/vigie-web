- Android app: notification touches always refresh the targeted place even when cached (`FLAG_ACTIVITY_SINGLE_TOP` and
  `singleTop` launch mode), resume refreshes stale or failed reads after 90 s, warning screens evaluate expirations against
  the current wall clock without turning stale or offline caches green, and removing or unstarring a place syncs gusts, hail,
  and aurora alerts.
