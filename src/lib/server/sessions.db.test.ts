// Sessions (connected devices) and subscription read helpers against a real schema (all migrations applied to PGlite):
// listing live sessions, revoking one or all other sessions, exporting metadata, listing subscription history, active
// price check, and the rollback of migration 019.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { digest, exportUser, listSessions, newSecret, revokeOtherSessions, revokeSession } from './accounts';
import { give, hasActivePrices, listSubscriptionEvents } from './subscriptions';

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

async function user(name: string): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into users (id, name) values (gen_random_uuid(), ${name}) returning id`;
	return row.id;
}

async function addSession(
	userId: string,
	opts: {
		kind?: 'web' | 'android';
		label?: string | null;
		expiresInMs?: number;
		lastUsedOffsetMs?: number;
	} = {}
): Promise<string> {
	const token = newSecret();
	const expires = new Date(Date.now() + (opts.expiresInMs ?? 86_400_000));
	const lastUsed = new Date(Date.now() + (opts.lastUsedOffsetMs ?? 0));
	const [row] = await sql<{ id: string }[]>`
		insert into sessions (token_hash, user_id, kind, label, last_used_at, expires_at)
		values (${digest(token)}, ${userId}, ${opts.kind ?? 'web'}, ${opts.label ?? null}, ${lastUsed}, ${expires})
		returning id`;
	return row.id;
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

describe('connected devices (sessions)', () => {
	it('lists only live sessions newest activity first, marks current, and revokes one or others safely', async () => {
		const u1 = await user('alice');
		const u2 = await user('bob');
		const s1 = await addSession(u1, { kind: 'web', lastUsedOffsetMs: -60_000 });
		const s2 = await addSession(u1, { kind: 'android', label: 'Pixel 6 Pro', lastUsedOffsetMs: 0 });
		await addSession(u1, { kind: 'web', expiresInMs: -1_000 }); // expired
		const bobSession = await addSession(u2, { kind: 'web' });

		const listed = await listSessions(sql, u1, s1);
		expect(listed.map((s) => ({ id: s.id, kind: s.kind, label: s.label, current: s.current }))).toEqual([
			{ id: s2, kind: 'android', label: 'Pixel 6 Pro', current: false },
			{ id: s1, kind: 'web', label: null, current: true }
		]);

		// Cannot revoke another user's session or a malformed id.
		expect(await revokeSession(sql, u1, bobSession)).toBe(false);
		expect(await revokeSession(sql, u1, 'not-a-uuid')).toBe(false);
		expect(await listSessions(sql, u2)).toHaveLength(1);

		// Revoke one session.
		expect(await revokeSession(sql, u1, s2)).toBe(true);
		expect(await revokeSession(sql, u1, s2)).toBe(false);
		expect((await listSessions(sql, u1, s1)).map((s) => s.id)).toEqual([s1]);

		// Revoke all other sessions keeps only current.
		await addSession(u1, { kind: 'web' });
		await addSession(u1, { kind: 'android', label: 'Tablet' });
		expect(await revokeOtherSessions(sql, u1, s1)).toBe(2);
		expect((await listSessions(sql, u1, s1)).map((s) => s.id)).toEqual([s1]);

		// Export includes kind, label, last_used_at, never token_hash.
		const exported = await exportUser(sql, u1);
		const exportedSessions = exported.sessions as Record<string, unknown>[];
		expect(exportedSessions.length).toBeGreaterThanOrEqual(1);
		expect(exportedSessions[0]).toHaveProperty('kind');
		expect(exportedSessions[0]).toHaveProperty('label');
		expect(exportedSessions[0]).toHaveProperty('last_used_at');
		expect(exportedSessions[0]).not.toHaveProperty('token_hash');
	});
});

describe('subscription read helpers', () => {
	it('lists subscription events newest first and checks active prices', async () => {
		expect(await hasActivePrices(sql)).toBe(false);
		const u = await user('member-user');
		await give(sql, u, 'member', { days: 15 }, 'first gift');
		await give(sql, u, 'member', { months: 1 }, 'extension');
		const events = await listSubscriptionEvents(sql, u);
		expect(events.map((e) => ({ kind: e.kind, days: e.days, months: e.months, note: e.note }))).toEqual([
			{ kind: 'extended', days: null, months: 1, note: 'extension' },
			{ kind: 'started', days: 15, months: null, note: 'first gift' }
		]);
	});
});

describe('the way back of 019', () => {
	it('drops session metadata columns cleanly and reapplies 019', async () => {
		await sql.unsafe(read('down', '019_session_devices.down.sql'));
		const cols = await sql<{ column_name: string }[]>`
			select column_name from information_schema.columns where table_name = 'sessions'`;
		expect(cols.map((c) => c.column_name).sort()).toEqual([
			'created_at',
			'expires_at',
			'token_hash',
			'user_id'
		]);
		await sql.unsafe(read('019_session_devices.sql'));
		const after = await sql<{ column_name: string }[]>`
			select column_name from information_schema.columns where table_name = 'sessions'`;
		expect(after.map((c) => c.column_name)).toContain('id');
		expect(after.map((c) => c.column_name)).toContain('kind');
	});
});
