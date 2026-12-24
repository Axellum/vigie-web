// db() plays the migrations once, at the first use. A migration the database refuses is tried once per start of the site:
// the pages and the loops of the alerts that use the database next get the same error at once, and play nothing again; a
// database that cannot be reached is tried again at the next use.
import { readdirSync, readFileSync } from 'node:fs';
import { connect, createServer } from 'node:net';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CutLine } from './cutLine';

const env = vi.hoisted(() => ({ url: '' }));
vi.mock('$app/env/private', () => ({
	get DATABASE_URL() {
		return env.url;
	},
	DATABASE_POOL_MAX: '2'
}));

const { serializeBatches } = (await import(
	pathToFileURL(join(import.meta.dirname, '../../../e2e/pglite-batches.mjs')).href
)) as { serializeBatches: (s: PGLiteSocketServer) => void };

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const LAST = files[files.length - 1].replace(/\.sql$/, '');
/** The one that stops on rows of the site before it, for the first test. */
const REFUSED = '022_kept_points_rounded';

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

const open: { close: () => Promise<void> }[] = [];
afterEach(async () => {
	for (const o of open.splice(0).reverse()) await o.close();
	vi.restoreAllMocks();
	vi.doUnmock(`./migrations/${LAST}.sql?raw`);
	vi.resetModules();
});

/** A database on `port`, with every migration before `next` played (all but the last), as a site of the version before left it. */
async function database(port: number, next = LAST) {
	const pg = await PGlite.create({ extensions: { postgis } });
	const server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
	serializeBatches(server);
	await server.start();
	const sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 1, onnotice: () => {} });
	open.push({
		close: async () => {
			await sql.end({ timeout: 2 });
			await server.stop();
			await pg.close();
		}
	});
	await sql.unsafe(
		'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
	);
	for (const f of files.slice(0, files.indexOf(`${next}.sql`))) {
		await sql.unsafe(readFileSync(join(MIGRATIONS, f), 'utf-8'));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	}
	return sql;
}

/** db.ts as the site loads it at its start, closed after the test. */
async function site() {
	const mod = await import('./db');
	open.push({ close: () => mod.closeDb(2) });
	return mod;
}

describe('the migrations of the accounts', () => {
	it('a migration the database refuses is tried once: then the error at once, nothing played again, until the site restarts', async () => {
		const port = await freePort();
		const sql = await database(port, REFUSED);
		// A drawn zone across the 180th meridian, written before: migration 022 stops on it.
		const [{ id: owner }] = await sql<{ id: string }[]>`
			insert into users (id, name) values (gen_random_uuid(), 'Avant') returning id`;
		await sql`
			insert into zones (id, user_id, name, kind, kinds, geom) values (gen_random_uuid(), ${owner}, 'Fidji', 'polygon',
				'{VIGILANCE}', ST_GeogFromText('POLYGON((179.98 -17.8,-179.98 -17.8,-179.98 -17.7,179.98 -17.7,179.98 -17.8))'))`;
		env.url = `postgres://postgres@127.0.0.1:${port}/postgres`;
		const log = vi.spyOn(console, 'error').mockImplementation(() => {});
		const { db, MigrationFailed } = await site();

		const first = await db().catch((e: unknown) => e);
		expect(first).toBeInstanceOf(MigrationFailed);
		expect((first as Error).message).toMatch(new RegExp(`migration ${REFUSED} failed.*180th meridian`));
		expect(log).toHaveBeenCalledTimes(1);
		expect(String(log.mock.calls[0][0])).toMatch(/not tried again until the site restarts/);

		// Its cause gone, a page, then a loop of the alerts, get the same error at once: the migration is not played again.
		await sql`delete from zones where name = 'Fidji'`;
		const started = performance.now();
		for (let i = 0; i < 3; i++) await expect(db()).rejects.toBe(first);
		expect(performance.now() - started).toBeLessThan(100);
		expect(log).toHaveBeenCalledTimes(1);
		const [{ n }] = await sql<
			{ n: number }[]
		>`select count(*)::int as n from schema_migrations where id = ${REFUSED}`;
		expect(n).toBe(0);
		const [{ zones }] = await sql<{ zones: number }[]>`select count(*)::int as zones from zones`;
		expect(zones).toBe(0);

		// The site started again plays it, and it goes through.
		vi.resetModules();
		const again = await site();
		await expect(again.db()).resolves.toBeTruthy();
		const [{ n: played }] = await sql<{ n: number }[]>`
			select count(*)::int as n from schema_migrations where id = ${REFUSED}`;
		expect(played).toBe(1);
	}, 120_000);

	it('an error that is not one of the database, while a migration runs, is not kept: the next use tries again', async () => {
		// The last migration stands for one the client itself cannot send (as a connection lost under it: an error of the
		// client, not one the database gives); each use plays it again.
		vi.doMock(`./migrations/${LAST}.sql?raw`, () => ({
			default: {
				toString() {
					throw new TypeError('the client cannot send it');
				}
			}
		}));
		const port = await freePort();
		await database(port);
		env.url = `postgres://postgres@127.0.0.1:${port}/postgres`;
		const log = vi.spyOn(console, 'error').mockImplementation(() => {});
		const { db, MigrationFailed } = await site();
		const first = await db().catch((e: unknown) => e);
		const second = await db().catch((e: unknown) => e);
		expect(first).toBeInstanceOf(Error);
		expect(first).not.toBeInstanceOf(MigrationFailed);
		expect(second).toBeInstanceOf(Error);
		expect(second).not.toBe(first);
		expect(log).not.toHaveBeenCalled();
	}, 120_000);

	it('a migration the database cannot do now (stopped, cancelled, disk full, deadlock) is not kept: the next use tries again', async () => {
		for (const [code, message] of [
			['57P01', 'terminating connection due to administrator command'],
			['57014', 'canceling statement due to user request'],
			['53100', 'could not extend file: No space left on device'],
			['40P01', 'deadlock detected']
		]) {
			// The last migration stands for one that the database stops with this error.
			vi.doMock(`./migrations/${LAST}.sql?raw`, () => ({
				default: `do $$ begin raise exception using errcode = '${code}', message = '${message}'; end $$`
			}));
			const port = await freePort();
			await database(port);
			env.url = `postgres://postgres@127.0.0.1:${port}/postgres`;
			const log = vi.spyOn(console, 'error').mockImplementation(() => {});
			const { db, MigrationFailed } = await site();
			const first = await db().catch((e: unknown) => e);
			const second = await db().catch((e: unknown) => e);
			expect(first, code).toMatchObject({ code });
			expect(first, code).not.toBeInstanceOf(MigrationFailed);
			expect(second, code).toMatchObject({ code });
			expect(second, code).not.toBe(first);
			expect(log, code).not.toHaveBeenCalled();
			for (const o of open.splice(0).reverse()) await o.close();
			vi.restoreAllMocks();
			vi.doUnmock(`./migrations/${LAST}.sql?raw`);
			vi.resetModules();
		}
	}, 240_000);

	it('a database that cannot be reached is tried again at the next use', async () => {
		const port = await freePort();
		env.url = `postgres://postgres@127.0.0.1:${port}/postgres`;
		const log = vi.spyOn(console, 'error').mockImplementation(() => {});
		const { db, MigrationFailed } = await site();
		const first = await db().catch((e: unknown) => e);
		expect(first).toBeInstanceOf(Error);
		expect(first).not.toBeInstanceOf(MigrationFailed);
		expect(log).not.toHaveBeenCalled();
		await database(port);
		await expect(db()).resolves.toBeTruthy();
	}, 120_000);
});

