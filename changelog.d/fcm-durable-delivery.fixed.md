- Official warning notifications now queue deliveries outside database transactions,
  retry transient Firebase and Web Push failures with backoff and `Retry-After` until expiry,
  recover pending sends after a restart, and only remove devices on permanent token errors.
