// Integration tests for routeAlerts.ts, frHolidays.ts, and outbox/notify.ts integration against PGlite+PostGIS.
import { generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import webpush from 'web-push';
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import { UNKNOWN_GUST_HAIL, type GustHailPlace } from '#lib/gustHail.js';
import { cellKey001, cellKey005 } from '#lib/route.js';
import type { TownWeather } from '#lib/townWeather.js';
import type { Alert } from './notify';

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const name of [
		'VIGIE_API_URL',
		'VIGIE_FCM_SERVICE_ACCOUNT',
		'VIGIE_FCM_BASE_URL',
		'VIGIE_VAPID_PUBLIC_KEY',
		'VIGIE_VAPID_PRIVATE_KEY',
		'VIGIE_VAPID_SUBJECT',
		'VIGIE_PUSH_EXTRA_HOSTS',
		'ORIGIN'
	]) {
		Object.defineProperty(out, name, { enumerable: true, get: () => env[name] });
	}
	return out;
});

const { fcmMessage, resetFcm } = await import('./fcm');
const { isFrenchHolidayDate, isFrenchPublicHoliday } = await import('./frHolidays');
const { dispatchDeliveries, matchAndNotify } = await import('./notify');
const { saveNativeDevice } = await import('./push');
const { createRoute } = await import('./routes');
const { resolveDepartureUtc, routeAlertsInterval, runRouteAlerts, scheduleJitterSeconds } =
	await import('./routeAlerts');

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;
let saDir: string;
const vapid = webpush.generateVAPIDKeys();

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

let tokSeq = 0;
const makeToken = (prefix = 'rt') => `${prefix}${++tokSeq}:APA91b${'x'.repeat(140)}`;

