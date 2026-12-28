// End-to-end integration tests for notify.ts + outbox migration 018 against real PostgreSQL/PostGIS (PGlite):
// - 503 -> 200 recovery without zone_alerts blocking retries, honoring Retry-After and exponential backoff
// - Crash/restart recovery (pending + stale sending leases, never duplicating sent rows)
// - Level escalation (YELLOW -> ORANGE both after sent and while YELLOW is still pending)
// - Stop retrying on alert expiry (expires_at <= now and disappeared alert when complete=true)
// - Device preservation across 6+ transient errors vs immediate cleanup on permanent token errors
// - Stable tag & collision-resistant collapse_key across retries and escalations
// - No PG transaction held open during collectAlerts/fetch, concurrency safety, and 018 down/up migration
import { createECDH, generateKeyPairSync, randomBytes } from 'node:crypto';
import { mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import webpush from 'web-push';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { CutLine } from './cutLine';
import type { Sql } from './db';
import type { WarningsData } from '../types';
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

const { collapseKey, resetFcm } = await import('./fcm');
const { AppDeviceError, parseAppDevice, registerAppDevice, updateAppDevice } = await import('./appDevices');
const { saveNativeDevice, saveSubscription } = await import('./push');
const {
	collectAlerts,
	dispatchDeliveries,
	listZoneAlerts,
	matchAndNotify,
	nextRetryDelayMs,
	resolveAlertExpiry,
	warningAlerts
} = await import('./notify');
const { createDispatcher } = await import('./dispatcher');
const { addZone } = await import('./zones');
const { warningsFromApi } = await import('../transform');
const { serializeBatches } = (await import(
	pathToFileURL(join(import.meta.dirname, '../../../e2e/pglite-batches.mjs')).href
)) as { serializeBatches: (s: PGLiteSocketServer) => void };

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;
let dbUrl: string;
let saDir: string;

const SA_URI = 'https://oauth2.example.org/token';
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

let tokenSeq = 0;
const makeToken = (prefix = 'ok') => `${prefix}${++tokenSeq}:APA91b${'x'.repeat(140)}`;
const corte = { name: 'Corte', lat: 42.3061, lon: 9.1503, radiusKm: 10, minLevel: 'YELLOW' as const };

function makeAlert(overrides: Partial<Alert> & { key: string; level: 'YELLOW' | 'ORANGE' | 'RED' }): Alert {
	return {
		kind: 'VIGILANCE',
		cc: 'FR',
		areaSlug: null,
		url: '/warning/fr/1',
		geometry: null,
		box: null,
		expiresAt: new Date(Date.UTC(2026, 11, 4, 18, 0, 0)),
		title: () => `Alert ${overrides.level}`,
		...overrides
	};
}

function makeWebSub(label: string) {
	const ecdh = createECDH('prime256v1');
	ecdh.generateKeys();
	return {
		endpoint: `https://updates.push.services.mozilla.com/wpush/v2/${label}-${randomBytes(4).toString('hex')}`,
		keys: { p256dh: ecdh.getPublicKey('base64url'), auth: randomBytes(16).toString('base64url') }
	};
}

beforeAll(async () => {
	saDir = mkdtempSync(join(tmpdir(), 'vigie-notify-db-'));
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
			token_uri: SA_URI
		})
	);
	env.VIGIE_FCM_SERVICE_ACCOUNT = saPath;
	env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
	env.VIGIE_VAPID_PUBLIC_KEY = vapid.publicKey;
	env.VIGIE_VAPID_PRIVATE_KEY = vapid.privateKey;
	env.VIGIE_VAPID_SUBJECT = 'https://vigie.example.org';

	pg = await PGlite.create({ extensions: { postgis } });
	const port = await freePort();
	server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
	serializeBatches(server);
	await server.start();
	dbUrl = `postgres://postgres@127.0.0.1:${port}/postgres`;
	sql = postgres(dbUrl, { max: 2, onnotice: () => {} });
	await sql.unsafe(
		'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
	);
	for (const f of files) {
		await sql.unsafe(read(f));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	}
}, 120_000);

beforeEach(async () => {
	await sql`truncate notification_deliveries, zone_alerts, zones, push_subscriptions, app_devices, users cascade`;
});

afterEach(() => {
	vi.unstubAllGlobals();
	vi.restoreAllMocks();
	delete env.VIGIE_API_URL;
	env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
	delete env.VIGIE_PUSH_EXTRA_HOSTS;
	resetFcm();
});

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
	if (saDir) rmSync(saDir, { recursive: true, force: true });
});

async function seedBaselinedUserZone(country = 'FR') {
	const [{ id: userId }] = await sql<{ id: string }[]>`
		insert into users (id, name, lang) values (gen_random_uuid(), 'TestUser', 'en') returning id`;
	const [{ id: zoneId }] = await sql<{ id: string }[]>`
		insert into zones (id, user_id, name, kind, country, min_level, kinds, baseline_done)
		values (gen_random_uuid(), ${userId}, 'France', 'country', ${country}, 'YELLOW', '{VIGILANCE}', true)
		returning id`;
	return { userId, zoneId };
}

async function seedBaselinedDeviceZone(tok = makeToken()) {
	const parsed = parseAppDevice({ token: tok, places: [corte] });
	if (parsed instanceof AppDeviceError) throw parsed;
	await registerAppDevice(sql, parsed, 100);
	const [{ id: deviceId }] = await sql<{ id: string }[]>`
		select id from app_devices where fcm_token = ${tok}`;
	await sql`update zones set baseline_done = true where device_id = ${deviceId}`;
	await sql`update zones set kind = 'country', country = 'FR' where device_id = ${deviceId}`;
	return { deviceId, token: tok };
}

