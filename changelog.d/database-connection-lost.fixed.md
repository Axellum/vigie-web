- A connection to the accounts' database lost in the middle of a transaction no longer stops the site (seen in a test, never in
  service). What was under way fails for the one who asked it, nothing stays half written, and the next request finds a
  connection. The fault is in the PostgreSQL driver: `npm ci` now corrects it (`scripts/patch-postgres.mjs`).