describe('the database away', () => {
	it('is told from a refusal and from a closed pool, whatever the error of the network looks like', async () => {
		const { unreachable } = await site();
		const failed = (options: object) =>
			new Promise<Error>((resolve) => connect(options as { port: number }).once('error', resolve));
		const port = await freePort();
		// A host with two addresses (`localhost` often has): Node gives one error for both, without a number.
		const two = await failed({
			port,
			host: 'database.example',
			lookup: (_host: string, _options: object, done: (e: null, all: object[]) => void) =>
				done(null, [
					{ address: '127.0.0.1', family: 4 },
					{ address: '::1', family: 6 }
				])
		});
		expect(two).toBeInstanceOf(AggregateError);
		expect((two as NodeJS.ErrnoException).errno).toBeUndefined();
		expect(unreachable(two)).toBe(true);
		expect(unreachable(await failed({ port, host: '127.0.0.1' }))).toBe(true);
		const coded = (code: string, more = {}) => Object.assign(new Error(code), { code, ...more });
		// A TLS connection cut before it is secure.
		expect(unreachable(coded('ECONNRESET'))).toBe(true);
		for (const code of ['CONNECTION_CLOSED', 'CONNECT_TIMEOUT'])
			expect(unreachable(coded(code, { errno: code })), code).toBe(true);
		for (const code of ['CONNECTION_ENDED', 'CONNECTION_DESTROYED', 'ERR_INVALID_ARG_TYPE'])
			expect(unreachable(coded(code, { errno: code })), code).toBe(false);
		expect(unreachable(new TypeError('a fault here'))).toBe(false);
		expect(unreachable(undefined)).toBe(false);
	});

	it('for seconds, is found again within the time a stop of the site has to write what has just left', async () => {
		const port = await freePort();
		await database(port);
		const line = new CutLine(port);
		open.push({ close: () => line.close() });
		env.url = await line.listen();
		const { db } = await site();
		const sql = await db();
		line.down = true;
		line.cut('shut down');
		let back = 0;
		// Two outcomes to write, each tried every 250 ms, as recordOutcome does when the site stops.
		const written = Promise.all(
			[1, 2].map(async () => {
				while (true) {
					const done = await sql`select 1`.then(
						() => true,
						() => false
					);
					if (done) return performance.now() - back;
					await new Promise((r) => setTimeout(r, 250));
				}
			})
		);
		await new Promise((r) => setTimeout(r, 6_000));
		back = performance.now();
		line.down = false;
		expect(Math.max(...(await written))).toBeLessThan(2_500);
	}, 60_000);
});
