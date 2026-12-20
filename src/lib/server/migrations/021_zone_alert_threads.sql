-- An official warning is re-issued under a new identifier at each bulletin of its service (Météo-France puts the time
-- of its bulletin in it: MF-VIGILANCE-64-3-2026-12-20T09:21:52Z). Its thread is what stays the same (the country, the
-- source, the area, the phenomenon); `seen_at` the last run that found the thread in force for the zone, and
-- `checked_at` the zone's last complete run. A new identifier of a thread seen at that run, at the same or a lower level,
-- is the same warning: it is not told again. A thread that a complete run no longer found has ended: when it comes
-- back, it is told.
-- Rolling back: migrations/down/021_zone_alert_threads.down.sql.
alter table zone_alerts add column thread text;
alter table zone_alerts add column seen_at timestamptz;
create index zone_alerts_thread on zone_alerts (zone_id, thread) where thread is not null;
alter table zones add column checked_at timestamptz;
