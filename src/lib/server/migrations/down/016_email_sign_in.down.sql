-- Rolls back 016_email_sign_in: the addresses of the accounts, the codes sent by e-mail and the Google accounts linked go.
-- Take a dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/016_email_sign_in.down.sql
-- The site then runs the previous version: an account opened by e-mail or Google that has no passkey can no longer sign
-- in; the owner can give it a recovery invitation (scripts/invite.mjs).
drop table if exists identities;
drop table if exists email_codes;
alter table users drop constraint if exists users_email_verified;
drop index if exists users_email;
alter table users drop column if exists email_verified_at;
alter table users drop column if exists email;
delete from schema_migrations where id = '016_email_sign_in';
