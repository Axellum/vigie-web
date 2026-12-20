- Notifications: each comparison of the zones with the alerts in force reads a country's warnings and the hazards again when
  the site's copy is older than half the interval. The copy is kept 120 s from the end of its read, so with the default
  interval of 120 s the copy of one comparison was still kept at the next, and the API was read at one comparison in two: an
  alert could wait 4 minutes on the site instead of 2.
