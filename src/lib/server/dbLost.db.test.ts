// The connection to the database lost in the middle of a transaction (a restart of the database, a cut of its network): the
// caller gets an error, nothing stays half written, the next caller finds a connection, and the process goes on. As
// published, the driver (postgres 3.4.11) wrote the next statement of the transaction, or its rollback, to a connection
// that was gone: an exception outside any promise, which stops Node. scripts/patch-postgres.mjs corrects it.
// The site's client (db.ts) reaches a real PostgreSQL (PGlite) through a line that the tests cut.
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { CutLine, type Cut } from './cutLine';

// One connection unless a test says otherwise: the next caller needs the very one that was lost.
const env = vi.hoisted(() => ({ url: '', max: '1' }));
vi.mock('$app/env/private', () => ({
	get DATABASE_URL() {
		return env.url;
	},
	get DATABASE_POOL_MAX() {
		return env.max;
	}
}));

const { serializeBatches } = (await import(
	pathToFileURL(join(import.meta.dirname, '../../../e2e/pglite-batches.mjs')).href
)) as { serializeBatches: (s: PGLiteSocketServer) => void };

const CUTS: Cut[] = ['closed', 'reset', 'shut down'];

let pg: PGlite;
let database: PGLiteSocketServer;
let line: CutLine;

beforeAll(async () => {
	pg = await PGlite.create({ extensions: { postgis } });
	database = new PGLiteSocketServer({ db: pg, port: 0, host: '127.0.0.1', maxConnections: 8 });
	serializeBatches(database);
	const listening = new Promise<number>((resolve) =>
		database.addEventListener('listening', (e) => resolve((e as CustomEvent<{ port: number }>).detail.port))
	);
	await database.start();
	line = new CutLine(await listening);
	env.url = await line.listen();
	await pg.exec('create table probe (id int primary key)');
	// Plays the migrations once for all the tests.
	const mod = await import('./db');
	await mod.db();
	await mod.closeDb(2);
}, 120_000);

afterAll(async () => {
	await line.close();
	await database.stop();
	await pg.close();
});

/** What went out of every promise: one is enough to stop the site. Vitest's own listeners are put aside meanwhile. */
const escaped: string[] = [];
const EVENTS = ['uncaughtException', 'unhandledRejection'] as const;
const held = new Map<string, NodeJS.UncaughtExceptionListener[]>();
const caught = (e: unknown) => void escaped.push(e instanceof Error ? e.message : String(e));

let site: typeof import('./db');

beforeEach(async () => {
	escaped.length = 0;
	for (const event of EVENTS) {
		held.set(event, process.listeners(event as 'uncaughtException'));
		process.removeAllListeners(event);
		process.on(event, caught);
	}
	await pg.exec('truncate probe');
	vi.resetModules();
	site = await import('./db');
});

afterEach(async () => {
	line.trap = null;
	env.max = '1';
	await site.closeDb(1);
	for (const event of EVENTS) {
		process.removeAllListeners(event);
		for (const listener of held.get(event) ?? []) process.on(event, listener);
	}
});

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
const written = async () => (await pg.query<{ id: number }>('select id from probe order by id')).rows;
/** The error a promise ends with. */
const failure = (p: Promise<unknown>) =>
	p.then(
		(v) => new Error(`no error, but ${JSON.stringify(v)}`),
		(e: Error & { code?: string }) => e
	);

/** After a cut: nothing went out of the promises, nothing is written, and the site finds its connection, then closes it. */
async function goesOn() {
	await wait(50);
	expect(escaped).toEqual([]);
	expect(await written()).toEqual([]);
	const sql = await site.db();
	const next = await sql.begin(async (tx) => {
		await tx`insert into probe values (${10})`;
		return tx<{ id: number }[]>`select id from probe`;
	});
	expect([...next]).toEqual([{ id: 10 }]);
	expect(await written()).toEqual([{ id: 10 }]);
	const started = performance.now();
	await site.closeDb(5);
	expect(performance.now() - started).toBeLessThan(2_000);
	expect(escaped).toEqual([]);
}

