- Watching from home: a home machine reads the public API, site and home page every 3 minutes and rings ntfy directly
  if the rented server falls; it and Home Assistant push heartbeats to Gatus, which rings if either stops
  (`deploy/home/`).
