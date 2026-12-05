- Notification dispatch loop (`hooks.server.ts`, `notify.ts`) and Android overview cache (`VigieParser`,
  `VigieRepository`): skip idle outbox write transactions via a read-only probe, run the 15 s retry timer only
  when push is enabled, avoid concurrent dispatch overlap from the match loop, terminate deliveries cleanly if a
  device disappears mid-flight, and validate `/v1/activities/overview` JSON before populating `overviewCache`.
