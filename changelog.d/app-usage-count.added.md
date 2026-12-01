- How many phones use the Android app, without knowing which: once a UTC day, the app and its widgets each say hello
  to `/account/app/hello` with the platform, the app's version and the surface, and the site adds one to that day's
  count (migration 017). No token, secret or address is kept; the address only limits the hellos in memory for an hour.
  `scripts/usage.mjs` prints the phones of each day; the About and Privacy pages say so.
