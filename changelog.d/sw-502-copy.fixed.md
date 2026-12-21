- Service worker: serve the kept copy of a page when the front answers 502 or 504 (such as during a deployment), if
  that copy is less than five minutes old, instead of showing the error page; `/data/*` and an older copy get the error.
