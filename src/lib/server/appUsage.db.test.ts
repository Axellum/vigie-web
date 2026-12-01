// The daily hello of the Android app (appUsage.ts) against a real schema: every migration applied to PostgreSQL with
// PostGIS (PGlite, in memory, reached through the PostgreSQL protocol like the site does), then what a hello may say,
// how it is counted, the ceiling of a day, what scripts/usage.mjs prints, and the way back of 017.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { run } from '../../../scripts/usage.mjs';
import { countHello, hellos, MAX_ROWS_A_DAY, parseHello } from './appUsage';

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;

async function freePort(): Promise<number> {
	return new Promise((resolve, reject) => {
		const probe = createServer();
		probe.once('error', reject);
		probe.listen(0, '127.0.0.1', () => {
			const { port } = probe.address() as { port: number };
			probe.close(() => resolve(port));
		});
	});
}

beforeAll(async () => {
	pg = await PGlite.create({ extensions: { postgis } });
	const port = await freePort();
	server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
	await server.start();
	sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 1, onnotice: () => {} });
	await sql.unsafe(
		'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
	);
	for (const f of files) {
		await sql.unsafe(read(f));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	}
}, 120_000);

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
});

const hello = (extra: Record<string, unknown> = {}) => {
	const parsed = parseHello({ platform: 'android', version: '1.0', surface: 'app', ...extra });
	if (!parsed) throw new Error('not a hello');
	return parsed;
};
const rows = () =>
	sql<{ day: string; version: string; surface: string; hellos: number }[]>`
		select day::text as day, version, surface, hellos from app_usage order by version, surface`;
const today = async () =>
	(await sql<{ d: string }[]>`select (now() at time zone 'utc')::date::text as d`)[0].d;

describe('what the app says', () => {
	it('is a known platform, a version and a known surface, nothing else kept', () => {
		expect(parseHello({ platform: 'android', version: '1.2.3-rc.1+4', surface: 'widget', id: 'x' })).toEqual({
			platform: 'android',
			version: '1.2.3-rc.1+4',
			surface: 'widget'
		});
		const bad = (extra: Record<string, unknown>) =>
			parseHello({ platform: 'android', version: '1.0', surface: 'app', ...extra });
		expect(parseHello(null)).toBeNull();
		expect(parseHello('android')).toBeNull();
		expect(bad({ platform: 'ios' })).toBeNull();
		expect(bad({ surface: 'tv' })).toBeNull();
		expect(bad({ version: '' })).toBeNull();
		expect(bad({ version: '1.0 beta' })).toBeNull();
		expect(bad({ version: '-1' })).toBeNull();
		expect(bad({ version: 'x'.repeat(33) })).toBeNull();
		expect(bad({ version: 1 })).toBeNull();
	});

	it('is held back past 120 an hour from one address, and not from another', () => {
		for (let i = 0; i < 120; i++) expect(hellos.take('203.0.113.7')).toBe(true);
		expect(hellos.take('203.0.113.7')).toBe(false);
		expect(hellos.take('203.0.113.8')).toBe(true);
	});
});

describe('the count', () => {
	it('adds one to the row of the day for each platform, version and surface', async () => {
		await sql`delete from app_usage`;
		expect(await countHello(sql, hello())).toBe(true);
		expect(await countHello(sql, hello())).toBe(true);
		expect(await countHello(sql, hello({ surface: 'widget' }))).toBe(true);
		expect(await countHello(sql, hello({ version: '1.1' }))).toBe(true);
		const day = await today();
		expect(await rows()).toEqual([
			{ day, version: '1.0', surface: 'app', hellos: 2 },
			{ day, version: '1.0', surface: 'widget', hellos: 1 },
			{ day, version: '1.1', surface: 'app', hellos: 1 }
		]);
	});

	it('holds at most MAX_ROWS_A_DAY rows a day: a new version is dropped, a known one still counted', async () => {
		await sql`delete from app_usage`;
		for (let i = 0; i < MAX_ROWS_A_DAY; i++) await countHello(sql, hello({ version: `0.${i}` }));
		expect(await countHello(sql, hello({ version: '9.9' }))).toBe(false);
		expect(await countHello(sql, hello({ version: '0.0' }))).toBe(true);
		const [made] = await sql<{ n: number; zero: number }[]>`
			select count(*)::int as n, sum(hellos) filter (where version = '0.0')::int as zero from app_usage`;
		expect(made).toEqual({ n: MAX_ROWS_A_DAY, zero: 2 });
	});

	it('is refused by the table when a row says something else', async () => {
		await expect(
			sql`insert into app_usage (day, platform, version, surface) values (current_date, 'ios', '1.0', 'app')`
		).rejects.toThrow();
		await expect(
			sql`insert into app_usage (day, platform, version, surface) values (current_date, 'android', 'a b', 'app')`
		).rejects.toThrow();
	});
});

describe('scripts/usage.mjs', () => {
	it('prints the phones of each day, the mean, and the versions when asked', async () => {
		await sql`delete from app_usage`;
		await sql`
			insert into app_usage (day, platform, version, surface, hellos) values
				((now() at time zone 'utc')::date - 1, 'android', '1.0', 'app', 3),
				((now() at time zone 'utc')::date - 1, 'android', '1.0', 'widget', 2),
				((now() at time zone 'utc')::date, 'android', '1.0', 'app', 4),
				((now() at time zone 'utc')::date, 'android', '1.1', 'app', 1),
				((now() at time zone 'utc')::date - 40, 'android', '0.9', 'app', 7)`;
		const day = await today();
		const [yesterday] = await sql<{ d: string }[]>`select ((now() at time zone 'utc')::date - 1)::text as d`;
		const lines: string[] = [];
		await run(sql, ['--versions'], (l: string) => lines.push(l));
		expect(lines).toEqual([
			'day (UTC)     app  widgets',
			`${yesterday.d}      3        2`,
			`${day}      5        0`,
			'2 day(s) with a hello: the app opened on 4.0 phone(s) a day, 5 at most',
			'',
			`${yesterday.d}  android 1.0  app 3  widgets 2`,
			`${day}  android 1.0  app 4  widgets 0`,
			`${day}  android 1.1  app 1  widgets 0`
		]);
		const longer: string[] = [];
		await run(sql, ['--days', '60'], (l: string) => longer.push(l));
		expect(longer.at(-1)).toBe('3 day(s) with a hello: the app opened on 5.0 phone(s) a day, 7 at most');
		await expect(run(sql, ['--days', '0'], () => {})).rejects.toThrow('--days: 1 to 3660');
		await expect(run(sql, ['--who'], () => {})).rejects.toThrow('usage');
		await sql`delete from app_usage`;
		const none: string[] = [];
		await run(sql, [], (l: string) => none.push(l));
		expect(none).toEqual(['no hello in the last 30 day(s)']);
	});
});

describe('the way back', () => {
	it('017 down drops the counts and lets 017 run again', async () => {
		await sql.unsafe(read('down', '017_app_usage.down.sql'));
		const [table] = await sql<{ t: string | null }[]>`select to_regclass('app_usage')::text as t`;
		expect(table.t).toBeNull();
		expect(await sql`select 1 from schema_migrations where id = '017_app_usage'`).toHaveLength(0);
		await sql.unsafe(read('017_app_usage.sql'));
		expect(await countHello(sql, hello())).toBe(true);
	});
});