async function makeUser(name: string): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into users (id, name, lang) values (gen_random_uuid(), ${name}, 'fr') returning id`;
	return row.id;
}

function makeSample(index: number, lat: number, lon: number, offsetS: number) {
	return {
		index,
		lat,
		lon,
		eleM: 50,
		distM: index * 1000,
		offsetS,
		cell005: cellKey005(lat, lon),
		cell001: cellKey001(lat, lon)
	};
}

function makeHourlyTown(
	lat: number,
	lon: number,
	baseUtc: number,
	precipMm: number,
	gustKmh: number
): TownWeather {
	return {
		lat,
		lon,
		utcOffsetS: 3600,
		provider: 'open-meteo',
		current: null,
		rain: null,
		daily: [],
		hourly: Array.from({ length: 10 }, (_, i) => ({
			t: baseUtc + i * 3600,
			tempC: 12,
			feelsLikeC: 11,
			precipMm,
			precipProbPct: 80,
			windKmh: 15,
			windGustKmh: gustKmh,
			windDeg: 220,
			cloudCoverPct: 70,
			weatherCode: precipMm > 0 ? 61 : 2,
			isDay: true
		}))
	};
}

beforeAll(async () => {
	saDir = mkdtempSync(join(tmpdir(), 'vigie-route-alerts-'));
	const saPath = join(saDir, 'sa.json');
	writeFileSync(
		saPath,
		JSON.stringify({
			type: 'service_account',
			project_id: 'vigie-test',
			client_email: 'push@vigie-test.iam.gserviceaccount.com',
			private_key: generateKeyPairSync('rsa', { modulusLength: 2048 })
				.privateKey.export({ type: 'pkcs8', format: 'pem' })
				.toString(),
			token_uri: 'https://oauth2.example.org/token'
		})
	);
	env.VIGIE_FCM_SERVICE_ACCOUNT = saPath;
	env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
	env.VIGIE_VAPID_PUBLIC_KEY = vapid.publicKey;
	env.VIGIE_VAPID_PRIVATE_KEY = vapid.privateKey;
	env.ORIGIN = 'https://vigie.example';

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

afterEach(async () => {
	vi.unstubAllGlobals();
	vi.restoreAllMocks();
	resetFcm();
	await sql`delete from notification_deliveries`;
	await sql`delete from route_alert_occurrences`;
	await sql`delete from route_schedules`;
	await sql`delete from routes`;
	await sql`delete from push_subscriptions`;
	await sql`delete from users`;
});

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
	rmSync(saDir, { recursive: true, force: true });
});

describe('frHolidays & DST/interval helpers', () => {
	it('computes fixed and Easter-based French public holidays algorithmically', () => {
		expect(isFrenchPublicHoliday(2026, 1, 1)).toBe(true);
		expect(isFrenchPublicHoliday(2026, 5, 1)).toBe(true);
		expect(isFrenchPublicHoliday(2026, 5, 8)).toBe(true);
		expect(isFrenchPublicHoliday(2026, 7, 14)).toBe(true);
		expect(isFrenchPublicHoliday(2026, 12, 25)).toBe(true);
		// 2026 Easter Sunday = April 5 -> Easter Monday Apr 6, Ascension May 14, Whit Monday May 25
		expect(isFrenchHolidayDate('2026-04-06')).toBe(true);
		expect(isFrenchHolidayDate('2026-05-14')).toBe(true);
		expect(isFrenchHolidayDate('2026-05-25')).toBe(true);
		// 2025 Easter Sunday = April 20 -> Easter Monday Apr 21, Ascension May 29, Whit Monday Jun 9
		expect(isFrenchHolidayDate('2025-04-21')).toBe(true);
		expect(isFrenchHolidayDate('2025-05-29')).toBe(true);
		expect(isFrenchHolidayDate('2025-06-09')).toBe(true);
		expect(isFrenchHolidayDate('2026-05-15')).toBe(false);
	});

	it('resolves DST spring-forward and fall-back departure times accurately in Europe/Paris', () => {
		// Winter (CET = UTC+1): 08:00 -> 07:00Z
		expect(resolveDepartureUtc('2026-03-28', '08:00', 'Europe/Paris')).toBe(
			Math.floor(Date.UTC(2026, 2, 28, 7, 0, 0) / 1000)
		);
		// Spring-forward day 2026-03-29 (CEST = UTC+2): 08:00 -> 06:00Z
		expect(resolveDepartureUtc('2026-03-29', '08:00', 'Europe/Paris')).toBe(
			Math.floor(Date.UTC(2026, 2, 29, 6, 0, 0) / 1000)
		);
		// Fall-back day 2026-10-25 (CET = UTC+1 at 08:00): 08:00 -> 07:00Z
		expect(resolveDepartureUtc('2026-10-25', '08:00', 'Europe/Paris')).toBe(
			Math.floor(Date.UTC(2026, 9, 25, 7, 0, 0) / 1000)
		);
	});

	it('parses VIGIE_ROUTE_ALERTS_INTERVAL_S cleanly', () => {
		expect(routeAlertsInterval(undefined)).toBe(300_000);
		expect(routeAlertsInterval('0')).toBeNull();
		expect(routeAlertsInterval('2')).toBe(300_000);
		expect(routeAlertsInterval('15')).toBe(15_000);
	});
});

describe('runRouteAlerts, sequential fallback, PostGIS corridor & outbox delivery', () => {
	it('enforces intra-window jitter, skip_fr_holidays, quiet hours, and allow_during_quiet_hours', async () => {
		const uid = await makeUser('schedule-user');
		await saveNativeDevice(sql, uid, makeToken('sched'));

		// 2026-05-14 is Ascension (Thursday, weekday=4), 08:00 Europe/Paris (CEST=UTC+2 -> 06:00Z).
		const route = await createRoute(
			sql,
			{ userId: uid },
			{
				name: 'Holiday Route',
				profile: 'car',
				waypoints: [
					{ lat: 48.85, lon: 2.35 },
					{ lat: 48.9, lon: 2.4 }
				],
				geomCoords: [
					[2.35, 48.85],
					[2.4, 48.9]
				],
				distanceM: 10_000,
				nominalDurationS: 900,
				samples: [makeSample(0, 48.85, 2.35, 0), makeSample(1, 48.9, 2.4, 900)],
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5],
					skipFrHolidays: true,
					departureLocalTime: '08:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: false,
					allowDuringQuietHours: false
				}
			}
		);
		const schedId = route.schedules[0].id;
		const jitterS = scheduleJitterSeconds(schedId);
		expect(jitterS).toBeGreaterThanOrEqual(0);
		expect(jitterS).toBeLessThan(300);

		const tDepAscension = Math.floor(Date.UTC(2026, 4, 14, 6, 0, 0) / 1000);
		const runHoliday = await runRouteAlerts(sql, {
			now: () => new Date((tDepAscension - 600) * 1000)
		});
		expect(runHoliday.due).toBe(0);

		// Regular Friday 2026-05-15 at 08:00 Europe/Paris (06:00Z): before jitter -> 0 due; inside window -> 1 due.
		const tDepFriday = Math.floor(Date.UTC(2026, 4, 15, 6, 0, 0) / 1000);
		const tStart = tDepFriday - 45 * 60 + jitterS;
		const beforeJitter = await runRouteAlerts(sql, {
			now: () => new Date((tStart - 1) * 1000)
		});
		expect(beforeJitter.due).toBe(0);

		// Inside window with calm weather -> 'clear'.
		const clearBase = tDepFriday - 3600;
		const runClear = await runRouteAlerts(sql, {
			now: () => new Date(tStart * 1000),
			pauseMs: 0,
			readRainSoon: async () => ({ places: new Map(), attribution: null, generatedUtc: tStart }),
			readGustHailSoon: async () => ({
				places: new Map(),
				attribution: null,
				generatedUtc: tStart,
				hailSmallKgM2: 8
			}),
			readAlertPoints: async (cells) => ({
				places: new Map(
					cells.map((c) => [cellKey005(c.lat, c.lon), makeHourlyTown(c.lat, c.lon, clearBase, 0, 15)])
				),
				attribution: 'Open-Meteo'
			}),
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
		expect(runClear.due).toBe(1);
		expect(runClear.clear).toBe(1);

		// Quiet hours test: 06:15 Paris time (< 07:00) on 2026-05-16 (Saturday, weekday=6).
		await sql`
			update route_schedules set weekdays = '{6}', departure_local_time = '06:30', allow_during_quiet_hours = false
			where id = ${schedId}`;
		const tDepQuiet = Math.floor(Date.UTC(2026, 4, 16, 4, 30, 0) / 1000); // 06:30 CEST
		const runQuiet = await runRouteAlerts(sql, {
			now: () => new Date((tDepQuiet - 600) * 1000),
			pauseMs: 0,
			readRainSoon: async () => ({ places: new Map(), attribution: null, generatedUtc: tDepQuiet - 600 }),
			readGustHailSoon: async () => ({
				places: new Map(),
				attribution: null,
				generatedUtc: tDepQuiet - 600,
				hailSmallKgM2: 8
			}),
			readAlertPoints: async (cells) => ({
				places: new Map(
					cells.map((c) => [
						cellKey005(c.lat, c.lon),
						makeHourlyTown(c.lat, c.lon, tDepQuiet - 3600, 3.0, 20)
					])
				),
				attribution: 'Open-Meteo'
			}),
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
		expect(runQuiet.quiet).toBe(1);
	});

	it('retries unknown up to attempts < 3 and runs sequential <=20-cell /v1/points fallback', async () => {
		const uid = await makeUser('fallback-user');
		await saveNativeDevice(sql, uid, makeToken('fb'));

		// Build 25 distinct 0.05° cells so /v1/points fallback must split into 2 sequential batches (20 + 5).
		const samples = Array.from({ length: 25 }, (_, i) => makeSample(i, 48.0 + i * 0.1, 2.0, i * 60));
		const route = await createRoute(
			sql,
			{ userId: uid },
			{
				name: 'Long Corridor',
				profile: 'bike',
				waypoints: [
					{ lat: 48.0, lon: 2.0 },
					{ lat: 50.4, lon: 2.0 }
				],
				geomCoords: [
					[2.0, 48.0],
					[2.0, 50.4]
				],
				distanceM: 250_000,
				nominalDurationS: 24 * 60,
				samples,
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5, 6, 7],
					skipFrHolidays: false,
					departureLocalTime: '12:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 35,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: false,
					allowDuringQuietHours: true
				}
			}
		);

		const tDep = Math.floor(Date.UTC(2026, 4, 15, 10, 0, 0) / 1000); // 12:00 CEST
		const evalAt = new Date((tDep - 600) * 1000);
		const batchSizes: number[] = [];
		let inFlight = 0;
		let maxInFlight = 0;

		// Failing fallback -> status = 'unknown' (never 'clear'), retried up to attempts = 3.
		for (let attempt = 1; attempt <= 4; attempt++) {
			const res = await runRouteAlerts(sql, {
				now: () => evalAt,
				pauseMs: 0,
				readRainSoon: async (cells) => ({
					places: new Map(
						cells.map((c) => [
							cellKey001(c.lat, c.lon),
							{
								status: 'outside',
								source: null,
								horizonMinutes: null,
								wetNow: null,
								rainStartsUtc: null,
								rainEndsUtc: null,
								maxMmH: null,
								rate5mMmH: []
							}
						])
					),
					attribution: null,
					generatedUtc: tDep - 600
				}),
				readGustHailSoon: async (cells) => ({
					places: new Map(
						cells.map((c) => [
							cellKey005(c.lat, c.lon),
							{
								status: 'unknown',
								source: null,
								runUtc: null,
								stepEndUtc: [],
								gustKmh: [],
								hailKgM2: [],
								rainMm: []
							}
						])
					),
					attribution: null,
					generatedUtc: tDep - 600,
					hailSmallKgM2: 8
				}),
				readAlertPoints: async (cells) => {
					inFlight++;
					maxInFlight = Math.max(maxInFlight, inFlight);
					batchSizes.push(cells.length);
					await Promise.resolve();
					inFlight--;
					throw new Error('upstream 503');
				},
				readServed: async () => ['FR'],
				readAlerts: async () => ({ alerts: [], complete: true })
			});
			if (attempt <= 3) {
				expect(res.unknown).toBe(1);
			} else {
				// 4th attempt skipped because attempts == 3!
				expect(res.due).toBe(0);
			}
		}

		expect(maxInFlight).toBe(1);
		expect(batchSizes.slice(0, 2)).toEqual([20, 5]);
		const [occ] = await sql<{ status: string; attempts: number }[]>`
			select status, attempts from route_alert_occurrences where route_id = ${route.id}`;
		expect(occ).toEqual({ status: 'unknown', attempts: 3 });
	});

	it.each([
		['DE', false],
		['FR', true]
	])(
		'intersects PostGIS corridor vigilances, runs 30m window, survives matchAndNotify, and syncs dispatchDeliveries (warnings of %s unread, said: %s)',
		async (unread, said) => {
			const uid = await makeUser('corridor-user');
			await saveNativeDevice(sql, uid, makeToken('corridor'));

			const route = await createRoute(
				sql,
				{ userId: uid },
				{
					name: 'Paris -> Versailles',
					profile: 'bike',
					waypoints: [
						{ lat: 48.85, lon: 2.35 },
						{ lat: 48.8, lon: 2.13 }
					],
					geomCoords: [
						[2.35, 48.85],
						[2.13, 48.8]
					],
					distanceM: 18_000,
					nominalDurationS: 3600,
					samples: [makeSample(0, 48.85, 2.35, 0), makeSample(1, 48.8, 2.13, 3600)],
					schedule: {
						direction: 'outbound',
						enabled: true,
						weekdays: [1, 2, 3, 4, 5, 6, 7],
						skipFrHolidays: false,
						departureLocalTime: '14:00',
						timeZone: 'Europe/Paris',
						leadMinutes: 45,
						rainEnabled: true,
						gustThresholdKmh: 35,
						hailEnabled: true,
						vigilanceMinLevel: 'YELLOW',
						suggestWindow30m: true,
						allowDuringQuietHours: true
					}
				}
			);

			const tDep = Math.floor(Date.UTC(2026, 4, 15, 12, 0, 0) / 1000); // 14:00 CEST
			const nowS = tDep - 600;
			const start5m = nowS - (nowS % 300);

			// Rain is active from nowS through tDep + 15m (covering -10, -5, 0, +5, +10), clearing at tDep + 15m -> +15m wins!
			const rate5m = Array.from({ length: 24 }, (_, idx) => {
				const stepStart = start5m + idx * 300;
				return stepStart >= start5m && stepStart < tDep + 900 ? 5.0 : 0;
			});

			// Official ORANGE vigilance polygon overlapping route corridor (2.1..2.4, 48.78..48.88).
			const orangeAlert: Alert = {
				key: 'w:FR:test-orange',
				kind: 'VIGILANCE',
				level: 'ORANGE',
				cc: 'FR',
				areaSlug: 'paris',
				url: '/warning/fr/test',
				box: [2.1, 48.78, 2.4, 48.88],
				geometry: {
					type: 'Polygon',
					coordinates: [
						[
							[2.1, 48.78],
							[2.4, 48.78],
							[2.4, 48.88],
							[2.1, 48.88],
							[2.1, 48.78]
						]
					]
				},
				expiresAt: new Date((tDep + 7200) * 1000),
				title: () => 'Vigilance orange orages'
			};

			const run = await runRouteAlerts(sql, {
				now: () => new Date(nowS * 1000),
				pauseMs: 0,
				readRainSoon: async (cells) => ({
					places: new Map(
						cells.map((c) => [
							cellKey001(c.lat, c.lon),
							{
								status: 'ok',
								source: 'meteofrance_piaf',
								horizonMinutes: 120,
								wetNow: false,
								rainStartsUtc: tDep,
								rainEndsUtc: tDep + 900,
								maxMmH: 5.0,
								startUtc: start5m,
								intervalMinutes: 5,
								rate5mMmH: rate5m
							}
						])
					),
					attribution: 'Météo-France',
					generatedUtc: nowS
				}),
				readGustHailSoon: async (cells) => ({
					places: new Map(
						cells.map((c) => [
							cellKey005(c.lat, c.lon),
							{
								status: 'ok',
								source: 'meteofrance_shortterm',
								runUtc: nowS - 600,
								stepEndUtc: Array.from({ length: 24 }, (_, k) => start5m + (k + 1) * 900),
								gustKmh: Array(24).fill(25),
								hailKgM2: Array(24).fill(0),
								rainMm: Array(24).fill(0)
							}
						])
					),
					attribution: 'Météo-France',
					generatedUtc: nowS,
					hailSmallKgM2: 8
				}),
				readAlertPoints: async (cells) => ({
					places: new Map(
						cells.map((c) => [cellKey005(c.lat, c.lon), makeHourlyTown(c.lat, c.lon, start5m - 3600, 0, 20)])
					),
					attribution: 'Météo-France'
				}),
				readServed: async () => ['FR'],
				readAlerts: async () => ({ alerts: [orangeAlert], complete: false, unread: [unread] })
			});

			expect(run.alerted).toBe(1);

			const [deliveryBefore] = await sql<
				{ status: string; level: string; payload: Record<string, unknown>; route_occurrence_id: string }[]
			>`
			select status, level, payload, route_occurrence_id::text from notification_deliveries`;
			expect(deliveryBefore.status).toBe('pending');
			expect(deliveryBefore.level).toBe('ORANGE');
			expect(deliveryBefore.payload.kind).toBe('route_alert');
			expect(deliveryBefore.payload.target).toBe(`${route.id}:outbound`);
			expect(deliveryBefore.payload.offset_min).toBe(15);

			// CRITICAL: matchAndNotify() with 0 zones MUST NOT cancel pending route deliveries!
			await matchAndNotify(sql, { now: () => new Date(nowS * 1000), dispatch: false });
			const [afterEmptyMatch] = await sql<{ status: string }[]>`
			select status from notification_deliveries`;
			expect(afterEmptyMatch.status).toBe('pending');

			// CRITICAL: matchAndNotify() with zones present and complete=true MUST NOT expire pending route deliveries!
			await sql`insert into zones (id, user_id, name, kind, country, kinds)
			values (gen_random_uuid(), ${uid}, 'France', 'country', 'FR', '{VIGILANCE}')`;
			await matchAndNotify(sql, {
				now: () => new Date(nowS * 1000),
				dispatch: false,
				readServed: async () => ['FR'],
				readAlerts: async () => ({ alerts: [], complete: true })
			});
			const [afterFullMatch] = await sql<{ status: string }[]>`
			select status from notification_deliveries`;
			expect(afterFullMatch.status).toBe('pending');

			// Verify fcmMessage() puts offset_min into data and dispatchDeliveries transitions occurrence to 'alerted'.
			const fcmPayloads: Record<string, unknown>[] = [];
			vi.stubGlobal(
				'fetch',
				vi.fn(async (input: string | URL, init?: RequestInit) => {
					const url = String(input);
					if (url.includes('oauth2.example.org')) {
						return new Response(JSON.stringify({ access_token: 'tok-test', expires_in: 3600 }), {
							status: 200
						});
					}
					if (init?.body) fcmPayloads.push(JSON.parse(String(init.body)));
					return new Response(JSON.stringify({ name: 'projects/vigie-test/messages/1' }), { status: 200 });
				})
			);

			// Calculated 15 minutes before it leaves.
			await sql`
			update notification_deliveries set payload = payload || ${sql.json({ found: nowS + 10 - 900 })}
			where route_occurrence_id is not null`;
			const sent = await dispatchDeliveries(sql, { now: () => new Date((nowS + 10) * 1000) });
			expect(sent).toBe(1);
			expect(fcmPayloads).toHaveLength(1);
			const msgData = (fcmPayloads[0].message as Record<string, unknown>).data as Record<string, unknown>;
			const { notification } = fcmPayloads[0].message as { notification: { title: string; body: string } };
			expect(notification.title).toMatch(/orange/);
			// The hazards could not be read, or another country's warnings: not this route's affair.
			expect(/non toutes lues|Not all official/.test(notification.body)).toBe(said);
			expect(notification.body).not.toMatch(/incomplète|incomplete/);
			expect(notification.body).toMatch(/(Alerte calculée à|Alert calculated at) .+\.$/);
			expect(msgData.kind).toBe('route_alert');
			expect(msgData.target).toBe(`${route.id}:outbound`);
			expect(msgData.offset_min).toBe('15');

			const [occAfter] = await sql<{ status: string; recommended_offset_min: number | null }[]>`
			select status, recommended_offset_min from route_alert_occurrences where route_id = ${route.id}`;
			expect(occAfter).toEqual({ status: 'alerted', recommended_offset_min: 15 });

			// Also verify fcmMessage direct helper preserves offsetMin.
			const built = fcmMessage('tok', {
				title: 'T',
				body: 'B',
				url: '/',
				tag: 'tag',
				kind: 'route_alert',
				target: 'id:outbound',
				at: 12345,
				offsetMin: -10
			});
			expect((built.message as { data: Record<string, string> }).data.offset_min).toBe('-10');
		}
	);

	it('transitions route_alert_occurrences to none, failed (permanent), and failed (expired)', async () => {
		const uid = await makeUser('transitions-user');
		const r = await createRoute(
			sql,
			{ userId: uid },
			{
				name: 'Transitions',
				profile: 'car',
				waypoints: [
					{ lat: 48.85, lon: 2.35 },
					{ lat: 48.9, lon: 2.4 }
				],
				geomCoords: [
					[2.35, 48.85],
					[2.4, 48.9]
				],
				distanceM: 5000,
				nominalDurationS: 600,
				samples: [makeSample(0, 48.85, 2.35, 0), makeSample(1, 48.9, 2.4, 600)],
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5, 6, 7],
					skipFrHolidays: false,
					departureLocalTime: '10:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: false,
					allowDuringQuietHours: true
				}
			}
		);
		const schedId = r.schedules[0].id;
		const now = new Date('2026-05-15T08:00:00Z');
		const future = new Date('2026-05-15T10:00:00Z');

		// 1. No push targets -> 'none'
		const [occNone] = await sql<{ id: string }[]>`
			insert into route_alert_occurrences (schedule_id, route_id, direction, local_date, departure_utc, status)
			values (${schedId}, ${r.id}, 'outbound', '2026-05-15', ${future}, 'pending') returning id`;
		await sql`
			insert into notification_deliveries (user_id, recipient_key, alert_key, level, title, body, url, tag, route_occurrence_id, next_retry_at, expires_at)
			values (${uid}, ${'u:' + uid}, 'route:none', 'YELLOW', 'T', 'B', '/', 'route:none', ${occNone.id}, ${now}, ${future})`;
		await dispatchDeliveries(sql, { now: () => now });
		expect(
			(
				await sql<{ status: string }[]>`select status from route_alert_occurrences where id = ${occNone.id}`
			)[0].status
		).toBe('none');

		// 2. Permanent failure -> 'failed'
		await saveNativeDevice(sql, uid, makeToken('permfail'));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				if (String(input).includes('oauth2.example.org')) {
					return new Response(JSON.stringify({ access_token: 'tok', expires_in: 3600 }), { status: 200 });
				}
				return new Response(
					JSON.stringify({ error: { status: 'INVALID_ARGUMENT', message: 'bad payload' } }),
					{
						status: 400
					}
				);
			})
		);
		const [occFail] = await sql<{ id: string }[]>`
			insert into route_alert_occurrences (schedule_id, route_id, direction, local_date, departure_utc, status)
			values (${schedId}, ${r.id}, 'outbound', '2026-05-16', ${future}, 'pending') returning id`;
		await sql`
			insert into notification_deliveries (user_id, recipient_key, alert_key, level, title, body, url, tag, route_occurrence_id, next_retry_at, expires_at)
			values (${uid}, ${'u:' + uid}, 'route:fail', 'YELLOW', 'T', 'B', '/', 'route:fail', ${occFail.id}, ${now}, ${future})`;
		await dispatchDeliveries(sql, { now: () => now });
		expect(
			(
				await sql<{ status: string }[]>`select status from route_alert_occurrences where id = ${occFail.id}`
			)[0].status
		).toBe('failed');

		// 3. Expired delivery -> 'failed'
		const [occExp] = await sql<{ id: string }[]>`
			insert into route_alert_occurrences (schedule_id, route_id, direction, local_date, departure_utc, status)
			values (${schedId}, ${r.id}, 'outbound', '2026-05-17', ${now}, 'pending') returning id`;
		await sql`
			insert into notification_deliveries (user_id, recipient_key, alert_key, level, title, body, url, tag, route_occurrence_id, next_retry_at, expires_at)
			values (${uid}, ${'u:' + uid}, 'route:exp', 'YELLOW', 'T', 'B', '/', 'route:exp', ${occExp.id}, ${now}, ${now})`;
		await dispatchDeliveries(sql, { now: () => new Date(now.getTime() + 1000) });
		expect(
			(await sql<{ status: string }[]>`select status from route_alert_occurrences where id = ${occExp.id}`)[0]
				.status
		).toBe('failed');

		// 4. Partial multi-device send (res.transient && allSucceeded.length > 0) -> 'alerted'
		await saveNativeDevice(sql, uid, makeToken('partial2'));
		let callIdx = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				if (String(input).includes('oauth2.example.org')) {
					return new Response(JSON.stringify({ access_token: 'tok', expires_in: 3600 }), { status: 200 });
				}
				callIdx++;
				return callIdx === 1
					? new Response(JSON.stringify({ name: 'projects/vigie-test/messages/ok' }), { status: 200 })
					: new Response('unavailable', { status: 503 });
			})
		);
		const [occPart] = await sql<{ id: string }[]>`
			insert into route_alert_occurrences (schedule_id, route_id, direction, local_date, departure_utc, status)
			values (${schedId}, ${r.id}, 'outbound', '2026-05-18', ${future}, 'pending') returning id`;
		await sql`
			insert into notification_deliveries (user_id, recipient_key, alert_key, level, title, body, url, tag, route_occurrence_id, next_retry_at, expires_at)
			values (${uid}, ${'u:' + uid}, 'route:part', 'YELLOW', 'T', 'B', '/', 'route:part', ${occPart.id}, ${now}, ${future})`;
		await dispatchDeliveries(sql, { now: () => now });
		expect(
			(
				await sql<{ status: string }[]>`select status from route_alert_occurrences where id = ${occPart.id}`
			)[0].status
		).toBe('alerted');
	});

	it('reverses sample offsets for return direction', async () => {
		const uid = await makeUser('return-user');
		await saveNativeDevice(sql, uid, makeToken('ret'));
		await createRoute(
			sql,
			{ userId: uid },
			{
				name: 'Return Commute',
				profile: 'car',
				waypoints: [
					{ lat: 48.85, lon: 2.35 },
					{ lat: 48.9, lon: 2.4 }
				],
				geomCoords: [
					[2.35, 48.85],
					[2.4, 48.9]
				],
				distanceM: 10_000,
				nominalDurationS: 3600,
				samples: [makeSample(0, 48.85, 2.35, 0), makeSample(1, 48.9, 2.4, 3600)],
				schedule: {
					direction: 'return',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5, 6, 7],
					skipFrHolidays: false,
					departureLocalTime: '18:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: false,
					allowDuringQuietHours: true
				}
			}
		);

		const tDep = Math.floor(Date.UTC(2026, 4, 15, 16, 0, 0) / 1000); // 18:00 CEST
		const nowS = tDep - 600;
		const start5m = nowS - (nowS % 300);
		// Rain only at start point (48.85, 2.35) at tDep + 3600 (return arrival!) -> 0 at outbound departure tDep.
		const startCell005 = cellKey005(48.85, 2.35);
		const endCell005 = cellKey005(48.9, 2.4);

		const run = await runRouteAlerts(sql, {
			now: () => new Date(nowS * 1000),
			pauseMs: 0,
			readRainSoon: async () => ({ places: new Map(), attribution: null, generatedUtc: nowS }),
			readGustHailSoon: async () => ({
				places: new Map(),
				attribution: null,
				generatedUtc: nowS,
				hailSmallKgM2: 8
			}),
			readAlertPoints: async () => {
				const startTown = makeHourlyTown(48.85, 2.35, tDep - 3600, 0, 15);
				startTown.hourly = startTown.hourly.map((h) =>
					h.t <= tDep + 3600 && tDep + 3600 < h.t + 3600 ? { ...h, precipMm: 3.5 } : h
				);
				return {
					places: new Map([
						[startCell005, startTown],
						[endCell005, makeHourlyTown(48.9, 2.4, start5m - 3600, 0, 15)]
					]),
					attribution: 'Open-Meteo'
				};
			},
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
		expect(run.alerted).toBe(1);
	});

	it('triggers /v1/points fallback when 5m and 15m rain only cover complementary delta subsets, and uses snapped grid keys', async () => {
		const uid = await makeUser('subset-fallback-user');
		await saveNativeDevice(sql, uid, makeToken('subfb'));
		// Use IEEE-754 boundary coordinates (0.235 / 0.075) to verify parseCellKey consistency.
		const s0 = makeSample(0, 48.235, 2.075, 0);
		const s1 = makeSample(1, 48.285, 2.125, 600);
		const route = await createRoute(
			sql,
			{ userId: uid },
			{
				name: 'Subset Fallback',
				profile: 'car',
				waypoints: [
					{ lat: 48.235, lon: 2.075 },
					{ lat: 48.285, lon: 2.125 }
				],
				geomCoords: [
					[2.075, 48.235],
					[2.125, 48.285]
				],
				distanceM: 8_000,
				nominalDurationS: 600,
				samples: [s0, s1],
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5, 6, 7],
					skipFrHolidays: false,
					departureLocalTime: '14:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: true,
					allowDuringQuietHours: true
				}
			}
		);

		const tDep = Math.floor(Date.UTC(2026, 4, 15, 12, 0, 0) / 1000); // 14:00 CEST
		const nowS = tDep - 1200; // 20 min before departure -> all [-15..+15] deltas are >= nowS

		// 5m rain covers only [tDep - 15m, tDep + 5m) (missing +5, +10, +15 for s0 and +10, +15 for s1).
		const rainStart = tDep - 15 * 60;
		const rainCalls: { lat: number; lon: number }[][] = [];
		const gustCalls: { lat: number; lon: number }[][] = [];
		let fallbackCalls = 0;

		const run = await runRouteAlerts(sql, {
			now: () => new Date(nowS * 1000),
			pauseMs: 0,
			readRainSoon: async (cells) => {
				rainCalls.push(cells);
				return {
					places: new Map(
						cells.map((c) => [
							`${c.lat},${c.lon}`,
							{
								status: 'ok',
								source: 'meteofrance_piaf',
								horizonMinutes: 20,
								wetNow: true,
								rainStartsUtc: rainStart,
								rainEndsUtc: rainStart + 20 * 60,
								maxMmH: 3.0,
								startUtc: rainStart,
								intervalMinutes: 5,
								rate5mMmH: [3.0, 3.0, 3.0, 3.0]
							}
						])
					),
					attribution: 'Météo-France',
					generatedUtc: nowS
				};
			},
			readGustHailSoon: async (cells) => {
				gustCalls.push(cells);
				// Two 15-min steps: step 0 (tDep - 15m .. tDep] has rainMm = null (so early deltas miss 15m rain),
				// step 1 (tDep .. tDep + 15m] and step 2 (tDep + 15m .. tDep + 30m] have rainMm = 0.0 (late deltas covered).
				const stepEnds = [tDep, tDep + 900, tDep + 1800];
				return {
					places: new Map(
						cells.map((c) => [
							`${c.lat},${c.lon}`,
							{
								status: 'ok',
								source: 'meteofrance_shortterm',
								runUtc: nowS - 300,
								stepEndUtc: stepEnds,
								gustKmh: [20, 20, 20],
								hailKgM2: [0, 0, 0],
								rainMm: [null, 0, 0]
							}
						])
					),
					attribution: 'Météo-France',
					generatedUtc: nowS,
					hailSmallKgM2: 8
				};
			},
			readAlertPoints: async (cells) => {
				fallbackCalls++;
				// Rainy in the tDep hour, dry in the tDep+3600 hour (if needed) or uniform hourly so 30m window completes.
				const tHour = tDep - (tDep % 3600);
				return {
					places: new Map(
						cells.map((c) => [cellKey005(c.lat, c.lon), makeHourlyTown(c.lat, c.lon, tHour - 3600, 2.0, 20)])
					),
					attribution: 'Open-Meteo'
				};
			},
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});

		// Verify snapped grid coordinates were passed to readRainSoon and readGustHailSoon.
		expect(rainCalls[0]).toEqual([
			{ lat: Number(s0.cell001.split(',')[0]), lon: Number(s0.cell001.split(',')[1]) },
			{ lat: Number(s1.cell001.split(',')[0]), lon: Number(s1.cell001.split(',')[1]) }
		]);
		expect(gustCalls[0]).toEqual([
			{ lat: Number(s0.cell005.split(',')[0]), lon: Number(s0.cell005.split(',')[1]) },
			{ lat: Number(s1.cell005.split(',')[0]), lon: Number(s1.cell005.split(',')[1]) }
		]);
		// Must have triggered /v1/points fallback because neither 5m nor 15m covered all deltas uniformly!
		expect(fallbackCalls).toBe(1);
		expect(run.alerted).toBe(1);

		const [occ] = await sql<{ status: string; recommended_offset_min: number | null }[]>`
			select status, recommended_offset_min from route_alert_occurrences where route_id = ${route.id}`;
		expect(occ.status).toBe('pending');
		// With complete hourly data from fallback, evaluateRouteWindow returns a non-null delta (0 here since uniform).
		expect(occ.recommended_offset_min).toBe(0);
	});

	/**
	 * One run for a route that passes in the steps ending at the departure and 15 min later: `hail` gives the six steps from
	 * 30 min before the departure to 45 min after it, so that the passages are its third and fourth values.
	 */
	async function runWithHail(c: {
		/** Null: the hail could not be read; 'outside': the model does not cover the route; 'throws': its request fails. */
		hail: number[] | null | 'outside' | 'throws';
		small: number | null;
		hailEnabled?: boolean;
		gustKmh?: number;
		rainMm?: number[];
		hourlyRainMm?: number;
		/** The hourly rain only from there (seconds after the departure). */
		hourlyRainFromS?: number;
		suggestWindow30m?: boolean;
	}) {
		const uid = await makeUser('hail-user');
		await saveNativeDevice(sql, uid, makeToken('hail'));
		await createRoute(
			sql,
			{ userId: uid },
			{
				name: 'Hail Route',
				profile: 'car',
				waypoints: [
					{ lat: 48.85, lon: 2.35 },
					{ lat: 48.9, lon: 2.4 }
				],
				geomCoords: [
					[2.35, 48.85],
					[2.4, 48.9]
				],
				distanceM: 10_000,
				nominalDurationS: 600,
				samples: [makeSample(0, 48.85, 2.35, 0), makeSample(1, 48.9, 2.4, 600)],
				schedule: {
					direction: 'outbound',
					enabled: true,
					weekdays: [1, 2, 3, 4, 5, 6, 7],
					skipFrHolidays: false,
					departureLocalTime: '14:00',
					timeZone: 'Europe/Paris',
					leadMinutes: 45,
					rainEnabled: true,
					gustThresholdKmh: 60,
					hailEnabled: c.hailEnabled ?? true,
					vigilanceMinLevel: 'YELLOW',
					suggestWindow30m: c.suggestWindow30m ?? false,
					allowDuringQuietHours: true
				}
			}
		);
		const tDep = Math.floor(Date.UTC(2026, 4, 15, 12, 0, 0) / 1000); // 14:00 CEST
		const from = c.hourlyRainFromS;
		const dryBefore = (town: TownWeather): TownWeather =>
			from === undefined
				? town
				: { ...town, hourly: town.hourly?.map((h) => (h.t < tDep + from ? { ...h, precipMm: 0 } : h)) };
		const nowS = tDep - 40 * 60; // every step is still ahead, as the API only gives those
		return runRouteAlerts(sql, {
			now: () => new Date(nowS * 1000),
			pauseMs: 0,
			readRainSoon: async () => ({ places: new Map(), attribution: null, generatedUtc: nowS }),
			readGustHailSoon: async (cells) => {
				if (c.hail === 'throws') throw new Error('upstream 503');
				const place: GustHailPlace = Array.isArray(c.hail)
					? {
							status: 'ok',
							source: 'meteofrance_shortterm',
							runUtc: nowS - 600,
							stepEndUtc: [-1800, -900, 0, 900, 1800, 2700].map((s) => tDep + s),
							gustKmh: Array(6).fill(c.gustKmh ?? 20),
							hailKgM2: c.hail,
							rainMm: c.rainMm ?? Array(6).fill(0)
						}
					: { ...UNKNOWN_GUST_HAIL, status: c.hail === 'outside' ? 'outside' : 'unknown' };
				return {
					places: new Map(cells.map((cell) => [cellKey005(cell.lat, cell.lon), place])),
					attribution: 'Météo-France',
					generatedUtc: nowS,
					hailSmallKgM2: c.small
				};
			},
			readAlertPoints: async (cells) => ({
				places: new Map(
					cells.map((cell) => [
						cellKey005(cell.lat, cell.lon),
						dryBefore(makeHourlyTown(cell.lat, cell.lon, tDep - 3600, c.hourlyRainMm ?? 0, 20))
					])
				),
				attribution: 'Open-Meteo'
			}),
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
	}

	it.each([
		{ hail: 7.9, small: 8, alerted: 0, clear: 1 },
		{ hail: 8, small: 8, alerted: 1, clear: 0 },
		{ hail: 8, small: null, alerted: 1, clear: 0 },
		{ hail: 8, small: 10, alerted: 0, clear: 1 }
	])('tells hail of $hail kg/m² with a threshold of $small: $alerted alert', async (c) => {
		const run = await runWithHail({ hail: Array(6).fill(c.hail), small: c.small });
		expect(run).toMatchObject({ due: 1, alerted: c.alerted, clear: c.clear });
	});

	it.each([
		{ when: 'one step before', hail: [0, 20, 4, 0, 0, 0], alerted: 1, clear: 0 },
		{ when: 'one step after', hail: [0, 0, 0, 4, 20, 0], alerted: 1, clear: 0 },
		{ when: 'two steps before', hail: [20, 0, 4, 0, 0, 0], alerted: 0, clear: 1 },
		{ when: 'two steps after', hail: [0, 0, 0, 4, 0, 20], alerted: 0, clear: 1 },
		{ when: 'around, but under the threshold', hail: [0, 7.9, 4, 4, 7.9, 0], alerted: 0, clear: 1 }
	])('hail $when the passage: $alerted alert', async (c) => {
		expect(await runWithHail({ hail: c.hail, small: 8 })).toMatchObject({
			due: 1,
			alerted: c.alerted,
			clear: c.clear
		});
	});

	it('does not tell the hail around the passage of a route that does not watch it', async () => {
		const run = await runWithHail({ hail: [0, 20, 20, 20, 20, 0], small: 8, hailEnabled: false });
		expect(run).toMatchObject({ due: 1, alerted: 0, clear: 1 });
	});

	it('moves the departure it suggests only for hail that reaches the threshold of the API', async () => {
		const suggested = async (small: number) => {
			// The gusts send the alert; the hail falls at the first passage only.
			const run = await runWithHail({
				hail: [8, 8, 8, 0, 0, 0],
				small,
				gustKmh: 60,
				suggestWindow30m: true
			});
			expect(run).toMatchObject({ due: 1, alerted: 1 });
			const [occ] = await sql<{ recommended_offset_min: number | null }[]>`
				select recommended_offset_min from route_alert_occurrences order by id desc limit 1`;
			return occ.recommended_offset_min;
		};
		expect(await suggested(8)).toBeGreaterThan(0);
		expect(await suggested(10)).toBe(0);
	});

	it('does not suggest a departure that keeps around it the hail it tells', async () => {
		const suggested = async (hail: number[]) => {
			// Rain at the first passage only: leaving a little later avoids it.
			const run = await runWithHail({ hail, small: 8, rainMm: [2, 2, 2, 0, 0, 0], suggestWindow30m: true });
			expect(run).toMatchObject({ due: 1, alerted: 1 });
			const [occ] = await sql<{ recommended_offset_min: number | null }[]>`
				select recommended_offset_min from route_alert_occurrences order by id desc limit 1`;
			return occ.recommended_offset_min;
		};
		expect(await suggested([0, 0, 0, 0, 0, 0])).toBeGreaterThan(0);
		expect(await suggested([0, 0, 0, 0, 20, 0])).toBe(0);
		// Hail before the first passage: leaving later moves away from it.
		expect(await suggested([0, 20, 0, 0, 0, 0])).toBeGreaterThan(0);
	});

	it.each([
		{ hail: null, hailEnabled: true, unknown: 1, clear: 0 },
		{ hail: 'throws' as const, hailEnabled: true, unknown: 1, clear: 0 },
		{ hail: 'outside' as const, hailEnabled: true, unknown: 0, clear: 1 },
		{ hail: null, hailEnabled: false, unknown: 0, clear: 1 }
	])('hail $hail on a dry route, watched: $hailEnabled: $clear clear, $unknown unknown', async (c) => {
		const run = await runWithHail({ hail: c.hail, small: 8, hailEnabled: c.hailEnabled });
		expect(run).toMatchObject({ due: 1, alerted: 0, unknown: c.unknown, clear: c.clear });
	});

	it('says the forecast is incomplete in an alert whose hail could not be read', async () => {
		const bodyWith = async (hail: null | 'outside') => {
			await sql`delete from notification_deliveries`;
			const run = await runWithHail({ hail, small: 8, hourlyRainMm: 2 });
			expect(run).toMatchObject({ due: 1, alerted: 1 });
			const [sent] = await sql<{ body: string }[]>`
				select body from notification_deliveries`;
			return sent.body;
		};
		expect(await bodyWith(null)).toMatch(/Prévision incomplète|Forecast incomplete/);
		expect(await bodyWith('outside')).not.toMatch(/Prévision incomplète|Forecast incomplete/);
	});

	it('keeps the departure suggested for the rain when an unread hail is not watched', async () => {
		const suggested = async (hailEnabled: boolean) => {
			const run = await runWithHail({
				hail: null,
				small: 8,
				hailEnabled,
				hourlyRainMm: 2,
				hourlyRainFromS: 0,
				suggestWindow30m: true
			});
			expect(run).toMatchObject({ due: 1, alerted: 1 });
			const [occ] = await sql<{ recommended_offset_min: number | null }[]>`
				select recommended_offset_min from route_alert_occurrences order by id desc limit 1`;
			return occ.recommended_offset_min;
		};
		expect(await suggested(false)).toBeLessThan(0);
		// Watched, no departure can be said better: the alert says the forecast is incomplete.
		expect(await suggested(true)).toBeNull();
	});
});
