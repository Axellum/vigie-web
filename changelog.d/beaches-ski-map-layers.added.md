- Beaches and ski areas on the home map (`Calques`): opt-in WebGL symbol layers for the full beaches catalog
  (`GET /v1/beaches/map` via `/data/beaches.json`, showing off-season grey flags until official surveillance is
  available without guessing) and ski areas with snow-proportional mountain icons (`GET /v1/ski/snow-summary` via
  `/data/ski.json`, showing Météo-France massif snowlines in France and dashed outlines outside coverage), with
  zoom-progressive decluttering, selection cards, and inline summit weather (`?elevation=`).
