// Migration 024 lets the database keep a language the site is translated into; its way back puts those rows in English.
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { afterAll, beforeAll, expect, it } from 'vitest';
import { LANGS } from '../i18n';

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const read = (f: string) => readFileSync(join(MIGRATIONS, f), 'utf-8');
let pg: PGlite;

beforeAll(async () => {
	pg = await PGlite.create({ extensions: { postgis } });
	await pg.exec('create table schema_migrations (id text primary key, applied_at timestamptz default now())');
	for (const f of readdirSync(MIGRATIONS)
		.filter((name) => name.endsWith('.sql'))
		.sort())
		await pg.exec(read(f));
}, 120_000);
afterAll(() => pg?.close());

const user = (lang: string) =>
	pg.query('insert into users (id, name, lang) values (gen_random_uuid(), $1, $1)', [lang]);
const code = (lang: string) =>
	pg.query(
		`insert into email_codes (id, email, code_hash, expires_at, lang) values (gen_random_uuid(), 'a@example.org', '\\x00', now(), $1)`,
		[lang]
	);

it('keeps every language the site knows, no other, and goes back to English', async () => {
	for (const lang of LANGS) {
		await user(lang);
		await code(lang);
	}
	await expect(user('xx')).rejects.toThrow(/users_lang_check/);

	await pg.exec(read('down/024_more_languages.down.sql'));
	const { rows } = await pg.query('select name, lang from users where name <> lang order by name');
	expect(rows).toEqual(['de', 'es', 'it', 'nl'].map((name) => ({ name, lang: 'en' })));
	await expect(user('de')).rejects.toThrow(/users_lang_check/);

	await pg.exec(read('024_more_languages.sql'));
	await user('de');
});