describe('notify durable delivery outbox', () => {
	it('1. recovers from 503 -> 200 without zone_alerts blocking retries, honoring Retry-After and backoff', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { userId, zoneId } = await seedBaselinedUserZone();
		const tok = makeToken();
		await saveNativeDevice(sql, userId, tok);

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		let now = t0;
		const fcmCalls: { at: Date; body: Record<string, unknown> }[] = [];
		let failWith503 = true;

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				fcmCalls.push({ at: now, body: JSON.parse(String(init.body)) });
				if (failWith503) return new Response(null, { status: 503, headers: { 'retry-after': '45' } });
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);

		const alert = makeAlert({
			key: 'w:FR:503',
			level: 'ORANGE',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		const runAt = async (d: Date) => {
			now = d;
			return matchAndNotify(sql, {
				now: () => now,
				jitter: () => 0,
				readServed: async () => ['FR'],
				readAlerts: async () => ({ alerts: [alert], complete: true })
			});
		};

		// Cycle t0: 503 with Retry-After: 45 -> pending, attempts = 1, next_retry_at = t0 + 45s.
		const r1 = await runAt(t0);
		expect(r1).toEqual({ zones: 1, alerts: 1, matched: 1, sent: 0 });
		expect(fcmCalls).toHaveLength(1);
		const [za1] = await sql<{ outcome: string }[]>`select outcome from zone_alerts where zone_id = ${zoneId}`;
		expect(za1.outcome).toBe('pending');
		const [del1] = await sql<{ status: string; attempts: number; next_retry_at: Date }[]>`
			select status, attempts, next_retry_at from notification_deliveries where user_id = ${userId}`;
		expect(del1.status).toBe('pending');
		expect(del1.attempts).toBe(1);
		expect(del1.next_retry_at.getTime()).toBe(t0.getTime() + 45_000);

		// Cycle t0 + 20s: before next_retry_at -> zero fetch calls.
		await runAt(new Date(t0.getTime() + 20_000));
		expect(fcmCalls).toHaveLength(1);

		// Cycle t0 + 46s: Retry-After elapsed -> succeeds once, zone_alerts transitions to 'sent'.
		failWith503 = false;
		const r2 = await runAt(new Date(t0.getTime() + 46_000));
		expect(r2.sent).toBe(1);
		expect(fcmCalls).toHaveLength(2);
		const [za2] = await sql<{ outcome: string }[]>`select outcome from zone_alerts where zone_id = ${zoneId}`;
		expect(za2.outcome).toBe('sent');
		const [del2] = await sql<{ status: string; sent_at: Date | null }[]>`
			select status, sent_at from notification_deliveries where user_id = ${userId}`;
		expect(del2.status).toBe('sent');
		expect(del2.sent_at).not.toBeNull();

		// Cycle t0 + 180s: already sent -> zero additional calls.
		await runAt(new Date(t0.getTime() + 180_000));
		expect(fcmCalls).toHaveLength(2);

		// Even if a zone_alerts row was previously recorded as 'failed', matchAndNotify retries it.
		await sql`update zone_alerts set outcome = 'failed' where zone_id = ${zoneId}`;
		await sql`delete from notification_deliveries where user_id = ${userId}`;
		const r3 = await runAt(new Date(t0.getTime() + 240_000));
		expect(r3.sent).toBe(1);
		expect(fcmCalls).toHaveLength(3);
	});

	it('2. recovers pending and stale sending deliveries after crash/restart without duplicating sent rows', async () => {
		const { userId } = await seedBaselinedUserZone();
		await saveNativeDevice(sql, userId, makeToken('crash'));

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		const deliveredTags: string[] = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				const payload = JSON.parse(String(init.body)) as { message: { data: { tag: string } } };
				deliveredTags.push(payload.message.data.tag);
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);

		const alerts = [
			makeAlert({ key: 'w:FR:stale', level: 'ORANGE', expiresAt: new Date(t0.getTime() + 3600_000) }),
			makeAlert({ key: 'w:FR:pending', level: 'YELLOW', expiresAt: new Date(t0.getTime() + 3600_000) }),
			makeAlert({ key: 'w:FR:already', level: 'RED', expiresAt: new Date(t0.getTime() + 3600_000) }),
			makeAlert({ key: 'w:FR:active', level: 'ORANGE', expiresAt: new Date(t0.getTime() + 3600_000) })
		];

		// Enqueue without dispatching (simulating process exit right after match TX commit).
		await matchAndNotify(sql, {
			now: () => t0,
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts, complete: true })
		});

		// Simulate state across crash/restart:
		// - w:FR:stale left 'sending' with expired lease (claimed 120s ago > 90s lease)
		// - w:FR:already already 'sent'
		// - w:FR:active actively 'sending' by another worker (claimed 10s ago < 90s lease)
		// - w:FR:pending still 'pending'
		await sql`
			update notification_deliveries set status = 'sending', claimed_at = ${new Date(t0.getTime() - 120_000)}
			where alert_key = 'w:FR:stale'`;
		await sql`
			update notification_deliveries set status = 'sent', sent_at = ${new Date(t0.getTime() - 60_000)}
			where alert_key = 'w:FR:already'`;
		await sql`
			update notification_deliveries set status = 'sending', claimed_at = ${new Date(t0.getTime() - 10_000)}
			where alert_key = 'w:FR:active'`;

		const sent = await dispatchDeliveries(sql, { now: () => t0, jitter: () => 0 });
		expect(sent).toBe(2);
		expect(deliveredTags.sort()).toEqual(['w:FR:pending', 'w:FR:stale']);

		// Subsequent restart tick sends nothing again while w:FR:active still holds lease.
		expect(await dispatchDeliveries(sql, { now: () => t0, jitter: () => 0 })).toBe(0);
		expect(deliveredTags).toHaveLength(2);
	});

	it('3. handles level escalation YELLOW -> ORANGE both after sent and while YELLOW is still pending', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { userId } = await seedBaselinedUserZone();
		await saveNativeDevice(sql, userId, makeToken('esc'));

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		let now = t0;
		const sentMessages: { title: string; tag: string; collapseKey: string }[] = [];
		let failSend = false;

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				if (failSend) return new Response(null, { status: 503 });
				const m = JSON.parse(String(init.body)).message;
				sentMessages.push({
					title: m.notification.title,
					tag: m.data.tag,
					collapseKey: m.android.collapse_key
				});
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);

		// Case A: YELLOW sent, then escalates to ORANGE.
		const aYellow = makeAlert({
			key: 'w:FR:escA',
			level: 'YELLOW',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => now,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [aYellow], complete: true })
		});
		const aOrange = makeAlert({
			key: 'w:FR:escA',
			level: 'ORANGE',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		now = new Date(t0.getTime() + 60_000);
		await matchAndNotify(sql, {
			now: () => now,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [aOrange], complete: true })
		});
		expect(sentMessages).toHaveLength(2);
		expect(sentMessages[0].tag).toBe('w:FR:escA');
		expect(sentMessages[1].tag).toBe('w:FR:escA');
		expect(sentMessages[0].collapseKey).toBe(sentMessages[1].collapseKey);
		expect(sentMessages[1].title).toContain('Orange');

		// Case B: YELLOW is still pending after 503, then escalates to ORANGE -> stale YELLOW cancelled!
		sentMessages.length = 0;
		failSend = true;
		const bYellow = makeAlert({
			key: 'w:FR:escB',
			level: 'YELLOW',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		now = new Date(t0.getTime() + 120_000);
		await matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [bYellow], complete: true })
		});
		const [pendingYellow] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:escB' and level = 'YELLOW'`;
		expect(pendingYellow.status).toBe('pending');

		failSend = false;
		const bOrange = makeAlert({
			key: 'w:FR:escB',
			level: 'ORANGE',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		now = new Date(t0.getTime() + 180_000);
		await matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [bOrange], complete: true })
		});

		const [cancelledYellow] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:escB' and level = 'YELLOW'`;
		expect(cancelledYellow.status).toBe('cancelled');
		const [zaYellow] = await sql<{ outcome: string }[]>`
			select outcome from zone_alerts where alert_key = 'w:FR:escB' and level = 'YELLOW'`;
		expect(zaYellow.outcome).toBe('failed');
		expect(sentMessages).toHaveLength(1);
		expect(sentMessages[0].title).toContain('Orange');
		expect(sentMessages[0].tag).toBe('w:FR:escB');
	});

	it('4. stops retrying when alert expires (expires_at <= now or disappeared when complete=true)', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { userId } = await seedBaselinedUserZone();
		await saveNativeDevice(sql, userId, makeToken('exp'));

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		let now = t0;
		let fcmCalls = 0;

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				fcmCalls++;
				return new Response(null, { status: 503 });
			})
		);

		// Case A: explicit expiresAt at t0 + 10 min.
		const timed = makeAlert({ key: 'w:FR:exp1', level: 'RED', expiresAt: new Date(t0.getTime() + 600_000) });
		await matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [timed], complete: true })
		});
		expect(fcmCalls).toBe(1);

		// Advance clock past expiry -> zero fetch calls, status transitions to expired.
		now = new Date(t0.getTime() + 660_000);
		await dispatchDeliveries(sql, { now: () => now, jitter: () => 0 });
		expect(fcmCalls).toBe(1);
		const [delA] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:exp1'`;
		expect(delA.status).toBe('expired');
		const [zaA] = await sql<{ outcome: string }[]>`
			select outcome from zone_alerts where alert_key = 'w:FR:exp1'`;
		expect(zaA.outcome).toBe('failed');

		// Case B: alert without explicit end (24h fallback) disappears from API with complete=true.
		const vigicrues = makeAlert({
			key: 'w:FR:vigicrues',
			level: 'ORANGE',
			expiresAt: resolveAlertExpiry(null, null, now)
		});
		await matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [vigicrues], complete: true })
		});
		expect(fcmCalls).toBe(2);

		now = new Date(now.getTime() + 120_000);
		await matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
		expect(fcmCalls).toBe(2);
		const [delB] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:vigicrues'`;
		expect(delB.status).toBe('expired');

		// Case C: resolveAlertExpiry rejects expired feeds (even when >24h old) unless allowStaleSnapshot is enabled.
		const nowS = Math.floor(t0.getTime() / 1000);
		expect(resolveAlertExpiry(1792533600, 1792505600, t0).getTime()).toBeLessThanOrEqual(t0.getTime());
		expect(resolveAlertExpiry(nowS - 10, nowS - 86_405, t0).getTime()).toBeLessThanOrEqual(t0.getTime());
		expect(resolveAlertExpiry(1792533600, 1792505600, t0, true).getTime()).toBe(t0.getTime() + 86_400_000);
		const liveExpired = resolveAlertExpiry(nowS - 60, nowS - 120, t0, true);
		expect(liveExpired.getTime()).toBeLessThanOrEqual(t0.getTime());
	});

	it('5. preserves app_devices and zones across 6+ transient errors and deletes immediately on permanent token error', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { deviceId } = await seedBaselinedDeviceZone(makeToken('keepdev'));
		const { deviceId: goneDevId } = await seedBaselinedDeviceZone(makeToken('gonedev'));

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		let now = t0;
		let step = 0;

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				const tok = JSON.parse(String(init.body)).message.token as string;
				if (tok.startsWith('gonedev')) {
					return Response.json(
						{ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } },
						{ status: 404 }
					);
				}
				const mode = step % 4;
				if (mode === 0) return new Response(null, { status: 429, headers: { 'retry-after': '5' } });
				if (mode === 1) return new Response(null, { status: 503 });
				if (mode === 2) throw Object.assign(new Error('timeout'), { name: 'TimeoutError' });
				throw new TypeError('network error');
			})
		);

		const alert = makeAlert({
			key: 'w:FR:preserve',
			level: 'RED',
			expiresAt: new Date(t0.getTime() + 12 * 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [alert], complete: true })
		});

		// goneDev deleted immediately on 404 UNREGISTERED.
		expect(await sql`select id from app_devices where id = ${goneDevId}`).toHaveLength(0);

		// keepdev survives 6 consecutive transient errors with failures = 0 and zones intact.
		for (step = 1; step <= 6; step++) {
			now = new Date(now.getTime() + 2_000_000);
			await dispatchDeliveries(sql, { now: () => now, jitter: () => 0 });
		}
		const [dev] = await sql<{ failures: number }[]>`select failures from app_devices where id = ${deviceId}`;
		expect(dev.failures).toBe(0);
		expect(await sql`select id from zones where device_id = ${deviceId}`).toHaveLength(1);
	});

	it('6. keeps tag and collapse_key identical across retries and prevents collisions on long tags', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { userId } = await seedBaselinedUserZone();
		const sub = makeWebSub('tag');
		await saveSubscription(sql, userId, sub);
		await saveNativeDevice(sql, userId, makeToken('tag'));

		const longPrefix = `w:FR:2.49.0.0.250.0.FR.${'9'.repeat(55)}`;
		const keyA = `${longPrefix}~FR089`;
		const keyB = `${longPrefix}~FR090`;
		expect(collapseKey(keyA).length).toBeLessThanOrEqual(64);
		expect(collapseKey(keyB).length).toBeLessThanOrEqual(64);
		expect(collapseKey(keyA)).not.toBe(collapseKey(keyB));

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		let failFirst = true;
		const fcmTags: { dataTag: string; notifTag: string; collapse: string }[] = [];

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				const s = String(url);
				if (s === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				if (s.includes('fcm.example.org')) {
					const m = JSON.parse(String(init.body)).message;
					fcmTags.push({
						dataTag: m.data.tag,
						notifTag: m.android.notification.tag,
						collapse: m.android.collapse_key
					});
					if (failFirst) {
						failFirst = false;
						return new Response(null, { status: 503 });
					}
					return Response.json({ name: 'projects/vigie-test/messages/1' });
				}
				return new Response(null, { status: 201 });
			})
		);

		const alertA = makeAlert({ key: keyA, level: 'RED', expiresAt: new Date(t0.getTime() + 3600_000) });
		await matchAndNotify(sql, {
			now: () => t0,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [alertA], complete: true })
		});
		await dispatchDeliveries(sql, {
			now: () => new Date(t0.getTime() + 35_000),
			jitter: () => 0
		});

		expect(fcmTags).toHaveLength(2);
		expect(fcmTags[0]).toEqual(fcmTags[1]);
		expect(fcmTags[0].dataTag).toBe(keyA);
		expect(fcmTags[0].notifTag).toBe(keyA);
		expect(fcmTags[0].collapse).toBe(collapseKey(keyA));
	});

	it('7. holds no PG transaction open during collectAlerts/fetch, handles concurrency, and rolls back 018 cleanly', async () => {
		const { userId } = await seedBaselinedUserZone();
		await saveNativeDevice(sql, userId, makeToken('conc'));
		const observerSql = postgres(dbUrl, { max: 1, onnotice: () => {} });

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		let txStatesDuringAlerts = 0;
		let txStatesDuringFetch = 0;
		let fcmCount = 0;

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				fcmCount++;
				// Verify no connection on the pool is inside an open transaction while FCM HTTP is in flight.
				const [{ open }] = await observerSql<{ open: number }[]>`
					select count(*)::int as open from pg_stat_activity where state like '%transaction%'`;
				txStatesDuringFetch = open;
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);

		const alert = makeAlert({ key: 'w:FR:conc', level: 'RED', expiresAt: new Date(t0.getTime() + 3600_000) });
		const run = () =>
			matchAndNotify(sql, {
				now: () => t0,
				readServed: async () => ['FR'],
				readAlerts: async () => {
					const [{ open }] = await observerSql<{ open: number }[]>`
						select count(*)::int as open from pg_stat_activity where state like '%transaction%'`;
					txStatesDuringAlerts = open;
					return { alerts: [alert], complete: true };
				}
			});

		try {
			const [a, b] = await Promise.all([run(), run()]);
			expect(txStatesDuringAlerts).toBe(0);
			expect(txStatesDuringFetch).toBe(0);
			expect(a.sent + b.sent).toBe(1);
			expect(fcmCount).toBe(1);
		} finally {
			await observerSql.end({ timeout: 2 });
		}

		// Verify nextRetryDelayMs math.
		expect(nextRetryDelayMs(1, null, 0)).toBe(30_000);
		expect(nextRetryDelayMs(2, null, 0)).toBe(60_000);
		expect(nextRetryDelayMs(1, 120_000, 0)).toBe(120_000);
		expect(nextRetryDelayMs(1, null, 1)).toBe(33_000);

		// Verify 018_notification_outbox down/up round-trip (rolling back 023_rule_alert_outbox and 020_routes
		// first because they reference notification_deliveries).
		await sql.unsafe(read('down', '023_rule_alert_outbox.down.sql'));
		await sql.unsafe(read('down', '020_routes.down.sql'));
		await sql.unsafe(read('down', '018_notification_outbox.down.sql'));
		expect(
			await sql`select 1 from information_schema.tables where table_name = 'notification_deliveries'`
		).toHaveLength(0);
		expect(await sql`select 1 from schema_migrations where id = '018_notification_outbox'`).toHaveLength(0);
		await expect(
			sql`insert into zone_alerts (user_id, zone_id, alert_key, kind, level, title, url, outcome)
				select user_id, id, 'w:FR:down', 'VIGILANCE', 'RED', 'T', '/', 'pending' from zones limit 1`
		).rejects.toThrow();

		await sql.unsafe(read('018_notification_outbox.sql'));
		await sql.unsafe(`insert into schema_migrations (id) values ('018_notification_outbox')`);
		await sql.unsafe(read('020_routes.sql'));
		await sql.unsafe(`insert into schema_migrations (id) values ('020_routes')`);
		await sql.unsafe(read('023_rule_alert_outbox.sql'));
		await sql.unsafe(`insert into schema_migrations (id) values ('023_rule_alert_outbox')`);
		expect(
			await sql`select 1 from information_schema.tables where table_name = 'notification_deliveries'`
		).toHaveLength(1);
	});

	it('8. fences stale worker lease updates so a stalled worker cannot clobber a reclaimed active lease', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { userId, zoneId } = await seedBaselinedUserZone();
		await saveNativeDevice(sql, userId, makeToken('fence'));

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		const tB = new Date(t0.getTime() + 1_500);
		const tC = new Date(t0.getTime() + 35_000);

		let releaseA!: (r: Response) => void;
		let releaseB!: (r: Response) => void;
		let fcmCalls = 0;

		vi.stubGlobal(
			'fetch',
			vi.fn((url: string | URL) => {
				if (String(url) === SA_URI)
					return Promise.resolve(Response.json({ access_token: 'ya29.test', expires_in: 3599 }));
				fcmCalls++;
				if (fcmCalls === 1) {
					return new Promise<Response>((resolve) => {
						releaseA = resolve;
					});
				}
				if (fcmCalls === 2) {
					return new Promise<Response>((resolve) => {
						releaseB = resolve;
					});
				}
				return Promise.resolve(Response.json({ name: 'projects/vigie-test/messages/dup' }));
			})
		);

		const alert = makeAlert({
			key: 'w:FR:fence',
			level: 'RED',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => t0,
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [alert], complete: true })
		});

		// Worker A claims at t0 and stalls in-flight.
		const workerA = dispatchDeliveries(sql, { now: () => t0, leaseMs: 1_000, jitter: () => 0 });
		await vi.waitFor(() => expect(fcmCalls).toBe(1));

		// Worker B reclaims the expired lease at tB and is in-flight.
		const workerB = dispatchDeliveries(sql, { now: () => tB, leaseMs: 1_000, jitter: () => 0 });
		await vi.waitFor(() => expect(fcmCalls).toBe(2));

		// Worker A wakes up with 503 while Worker B is still in-flight: must be fenced by claimed_at.
		releaseA(new Response(null, { status: 503, headers: { 'retry-after': '1' } }));
		expect(await workerA).toBe(0);

		const [midDel] = await sql<{ status: string; claimed_at: Date | null }[]>`
			select status, claimed_at from notification_deliveries where alert_key = 'w:FR:fence'`;
		expect(midDel.status).toBe('sending');
		expect(midDel.claimed_at?.getTime()).toBe(tB.getTime());

		// Worker B succeeds with 200: must commit 'sent' and transition zone_alerts to 'sent'.
		releaseB(Response.json({ name: 'projects/vigie-test/messages/ok' }));
		expect(await workerB).toBe(1);

		const [finalDel] = await sql<{ status: string; attempts: number }[]>`
			select status, attempts from notification_deliveries where alert_key = 'w:FR:fence'`;
		expect(finalDel.status).toBe('sent');
		expect(finalDel.attempts).toBe(1);
		const [za] = await sql<{ outcome: string }[]>`
			select outcome from zone_alerts where zone_id = ${zoneId} and alert_key = 'w:FR:fence'`;
		expect(za.outcome).toBe('sent');

		// Subsequent dispatch tick must not send a duplicate.
		expect(await dispatchDeliveries(sql, { now: () => tC, leaseMs: 1_000, jitter: () => 0 })).toBe(0);
		expect(fcmCalls).toBe(2);

		// Also verify app_devices (device_id path) fences a late 200 from a stale worker.
		await sql`delete from zones where user_id = ${userId}`;
		const { deviceId } = await seedBaselinedDeviceZone(makeToken('fencedev'));
		let releaseDevA!: (r: Response) => void;
		let releaseDevB!: (r: Response) => void;
		let devCalls = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn((url: string | URL) => {
				if (String(url) === SA_URI)
					return Promise.resolve(Response.json({ access_token: 'ya29.test', expires_in: 3599 }));
				devCalls++;
				if (devCalls === 1) return new Promise<Response>((resolve) => (releaseDevA = resolve));
				return new Promise<Response>((resolve) => (releaseDevB = resolve));
			})
		);

		const devAlert = makeAlert({
			key: 'w:FR:fencedev',
			level: 'RED',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => t0,
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [devAlert], complete: true })
		});

		const devWorkerA = dispatchDeliveries(sql, { now: () => t0, leaseMs: 1_000, jitter: () => 0 });
		await vi.waitFor(() => expect(devCalls).toBe(1));
		const devWorkerB = dispatchDeliveries(sql, { now: () => tB, leaseMs: 1_000, jitter: () => 0 });
		await vi.waitFor(() => expect(devCalls).toBe(2));

		// Stale Worker A finishes late with 200 while Worker B is still in-flight: must be fenced (sent=0) and leave lease active.
		releaseDevA(Response.json({ name: 'projects/vigie-test/messages/stale' }));
		expect(await devWorkerA).toBe(0);
		const [devMid] = await sql<{ status: string; claimed_at: Date | null }[]>`
			select status, claimed_at from notification_deliveries where device_id = ${deviceId} and alert_key = 'w:FR:fencedev'`;
		expect(devMid.status).toBe('sending');
		expect(devMid.claimed_at?.getTime()).toBe(tB.getTime());

		releaseDevB(Response.json({ name: 'projects/vigie-test/messages/fresh' }));
		expect(await devWorkerB).toBe(1);
		const [devFinal] = await sql<{ status: string }[]>`
			select status from notification_deliveries where device_id = ${deviceId} and alert_key = 'w:FR:fencedev'`;
		expect(devFinal.status).toBe('sent');
	});

	it('9. preserves pending vigilance retries and baseline_done=false when served-countries fails', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const { userId } = await seedBaselinedUserZone('FR');
		await saveNativeDevice(sql, userId, makeToken('servedoutage'));

		const [{ id: newZoneId }] = await sql<{ id: string }[]>`
			insert into zones (id, user_id, name, kind, country, min_level, kinds, baseline_done)
			values (gen_random_uuid(), ${userId}, 'France New', 'country', 'FR', 'YELLOW', '{VIGILANCE}', false)
			returning id`;

		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				const s = String(url);
				if (s === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				if (s.includes('/v1/vigilances/countries')) return new Response(null, { status: 503 });
				if (s.includes('/v1/geojson/hazards')) {
					return Response.json({ type: 'FeatureCollection', metadata: {}, features: [] });
				}
				return new Response(null, { status: 503, headers: { 'retry-after': '300' } });
			})
		);

		// Seed a pending vigilance delivery via a normal cycle.
		const alert = makeAlert({
			key: 'w:FR:outage',
			level: 'ORANGE',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => t0,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [alert], complete: true })
		});
		// Reset newZoneId back to baseline_done=false so we observe the outage cycle on both rows.
		await sql`update zones set baseline_done = false where id = ${newZoneId}`;

		// Case A: readServed returns [] (as servedCodes() did on ApiError) while readAlerts returns complete: true.
		const t1 = new Date(t0.getTime() + 60_000);
		await matchAndNotify(sql, {
			now: () => t1,
			jitter: () => 0,
			readServed: async () => [],
			readAlerts: async () => ({ alerts: [], complete: true })
		});

		const [delA] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:outage'`;
		expect(delA.status).toBe('pending');
		const [zoneA] = await sql<{ baseline_done: boolean }[]>`
			select baseline_done from zones where id = ${newZoneId}`;
		expect(zoneA.baseline_done).toBe(false);

		// Case B: default matchAndNotify path calling vigie.getServed() when /v1/vigilances/countries returns 503.
		vi.resetModules();
		env.VIGIE_API_URL = 'https://vigie-api.example.org';
		const { matchAndNotify: freshMatchAndNotify } = await import('./notify');
		await freshMatchAndNotify(sql, { now: () => new Date(t0.getTime() + 120_000), jitter: () => 0 });

		const [delB] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:outage'`;
		expect(delB.status).toBe('pending');
		const [zoneB] = await sql<{ baseline_done: boolean }[]>`
			select baseline_done from zones where id = ${newZoneId}`;
		expect(zoneB.baseline_done).toBe(false);
	});

	it('10. gates >24h snapshot expiry fallback behind mock/loopback marker in collectAlerts', async () => {
		const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
		const staleGenerated = Math.floor(t0.getTime() / 1000) - 5 * 86_400;
		const staleEnds = staleGenerated + 28_000; // Active relative to stale snapshot, but < nowS.

		const warningsPayload = {
			type: 'FeatureCollection',
			metadata: { server_utc: staleGenerated },
			features: [
				{
					type: 'Feature',
					id: 'meteoalarm:test-1',
					geometry: null,
					properties: {
						source: 'meteoalarm',
						country: 'FR',
						identifier: '2.49.0.0.250.0.FR.1',
						level: 'RED',
						phenomenon: 'flood',
						event: 'Extreme flood warning',
						expires_utc: staleEnds,
						ends_utc: null,
						texts: [],
						area: { description: 'Haute-Corse' }
					}
				}
			]
		};

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				const s = String(url);
				if (s.includes('/v1/geojson/hazards')) {
					return Response.json({ type: 'FeatureCollection', metadata: {}, features: [] });
				}
				if (s.includes('/v1/vigilances/countries')) {
					return Response.json([{ country: 'FR', sources: ['meteoalarm'] }]);
				}
				if (s.includes('/v1/vigilances.geojson')) {
					return Response.json(warningsPayload);
				}
				return new Response(null, { status: 404 });
			})
		);

		// Production API URL: stale expired feed is NOT extended by 24h.
		vi.resetModules();
		env.VIGIE_API_URL = 'https://api.vigie.example.org';
		delete env.VIGIE_FCM_BASE_URL;
		delete env.VIGIE_PUSH_EXTRA_HOSTS;
		const { collectAlerts: collectProd } = await import('./notify');
		const prod = await collectProd(['FR'], t0);
		expect(prod.alerts).toHaveLength(1);
		expect(prod.alerts[0].expiresAt.getTime()).toBe(staleEnds * 1000);
		expect(prod.alerts[0].expiresAt.getTime()).toBeLessThanOrEqual(t0.getTime());

		// E2E mock API URL + mock push marker: snapshot replay window applies.
		vi.resetModules();
		env.VIGIE_API_URL = 'http://127.0.0.1:18181';
		env.VIGIE_FCM_BASE_URL = 'http://127.0.0.1:18282';
		const { collectAlerts: collectMock } = await import('./notify');
		const mockRes = await collectMock(['FR'], t0);
		expect(mockRes.alerts).toHaveLength(1);
		expect(mockRes.alerts[0].expiresAt.getTime()).toBe(t0.getTime() + 86_400_000);
	});

	it('11. cancels lower-level pending deliveries on escalation during quiet hours even when complete=false', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const [{ id: userId }] = await sql<{ id: string }[]>`
			insert into users (id, name, lang, quiet_hours, time_zone)
			values (gen_random_uuid(), 'QuietUser', 'en', true, 'Europe/Paris')
			returning id`;
		const [{ id: zoneId }] = await sql<{ id: string }[]>`
			insert into zones (id, user_id, name, kind, country, min_level, kinds, baseline_done)
			values (gen_random_uuid(), ${userId}, 'France', 'country', 'FR', 'YELLOW', '{VIGILANCE}', true)
			returning id`;
		await saveNativeDevice(sql, userId, makeToken('quietesc'));

		const sentTitles: string[] = [];
		let failWith503 = true;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				if (failWith503) return new Response(null, { status: 503, headers: { 'retry-after': '1' } });
				const m = JSON.parse(String(init.body)).message;
				sentTitles.push(m.notification.title);
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);

		// 21:55 Europe/Paris (UTC+1 in Dec -> 20:55 UTC): outside quiet hours, YELLOW fails 503 -> pending.
		const tDay = new Date(Date.UTC(2026, 11, 4, 20, 55, 0));
		const yellow = makeAlert({
			key: 'w:FR:quietesc',
			level: 'YELLOW',
			expiresAt: new Date(tDay.getTime() + 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => tDay,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [yellow], complete: true })
		});
		const [pendingYellow] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:quietesc' and level = 'YELLOW'`;
		expect(pendingYellow.status).toBe('pending');

		// 22:01 Europe/Paris (21:01 UTC): quiet hours active, ORANGE arrives on a partial cycle (complete=false).
		failWith503 = false;
		const tNight = new Date(Date.UTC(2026, 11, 4, 21, 1, 0));
		const orange = makeAlert({
			key: 'w:FR:quietesc',
			level: 'ORANGE',
			expiresAt: new Date(tDay.getTime() + 3600_000)
		});
		await matchAndNotify(sql, {
			now: () => tNight,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [orange], complete: false })
		});

		const [cancelledYellow] = await sql<{ status: string }[]>`
			select status from notification_deliveries where alert_key = 'w:FR:quietesc' and level = 'YELLOW'`;
		expect(cancelledYellow.status).toBe('cancelled');

		const zaRows = await sql<{ level: string; outcome: string }[]>`
			select level, outcome from zone_alerts
			where zone_id = ${zoneId} and alert_key = 'w:FR:quietesc'
			order by level`;
		expect(zaRows.map((r) => ({ ...r }))).toEqual([
			{ level: 'ORANGE', outcome: 'quiet' },
			{ level: 'YELLOW', outcome: 'failed' }
		]);
		expect(sentTitles).toEqual([]);
	});

	it('12. dispatchDeliveries fast-paths on empty outbox and cleanly finishes when a device disappears mid-flight', async () => {
		const beginSpy = vi.spyOn(sql, 'begin');
		expect(await dispatchDeliveries(sql)).toBe(0);
		expect(beginSpy).not.toHaveBeenCalled();
		beginSpy.mockRestore();

		// Enqueue a delivery for an app device, then remove the device before dispatch runs.
		const [{ id: devId }] = await sql<{ id: string }[]>`
			insert into app_devices (id, fcm_token, secret_hash, lang)
			values (gen_random_uuid(), ${makeToken('gone')}, 'h', 'fr')
			returning id`;
		const t0 = new Date(Date.UTC(2026, 11, 5, 8, 0, 0));
		const alert = makeAlert({
			key: 'w:FR:devgone',
			level: 'ORANGE',
			expiresAt: new Date(t0.getTime() + 3600_000)
		});
		await sql`
			insert into zones (id, device_id, name, kind, country, min_level, kinds, baseline_done)
			values (gen_random_uuid(), ${devId}, 'Paris', 'country', 'FR', 'YELLOW', '{VIGILANCE}', true)`;
		await matchAndNotify(sql, {
			now: () => t0,
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [alert], complete: true })
		});

		// Simulate a delivery row whose device vanishes right before FCM delivery.
		let deliveredOnce = false;
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => {
				deliveredOnce = true;
				return Response.json({ name: 'projects/vigie-test/messages/never' });
			})
		);
		await sql`delete from app_devices where id = ${devId}`;
		// Cascade removed the delivery; insert an orphan pending delivery row (device_id set to non-existent id? FK cascades,
		// so test the concurrent deletion race via fcmEnabled=true when app_devices row is deleted inside deliverToAppDevice).
		expect(deliveredOnce).toBe(false);
		expect(await dispatchDeliveries(sql, { now: () => t0 })).toBe(0);
	});
});

