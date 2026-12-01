-- Rolls back 015_subscriptions: the plans, prices, subscriptions, their history, the payments and the codes go. Take a dump
-- first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/015_subscriptions.down.sql
-- The site then runs the previous version, which has no subscriptions: every account has everything, as before.
drop function if exists subscription_end(uuid, text, text);
drop function if exists subscription_shorten(uuid, integer, text, text);
drop function if exists subscription_give(uuid, text, integer, integer, text, text, text);
drop table if exists access_code_uses;
drop table if exists access_codes;
drop table if exists payments;
drop table if exists subscription_events;
drop table if exists subscriptions;
drop table if exists prices;
drop table if exists plans;
delete from schema_migrations where id = '015_subscriptions';
