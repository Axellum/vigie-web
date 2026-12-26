// Integration tests for private regular routes, schedules, entitlement limits, mergeDeviceRoutes,
// exportUser, cleanUp, and 020_routes down/up round-trip against PGlite+PostGIS.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';
import { cellKey001, cellKey005 } from '#lib/route.js';

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const name of [
		'VIGIE_PLAN_LIMITS',
		'VIGIE_FCM_SERVICE_ACCOUNT',
		'VIGIE_VAPID_PUBLIC_KEY',
		'VIGIE_VAPID_PRIVATE_KEY'
	]) {
		Object.defineProperty(out, name, { enumerable: true, get: () => env[name] });
	}
	return out;
});

const { cleanUp, exportUser } = await import('./accounts');
const { registerAppDevice } = await import('./appDevices');
const {
	anonymousDeviceRoutesLimit,
	corridorLine,
	createRoute,
	deleteRoute,
	deleteRouteSchedule,
	effectiveRoutesLimit,
	listRoutes,
	MAX_CORRIDOR_LINE_POINTS,
	MAX_WAITING_SAVES,
	mergeDeviceRoutes,
	parseGeomCoords,
	RouteError,
	updateRoute,
	upsertRouteSchedule
} = await import('./routes');
const { entitlement, give } = await import('./subscriptions');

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

