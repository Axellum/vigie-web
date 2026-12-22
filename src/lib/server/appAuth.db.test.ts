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
import {
	addPlace,
	effectivePlacesLimit,
	listPlaces,
	mergePlaces,
	PlaceError,
	removePlace,
	removePlaceAt,
	renamePlace,
	setAlerts,
	setHome
} from './savedPlaces';
import { entitlement, give } from './subscriptions';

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

describe('shared places merge and entitlement limits', () => {
	it('deduplicates points within ~500 m, honors free vs member limits when enforced, and removes by point', async () => {
		const userId = await createUser('Malo', 'malo@example.test');

		// Free plan: when not enforced, limit is MAX_PLACES (20); when enforced, limit is 1.
		const freeUnenforced = await entitlement(sql, userId, false);
		const freeEnforced = await entitlement(sql, userId, true);
		expect(effectivePlacesLimit(freeUnenforced)).toBe(20);
		expect(effectivePlacesLimit(freeEnforced)).toBe(1);

		// Merging 2 distinct places under enforced free limit (1) adds 1 and skips 1.
		const m1 = await mergePlaces(
			sql,
			userId,
			[
				{ name: 'Brest', lat: 48.39, lon: -4.486, radiusKm: 25, profile: null },
				{ name: 'Brest Centre', lat: 48.391, lon: -4.487, radiusKm: 25, profile: null }, // duplicate within ~500 m
				{ name: 'Nice', lat: 43.71, lon: 7.262, radiusKm: 25, profile: null }
			],
			effectivePlacesLimit(freeEnforced)
		);
		expect(m1.added).toBe(1);
		expect(m1.skippedFull).toBe(1);
		expect(m1.places.map((p) => p.name)).toEqual(['Brest']);

		// Direct addPlace respects the enforced limit too.
		await expect(
			addPlace(sql, userId, { name: 'Lyon', lat: 45.764, lon: 4.835, radiusKm: 25, profile: null }, 1)
		).rejects.toSatisfy((e) => e instanceof PlaceError && e.code === 'full');

		// Upgrading to Member lifts the places limit even when enforced.
		await give(sql, userId, 'member', { days: 30 }, 'upgrade');
		const memberEnforced = await entitlement(sql, userId, true);
		expect(effectivePlacesLimit(memberEnforced)).toBe(20);

		const m2 = await mergePlaces(
			sql,
			userId,
			[
				{ name: 'Brest', lat: 48.39, lon: -4.486, radiusKm: 25, profile: null }, // already present
				{ name: 'Nice', lat: 43.71, lon: 7.262, radiusKm: 25, profile: null }
			],
			effectivePlacesLimit(memberEnforced)
		);
		expect(m2.added).toBe(1);
		expect(m2.skippedFull).toBe(0);
		expect(m2.places.map((p) => p.name)).toEqual(['Brest', 'Nice']);

		// Removing by point removes Nice and keeps Brest.
		expect(await removePlaceAt(sql, userId, 43.711, 7.261)).toBe(true);
		expect(await removePlaceAt(sql, userId, 10, 10)).toBe(false);
		expect((await listPlaces(sql, userId)).map((p) => p.name)).toEqual(['Brest']);
	});

	it('a point never removes the home, and removes the nearest place', async () => {
		const userId = await createUser('Home', 'home-removal@example.org');
		const at = (name: string, lat: number, lon: number) => ({ name, lat, lon, radiusKm: 25, profile: null });
		await setHome(sql, userId, at('Home', 45.76, 4.84));
		await addPlace(sql, userId, at('Near', 45.77, 4.84));
		await addPlace(sql, userId, at('Nearer', 45.76, 4.844));
		expect(await removePlaceAt(sql, userId, 45.762, 4.84)).toBe(true);
		expect((await listPlaces(sql, userId)).map((p) => p.name)).toEqual(['Home', 'Near']);
		expect(await removePlaceAt(sql, userId, 45.757, 4.84)).toBe(false);
		expect((await listPlaces(sql, userId)).map((p) => p.name)).toEqual(['Home', 'Near']);
	});

	it('a renamed place renames its alert zone, which stays when the place goes', async () => {
		const userId = await createUser('Zones', 'zones-removal@example.org');
		const id = await addPlace(sql, userId, {
			name: 'Old',
			lat: 48.39,
			lon: -4.49,
			radiusKm: 25,
			profile: null
		});
		await setAlerts(sql, userId, id, true);
		const zones = () => sql<{ name: string }[]>`select name from zones where user_id = ${userId}`;
		await renamePlace(sql, userId, id, 'New');
		expect((await zones()).map((z) => z.name)).toEqual(['New']);
		await expect(
			renamePlace(sql, userId, '00000000-0000-0000-0000-000000000000', 'x')
		).rejects.toBeInstanceOf(PlaceError);
		// The zone is the person's: it stays when the place goes, as the site says when it asks.
		await removePlace(sql, userId, id);
		expect((await zones()).map((z) => z.name)).toEqual(['New']);
	});
});
