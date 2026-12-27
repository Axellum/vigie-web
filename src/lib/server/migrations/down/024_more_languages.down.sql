-- Rolls back 024_more_languages: the accounts, the phones and the codes in one of the new languages go back to English, the
-- language the site from before it knows. Take a dump first (deploy/vps/backup.sh) and run it by hand:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -1 -f src/lib/server/migrations/down/024_more_languages.down.sql
update users set lang = 'en' where lang not in ('fr', 'en');
update app_devices set lang = 'en' where lang not in ('fr', 'en');
update email_codes set lang = 'en' where lang not in ('fr', 'en');
alter table users drop constraint if exists users_lang_check;
alter table users add constraint users_lang_check check (lang in ('fr', 'en'));
alter table app_devices drop constraint if exists app_devices_lang_check;
alter table app_devices add constraint app_devices_lang_check check (lang in ('fr', 'en'));
alter table email_codes drop constraint if exists email_codes_lang_check;
alter table email_codes add constraint email_codes_lang_check check (lang in ('fr', 'en'));
delete from schema_migrations where id = '024_more_languages';