describe('the connection to the database lost in the middle of a transaction', () => {
	it.each(CUTS)('%s while the transaction waits for something else, then goes on', async (how) => {
		const sql = await site.db();
		const error = await failure(
			sql.begin(async (tx) => {
				await tx`insert into probe values (1)`;
				line.cut(how);
				// As the loops of the alerts do when they read the API or send a push.
				await wait(50);
				await tx`insert into probe values (2)`;
			})
		);
		expect(error.message).toMatch(/CONNECTION_CLOSED|ECONNRESET/);
		await goesOn();
	});

	it.each(CUTS)('%s while a statement of the transaction is under way', async (how) => {
		const sql = await site.db();
		line.trap = { asked: 'insert into probe (id) values (2)', how };
		const error = await failure(
			sql.begin(async (tx) => {
				await tx`insert into probe values (1)`;
				await tx`insert into probe (id) values (2)`;
			})
		);
		expect(error.message).toMatch(/CONNECTION_CLOSED|ECONNRESET/);
		await goesOn();
	});

	it.each(CUTS)('%s while a statement is under way and another is behind it', async (how) => {
		const sql = await site.db();
		line.trap = { asked: 'insert into probe (id)', how };
		let all: Promise<Error[]> | null = null;
		const error = await failure(
			sql.begin(async (tx) => {
				await tx`insert into probe values (1)`;
				all = Promise.all([
					failure(tx`insert into probe (id) values (${2})`),
					failure(tx`insert into probe values (3)`)
				]);
				await all;
			})
		);
		for (const e of [error, ...(await all!)]) expect(e.message).toMatch(/CONNECTION_CLOSED|ECONNRESET/);
		await goesOn();
	});

	it.each(CUTS)('%s while another caller waits for the connection', async (how) => {
		const sql = await site.db();
		let other: Promise<unknown> = Promise.resolve();
		let late: Error | null = null;
		const error = await failure(
			sql.begin(async (tx) => {
				await tx`insert into probe values (1)`;
				other = sql`select 1 as one`.then((rows) => rows[0].one);
				await wait(20);
				line.cut(how);
				// The connection is opened again for the other caller: what this transaction still asks is not for it.
				await other;
				late = await failure(tx`insert into probe values (2)`);
				await tx`insert into probe values (3)`;
			})
		);
		expect(error.message).toMatch(/CONNECTION_CLOSED|ECONNRESET/);
		expect(await other).toBe(1);
		await wait(50);
		expect(late).toMatchObject({ code: 'CONNECTION_CLOSED' });
		await goesOn();
	});

	it('closed with the others of the pool, as when the database restarts: each of them can be opened again', async () => {
		env.max = '2';
		const sql = await site.db();
		await Promise.all([sql`select 1`, sql`select 2`]);
		expect(line.size).toBe(2);
		line.trap = { asked: 'insert into probe (id)', how: 'closed', all: true };
		// The caller asks again at once: the pool gives it the other connection, closed too but not known to be yet.
		const again = sql
			.begin(async (tx) => {
				await tx`insert into probe values (1)`;
				await tx`insert into probe (id) values (2)`;
			})
			.catch(() => failure(sql`select 3`));
		expect(await again).toBeInstanceOf(Error);
		// Two transactions at the same time: each connection of the pool is of use.
		let inside = 0;
		const both = () =>
			sql.begin(async (tx) => {
				await tx`select 4`;
				inside++;
			});
		await Promise.all([both(), both()]);
		expect(inside).toBe(2);
		await goesOn();
	});

	it.each(CUTS)(
		'%s just before the site stops: it does not wait for an answer that cannot come',
		async (how) => {
			const sql = await site.db();
			line.trap = { asked: 'insert into probe (id)', how };
			await failure(sql.begin((tx) => tx`insert into probe (id) values (2)`));
			const started = performance.now();
			await site.closeDb(5);
			expect(performance.now() - started).toBeLessThan(2_000);
			expect(escaped).toEqual([]);
		}
	);

	it('reset while it opens: the caller is told, and the next one finds a connection', async () => {
		line.trap = { asked: 'pg_catalog.pg_type', how: 'reset' };
		expect(await failure(site.db())).toMatchObject({ code: 'ECONNRESET' });
		await goesOn();
	});
});
