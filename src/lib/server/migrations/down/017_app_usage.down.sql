-- Rolls back 017_app_usage: the daily counts of the Android app go. Take a dump first (deploy/vps/backup.sh) and run it
-- by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/017_app_usage.down.sql
-- The site then runs the previous version, which has no /account/app/hello: the app's hello is answered 404 and dropped.
drop table if exists app_usage;
delete from schema_migrations where id = '017_app_usage';