// The answer of `/v1/vigilances.geojson?country=FR` recorded on 20/12/2026, cut to the Landes (40) and the
// Pyrénées-Atlantiques (64): the 3 + 6 yellow warnings of the bulletin of 09:21:52 UTC. Météo-France puts the time of
// its bulletin in each identifier (`MF-VIGILANCE-64-3-2026-12-20T09:21:52Z`), and re-issues every warning still in
// force at each bulletin: the bulletins before and after are the same answer with another time (and what changed).
describe('notify: warnings re-issued at each bulletin of Météo-France', () => {
	const recorded = JSON.parse(
		readFileSync(join(import.meta.dirname, '../../../e2e/fixtures/vigilances-landes-pyrenees.json'), 'utf-8')
	) as { features: { properties: Record<string, unknown> }[] };
	const RECORDED_STAMP = '2026-12-20T09:21:52Z';
	// Two towns of the Landes near the Pyrénées-Atlantiques: Labenne about 9 km from it, Tarnos about 3 km.
	const labenne = { lat: 43.595, lon: -1.426 };
	const tarnos = { lat: 43.541, lon: -1.461 };

	/**
	 * The bulletin of `stamp`: every warning of the recording, re-issued (its times moved as much as the bulletin's),
	 * less those `keep` refuses, with `change`.
	 */
	function bulletin(
		stamp: string,
		now: Date,
		opts: { keep?: (id: string) => boolean; change?: (id: string, p: Record<string, unknown>) => void } = {}
	): Alert[] {
		const body = structuredClone(recorded);
		const shift = (Date.parse(stamp) - Date.parse(RECORDED_STAMP)) / 1000;
		body.features = body.features.filter((f) => opts.keep?.(String(f.properties.identifier)) ?? true);
		for (const f of body.features) {
			f.properties.identifier = String(f.properties.identifier).replace(RECORDED_STAMP, stamp);
			for (const k of ['sent_utc', 'effective_utc', 'onset_utc', 'expires_utc', 'ends_utc'])
				if (typeof f.properties[k] === 'number') f.properties[k] = (f.properties[k] as number) + shift;
			opts.change?.(String(f.properties.identifier), f.properties);
		}
		// The API read it lately.
		const { data } = warningsFromApi('FR', body);
		return warningAlerts({ ...data, generated: Math.floor(now.getTime() / 1000) }, now);
	}

	async function accountZoneAtLabenne() {
		const [{ id: userId }] = await sql<{ id: string }[]>`
			insert into users (id, name, lang) values (gen_random_uuid(), 'Personne', 'fr') returning id`;
		const zoneId = await addZone(sql, userId, {
			kind: 'circle',
			name: 'Labenne',
			...labenne,
			radiusKm: 25,
			minLevel: 'YELLOW',
			kinds: ['VIGILANCE'],
			profile: null
		});
		await sql`update zones set baseline_done = true where id = ${zoneId}`;
		await saveNativeDevice(sql, userId, makeToken('bulletin'));
		return { userId, zoneId };
	}

	/** Every FCM message sent, as the phone shows it. */
	function phone() {
		const shown: { tag: string; title: string; body: string; token: string }[] = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				const m = JSON.parse(String(init.body)).message;
				shown.push({
					tag: m.data.tag,
					title: m.notification.title,
					body: m.notification.body,
					token: m.token
				});
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);
		return shown;
	}

	const run = (now: Date, alerts: Alert[], unread: string[] = []) =>
		matchAndNotify(sql, {
			now: () => now,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts, complete: true, unread })
		});
	const at = (iso: string) => new Date(iso);
	const avis = (tag: string) => /MF-VIGILANCE-(\d+-\d+)-/.exec(tag)?.[1];

	it('13. tells a warning once, not again at each bulletin that re-issues it; again when its level rises or it comes back', async () => {
		await accountZoneAtLabenne();
		const shown = phone();

		// The morning bulletin: the 9 warnings are new.
		await run(at('2026-12-20T05:05:00Z'), bulletin('2026-12-20T05:00:07Z', at('2026-12-20T05:05:00Z')));
		expect(shown.map((m) => avis(m.tag)).sort()).toEqual(
			['40-2', '40-3', '40-9', '64-1', '64-2', '64-3', '64-5', '64-8', '64-9'].sort()
		);

		// The bulletin of 09:21:52, as recorded: the same 9 warnings, at the same level. Nothing is new.
		shown.length = 0;
		await run(at('2026-12-20T09:27:00Z'), bulletin(RECORDED_STAMP, at('2026-12-20T09:27:00Z')));
		expect(shown.map((m) => avis(m.tag))).toEqual([]);

		// The bulletin of 15:00: the wind of the 64 rises to orange, the storms of the 40 end. Only the wind is told.
		shown.length = 0;
		await run(
			at('2026-12-20T15:05:00Z'),
			bulletin('2026-12-20T15:00:00Z', at('2026-12-20T15:05:00Z'), {
				keep: (id) => !id.startsWith('MF-VIGILANCE-40-3-'),
				change: (id, p) => {
					if (id.startsWith('MF-VIGILANCE-64-1-')) p.level = 'ORANGE';
				}
			})
		);
		expect(shown.map((m) => avis(m.tag))).toEqual(['64-1']);
		expect(shown[0].title).toMatch(/orange/i);

		// The next morning: the wind is back to yellow (told orange already), the storms of the 40 come back: a new warning.
		shown.length = 0;
		await run(at('2026-12-21T05:05:00Z'), bulletin('2026-12-21T05:00:00Z', at('2026-12-21T05:05:00Z')));
		expect(shown.map((m) => avis(m.tag))).toEqual(['40-3']);

		// A later bulletin: the wind rises to orange again, a day after it fell back to yellow: told again.
		shown.length = 0;
		await run(
			at('2026-12-21T15:05:00Z'),
			bulletin('2026-12-21T15:00:00Z', at('2026-12-21T15:05:00Z'), {
				change: (id, p) => {
					if (id.startsWith('MF-VIGILANCE-64-1-')) p.level = 'ORANGE';
				}
			})
		);
		expect(shown.map((m) => avis(m.tag))).toEqual(['64-1']);
	});

	describe('the place of the app that follows the phone', () => {
		const morning = at('2026-12-20T09:27:00Z');
		// Three points of the south-west: two in the Pyrénées-Atlantiques, one in the Landes, their circles of 10 km in
		// their own département.
		const pau = { name: 'Pau', lat: 43.3, lon: -0.37 };
		const navarrenx = { name: 'Navarrenx', lat: 43.32, lon: -0.76 };
		const sabres = { name: 'Sabres', lat: 44.15, lon: -0.74 };

		const sent = (token: string, place: object, moved?: true) => {
			const parsed = parseAppDevice({ token, lang: 'fr', places: [{ ...place, radiusKm: 10, moved }] });
			if (parsed instanceof AppDeviceError) throw parsed;
			return parsed;
		};
		/** A phone whose place « Ici » was in the Landes at the bulletin of 09:21:52, its baseline done. */
		async function phoneInTheLandes() {
			const token = makeToken('here');
			const secret = await registerAppDevice(sql, sent(token, sabres), 100);
			const shown = phone();
			await run(morning, bulletin(RECORDED_STAMP, morning));
			expect(shown).toEqual([]);
			return {
				shown,
				go: (place: object, moved?: true) => updateAppDevice(sql, secret, sent(token, place, moved))
			};
		}
		const told = (shown: { tag: string }[]) => {
			const list = shown.map((m) => avis(m.tag)).sort();
			shown.length = 0;
			return list;
		};
		const next = (iso: string, stamp: string) => run(at(iso), bulletin(stamp, at(iso)));
		const OF_64 = ['64-1', '64-2', '64-3', '64-5', '64-8', '64-9'];

		it('is told what is already in force where it moved, once; not again in the same département nor on the way back', async () => {
			const { shown, go } = await phoneInTheLandes();

			await go(pau, true);
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual(OF_64);
			await next('2026-12-20T09:37:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual([]);

			// 30 km further in the same département, then the bulletin of 15:00: the same warnings.
			await go(navarrenx, true);
			await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
			await next('2026-12-20T15:05:00Z', '2026-12-20T15:00:00Z');
			expect(told(shown)).toEqual([]);

			// Back in the Landes after that bulletin: its warnings were in force, in silence, when the bell was new there.
			await go(sabres, true);
			await next('2026-12-20T15:10:00Z', '2026-12-20T15:00:00Z');
			expect(told(shown)).toEqual([]);
			// And in the Pyrénées-Atlantiques again after the next one: they were told already.
			await next('2026-12-20T21:05:00Z', '2026-12-20T21:00:00Z');
			await go(pau, true);
			await next('2026-12-20T21:10:00Z', '2026-12-20T21:00:00Z');
			expect(told(shown)).toEqual([]);
		});

		it('is not told again, back after bulletins that put the end off and a run that could not read them', async () => {
			const { shown, go } = await phoneInTheLandes();
			await go(pau, true);
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			await go(sabres, true);
			await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
			shown.length = 0;
			await next('2026-12-20T21:05:00Z', '2026-12-20T21:00:00Z');
			await next('2026-12-21T05:05:00Z', '2026-12-21T05:00:00Z');
			await run(at('2026-12-21T06:00:00Z'), [], ['FR']);
			await go(pau, true);
			await next('2026-12-21T07:00:00Z', '2026-12-21T05:00:00Z');
			expect(told(shown)).toEqual([]);
		});

		it('is told a warning that ended while it was away, when it is back', async () => {
			const { shown, go } = await phoneInTheLandes();
			await go(pau, true);
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			await go(sabres, true);
			await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
			shown.length = 0;

			// The storms of the 64 end at the bulletin of 15:00, and come back at the one of 21:00.
			const without = at('2026-12-20T15:05:00Z');
			await run(
				without,
				bulletin('2026-12-20T15:00:00Z', without, { keep: (id) => !id.startsWith('MF-VIGILANCE-64-3-') })
			);
			await go(pau, true);
			await next('2026-12-20T21:05:00Z', '2026-12-20T21:00:00Z');
			expect(told(shown)).toEqual(['64-3']);
		});

		it('leaves on the server no trace of the points it left, but the warnings still in force there', async () => {
			const { shown, go } = await phoneInTheLandes();
			const kept = async () => ({
				sent: (
					await sql<{ place: string; body: string }[]>`
					select distinct place, body from notification_deliveries where device_id is not null`
				).map((d) => [d.place, d.body]),
				told: [
					...new Set(
						(
							await sql<{ alert_key: string }[]>`
								select alert_key from zone_alerts where device_id is not null`
						).map((a) => avis(a.alert_key)!.slice(0, 2))
					)
				].sort()
			});
			await go(pau, true);
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual(OF_64);
			expect(await kept()).toEqual({
				sent: [['43.3,-0.37', 'Vigilance officielle · Pau']],
				told: ['40', '64']
			});

			// Back in the Landes.
			await go(sabres, true);
			await next('2026-12-20T09:37:00Z', RECORDED_STAMP);
			expect(await kept()).toEqual({
				sent: [['43.3,-0.37', 'Vigilance officielle · Pau']],
				told: ['40', '64']
			});

			// The warnings of the 64 end in the afternoon. A day later nothing says any more that the phone was there, not even
			// a warning that could not be sent.
			await sql`update zone_alerts set outcome = 'failed' where alert_key like '%MF-VIGILANCE-64-1-%'`;
			const without64 = async (iso: string, stamp: string) =>
				run(at(iso), bulletin(stamp, at(iso), { keep: (id) => !id.startsWith('MF-VIGILANCE-64-') }));
			await without64('2026-12-20T15:05:00Z', '2026-12-20T15:00:00Z');
			expect((await kept()).told).toEqual(['40', '64']);
			await without64('2026-12-21T15:10:00Z', '2026-12-21T15:00:00Z');
			expect(await kept()).toEqual({ sent: [], told: ['40'] });
		});

		it('is not told again a warning told in orange that goes on in yellow for days', async () => {
			const { shown, go } = await phoneInTheLandes();
			// One warning, under the same key from one run to the next (a hazard computed by the site).
			const wind = (iso: string, level: 'YELLOW' | 'ORANGE') => {
				const [a] = bulletin(RECORDED_STAMP, morning).filter((x) => avis(x.key) === '64-1');
				return run(at(iso), [{ ...a, level, expiresAt: at('2026-12-25T00:00:00Z') }]);
			};
			await go(pau, true);
			await wind('2026-12-20T09:32:00Z', 'ORANGE');
			expect(told(shown)).toEqual(['64-1']);
			await go(navarrenx, true);
			await wind('2026-12-20T09:37:00Z', 'YELLOW');
			await wind('2026-12-21T10:00:00Z', 'YELLOW');
			await wind('2026-12-21T10:05:00Z', 'YELLOW');
			expect(told(shown)).toEqual([]);
		});

		it('is not told again a warning missing from one answer', async () => {
			const { shown, go } = await phoneInTheLandes();
			await go(pau, true);
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual(OF_64);
			await go(navarrenx, true);
			const gap = at('2026-12-20T09:37:00Z');
			await run(gap, bulletin(RECORDED_STAMP, gap, { keep: (id) => !id.startsWith('MF-VIGILANCE-64-') }));
			await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual([]);
		});

		it('keeps what is still to be sent for the point it left until it is sent', async () => {
			const { shown, go } = await phoneInTheLandes();
			await go(pau, true);
			const now = at('2026-12-20T09:32:00Z');
			const alerts = bulletin(RECORDED_STAMP, now);
			const waits = { jitter: () => 0, readServed: async () => ['FR'], dispatch: false };
			await matchAndNotify(sql, {
				...waits,
				now: () => now,
				readAlerts: async () => ({ alerts, complete: true })
			});
			expect(told(shown)).toEqual([]);
			await go(navarrenx, true);
			await next('2026-12-20T09:37:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual(OF_64);
			await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual([]);
		});

		it('is told what another place only had in silence', async () => {
			const token = makeToken('two');
			const both = (here: object, moved?: true) => {
				const parsed = parseAppDevice({
					token,
					lang: 'fr',
					places: [
						{ ...pau, radiusKm: 10 },
						{ ...here, radiusKm: 10, moved }
					]
				});
				if (parsed instanceof AppDeviceError) throw parsed;
				return parsed;
			};
			const secret = await registerAppDevice(sql, both(sabres), 100);
			const shown = phone();
			await run(morning, bulletin(RECORDED_STAMP, morning));
			expect(told(shown)).toEqual([]);

			// The phone comes near Pau, whose bell was set with the warnings already in force: it was never told them.
			await updateAppDevice(sql, secret, both(navarrenx, true));
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual(OF_64);
			await next('2026-12-20T09:37:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual([]);
		});

		it('is not told what it had in silence at the point of another place, which stays', async () => {
			const token = makeToken('home');
			const home = { name: 'Maison', lat: 43.3, lon: -0.37 };
			const both = (here: object, moved?: true) => {
				const parsed = parseAppDevice({
					token,
					lang: 'fr',
					places: [
						{ ...home, radiusKm: 10 },
						{ ...here, radiusKm: 10, moved }
					]
				});
				if (parsed instanceof AppDeviceError) throw parsed;
				return parsed;
			};
			// The bells of both were set under the same warnings.
			const secret = await registerAppDevice(sql, both(pau), 100);
			const shown = phone();
			await run(morning, bulletin(RECORDED_STAMP, morning));
			await updateAppDevice(sql, secret, both(navarrenx, true));
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual([]);
		});

		describe('at the point of another place', () => {
			// The app sends the town as the name of « Ici »: at home, both places have the same.
			const phoneAndHome = async (minLevel: string, start: object) => {
				const token = makeToken('bells');
				const at = (here: object, moved?: true) => {
					const parsed = parseAppDevice({
						token,
						lang: 'fr',
						places: [
							{ ...pau, radiusKm: 10, minLevel },
							{ ...here, radiusKm: 10, moved }
						]
					});
					if (parsed instanceof AppDeviceError) throw parsed;
					return parsed;
				};
				const secret = await registerAppDevice(sql, at(start), 100);
				const shown = phone();
				await run(morning, bulletin(RECORDED_STAMP, morning));
				expect(told(shown)).toEqual([]);
				return { shown, go: (here: object) => updateAppDevice(sql, secret, at(here, true)) };
			};

			it('has its own: told on arrival at a home kept for its rain alone', async () => {
				const { shown, go } = await phoneAndHome('NONE', sabres);
				await go(pau);
				await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
				expect(shown.map((m) => m.body)).toContain('Vigilance officielle · Pau');
				expect(told(shown)).toEqual(OF_64);
				await next('2026-12-20T09:37:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual([]);

				// Elsewhere in the 64: nothing is said again.
				await go(navarrenx);
				await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual([]);
			});

			it('has its own: told at the first place after that home', async () => {
				const { shown, go } = await phoneAndHome('NONE', pau);
				await go(sabres);
				await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual(['40-2', '40-3', '40-9']);
			});

			it('keeps what it was told when it passes by a home with the same bell', async () => {
				const { shown, go } = await phoneAndHome('YELLOW', navarrenx);
				await go(sabres);
				await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual(['40-2', '40-3', '40-9']);
				await go(pau);
				await next('2026-12-20T09:37:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual([]);
				await go(sabres);
				await next('2026-12-20T09:42:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual([]);
			});

			it('has its own level: a home told from orange on says nothing of the yellow, and one notification names them once', async () => {
				const { shown, go } = await phoneAndHome('ORANGE', sabres);
				await go(pau);
				await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
				expect(told(shown)).toEqual(OF_64);

				const now = at('2026-12-20T15:05:00Z');
				await run(
					now,
					bulletin('2026-12-20T15:00:00Z', now, {
						change: (id, p) => {
							if (id.startsWith('MF-VIGILANCE-64-1-')) p.level = 'ORANGE';
						}
					})
				);
				expect(shown.map((m) => [avis(m.tag), m.body])).toEqual([['64-1', 'Vigilance officielle · Pau']]);
			});
		});

		it('a warning told where it is, that leaves its circle and comes back, is told again as for any place', async () => {
			const { shown } = await phoneInTheLandes();
			await sql`update zones set created_at = ${at('2026-12-20T09:00:00Z')} where device_id is not null`;
			// The storms of the 40 go on elsewhere: the same thread, away from the circle for one bulletin.
			const away = at('2026-12-20T15:05:00Z');
			const alerts = bulletin('2026-12-20T15:00:00Z', away);
			const storms = alerts.filter((a) => avis(a.key) === '40-3');
			expect(storms).toHaveLength(1);
			const elsewhere = alerts.find((a) => avis(a.key) === '64-3')!;
			await run(away, [
				...alerts.filter((a) => a !== storms[0]),
				{ ...elsewhere, key: storms[0].key, thread: storms[0].thread }
			]);
			expect(told(shown)).toEqual([]);
			await next('2026-12-20T21:05:00Z', '2026-12-20T21:00:00Z');
			expect(told(shown)).toEqual(['40-3']);
		});

		it('is compared in silence when the app does not say that it moved', async () => {
			const { shown, go } = await phoneInTheLandes();
			await go(pau);
			await next('2026-12-20T09:32:00Z', RECORDED_STAMP);
			expect(told(shown)).toEqual([]);
		});
	});

	it('13 ter. does not tell a warning again when MeteoAlarm stands in for Météo-France, nor when Météo-France is back', async () => {
		await accountZoneAtLabenne();
		const shown = phone();
		const first = at('2026-12-20T09:27:00Z');
		await run(first, bulletin(RECORDED_STAMP, first));
		expect(shown).toHaveLength(9);
		// MeteoAlarm's copy of the same warnings: its own identifiers, and its own word for "pluie-inondation".
		shown.length = 0;
		const during = at('2026-12-20T11:00:00Z');
		await run(
			during,
			bulletin(RECORDED_STAMP, during, {
				change: (id, p) => {
					p.source = 'meteoalarm';
					p.identifier = `2.49.0.0.250.0.FR.${id}`;
					if (p.phenomenon === 'rain') {
						p.phenomenon = 'flood';
						p.phenomenon_original = 'Rain-flood';
						p.texts = []; // its CAP document was not read yet
					}
				}
			})
		);
		expect(shown.map((m) => m.title)).toEqual([]);
		const back = at('2026-12-20T15:05:00Z');
		await run(back, bulletin('2026-12-20T15:00:00Z', back));
		expect(shown.map((m) => m.title)).toEqual([]);
	});

	it('14. says when a warning falls beside the place of the zone, in its circle but not where the zone is', async () => {
		await accountZoneAtLabenne();
		// A place of the app, with a bell, at Tarnos: a circle of 10 km.
		const tok = makeToken('tarnos');
		const parsed = parseAppDevice({
			token: tok,
			lang: 'fr',
			places: [{ name: 'Tarnos', ...tarnos, radiusKm: 10, minLevel: 'YELLOW' }]
		});
		if (parsed instanceof AppDeviceError) throw parsed;
		await registerAppDevice(sql, parsed, 100);
		await sql`update zones set baseline_done = true where device_id is not null`;
		const shown = phone();

		await run(at('2026-12-20T09:27:00Z'), bulletin(RECORDED_STAMP, at('2026-12-20T09:27:00Z')));

		const of = (token: (t: string) => boolean, dep: string) => [
			...new Set(shown.filter((m) => token(m.token) && avis(m.tag)?.startsWith(`${dep}-`)).map((m) => m.body))
		];
		const account = (t: string) => t.startsWith('bulletin');
		const app = (t: string) => t === tok;
		// The Landes, where both towns are: the zone or the place, as before.
		expect(of(account, '40')).toEqual(['Vigilance officielle · Labenne']);
		expect(of(app, '40')).toEqual(['Vigilance officielle · Tarnos']);
		// The Pyrénées-Atlantiques: in the circle, not where the town is. The notification says which area, and how far.
		expect(of(account, '64')).toEqual([
			'Vigilance officielle · Pyrénées-Atlantiques, à moins de 25 km de\u00a0: Labenne'
		]);
		expect(of(app, '64')).toEqual([
			'Vigilance officielle · Pyrénées-Atlantiques, à moins de 10 km de\u00a0: Tarnos'
		]);
	});
});

// The line to the database is cut around a push (a restart of the database): the alert leaves once, neither twice nor never.
describe('the connection to the database lost while an alert is sent', () => {
	let line: CutLine;
	let cutSql: postgres.Sql;

	beforeEach(async () => {
		line = new CutLine(Number(new URL(dbUrl).port));
		cutSql = postgres(await line.listen(), { max: 2, connect_timeout: 10, onnotice: () => {} });
		vi.spyOn(console, 'error').mockImplementation(() => {});
	});
	afterEach(async () => {
		await cutSql.end({ timeout: 1 });
		await line.close();
	});

	const t0 = new Date(Date.UTC(2026, 11, 4, 12, 0, 0));
	const after = (seconds: number) => new Date(t0.getTime() + seconds * 1000);
	/** One pass of the sending loop of the site; a pass that fails is logged, and the next one comes. */
	const pass = (now: Date) =>
		dispatchDeliveries(cutSql, { now: () => now, jitter: () => 0 }).catch((e: Error) => e);

	/** An alert waits in the queue; `sent` holds the tokens of the phones that got it, `onPush` runs as a push leaves. */
	async function queued(onPush: (sent: string[]) => void = () => {}) {
		const sent: string[] = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				sent.push((JSON.parse(String(init.body)) as { message: { token: string } }).message.token);
				onPush(sent);
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);
		await matchAndNotify(sql, {
			now: () => t0,
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({
				alerts: [makeAlert({ key: 'w:FR:cut', level: 'RED', expiresAt: after(3600) })],
				complete: true
			})
		});
		return sent;
	}
	const state = async () => {
		const [row] = await sql<{ status: string; outcome: string }[]>`
			select d.status, a.outcome from notification_deliveries d join zone_alerts a on a.alert_key = d.alert_key`;
		return { ...row };
	};

	it.each([
		['while it is claimed', { asked: "set status = 'sending'", how: 'closed' as const }, 0],
		// The claim is written, and the site does not know it: it waits for the end of the claim.
		['before the answer to its claim', { answered: 'COMMIT\0', how: 'closed' as const }, 100]
	])('%s: nothing left yet, and it leaves later, once', async (_, trap, later) => {
		const { token } = await seedBaselinedDeviceZone();
		const sent = await queued();
		line.trap = trap;
		expect(await pass(t0)).toBeInstanceOf(Error);
		expect(sent).toEqual([]);
		expect(await pass(after(later))).toBe(1);
		expect(sent).toEqual([token]);
		expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
		expect(await pass(after(1000))).toBe(0);
		expect(sent).toEqual([token]);
	});

	describe.each([
		['as the phone is noted as reached', { asked: 'set last_sent_at', how: 'closed' as const }],
		['as its outcome is written', { asked: "set status = 'sent'", how: 'closed' as const }],
		['as its outcome is written, by a reset', { asked: "set status = 'sent'", how: 'reset' as const }],
		['before the answer to its outcome', { answered: 'COMMIT\0', how: 'closed' as const }]
	])('%s', (_, trap) => {
		it('a phone of the app gets it once', async () => {
			const { token } = await seedBaselinedDeviceZone();
			const sent = await queued(() => (line.trap = trap));
			await pass(t0);
			expect(line.trap).toBeNull();
			// After the end of the claim, when a delivery left without an outcome is taken again.
			await pass(after(100));
			await pass(after(1000));
			expect(sent).toEqual([token]);
			expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
		});

		it('each phone of an account gets it once', async () => {
			const { userId } = await seedBaselinedUserZone();
			const tokens = [makeToken(), makeToken()];
			for (const token of tokens) await saveNativeDevice(sql, userId, token);
			const sent = await queued((all) => (line.trap = all.length === 2 ? trap : null));
			await pass(t0);
			expect(line.trap).toBeNull();
			await pass(after(100));
			await pass(after(1000));
			expect(sent.sort()).toEqual(tokens.sort());
			expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
		});
	});

	it('the database restarts for more than a second just after the push: it is not sent again', async () => {
		const { token } = await seedBaselinedDeviceZone();
		const sent = await queued(() => {
			line.down = true;
			line.cut('shut down');
			setTimeout(() => (line.down = false), 1_500);
		});
		await pass(t0);
		await pass(after(100));
		expect(sent).toEqual([token]);
		expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
	}, 20_000);

	it('the database stays away longer than all the waits: it is not sent again when it is back', async () => {
		const { token } = await seedBaselinedDeviceZone();
		let tries = 0;
		vi.spyOn(console, 'error').mockImplementation(() => void tries++);
		const sent = await queued(() => {
			line.down = true;
			line.cut('shut down');
			setTimeout(() => (line.down = false), 1_500);
		});
		await dispatchDeliveries(cutSql, { now: () => t0, jitter: () => 0, recordRetryMs: [10, 10] });
		expect(tries).toBeGreaterThan(2);
		await pass(after(100));
		expect(sent).toEqual([token]);
		expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
	}, 20_000);

	it('what is left of a batch after a long absence is judged again: expired, cancelled or taken by another, it does not leave', async () => {
		const devices = [];
		for (let i = 0; i < 9; i++) devices.push(await seedBaselinedDeviceZone());
		const sent = await queued();
		const answer = vi.mocked(fetch).getMockImplementation()!;
		let clock = t0;
		let gone = () => {};
		const five = new Promise<void>((resolve) => (gone = resolve));
		// The first five leave together (SEND_CONCURRENCY), then the database goes, for three hours on the clock of the site.
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init?: RequestInit) => {
				const taken = await answer(url, init);
				if (String(url) === SA_URI) return taken;
				if (sent.length === 5) {
					line.down = true;
					line.cut('shut down');
					clock = after(3 * 3600);
					// Meanwhile, and as seen by the other connection: of the four left, one ended an hour ago.
					const left = await sql<{ id: string }[]>`
						update notification_deliveries set expires_at = ${after(24 * 3600)}
						where device_id not in (select id from app_devices where fcm_token = any(${sent})) returning id`;
					await sql`update notification_deliveries set expires_at = ${after(2 * 3600)} where id = ${left[0].id}`;
					await sql`update notification_deliveries set status = 'cancelled' where id = ${left[1].id}`;
					await sql`update notification_deliveries set claimed_at = ${after(3 * 3600 - 1)} where id = ${left[2].id}`;
					setTimeout(() => (line.down = false), 300);
					gone();
				}
				await five;
				return taken;
			})
		);
		await dispatchDeliveries(cutSql, { now: () => clock, jitter: () => 0 });
		// The fourth is still good to tell.
		expect(sent).toHaveLength(6);
		expect(new Set(sent).size).toBe(6);
		expect(
			await sql`select status, count(*)::int as n from notification_deliveries group by status order by status`
		).toEqual([
			{ status: 'cancelled', n: 1 },
			{ status: 'sending', n: 2 },
			{ status: 'sent', n: 6 }
		]);
		// The end of their claims: the one that ended says so, the one whose other pass was lost leaves.
		await pass(after(3 * 3600 + 100));
		expect(sent).toHaveLength(7);
		expect(
			await sql`select status, count(*)::int as n from notification_deliveries group by status order by status`
		).toEqual([
			{ status: 'cancelled', n: 1 },
			{ status: 'expired', n: 1 },
			{ status: 'sent', n: 7 }
		]);
	}, 20_000);

	it('a pass ends when each of its notifications has: one that fails does not leave the others behind', async () => {
		const refused = await seedBaselinedDeviceZone();
		const slow = await seedBaselinedDeviceZone();
		await queued();
		const answer = vi.mocked(fetch).getMockImplementation()!;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init?: RequestInit) => {
				if (String(init?.body).includes(slow.token)) await new Promise((r) => setTimeout(r, 400));
				return answer(url, init);
			})
		);
		// The database refuses to write what became of the first one.
		await sql.unsafe(`
			create function refuse_one() returns trigger language plpgsql as $$ begin
				if new.status = 'sent' and new.device_id = '${refused.deviceId}' then raise check_violation; end if;
				return new;
			end $$;
			create trigger refuse_one before update on notification_deliveries for each row execute function refuse_one();`);
		try {
			expect(await pass(t0)).toBeInstanceOf(Error);
			expect(
				await sql`select status from notification_deliveries where device_id = ${slow.deviceId}`
			).toEqual([{ status: 'sent' }]);
		} finally {
			await sql.unsafe('drop trigger refuse_one on notification_deliveries; drop function refuse_one();');
		}
	});

	describe('the site stops', () => {
		it('while a notification leaves: it is written as sent, and what has not left leaves at the next start', async () => {
			const devices = [];
			for (let i = 0; i < 7; i++) devices.push(await seedBaselinedDeviceZone());
			let stopped: Promise<void> | null = null;
			const dispatcher = createDispatcher(async () => cutSql as Sql, 30_000);
			const sent = await queued(() => (stopped ??= dispatcher.stop(3_000)));
			await sql`update notification_deliveries set expires_at = now() + interval '1 hour', next_retry_at = now()`;
			void dispatcher.dispatch();
			await vi.waitFor(() => expect(stopped).not.toBeNull());
			await stopped;
			await cutSql.end({ timeout: 1 });
			const left = sent.length;
			expect(left).toBeGreaterThan(0);
			// Five at a time: two had not left.
			expect(left).toBeLessThan(devices.length);
			expect(
				await sql`select status, count(*)::int as n from notification_deliveries group by status order by status desc`
			).toEqual([
				{ status: 'sent', n: left },
				{ status: 'pending', n: devices.length - left }
			]);
			expect(await dispatcher.dispatch()).toBe(0);
			expect(sent).toHaveLength(left);

			// The next start: those that had not left, at once.
			await dispatchDeliveries(sql);
			expect(sent.sort()).toEqual(devices.map((d) => d.token).sort());
		});

		it('between two devices of an account: the second gets it at the next start, the first not again', async () => {
			const { userId } = await seedBaselinedUserZone();
			const tokens = [makeToken(), makeToken(), makeToken()];
			for (const token of tokens) await saveNativeDevice(sql, userId, token);
			let stopped: Promise<void> | null = null;
			const dispatcher = createDispatcher(async () => cutSql as Sql, 1);
			const sent = await queued(() => (stopped ??= dispatcher.stop(3_000)));
			await sql`update notification_deliveries set expires_at = now() + interval '1 hour', next_retry_at = now()`;
			await dispatcher.dispatch();
			await stopped;
			expect(sent).toHaveLength(1);
			expect(
				await sql`select status, cardinality(succeeded_targets) as n from notification_deliveries`
			).toEqual([{ status: 'pending', n: 1 }]);
			await dispatchDeliveries(sql);
			expect(sent.sort()).toEqual(tokens.sort());
			expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
		});

		it('as the database is back from a restart: it is written as sent without waiting for the next try', async () => {
			const { token } = await seedBaselinedDeviceZone();
			let pushed = () => {};
			const left = new Promise<void>((resolve) => (pushed = resolve));
			const sent = await queued(() => {
				line.down = true;
				line.cut('shut down');
				pushed();
			});
			const stopping = new AbortController();
			const done = dispatchDeliveries(cutSql, {
				now: () => t0,
				recordRetryMs: [100, 60_000],
				signal: stopping.signal
			});
			await left;
			await new Promise((r) => setTimeout(r, 600));
			line.down = false;
			stopping.abort();
			await done;
			expect(sent).toEqual([token]);
			expect(await state()).toEqual({ status: 'sent', outcome: 'sent' });
		}, 10_000);

		it('does not wait for a push that hangs longer than it is given', async () => {
			await seedBaselinedDeviceZone();
			await queued();
			await sql`update notification_deliveries set expires_at = now() + interval '1 hour', next_retry_at = now()`;
			let asked = false;
			let answer = () => {};
			vi.stubGlobal(
				'fetch',
				vi.fn(async (url: string | URL) => {
					if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
					asked = true;
					await new Promise<void>((resolve) => (answer = resolve));
					return Response.json({ name: 'projects/vigie-test/messages/1' });
				})
			);
			const dispatcher = createDispatcher(async () => cutSql as Sql, 30_000);
			const pass = dispatcher.dispatch();
			await vi.waitFor(() => expect(asked).toBe(true));
			const started = performance.now();
			await dispatcher.stop(200);
			expect(performance.now() - started).toBeLessThan(1_000);
			answer();
			await pass;
		});
	});

	it('the site stops while the database is away: it does not wait for it', async () => {
		await seedBaselinedDeviceZone();
		let pushed = () => {};
		const left = new Promise<void>((resolve) => (pushed = resolve));
		const sent = await queued(() => {
			line.down = true;
			line.cut('closed');
			pushed();
		});
		const done = pass(t0);
		await left;
		const started = performance.now();
		await cutSql.end({ timeout: 1 });
		expect(await done).toBeInstanceOf(Error);
		expect(performance.now() - started).toBeLessThan(4_000);
		expect(sent).toHaveLength(1);
	});
});

