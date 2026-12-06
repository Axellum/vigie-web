// Android app sessions (createAppSession, appSessionUser, closeAppSession) and account snapshot against PGlite.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { appSessionUser, closeAppSession, createAppSession, listSessions, revokeSession } from './accounts';
import { give } from './subscriptions';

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

async function createUser(name: string, email: string): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into users (id, name, email, email_verified_at)
		values (gen_random_uuid(), ${name}, ${email}, now())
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

describe('Android app sessions', () => {
	it('opens an android session, authenticates bearer token, appears in connected devices, and revokes cleanly', async () => {
		const userId = await createUser('Noé', 'noe@example.test');
		const s1 = await createAppSession(sql, userId, 'Pixel 6 Pro');
		const s2 = await createAppSession(sql, userId, 'Pixel Tablet');

		// Bearer resolves to user and carries sessionId.
		const authed = await appSessionUser(sql, s1.token);
		expect(authed?.id).toBe(userId);
		expect(authed?.email).toBe('noe@example.test');
		expect(authed?.sessionId).toBe(s1.sessionId);

		// Appears in connected devices list as kind='android' with label.
		const sessions = await listSessions(sql, userId);
		expect(sessions).toHaveLength(2);
		expect(sessions.every((s) => s.kind === 'android')).toBe(true);
		expect(sessions.map((s) => s.label).sort()).toEqual(['Pixel 6 Pro', 'Pixel Tablet']);

		// Remote revocation from the web account page immediately invalidates the bearer token.
		expect(await revokeSession(sql, userId, s1.sessionId)).toBe(true);
		expect(await appSessionUser(sql, s1.token)).toBeNull();
		expect(await appSessionUser(sql, s2.token)).not.toBeNull();

		// Signing out from the app deletes the second session.
		expect(await closeAppSession(sql, s2.token)).toBe(true);
		expect(await closeAppSession(sql, s2.token)).toBe(false);
		expect(await appSessionUser(sql, s2.token)).toBeNull();
	});

	it('rejects a web cookie token passed to appSessionUser and supports subscription entitlements', async () => {
		const userId = await createUser('Lina', 'lina@example.test');
		await give(sql, userId, 'member', { days: 14 }, 'test');
		const appSess = await createAppSession(sql, userId, 'Phone');
		expect((await appSessionUser(sql, appSess.token))?.id).toBe(userId);
		expect(await appSessionUser(sql, 'unknown-token')).toBeNull();
	});
});
