- The site says « Il pleut » when the API says the radar measured rain at the place or close to it at most 20 minutes before
  (`wet_now`, ADR 0082, 0100 and 0101 of vigie-api), as the Home Assistant card does, though the steps of the next hour are dry;
  and it waits for the next rain when the radar measured none, though the step of now is wet. The step of now then shows the
  rain measured (the stronger of the place and 1 km around). On the home page, the panel « Ici », the small widget, the tip of a
  town and the page of a mountain.