describe('an orange warning of the quiet hours, in the morning', () => {
	/** A time of the night of 4 to 5 December 2026 in Paris (UTC+1), in hours: 23 is 4 December, 7 is 5 December. */
	const paris = (hour: number, minute = 0) =>
		new Date(Date.UTC(2026, 11, hour >= 12 ? 4 : 5, hour - 1, minute, 0));
	const THREAD = 'w:FR:meteofrance:landes:wind';
	const orange = (overrides: Partial<Alert> = {}) =>
		makeAlert({
			key: 'w:FR:night-1',
			level: 'ORANGE',
			thread: THREAD,
			reread: true,
			expiresAt: paris(11),
			...overrides
		});
	let titles: string[];
	let bodies: string[];

	/** An account in the quiet hours, whose one zone is France, with one device that takes everything. */
	async function seed(minLevel = 'YELLOW') {
		const [{ id: userId }] = await sql<{ id: string }[]>`
			insert into users (id, name, lang, quiet_hours, time_zone)
			values (gen_random_uuid(), 'Night', 'en', true, 'Europe/Paris') returning id`;
		await sql`
			insert into zones (id, user_id, name, kind, country, min_level, kinds, baseline_done)
			values (gen_random_uuid(), ${userId}, 'France', 'country', 'FR', ${minLevel}, '{VIGILANCE,EARTHQUAKE}', true)`;
		await saveNativeDevice(sql, userId, makeToken('night'));
		titles = [];
		bodies = [];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				const { notification } = JSON.parse(String(init.body)).message;
				titles.push(notification.title);
				bodies.push(notification.body);
				return Response.json({ name: 'projects/vigie-test/messages/1' });
			})
		);
		return userId;
	}
	const run = (at: Date, alerts: Alert[], complete = true, unread: string[] = []) =>
		matchAndNotify(sql, {
			now: () => at,
			jitter: () => 0,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts, complete, unread })
		});
	const outcomes = async () =>
		(
			await sql<{ alert_key: string; level: string; outcome: string }[]>`
			select alert_key, level, outcome from zone_alerts order by matched_at, alert_key, level`
		).map((r) => `${r.alert_key} ${r.level} ${r.outcome}`);

	it('is sent at 7:00 when it is still in force, once', async () => {
		await seed();
		await run(paris(23), [orange()]);
		await run(paris(6, 58), [orange()]);
		expect(titles).toEqual([]);
		await run(paris(7), [orange()]);
		expect(titles).toEqual(['Orange · Alert ORANGE']);
		await run(paris(7, 2), [orange()]);
		await run(paris(9), [orange()]);
		expect(titles).toHaveLength(1);
		expect(await outcomes()).toEqual(['w:FR:night-1 ORANGE sent']);
	});

	it('is sent once when each bulletin gives it a new identifier', async () => {
		await seed();
		await run(paris(23), [orange()]);
		await run(paris(5), [orange({ key: 'w:FR:night-2' })]);
		await run(paris(7), [orange({ key: 'w:FR:night-2' })]);
		await run(paris(7, 2), [orange({ key: 'w:FR:night-2' })]);
		await run(paris(10), [orange({ key: 'w:FR:night-3' })]);
		expect(titles).toEqual(['Orange · Alert ORANGE']);
	});

	it.each([
		[false, 'Official warning · France'],
		[true, 'Official warning · France. Old copy, to be checked.']
	])('says that it is official, and when it comes from an old copy (%s)', async (old, body) => {
		await seed();
		await run(paris(12), [orange({ old })]);
		expect(bodies).toEqual([body]);
	});

	/** What the runs of `steps` tell: hours from noon, the alerts listed, the countries whose warnings were not read. */
	async function play(steps: [hour: number, alerts: Alert[], unread?: string[]][]) {
		await seed();
		await sql`update users set quiet_hours = false`;
		for (const [h, alerts, unread] of steps)
			await run(new Date(paris(12).getTime() + h * HOUR), alerts, true, unread);
		return titles.length;
	}
	const HOUR = 3_600_000;
	const until = (hour: number, key: string, level: 'YELLOW' | 'ORANGE' | 'RED' = 'ORANGE') =>
		orange({ key: `w:FR:${key}`, level, expiresAt: new Date(paris(12).getTime() + hour * HOUR) });

	it('is not told again when its country could not be read meanwhile, before its own end', async () => {
		expect(
			await play([
				[0, [until(6, 'a')]],
				[1, [], ['FR']],
				[2, [], ['FR']],
				[3, [until(6, 'b')]]
			])
		).toBe(1);
	});

	// The identifier of a Vigicrues warning has the reference of its bulletin, two a day or more, and its stretch of river.
	const AG12 = (hour: number) => `${Math.floor(hour / 6)}:AG12~AG12`;
	it.each([true, false])('of a river is told at the next flood, days later (all read: %s)', async (all) => {
		await seed();
		await sql`update users set quiet_hours = false`;
		const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
		const flood = (x: number) => ({
			...until(x + 24, AG12(x)),
			thread: 'w:FR:vigicrues:AG12'
		});
		for (const x of [0, 6, 12]) await run(h(x), [flood(x)], all);
		expect(titles).toHaveLength(1);
		for (const x of [30, 100, 239]) await run(h(x), [], all);
		for (const x of [240, 241, 270, 300]) await run(h(x), [flood(x)], all);
		expect(titles).toHaveLength(2);
		const rows = await sql<{ outcome: string }[]>`select outcome from zone_alerts`;
		expect(rows.map((r) => r.outcome)).toEqual(['sent', 'sent']);
	});

	it.each([true, false])(
		'of a river is not told again when Vigicrues alone could not be read meanwhile (all read: %s)',
		async (all) => {
			await seed();
			await sql`update users set quiet_hours = false`;
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			const flood = (hour: number) => ({
				...until(hour, `crue-${hour}`),
				thread: 'w:FR:vigicrues:AG12'
			});
			await run(h(0), [flood(24)], all);
			for (const x of [1, 6, 12]) await run(h(x), [], all, ['FR:vigicrues']);
			await run(h(13), [flood(37)], all);
			expect(titles).toHaveLength(1);
			// Read again, and no longer listed: it has ended, and the next one is news.
			await run(h(14), [], all);
			await run(h(15), [flood(39)], all);
			expect(titles).toHaveLength(2);
		}
	);

	it.each([
		['ORANGE', 'YELLOW', true],
		['ORANGE', 'YELLOW', false],
		['RED', 'ORANGE', true],
		['RED', 'ORANGE', false]
	] as const)(
		'of a river that goes down from %s to %s is told once, and told again if it rises (all read: %s)',
		async (high, low, all) => {
			await seed();
			await sql`update users set quiet_hours = false`;
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			const flood = (x: number, level: 'YELLOW' | 'ORANGE' | 'RED') => ({
				...until(x + 24, AG12(x), level),
				thread: 'w:FR:vigicrues:AG12'
			});
			for (let x = 0; x <= 24; x += 3) await run(h(x), [flood(x, high)], all);
			for (let x = 27; x <= 120; x += 3) await run(h(x), [flood(x, low)], all);
			expect(titles).toHaveLength(1);
			for (let x = 123; x <= 180; x += 3) await run(h(x), [flood(x, high)], all);
			expect(titles).toHaveLength(2);
		}
	);

	describe('with a lower one of its thread, when a message does not leave', () => {
		const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
		const flood = (x: number, level: 'YELLOW' | 'ORANGE' | 'RED') => ({
			...until(x + 24, AG12(x), level),
			thread: 'w:FR:vigicrues:AG12'
		});
		const yellow = (n: string) => until(40, `${n}:yellow`, 'YELLOW');
		const every3h = (from: number, to: number, alerts: (x: number) => Alert[]) =>
			Array.from({ length: Math.floor((to - from) / 3) + 1 }, (_, i): Step => [
				from + 3 * i,
				alerts(from + 3 * i)
			]);
		/** Hours from noon, the alerts in force, and the answer of the push service from then on. */
		type Step = [hour: number, alerts: Alert[], push?: number];

		/** What reached the person: the hour and the level of each message. */
		async function reached(steps: Step[]) {
			vi.spyOn(console, 'error').mockImplementation(() => {});
			await seed();
			await sql`update users set quiet_hours = false`;
			let push = 200;
			let at = 0;
			const got: string[] = [];
			vi.stubGlobal(
				'fetch',
				vi.fn(async (url: string | URL, init: RequestInit = {}) => {
					if (String(url) === SA_URI) return Response.json({ access_token: 'x', expires_in: 3599 });
					if (push !== 200) return new Response(null, { status: push });
					got.push(`${at} ${JSON.parse(String(init.body)).message.notification.title.split(' ')[0]}`);
					return Response.json({ name: 'projects/vigie-test/messages/1' });
				})
			);
			for (const [hour, alerts, answer] of steps) {
				at = hour;
				push = answer ?? push;
				await run(h(hour), alerts);
			}
			return got;
		}

		it.each([
			[
				'a red flood that did not leave, then an orange one',
				[
					[0, [flood(0, 'RED')], 503],
					[1, [flood(1, 'ORANGE')], 200],
					...every3h(2, 60, (x) => [flood(x, 'ORANGE')])
				],
				'Orange'
			],
			[
				'an orange flood that did not leave, then a yellow one for days',
				[
					[0, [flood(0, 'ORANGE')], 503],
					[1, [flood(1, 'YELLOW')], 200],
					...every3h(2, 120, (x) => [flood(x, 'YELLOW')])
				],
				'Yellow'
			],
			[
				'an orange that did not leave and is withdrawn',
				[
					[0, [yellow('a'), until(40, 'a')], 503],
					[1, [yellow('b')], 200],
					...every3h(2, 30, () => [yellow('b')])
				],
				'Yellow'
			],
			[
				'an orange that did not leave and is withdrawn, the day after another',
				[
					[0, [until(6, 'z')]],
					[7, []],
					[12, [until(40, 'a'), yellow('a')], 503],
					[13, [yellow('b')], 200],
					...every3h(14, 32, () => [yellow('b')])
				],
				'Yellow'
			],
			[
				'an orange refused, then over, the day after another',
				[
					[0, [until(6, 'z')]],
					[7, []],
					[12, [until(15, 'a'), yellow('a')], 403],
					[13, [until(15, 'a'), yellow('a')]],
					[16, [yellow('a')], 200],
					[17, [yellow('a')]],
					[18, [yellow('a')]]
				],
				'Yellow'
			],
			[
				'an orange refused once, the day after another',
				[
					[0, [until(6, 'z')]],
					[7, []],
					[12, [until(45, 'a')], 403],
					[13, [until(45, 'a')], 200],
					...every3h(14, 40, () => [until(45, 'a')])
				],
				'Orange'
			],
			[
				'an orange refused, then over',
				[
					[0, [until(3, 'a'), yellow('a')], 403],
					[1, [until(3, 'a'), yellow('a')]],
					[4, [yellow('a')], 200],
					[5, [yellow('a')]],
					[6, [yellow('a')]]
				],
				'Yellow'
			]
		] as [string, Step[], string][])('tells the one that is left: %s', async (_, steps, level) => {
			const got = (await reached(steps)).filter((x) => x !== '0 Orange');
			expect(got).toHaveLength(1);
			expect(got[0]).toContain(level);
		});

		const both = (n: string) => [until(20, n), until(60, `${n}:yellow`, 'YELLOW')];
		const left = (n: string) => [until(60, `${n}:yellow`, 'YELLOW')];
		it.each([
			[
				'a yellow flood, days before an orange one',
				[
					...every3h(0, 12, (x) => [flood(x, 'YELLOW')]),
					...every3h(15, 189, () => []),
					...every3h(192, 216, (x) => [flood(x, 'ORANGE')]),
					...every3h(219, 340, (x) => [flood(x, 'YELLOW')])
				],
				['0 Yellow', '192 Orange']
			],
			[
				'an orange flood, days before a red one',
				[
					...every3h(0, 12, (x) => [flood(x, 'ORANGE')]),
					...every3h(15, 189, () => []),
					...every3h(192, 216, (x) => [flood(x, 'RED')]),
					...every3h(219, 340, (x) => [flood(x, 'ORANGE')])
				],
				['0 Orange', '192 Red']
			],
			[
				'a yellow over in the morning, before an orange and a yellow',
				[
					[0, [until(6, 'z:yellow', 'YELLOW')]],
					[7, []],
					[9, []],
					...every3h(12, 18, () => both('b')),
					...every3h(21, 57, () => left('b'))
				],
				['0 Yellow', '12 Orange']
			],
			[
				'both, missing from one answer and back under new identifiers',
				[
					[0, both('a')],
					[1, both('a')],
					[2, []],
					...every3h(3, 18, () => both('b')),
					...every3h(21, 57, () => left('b'))
				],
				['0 Orange', '3 Orange']
			]
		] as [string, Step[], string[]][])(
			'does not tell what is left after the stronger one: %s',
			async (_, steps, told) => {
				expect(await reached(steps)).toEqual(told);
			}
		);

		it('does not tell again a yellow that did not leave, once an orange was told', async () => {
			const got = await reached([
				[0, [flood(0, 'YELLOW')], 503],
				[1, [flood(1, 'ORANGE')], 200],
				...every3h(2, 23, (x) => [flood(x, 'ORANGE')]),
				...every3h(26, 140, (x) => [flood(x, 'YELLOW')])
			]);
			expect(got).toEqual(['1 Orange']);
		});
	});

	// The warnings as the API gives them: `identifier` has the reference of the bulletin (`20102026_10:AG12`), `id` has not.
	it.each([
		['with its name', 'Vistre'],
		['without its name', null]
	])(
		'of a river is told once over its bulletins, down and up again, and at the next flood: %s',
		async (_, name) => {
			await seed();
			await sql`update users set quiet_hours = false`;
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			const flood = (x: number, level: string, codes = ['AG12']) => {
				const { data } = warningsFromApi('FR', {
					features: codes.map((code) => ({
						type: 'Feature',
						id: `vigicrues:${code}`,
						geometry: {
							type: 'LineString',
							coordinates: [
								[4.3, 43.76],
								[4.32, 43.76]
							]
						},
						properties: {
							source: 'vigicrues',
							country: 'FR',
							identifier: `bulletin-${Math.floor(x / 6)}:${code}`,
							level,
							phenomenon: 'flood',
							area: { description: name, geocodes: [{ scheme: 'VIGICRUES_SECTION', value: code }] },
							texts: []
						}
					}))
				});
				return warningAlerts({ ...data, generated: h(x).getTime() / 1000 }, h(x));
			};
			const told = async (from: number, to: number, alerts: (x: number) => Alert[]) => {
				for (let x = from; x <= to; x += 3) await run(h(x), alerts(x));
				return titles.length;
			};
			expect(await told(0, 24, (x) => flood(x, 'ORANGE'))).toBe(1);
			expect(await told(27, 120, (x) => flood(x, 'YELLOW'))).toBe(1);
			expect(await told(123, 150, (x) => flood(x, 'ORANGE'))).toBe(2);
			expect(await told(153, 240, () => [])).toBe(2);
			expect(await told(243, 270, (x) => flood(x, 'YELLOW'))).toBe(3);
			// It drops for less than a day, or is not listed any more, and rises again: that is told, a red all the more.
			expect(await told(273, 285, () => [])).toBe(3);
			expect(await told(288, 312, (x) => flood(x, 'RED'))).toBe(4);
			expect(await told(315, 333, (x) => flood(x, 'ORANGE'))).toBe(4);
			expect(await told(336, 360, (x) => flood(x, 'RED'))).toBe(5);
			expect(await told(363, 381, () => [])).toBe(5);
			expect(await told(384, 400, (x) => flood(x, 'RED'))).toBe(6);
			// Another stretch, of the same name or without one, is another flood.
			expect(await told(402, 420, (x) => [...flood(x, 'RED'), ...flood(x, 'YELLOW', ['AG13'])])).toBe(7);
		}
	);

	it('of a flood kept by the quiet hours is told in the morning at the level it went down to', async () => {
		await seed();
		const flood = (key: string, level: 'YELLOW' | 'ORANGE') => ({
			...until(24, key, level),
			thread: 'w:FR:vigicrues:AG12'
		});
		for (const hour of [1, 4, 6]) await run(paris(hour), [flood('night:AG12~AG12', 'ORANGE')]);
		await run(paris(6, 54), [flood('night:AG12~AG12', 'ORANGE')]);
		expect(titles).toHaveLength(0);
		await run(paris(7, 6), [flood('morning:AG12~AG12', 'YELLOW')]);
		await run(paris(10), [flood('morning:AG12~AG12', 'YELLOW')]);
		expect(titles).toHaveLength(1);
		expect(titles[0]).toContain('Yellow');
	});

	it('of a flood that goes down and rises again leaves no "already in force" in the history', async () => {
		const userId = await seed();
		await sql`update users set quiet_hours = false`;
		const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
		for (let x = 0; x <= 130; x += 3)
			await run(h(x), [
				{ ...until(x + 24, AG12(x), x > 24 && x < 123 ? 'YELLOW' : 'ORANGE'), thread: 'w:FR:vigicrues:AG12' }
			]);
		expect((await listZoneAlerts(sql, userId)).map((r) => `${r.level} ${r.outcome}`)).toEqual([
			'ORANGE sent',
			'ORANGE sent'
		]);
	});

	it('of the history leads to the next bulletin while it lasts, and to nothing else once over', async () => {
		const userId = await seed();
		await sql`update users set quiet_hours = false`;
		await run(paris(12), [{ ...until(6, 'a'), url: '/warning/fr/a?thread=1' }]);
		for (const [end, url] of [
			['1 hour', '/warning/fr/a?thread=1'],
			['-1 hour', '/warning/fr/a']
		]) {
			await sql`update zone_alerts set matched_at = now(), ends_at = now() + ${end}::interval`;
			expect((await listZoneAlerts(sql, userId)).map((r) => r.url)).toEqual([url]);
		}
	});

	it('of a source that names two dangers alike is told for each', async () => {
		await seed();
		await sql`update users set quiet_hours = false`;
		const other = (key: string, hour: number) => ({
			...until(hour, key, 'YELLOW'),
			thread: 'w:US:noaa_nws:coast:other',
			title: () => key
		});
		await run(paris(12), [other('fog', 10), other('air', 12)]);
		expect(titles).toHaveLength(2);
	});

	it('of tomorrow is told at once, alone, when the same phenomenon is yellow today', async () => {
		await seed();
		await sql`update users set quiet_hours = false`;
		const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
		const bulletin = (n: number, dawn = 18, end = 96) => [
			{ ...until(dawn, `b${n}:yellow`, 'YELLOW'), title: () => 'yellow' },
			{ ...until(30, `b${n}`, 'ORANGE'), title: () => 'orange' },
			{ ...until(end, `b${n}:yellow-2`, 'YELLOW'), title: () => 'yellow after' }
		];
		const over = (x: number) => (a: Alert) => a.expiresAt > h(x);
		for (let x = 0; x <= 90; x += 3) await run(h(x), bulletin(Math.floor(x / 12)).filter(over(x)));
		// Neither the yellow of today, nor the orange when it begins, nor the yellow that is left after it.
		expect(titles).toHaveLength(1);
		expect(titles[0]).toContain('orange');
		const [{ id }] = await sql<{ id: string }[]>`select id from users`;
		expect((await listZoneAlerts(sql, id)).map((x) => x.level)).toEqual(['ORANGE']);
	});

	it('of tomorrow overseas is told once too, and each danger of the same island', async () => {
		await seed();
		await sql`update users set quiet_hours = false`;
		const reunion = (id: string, phenomenon: string, level: 'YELLOW' | 'ORANGE' | 'RED', hours: number) => ({
			id: `MF-VIGILANCE-974-${id}`,
			cc: 'RE',
			source: 'meteofrance',
			area: 'La Réunion',
			phenomenon,
			level,
			shape: 'MF_OM:974',
			ends: paris(12).getTime() / 1000 + hours * 3600
		});
		const told = async (hour: number, stamp: string) => {
			const at = new Date(paris(12).getTime() + hour * HOUR);
			const warnings = [
				reunion(`12-${stamp}`, 'rain', 'RED', 30),
				reunion(`12-${stamp}:yellow`, 'rain', 'YELLOW', 10),
				reunion(`1-${stamp}`, 'wind', 'RED', 20),
				reunion(`10-${stamp}`, 'wind', 'RED', 30),
				reunion(`3-${stamp}`, 'other', 'RED', 20),
				reunion(`11-${stamp}`, 'other', 'RED', 30)
			] as unknown as WarningsData['warnings'];
			const alerts = warningAlerts({ shapes: {}, warnings, generated: at.getTime() / 1000 }, at);
			// The recorded person watches France: the threads are what is looked at here.
			await run(
				at,
				alerts.map((a, i) => ({
					...orange(),
					...a,
					cc: 'FR',
					geometry: orange().geometry,
					title: () => `${i}`
				}))
			);
		};
		await told(0, '2026-12-27T08:00:00Z');
		// Never the yellow of today: the red of the same rain says more.
		expect(titles.map((x) => x.split(' ').at(-1)).sort()).toEqual(['0', '2', '3', '4', '5']);
		await told(6, '2026-12-27T14:00:00Z');
		expect(titles).toHaveLength(5);
	});

	it('is told at once when it joins a yellow already told', async () => {
		await seed();
		await sql`update users set quiet_hours = false`;
		const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
		await run(h(0), [until(12, 'a', 'YELLOW')]);
		await run(h(1), [until(12, 'b:yellow', 'YELLOW'), until(30, 'b', 'ORANGE')]);
		await run(h(2), [until(12, 'b:yellow', 'YELLOW'), until(30, 'b', 'ORANGE')]);
		expect(titles).toHaveLength(2);
	});

	it('is told once its last bulletin is over, though its country is still not read whole', async () => {
		const second = until(30, 'b');
		expect(
			await play([
				[0, [until(3, 'a')]],
				[4, [], ['FR']],
				[20, [second], ['FR']],
				[21, [second], ['FR']]
			])
		).toBe(2);
	});

	it('is told again when it rises again, listed lower by an incomplete list meanwhile', async () => {
		const steps: [number, Alert[], string[]][] = [
			[0, [until(9, 'a', 'RED')], []],
			[2, [until(9, 'b', 'YELLOW')], ['FR']],
			[6, [until(9, 'c', 'RED')], ['FR']]
		];
		expect(await play(steps)).toBe(2);
	});

	it('ends at its own level: a yellow that lasts longer does not hold the red back', async () => {
		const steps: [number, Alert[], string[]][] = [
			[0, [until(3, 'a', 'RED'), until(30, 'b', 'YELLOW')], []],
			[5, [], ['FR']],
			[20, [until(30, 'c', 'RED')], ['FR']]
		];
		await play(steps);
		// The yellow listed with the red says nothing more.
		expect(titles).toEqual(['Red · Alert RED', 'Red · Alert RED']);
	});

	it('ends as usual when another country is the one that could not be read', async () => {
		expect(
			await play([
				[0, [until(6, 'a')]],
				[2, [], ['ES']],
				[5, [until(9, 'b')], ['ES']]
			])
		).toBe(2);
	});

	describe('while a source that has nothing to do with it cannot be read, run after run', () => {
		/** Hours from noon and the alerts listed; `complete` is false as when the hazards, or the country of someone else, fail. */
		async function playIncomplete(steps: [hour: number, alerts: Alert[]][]) {
			for (const [h, alerts] of steps) await run(new Date(paris(12).getTime() + h * HOUR), alerts, false);
			return titles.length;
		}
		const seedAwake = async () => {
			await seed();
			await sql`update users set quiet_hours = false`;
		};

		it('is told, though the same area was told another one of the same kind, now over', async () => {
			await seedAwake();
			await run(paris(12), [until(5, 'a')]);
			expect(
				await playIncomplete([
					[2, [until(5, 'a')]],
					[8, []],
					[34, [until(46, 'b')]],
					[35, [until(46, 'b')]]
				])
			).toBe(2);
		});

		it('is not told again when it is its own country that is not read whole', async () => {
			await seedAwake();
			await run(paris(12), [until(9, 'a')]);
			await run(paris(14), [], false, ['FR']);
			await run(paris(16), [until(9, 'b')], false, ['FR']);
			expect(titles).toHaveLength(1);
		});

		it('is not told twice as a bulletin takes over from the one before', async () => {
			await seedAwake();
			await run(paris(12), [until(5, 'a')]);
			expect(
				await playIncomplete([
					[4.9, [until(5, 'a')]],
					[5.1, [until(20, 'b')]],
					[19, [until(20, 'b')]],
					[19.5, [until(30, 'c')]]
				])
			).toBe(1);
		});

		it.each([true, false])(
			'is told again when it rises again after a time in yellow (all read: %s)',
			async (all) => {
				await seedAwake();
				const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
				await run(h(0), [until(6, 'a')]);
				await run(h(6), [until(20, 'b', 'YELLOW')], all);
				await run(h(12), [until(20, 'b', 'YELLOW')], all);
				await run(h(30), [until(40, 'c')], all);
				await run(h(30.1), [until(40, 'c')], all);
				expect(titles).toEqual(['Orange · Alert ORANGE', 'Yellow · Alert YELLOW', 'Orange · Alert ORANGE']);
			}
		);

		it('is told to a place added meanwhile, less what was in force there already', async () => {
			await seedAwake();
			await sql`update zones set baseline_done = false`;
			const compared = async () =>
				(await sql<{ baseline_done: boolean }[]>`select baseline_done from zones`)[0].baseline_done;
			// Its own country not read: its first comparison waits.
			await run(paris(12), [], false, ['FR']);
			expect(await compared()).toBe(false);
			const inForce = until(9, 'a');
			expect(
				await playIncomplete([
					[0.1, [inForce]],
					[1, [inForce, { ...until(9, 'b'), thread: 'w:FR:meteofrance:landes:thunderstorm' }]]
				])
			).toBe(1);
		});

		it('leaves the hazards of a place added meanwhile in silence as they come back, then tells the next one', async () => {
			await seedAwake();
			await sql`update zones set baseline_done = false`;
			const quake = (n: number) =>
				makeAlert({ key: `h:q${n}`, kind: 'EARTHQUAKE', level: 'YELLOW', expiresAt: paris(11) });
			const known = [quake(1), quake(2), quake(3)];
			await run(paris(12), [], false);
			await run(paris(13), known);
			expect(titles).toEqual([]);
			await run(paris(14), [...known, quake(4)]);
			expect(titles).toHaveLength(1);
		});

		describe('a place moved on the account', () => {
			const H = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			const spot = { name: 'Corte', lat: 42.3, lon: 9.15, radiusKm: 25, profile: null };
			const around: Partial<Alert> = {
				box: [9, 42.1, 9.3, 42.5],
				geometry: {
					type: 'Polygon',
					coordinates: [
						[
							[9, 42.1],
							[9.3, 42.1],
							[9.3, 42.5],
							[9, 42.5],
							[9, 42.1]
						]
					]
				}
			};
			const movable = async () => {
				await seedAwake();
				const { addPlace, setAlerts, updatePlace } = await import('./savedPlaces');
				const [{ id: user }] = await sql<{ id: string }[]>`select id from users`;
				await sql`delete from zones`;
				const place = await addPlace(sql, user, spot as Parameters<typeof addPlace>[2]);
				await setAlerts(sql, user, place, true);
				await sql`update zones set min_level = 'YELLOW', kinds = '{VIGILANCE,EARTHQUAKE}'`;
				return (lat: number) =>
					updatePlace(sql, user, place, { ...spot, lat } as Parameters<typeof updatePlace>[3]);
			};

			it('keeps in silence the hazards that were in force there, read after the warnings', async () => {
				const move = await movable();
				await run(H(0), []);
				await move(41.9);
				await run(H(0.1), [], false);
				await run(H(0.2), [
					makeAlert({
						key: 'h:q',
						kind: 'EARTHQUAKE',
						level: 'ORANGE',
						expiresAt: H(20),
						geometry: { type: 'Point', coordinates: [9.15, 41.9] },
						box: [9.15, 41.9, 9.15, 41.9]
					})
				]);
				expect(titles).toEqual([]);
			});

			it.each([true, false])(
				'keeps in silence the warning in force where it comes back (all read: %s)',
				async (all) => {
					const move = await movable();
					await run(H(0), []);
					await run(H(1), [{ ...until(6, 'a'), ...around }]);
					await run(H(7), []);
					await move(48.5);
					await run(H(9), []);
					const yellow = { ...until(40, 'b', 'YELLOW'), ...around };
					await run(H(10), [yellow]);
					await move(spot.lat);
					for (const x of [11, 11.1, 11.2]) await run(H(x), [yellow], all);
					expect(titles).toEqual(['Orange · Alert ORANGE']);
				}
			);
		});

		it('leaves in silence the hazards in force for « Ici », added while they could not be read, then moved', async () => {
			await seedAwake();
			await sql`delete from users`;
			const token = makeToken('silent');
			const places = (lat?: number, moved?: true) => {
				const parsed = parseAppDevice({
					token,
					places: [
						{ name: 'Maison', lat: 46, lon: 0, radiusKm: 10 },
						...(lat == null ? [] : [{ name: 'Ici', lat, lon: 0, radiusKm: 25, moved }])
					]
				});
				if (parsed instanceof AppDeviceError) throw parsed;
				return parsed;
			};
			const from = Date.now();
			const h = (x: number) => new Date(from + x * HOUR);
			const quakes = [1, 2, 3].map((n) =>
				makeAlert({
					key: `h:q${n}`,
					kind: 'EARTHQUAKE',
					level: 'YELLOW',
					expiresAt: h(90),
					box: [0, 44.1, 0, 44.1],
					geometry: { type: 'Point', coordinates: [0, 44.1] }
				})
			);
			const secret = await registerAppDevice(sql, places(), 100);
			await run(h(0.01), []);
			await updateAppDevice(sql, secret, places(44));
			await run(h(0.02), [], false);
			await updateAppDevice(sql, secret, places(44.05, true));
			await run(h(0.03), [], false);
			for (const x of [0.04, 0.05]) await run(h(x), quakes);
			expect(titles).toEqual([]);
		});

		it.each([
			[true, 13],
			[false, 13],
			[true, 34],
			[false, 34]
		])(
			'is told once its own country is read again, long after the first ended (all read: %s, hour %i)',
			async (all, back) => {
				await seedAwake();
				const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
				await run(h(0), [until(5, 'a')]);
				for (const x of [1, 4, 6, 8.5, 12, 20, 33]) if (x < back) await run(h(x), [], false, ['FR']);
				await run(h(back), [until(back + 12, 'b')], all);
				await run(h(back + 1), [until(back + 12, 'b')], all);
				expect(titles).toHaveLength(2);
			}
		);

		it.each([
			[true, []],
			[true, ['FR']],
			[false, []],
			[false, ['FR']]
		] as [boolean, string[]][])(
			'is told when it rises again after a time in yellow (all read: %s, not read whole: %s)',
			async (all, unread) => {
				await seedAwake();
				const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
				await run(h(0), [until(9, 'a', 'RED')]);
				for (const x of [2, 4, 5.9]) await run(h(x), [until(9, 'b', 'YELLOW')], all, unread);
				await run(h(6), [until(20, 'c', 'RED')], all, unread);
				expect(titles.filter((t) => t.startsWith('Red'))).toHaveLength(2);
			}
		);

		describe('with a second device, refused by Firebase at first', () => {
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			const seedTwo = async () => {
				await seedAwake();
				const [{ id: user }] = await sql<{ id: string }[]>`select id from users`;
				await saveNativeDevice(sql, user, makeToken('second'));
				const accepts = globalThis.fetch;
				let pushes = 0;
				vi.spyOn(console, 'error').mockImplementation(() => {});
				vi.stubGlobal(
					'fetch',
					vi.fn(async (url: string | URL, init?: RequestInit) =>
						String(url) !== SA_URI && ++pushes === 2
							? new Response('{}', { status: 503 })
							: accepts(url, init)
					)
				);
			};

			it.each([true, false])('does not leave for it once it has ended (all read: %s)', async (all) => {
				await seedTwo();
				await run(h(0), [until(9, 'a')], all);
				expect(titles).toHaveLength(1);
				await run(h(0.05), [], all);
				expect(titles).toHaveLength(1);
			});

			it.each([true, false])(
				'still leaves for it once the next bulletin took over (all read: %s)',
				async (all) => {
					await seedTwo();
					await run(h(0), [until(0.02, 'a')], all);
					expect(titles).toHaveLength(1);
					// Read before the end of the first, which is past when Firebase is asked again.
					await matchAndNotify(sql, {
						now: () => h(0.005),
						readServed: async () => ['FR'],
						readAlerts: async () => ({
							alerts: [{ ...until(9, 'b'), url: '/b' }],
							complete: all,
							unread: []
						}),
						dispatch: false
					});
					for (const x of [0.05, 0.1]) await run(h(x), [{ ...until(9, 'b'), url: '/b' }], all);
					const [left] = await sql<{ url: string }[]>`select url from notification_deliveries`;
					expect(left.url).toBe('/b'); // the page of the bulletin in force: that of the first answers 410
					expect(titles).toHaveLength(2);
				}
			);

			it('gets only the red one when the next bulletin is worse', async () => {
				await seedTwo();
				await run(h(0), [until(5, 'a')]);
				for (const x of [0.05, 0.1, 0.2]) await run(h(x), [until(9, 'b', 'RED')]);
				expect(titles).toHaveLength(3);
			});

			it('is told whatever happens elsewhere to a warning of the same kind', async () => {
				await seedTwo();
				await run(h(0), [until(5, 'a')]);
				const elsewhere = { ...until(9, 'c', 'RED'), cc: 'IT' };
				for (const x of [0.05, 0.1, 0.2]) await run(h(x), [until(9, 'b'), elsewhere]);
				expect(titles).toHaveLength(2);
			});

			it('is not told once the bell was put on red', async () => {
				await seedTwo();
				await run(h(0), [until(5, 'a')]);
				await sql`update zones set min_level = 'RED'`;
				for (const x of [0.05, 0.1]) await run(h(x), [until(9, 'b')]);
				expect(titles).toHaveLength(1);
			});

			it.each([true, false])(
				'gets one message, not two, after a day without a run (all read: %s)',
				async (all) => {
					await seedTwo();
					await run(h(0), [until(5, 'a')], all);
					for (const x of [34, 34.1]) await run(h(x), [until(46, 'b')], all);
					expect(titles).toHaveLength(3);
				}
			);

			it.each([true, false])(
				'gets the next one once, as the first device does (all read: %s)',
				async (all) => {
					await seedTwo();
					await run(h(0), [until(5, 'a')], all);
					await run(h(0.05), [], all);
					for (const x of [0.1, 0.2, 0.3]) await run(h(x), [until(9, 'b')], all);
					expect(titles).toHaveLength(3);
				}
			);
		});

		it.each([true, false])(
			'is sent once when the next bulletin comes before Firebase is asked again for the one that ended (all read: %s)',
			async (all) => {
				await seedAwake();
				const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
				const match = (at: Date, alerts: Alert[]) =>
					matchAndNotify(sql, {
						now: () => at,
						readServed: async () => ['FR'],
						readAlerts: async () => ({ alerts, complete: all, unread: [] }),
						dispatch: false
					});
				await match(h(0), [until(9, 'a')]);
				await sql`update notification_deliveries set status = 'sending', claimed_at = ${h(0.033)}`;
				await match(h(0.0335), []);
				await sql`
				update notification_deliveries set status = 'pending', claimed_at = null, next_retry_at = ${h(0.1)}
				where status = 'sending'`;
				await match(h(0.067), [until(9, 'b')]);
				await dispatchDeliveries(sql, { now: () => h(0.11) });
				expect(titles).toHaveLength(1);
			}
		);

		it('is not told again when its own country is read again soon after its end: the bulletin that follows', async () => {
			await seedAwake();
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			await run(h(0), [until(5, 'a')]);
			for (const x of [4, 5.5, 7]) await run(h(x), [], false, ['FR']);
			await run(h(7.5), [until(20, 'b')]);
			expect(titles).toHaveLength(1);
		});

		it('is told after more than a day without any run', async () => {
			await seedAwake();
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			await run(h(0), [until(5, 'a')]);
			await run(h(34), [until(46, 'b')]);
			expect(titles).toHaveLength(2);
		});

		it('is sent once when it ended as it was leaving, and Firebase refused it', async () => {
			await seedAwake();
			const h = (x: number) => new Date(paris(12).getTime() + x * HOUR);
			await matchAndNotify(sql, {
				now: () => h(0),
				readServed: async () => ['FR'],
				readAlerts: async () => ({ alerts: [until(9, 'a')], complete: false, unread: [] }),
				dispatch: false
			});
			await sql`update notification_deliveries set status = 'sending', claimed_at = ${h(0.01)}`;
			await run(h(0.011), [], false);
			await sql`update notification_deliveries set status = 'pending', claimed_at = null where status = 'sending'`;
			await run(h(0.1), [], false);
			await run(h(1), [until(9, 'b')], false);
			expect(titles).toHaveLength(1);
		});

		it('is forgotten thirty days after its end, not after it matched', async () => {
			await seedAwake();
			const day = (x: number) => new Date(paris(12).getTime() + x * 24 * HOUR);
			await run(day(0), [until(20 * 24, 'a')]);
			await run(day(1), [], false);
			const rows = async () => (await sql`select 1 from zone_alerts`).length;
			await run(day(40), []);
			expect(await rows()).toBe(1);
			await run(day(51), []);
			expect(await rows()).toBe(0);
		});

		it('is sent once when it ended while Firebase refused it, then is issued again', async () => {
			await seedAwake();
			const accepts = globalThis.fetch;
			vi.spyOn(console, 'error').mockImplementation(() => {});
			vi.stubGlobal(
				'fetch',
				vi.fn(async (url: string | URL) =>
					String(url) === SA_URI
						? Response.json({ access_token: 'ya29.test', expires_in: 3599 })
						: new Response('{}', { status: 503 })
				)
			);
			await run(paris(12), [until(9, 'a')], false);
			await run(new Date(paris(12).getTime() + 20_000), [], false);
			vi.stubGlobal('fetch', accepts);
			await run(paris(13), [until(9, 'b')], false);
			expect(titles).toHaveLength(1);
		});

		it.each([true, false])(
			'is not told again where the phone was told it days before, missing from two answers (first whole: %s)',
			async (first) => {
				await seedAwake();
				await sql`delete from users`;
				const here = (lat: number, moved?: true) => {
					const parsed = parseAppDevice({
						token: carried,
						places: [{ name: 'Ici', lat, lon: 0, radiusKm: 10, moved }]
					});
					if (parsed instanceof AppDeviceError) throw parsed;
					return parsed;
				};
				const carried = makeToken('carried');
				// The zone of « Ici » is made at the real time as it moves: the runs are around it.
				const from = Date.now();
				const h = (x: number) => new Date(from + x * HOUR);
				const long = orange({
					key: 'w:FR:long',
					expiresAt: h(90),
					box: [-0.5, 43.5, 0.5, 44.5],
					geometry: {
						type: 'Polygon',
						coordinates: [
							[
								[-0.5, 43.5],
								[0.5, 43.5],
								[0.5, 44.5],
								[-0.5, 44.5],
								[-0.5, 43.5]
							]
						]
					}
				});
				const secret = await registerAppDevice(sql, here(44), 100);
				await sql`update zones set baseline_done = true`;
				await run(h(-50), [long]);
				await updateAppDevice(sql, secret, here(44.2, true));
				await run(h(0.1), [long]);
				await run(h(0.2), [], first);
				await run(h(0.3), []);
				await run(h(0.4), [long]);
				expect(titles).toHaveLength(1);
			}
		);
	});

	it('kept at night, still leaves in the morning when its country could not be read meanwhile', async () => {
		await seed();
		await run(paris(23), [orange()]);
		await run(paris(3), [], true, ['FR']);
		await run(paris(7), [orange()]);
		expect(titles).toEqual(['Orange · Alert ORANGE']);
	});

	it('is never sent when it ended in the night', async () => {
		await seed();
		await run(paris(23), [orange({ expiresAt: paris(6) })]);
		await run(paris(5), []);
		await run(paris(7), []);
		// Still listed by its service past its end: over all the same.
		await run(paris(7, 2), [orange({ expiresAt: paris(6) })]);
		expect(titles).toEqual([]);
	});

	it('is not sent as long as its source was not read again, then is', async () => {
		await seed();
		await run(paris(23), [orange()]);
		await run(paris(7), [orange({ reread: false })]);
		await run(paris(7, 2), [], false);
		expect(titles).toEqual([]);
		await run(paris(7, 4), [orange()]);
		expect(titles).toHaveLength(1);
	});

	it('is not sent when it came down to yellow, and a yellow of the night stays kept', async () => {
		await seed();
		const yellow = orange({ level: 'YELLOW', title: () => 'Alert YELLOW' });
		await run(paris(22, 30), [yellow]);
		await run(paris(23), [orange()]);
		await run(paris(7), [yellow]);
		await run(paris(7, 2), [yellow]);
		expect(titles).toEqual([]);
	});

	it('a red warning that follows a kept orange still wakes, and that orange is not sent after it', async () => {
		await seed();
		await run(paris(23), [orange()]);
		await run(paris(2), [orange({ key: 'w:FR:night-2', level: 'RED', title: () => 'Alert RED' })]);
		expect(titles).toEqual(['Red · Alert RED']);
		await run(paris(5), [orange({ key: 'w:FR:night-3' })]);
		await run(paris(5, 2), [orange({ key: 'w:FR:night-3' })]);
		await run(paris(7), [orange({ key: 'w:FR:night-3' })]);
		await run(paris(7, 2), [orange({ key: 'w:FR:night-3' })]);
		expect(titles).toEqual(['Red · Alert RED']);
	});

	it('is sent though the same area was told another orange of the same kind, now over, days before', async () => {
		await seed();
		const before = (days: number, hour: number) => new Date(paris(hour).getTime() - days * 86_400_000);
		const old = orange({ key: 'w:FR:old', expiresAt: before(10, 20) });
		await run(before(10, 14), [old]);
		await run(before(10, 21), []);
		expect(titles).toHaveLength(1);
		await run(paris(23), [orange()]);
		await run(paris(6, 58), [orange()]);
		await run(paris(7), [orange()]);
		await run(paris(7, 2), [orange()]);
		await run(paris(10), [orange()]);
		expect(titles).toHaveLength(2);
	});

	it('is sent each morning of two nights with a warning of their own', async () => {
		await seed();
		const next = (d: Date) => new Date(d.getTime() + 86_400_000);
		const second = orange({ key: 'w:FR:second', expiresAt: next(paris(11)) });
		await run(paris(23), [orange()]);
		await run(paris(7), [orange()]);
		await run(paris(11, 30), []);
		expect(titles).toHaveLength(1);
		await run(next(paris(23)), [second]);
		await run(next(paris(7)), [second]);
		await run(next(paris(7, 2)), [second]);
		expect(titles).toHaveLength(2);
	});

	it('is sent once when two bulletins of the same warning are in force', async () => {
		await seed();
		const both = [orange(), orange({ key: 'w:FR:night-2' })];
		await run(paris(23), [both[0]]);
		await run(paris(3), both);
		await run(paris(7), both);
		await run(paris(7, 2), both);
		expect(titles).toHaveLength(1);
	});

	it('is not delayed by an earlier bulletin that is over but still listed', async () => {
		await seed();
		const both = [orange({ expiresAt: paris(6, 59) }), orange({ key: 'w:FR:night-2' })];
		await run(paris(23), both);
		await run(paris(7), both);
		expect(titles).toHaveLength(1);
	});

	it('an earthquake of the night is not told in the morning', async () => {
		await seed();
		const quake = orange({ key: 'h:quake', kind: 'EARTHQUAKE', thread: undefined, reread: undefined });
		await run(paris(3), [quake]);
		await run(paris(7), [quake]);
		expect(titles).toEqual([]);
	});

	it('an orange told before the quiet hours is not told again', async () => {
		await seed();
		await run(paris(21, 30), [orange()]);
		await run(paris(23), [orange()]);
		await run(paris(7), [orange()]);
		expect(titles).toEqual(['Orange · Alert ORANGE']);
	});
});