async function makeUser(name: string): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into users (id, name) values (gen_random_uuid(), ${name}) returning id`;
	return row.id;
}

let tokSeq = 0;
async function makeDevice(): Promise<string> {
	const token = `rtok${++tokSeq}:APA91b${'x'.repeat(140)}`;
	await registerAppDevice(
		sql,
		{ token, lang: 'fr', timeZone: 'Europe/Paris', quietHours: false, places: [] },
		100
	);
	const [row] = await sql<{ id: string }[]>`select id from app_devices where fcm_token = ${token}`;
	return row.id;
}

function sampleRouteInput(name: string, startLat = 48.8566, startLon = 2.3522, endLat = 48.9, endLon = 2.4) {
	return {
		name,
		profile: 'car' as const,
		waypoints: [
			{ lat: startLat, lon: startLon, label: 'Start' },
			{ lat: endLat, lon: endLon, label: 'End' }
		],
		geomCoords: [[startLon, startLat] as [number, number], [endLon, endLat] as [number, number]],
		distanceM: 12_000,
		nominalDurationS: 1200,
		samples: [
			{
				index: 0,
				lat: startLat,
				lon: startLon,
				eleM: 35,
				distM: 0,
				offsetS: 0,
				cell005: cellKey005(startLat, startLon),
				cell001: cellKey001(startLat, startLon)
			},
			{
				index: 1,
				lat: endLat,
				lon: endLon,
				eleM: 50,
				distM: 12_000,
				offsetS: 1200,
				cell005: cellKey005(endLat, endLon),
				cell001: cellKey001(endLat, endLon)
			}
		]
	};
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

/** Whether the stored corridor is the one drawn 5 km around this line. */
async function drawnAround(id: string, line: [number, number][]): Promise<boolean> {
	const geoJson = JSON.stringify({ type: 'LineString', coordinates: line });
	const [{ same }] = await sql<{ same: boolean }[]>`
		select st_orderingequals(corridor::geometry,
			st_buffer(st_setsrid(st_geomfromgeojson(${geoJson}), 4326)::geography, 5000)::geometry) as same
		from routes where id = ${id}`;
	return same;
}

describe('routes DB CRUD, constraints, limits, merge, export, and 020 migration', () => {
	it('enforces is_private = true and single owner check constraints in SQL', async () => {
		const uid = await makeUser('route-owner');
		const created = await createRoute(
			sql,
			{ userId: uid },
			{
				...sampleRouteInput('Home -> Work'),
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5],
					skipFrHolidays: true,
					departureLocalTime: '08:15',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: true,
					vigilanceMinLevel: 'ORANGE',
					suggestWindow30m: true,
					allowDuringQuietHours: false
				}
			}
		);
		expect(created.isPrivate).toBe(true);
		expect(created.schedules).toHaveLength(1);
		expect(created.schedules[0].departureLocalTime).toBe('08:15');

		await expect(sql`update routes set is_private = false where id = ${created.id}`).rejects.toThrow();
		await expect(
			sql`insert into routes (name, profile, waypoints, geom, corridor, distance_m, nominal_duration_s, samples)
				select 'Bad', profile, waypoints, geom, corridor, distance_m, nominal_duration_s, samples
				from routes where id = ${created.id}`
		).rejects.toThrow();

		const updated = await updateRoute(sql, { userId: uid }, created.id, { name: 'Home -> Office' });
		expect(updated.name).toBe('Home -> Office');
		expect(updated.isPrivate).toBe(true);

		await upsertRouteSchedule(sql, { userId: uid }, created.id, {
			direction: 'return',
			enabled: true,
			weekdays: [1, 2, 3, 4, 5],
			skipFrHolidays: false,
			departureLocalTime: '18:00',
			timeZone: 'Europe/Paris',
			leadMinutes: 30,
			rainEnabled: true,
			gustThresholdKmh: null,
			hailEnabled: true,
			vigilanceMinLevel: 'YELLOW',
			suggestWindow30m: false,
			allowDuringQuietHours: true
		});
		const listed = await listRoutes(sql, { userId: uid });
		expect(listed[0].schedules.map((s) => s.direction)).toEqual(['outbound', 'return']);

		await deleteRouteSchedule(sql, { userId: uid }, created.id, 'return');
		expect((await listRoutes(sql, { userId: uid }))[0].schedules).toHaveLength(1);

		await deleteRoute(sql, { userId: uid }, created.id);
		expect(await listRoutes(sql, { userId: uid })).toHaveLength(0);
	});

	it('respects entitlement routes limits and anonymous device limit', async () => {
		const uid = await makeUser('free-route-user');
		env.VIGIE_PLAN_LIMITS = 'on';
		expect(anonymousDeviceRoutesLimit()).toBe(1);
		const freeEnt = await entitlement(sql, uid, true);
		expect(effectiveRoutesLimit(freeEnt)).toBe(1);

		await createRoute(sql, { userId: uid }, sampleRouteInput('First'), effectiveRoutesLimit(freeEnt));
		await expect(
			createRoute(
				sql,
				{ userId: uid },
				sampleRouteInput('Second', 45.76, 4.83, 45.8, 4.9),
				effectiveRoutesLimit(freeEnt)
			)
		).rejects.toSatisfy((e) => e instanceof RouteError && e.code === 'full');

		await give(sql, uid, 'member', { days: 30 });
		const memberEnt = await entitlement(sql, uid, true);
		expect(effectiveRoutesLimit(memberEnt)).toBe(20);
		await createRoute(
			sql,
			{ userId: uid },
			sampleRouteInput('Second', 45.76, 4.83, 45.8, 4.9),
			effectiveRoutesLimit(memberEnt)
		);
		expect(await listRoutes(sql, { userId: uid })).toHaveLength(2);
		env.VIGIE_PLAN_LIMITS = undefined;
	});

	it('merges anonymous device routes with 500 m deduplication and respects limit', async () => {
		const uid = await makeUser('merge-user');
		const devId = await makeDevice();

		await createRoute(sql, { userId: uid }, sampleRouteInput('Account Route', 48.8566, 2.3522, 48.9, 2.4));
		// Duplicate within 500 m (~0.002 deg) on same profile -> deduplicated.
		await createRoute(
			sql,
			{ deviceId: devId },
			sampleRouteInput('Dup Device Route', 48.858, 2.353, 48.901, 2.401)
		);
		// Distinct route (> 500 m) -> transferred.
		await createRoute(
			sql,
			{ deviceId: devId },
			{
				...sampleRouteInput('Nice -> Antibes', 43.7, 7.26, 43.58, 7.12),
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5],
					skipFrHolidays: false,
					departureLocalTime: '07:45',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 50,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: true,
					allowDuringQuietHours: false
				}
			}
		);
		// Third distinct route exceeding limit 2 -> skippedFull.
		await createRoute(
			sql,
			{ deviceId: devId },
			sampleRouteInput('Lyon -> Villeurbanne', 45.76, 4.83, 45.77, 4.88)
		);

		const merged = await mergeDeviceRoutes(sql, devId, uid, 2);
		expect(merged.added).toBe(1);
		expect(merged.skippedDuplicate).toBe(1);
		expect(merged.skippedFull).toBe(1);
		expect(merged.routes.map((r) => r.name)).toEqual(['Account Route', 'Nice -> Antibes']);
		expect(merged.routes[1].schedules).toHaveLength(1);
		// Duplicate was deleted from device; skippedFull remains on device.
		expect((await listRoutes(sql, { deviceId: devId })).map((r) => r.name)).toEqual(['Lyon -> Villeurbanne']);
	});

	it('exports routes, schedules, and last 30 days of occurrences, and cleans up 60d devices', async () => {
		const uid = await makeUser('export-route-user');
		const r = await createRoute(
			sql,
			{ userId: uid },
			{
				...sampleRouteInput('Exported Commute'),
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5],
					skipFrHolidays: false,
					departureLocalTime: '08:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: true,
					allowDuringQuietHours: false
				}
			}
		);
		const schedId = r.schedules[0].id;
		await sql`
			insert into route_alert_occurrences (schedule_id, route_id, direction, local_date, departure_utc, evaluated_at, status)
			values
				(${schedId}, ${r.id}, 'outbound', '2026-12-05', '2026-12-05T07:00:00Z', now() - interval '2 days', 'clear'),
				(${schedId}, ${r.id}, 'outbound', '2026-10-01', '2026-10-01T06:00:00Z', now() - interval '45 days', 'alerted')`;

		const exported = await exportUser(sql, uid);
		expect(exported.routes as unknown[]).toHaveLength(1);
		expect(exported.route_schedules as unknown[]).toHaveLength(1);
		expect(exported.route_alert_occurrences as { local_date: unknown }[]).toHaveLength(1);

		const oldDev = await makeDevice();
		await createRoute(sql, { deviceId: oldDev }, sampleRouteInput('Old Device Route'));
		await sql`update app_devices set seen_at = now() - interval '61 days' where id = ${oldDev}`;
		await cleanUp(sql);
		expect(await listRoutes(sql, { deviceId: oldDev })).toHaveLength(0);
	});

	it('keeps the shape of a rename, and draws a new corridor with a new shape only', async () => {
		const owner = { userId: await makeUser('reshape-user') };
		const { id } = await createRoute(sql, owner, sampleRouteInput('Before'));
		// Another corridor than the one the shape gives, to see whether a rename draws it again.
		await sql`update routes set corridor = st_buffer(geom, 3000)::geography(Polygon, 4326) where id = ${id}`;
		const stored = async () =>
			(
				await sql<{ geom: string; corridor: string }[]>`
					select st_astext(geom) as geom, st_astext(corridor) as corridor from routes where id = ${id}`
			)[0];
		const before = await stored();

		const renamed = await updateRoute(sql, owner, id, { name: 'After' });
		expect(renamed.name).toBe('After');
		expect(renamed.geomCoords).toEqual(sampleRouteInput('Before').geomCoords);
		expect(await stored()).toEqual(before);

		const geomCoords: [number, number][] = [
			[3, 45],
			[3.1, 45.1]
		];
		expect((await updateRoute(sql, owner, id, { geomCoords })).geomCoords).toEqual(geomCoords);
		expect(await drawnAround(id, geomCoords)).toBe(true);
		const other = { userId: await makeUser('not-the-owner') };
		await expect(updateRoute(sql, other, id, { geomCoords })).rejects.toMatchObject({ code: 'unknown' });
	});

	it('keeps a long route whole and draws its corridor around a coarser line', async () => {
		const owner = { userId: await makeUser('long-route-user') };
		// About 800 km of bends, 16,000 points.
		const raw = Array.from({ length: 16_000 }, (_, i) => [
			2 + i * 0.0004 + 0.004 * Math.sin(i / 25),
			44 + i * 0.0002 + 0.004 * Math.cos(i / 40)
		]);
		const geomCoords = parseGeomCoords(raw)!;
		expect(geomCoords.length).toBeGreaterThan(MAX_CORRIDOR_LINE_POINTS);
		const line = corridorLine(geomCoords);
		expect(line.length).toBeLessThanOrEqual(MAX_CORRIDOR_LINE_POINTS);

		const route = await createRoute(sql, owner, { ...sampleRouteInput('Long'), geomCoords });
		expect(route.geomCoords).toHaveLength(geomCoords.length);
		const [{ inside }] = await sql<{ inside: boolean }[]>`
			select st_dwithin(corridor, geom, 0) and st_covers(corridor::geometry, geom::geometry) as inside
			from routes where id = ${route.id}`;
		expect(inside).toBe(true);
		expect(await drawnAround(route.id, line)).toBe(true);

		const { id } = await createRoute(sql, owner, sampleRouteInput('Short'));
		await updateRoute(sql, owner, id, { geomCoords });
		expect(await drawnAround(id, line)).toBe(true);
	});

	it('leaves the line of a short route as it is, but for its smallest details', () => {
		const line: [number, number][] = Array.from({ length: MAX_CORRIDOR_LINE_POINTS }, (_, i) => [
			2 + i / 100,
			45 + (i % 2) / 100
		]);
		expect(corridorLine(line)).toEqual(line);
		expect(
			corridorLine([
				[2, 45],
				[2.0005, 45.0005],
				[2.1, 45]
			])
		).toEqual([
			[2, 45],
			[2.1, 45]
		]);
	});

	it('refuses a shape over the ceilings, and keeps nothing of it', async () => {
		const steps = Array.from({ length: 16_000 }, (_, i): [number, number] => [
			2 + i * 0.0001,
			45 + (i % 2) * (1 - i / 16_000)
		]);
		expect(parseGeomCoords(steps)).toBeNull();
		expect(() => corridorLine(steps)).toThrow(new RouteError('invalid'));
		const scattered = Array.from({ length: 30_000 }, (_, i) => [
			2 + ((i * 7919) % 30_000) / 3000,
			42 + ((i * 104_729) % 29_989) / 3000
		]);
		expect(parseGeomCoords(scattered)).toBeNull();

		const owner = { userId: await makeUser('odd-shape-user') };
		const wide: [number, number][] = Array.from({ length: 150 }, (_, i) => [
			2 + 30 * Math.cos(i * 2.99),
			40 + 30 * Math.sin(i * 2.99)
		]);
		await expect(
			createRoute(sql, owner, { ...sampleRouteInput('Wide'), geomCoords: wide })
		).rejects.toMatchObject({ code: 'invalid' });
		expect(await listRoutes(sql, owner)).toHaveLength(0);

		const { id, geomCoords } = await createRoute(sql, owner, sampleRouteInput('Kept'));
		await expect(updateRoute(sql, owner, id, { geomCoords: wide })).rejects.toMatchObject({
			code: 'invalid'
		});
		expect((await listRoutes(sql, owner))[0].geomCoords).toEqual(geomCoords);
	});

	it('says a save is slow when the database holds its owner too long, and goes on with the next one', async () => {
		const failing = (code: string) =>
			({
				begin: async () => Promise.reject(Object.assign(new Error('late'), { code }))
			}) as unknown as postgres.Sql;
		const owner = { userId: await makeUser('late-user') };
		for (const code of ['55P03', '57014']) {
			await expect(createRoute(failing(code), owner, sampleRouteInput('Late'))).rejects.toMatchObject({
				code: 'slow',
				status: 429
			});
		}
		await expect(createRoute(failing('23514'), owner, sampleRouteInput('Wrong'))).rejects.toMatchObject({
			code: '23514'
		});
		expect((await createRoute(sql, owner, sampleRouteInput('Next'))).name).toBe('Next');
	});

	it('gives the database a few seconds to save a route, and leaves its other queries alone', async () => {
		const owner = { userId: await makeUser('timed-user') };
		const limits = (q: postgres.Sql | postgres.TransactionSql) =>
			q`select current_setting('lock_timeout') as lock, current_setting('statement_timeout') as statement`;
		let during: unknown;
		const watched = {
			begin: (work: (tx: postgres.TransactionSql) => Promise<unknown>) =>
				sql.begin(async (tx) => {
					const saved = await work(tx);
					[during] = await limits(tx);
					return saved;
				})
		} as unknown as postgres.Sql;
		await createRoute(watched, owner, sampleRouteInput('Timed'));
		expect(during).toEqual({ lock: '3s', statement: '8s' });
		expect((await limits(sql))[0]).toEqual({ lock: '0', statement: '0' });
	});

	it('draws one corridor at a time, and lets a few saves wait', async () => {
		const owner = { userId: await makeUser('queue-user') };
		const { id } = await createRoute(sql, owner, sampleRouteInput('Kept'));
		let running = 0;
		let most = 0;
		let release = () => {};
		const held = new Promise<void>((resolve) => (release = resolve));
		const counted = Object.assign((...args: Parameters<typeof sql>) => sql(...args), {
			begin: async (work: (tx: postgres.TransactionSql) => Promise<unknown>) => {
				most = Math.max(most, ++running);
				await held;
				return sql.begin(work).finally(() => running--);
			}
		}) as unknown as postgres.Sql;

		const saves = Array.from({ length: 1 + MAX_WAITING_SAVES }, (_, i) =>
			createRoute(counted, owner, sampleRouteInput(`Save ${i}`))
		);
		await expect(createRoute(counted, owner, sampleRouteInput('Too many'))).rejects.toMatchObject({
			code: 'slow'
		});
		const { geomCoords } = sampleRouteInput('Reshaped');
		await expect(updateRoute(sql, owner, id, { geomCoords })).rejects.toMatchObject({ code: 'slow' });
		// A rename draws nothing: it does not wait.
		expect((await updateRoute(sql, owner, id, { name: 'Renamed' })).name).toBe('Renamed');

		release();
		await Promise.all(saves);
		expect(most).toBe(1);
		expect(await listRoutes(sql, owner)).toHaveLength(2 + MAX_WAITING_SAVES);
		await updateRoute(sql, owner, id, { geomCoords });
	});

	it('rolls back cleanly via 020_routes.down.sql and re-applies cleanly', async () => {
		await sql.unsafe(read('down', '020_routes.down.sql'));
		for (const t of ['routes', 'route_schedules', 'route_alert_occurrences']) {
			expect((await sql`select to_regclass(${t}) as t`)[0].t).toBeNull();
		}
		expect(await sql`select id from schema_migrations where id = '020_routes'`).toHaveLength(0);
		const [freeBefore] = await sql<{ limits: Record<string, unknown> }[]>`
			select limits from plans where code = 'free'`;
		expect(freeBefore.limits.routes).toBeUndefined();

		await sql.unsafe(read('020_routes.sql'));
		await sql.unsafe(`insert into schema_migrations (id) values ('020_routes')`);
		for (const t of ['routes', 'route_schedules', 'route_alert_occurrences']) {
			expect((await sql`select to_regclass(${t}) as t`)[0].t).not.toBeNull();
		}
	});
});
