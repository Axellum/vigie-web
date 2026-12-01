- Android app, Accueil: the home page of the Home Assistant card of 1 December. In France the head has the clock of the
  place and its date; now is a column with four gauges beside it (wind and its compass, pressure and its trend on a dial,
  humidity in a drop, air in a ring); a band of the sky draws the course of the sun with sunrise, sunset, the length of
  the day, the UV and the moon. A storm forecast by AROME takes the place of the rain tile; after a dry hour the tile says
  the next rain of AROME-PI, its amount and its quarter hours. The hours go to 72 and the days to 14, a finger scrolls
  them; their rain is small columns in the colours of the radar (its scale in the title of the days), with the clouds by
  level and a dotted line of the light. The widgets keep their drawing. Needs a Vigie API with `rain_hourly`,
  `sky_hourly` and the storms of the point for the 14 days, the light and the bolts
  (without them, the rain and the sky of the days come from the 72 hours of `hourly`).
