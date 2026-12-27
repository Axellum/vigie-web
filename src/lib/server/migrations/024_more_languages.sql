-- The site may speak German, Spanish, Italian and Dutch beside French and English (docs/translations.md): the language of an
-- account, of a phone and of a code sent by e-mail may be one of them. Which ones a reader is offered is the server's setting
-- (VIGIE_EXTRA_LANGS), not the database's.
alter table users drop constraint if exists users_lang_check;
alter table users add constraint users_lang_check check (lang in ('fr', 'en', 'de', 'es', 'it', 'nl'));
alter table app_devices drop constraint if exists app_devices_lang_check;
alter table app_devices add constraint app_devices_lang_check check (lang in ('fr', 'en', 'de', 'es', 'it', 'nl'));
alter table email_codes drop constraint if exists email_codes_lang_check;
alter table email_codes add constraint email_codes_lang_check check (lang in ('fr', 'en', 'de', 'es', 'it', 'nl'));
