-- Rolls back 011_alert_rules: the alerts on criteria go with what they told; the zones, devices and accounts stay. Take a
-- dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/011_alert_rules.down.sql
-- The site then runs the previous version, which does not know these rules.
drop table if exists alert_events;
drop table if exists alert_rules;
delete from schema_migrations where id = '011_alert_rules';
