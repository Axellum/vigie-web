// Web Push + FCM account delivery (push.ts) against a real schema (PGlite): transient errors
// (429, 5xx, timeouts, network errors) and FCM payload 400 errors never increment failures or delete
// subscriptions; only permanent token/endpoint errors (404, 410, UNREGISTERED, bad token) delete them.
import { createECDH, generateKeyPairSync, randomBytes } from 'node:crypto';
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

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const name of [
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

const { deliverToAccount, saveNativeDevice, saveSubscription, sendToUser, sendWebPushDetailed } =
	await import('./push');
const { resetFcm } = await import('./fcm');

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;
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

function makeSub(label: string) {
	const ecdh = createECDH('prime256v1');
	ecdh.generateKeys();
	return {
		endpoint: `https://updates.push.services.mozilla.com/wpush/v2/${label}-${randomBytes(4).toString('hex')}`,
		keys: { p256dh: ecdh.getPublicKey('base64url'), auth: randomBytes(16).toString('base64url') }
	};
}

let fcmSeq = 0;
const makeToken = (prefix = 'fcm') => `${prefix}${++fcmSeq}:APA91b${'x'.repeat(140)}`;

beforeAll(async () => {
	saDir = mkdtempSync(join(tmpdir(), 'vigie-push-db-'));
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

afterEach(() => {
	vi.unstubAllGlobals();
	vi.restoreAllMocks();
	resetFcm();
});

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
	if (saDir) rmSync(saDir, { recursive: true, force: true });
});

async function createUser(name: string): Promise<string> {
	const [{ id }] = await sql<{ id: string }[]>`
		insert into users (id, name) values (gen_random_uuid(), ${name}) returning id`;
	return id;
}

describe('sendWebPushDetailed', () => {
	it('passes ttlSeconds as TTL header and classifies 429/5xx vs 404/410 vs 400', async () => {
		const sub = makeSub('wp');
		const row = { endpoint: sub.endpoint, p256dh: sub.keys.p256dh, auth: sub.keys.auth };
		const ttlSeen: string[] = [];
		const responses = [
			new Response(null, { status: 201 }),
			new Response(null, { status: 429, headers: { 'retry-after': '25' } }),
			new Response(null, { status: 503, headers: { 'retry-after': '10' } }),
			new Response(null, { status: 410 }),
			new Response(null, { status: 400 })
		];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (_url: string | URL, init: RequestInit = {}) => {
				const h = init.headers as Record<string, string>;
				ttlSeen.push(h.TTL ?? h.ttl);
				return responses.shift()!;
			})
		);

		const msg = { title: 'Red', body: 'Zone: FR', url: '/w/1', tag: 'w:FR:1', ttlSeconds: 420 };
		expect(await sendWebPushDetailed(row, msg)).toEqual({
			disposition: 'sent',
			status: 201,
			retryAfterMs: null
		});
		expect(ttlSeen[0]).toBe(420);
		expect(await sendWebPushDetailed(row, msg)).toEqual({
			disposition: 'transient',
			status: 429,
			retryAfterMs: 25_000
		});
		expect(await sendWebPushDetailed(row, msg)).toEqual({
			disposition: 'transient',
			status: 503,
			retryAfterMs: 10_000
		});
		expect(await sendWebPushDetailed(row, msg)).toEqual({
			disposition: 'gone',
			status: 410,
			retryAfterMs: null
		});
		expect(await sendWebPushDetailed(row, msg)).toEqual({
			disposition: 'permanent',
			status: 400,
			retryAfterMs: null
		});
	});
});

describe('sendToUser & deliverToAccount', () => {
	it('preserves subscriptions with failures=0 across 6+ transient and FCM payload errors, and deletes only gone targets', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const uid = await createUser('Alice');
		const webOk = makeSub('ok');
		const webGone = makeSub('gone');
		const fcmTransient = makeToken('trans');
		const fcmPayload = makeToken('payload');
		const fcmGone = makeToken('gone');

		await saveSubscription(sql, uid, webOk);
		await saveSubscription(sql, uid, webGone);
		await saveNativeDevice(sql, uid, fcmTransient);
		await saveNativeDevice(sql, uid, fcmPayload);
		await saveNativeDevice(sql, uid, fcmGone);

		let step = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				const s = String(url);
				if (s === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				if (s.includes('fcm.example.org')) {
					const tok = JSON.parse(String(init.body)).message.token as string;
					if (tok.startsWith('gone')) {
						return Response.json(
							{ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } },
							{ status: 404 }
						);
					}
					if (tok.startsWith('payload')) {
						return Response.json(
							{ error: { status: 'INVALID_ARGUMENT', message: 'Invalid TTL' } },
							{ status: 400 }
						);
					}
					if (step % 3 === 0) return new Response(null, { status: 429, headers: { 'retry-after': '15' } });
					if (step % 3 === 1) return new Response(null, { status: 503 });
					throw Object.assign(new Error('timed out'), { name: 'TimeoutError' });
				}
				if (s.includes('gone-')) return new Response(null, { status: 410 });
				return new Response(null, { status: 503 });
			})
		);

		const msg = { title: 'Orange', body: 'Zone: FR', url: '/w/1', tag: 'w:FR:1', level: 'ORANGE' as const };
		for (step = 0; step < 6; step++) {
			await sendToUser(sql, uid, msg);
		}

		const left = await sql<{ endpoint: string | null; fcm_token: string | null; failures: number }[]>`
			select endpoint, fcm_token, failures from push_subscriptions where user_id = ${uid}`;
		expect(left).toHaveLength(3);
		expect(left.every((r) => r.failures === 0)).toBe(true);
		expect(left.some((r) => r.endpoint === webOk.endpoint)).toBe(true);
		expect(left.some((r) => r.fcm_token === fcmTransient)).toBe(true);
		expect(left.some((r) => r.fcm_token === fcmPayload)).toBe(true);
	});

	it('skips alreadySucceededIds in deliverToAccount so partial multi-device retries never duplicate', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		const uid = await createUser('Bob');
		const sub = makeSub('browser');
		const fcmTok = makeToken('phone');
		await saveSubscription(sql, uid, sub);
		await saveNativeDevice(sql, uid, fcmTok);

		const sentTargets: string[] = [];
		let failFcm = true;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				const s = String(url);
				if (s === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				if (s.includes('fcm.example.org')) {
					sentTargets.push('fcm');
					if (failFcm) return new Response(null, { status: 503, headers: { 'retry-after': '30' } });
					return Response.json({ name: 'projects/vigie-test/messages/1' });
				}
				sentTargets.push('web');
				return new Response(null, { status: 201 });
			})
		);

		const msg = { title: 'Red', body: 'Zone: FR', url: '/w/1', tag: 'w:FR:1', level: 'RED' as const };
		const first = await deliverToAccount(sql, uid, msg, []);
		expect(first.sentIds).toHaveLength(1);
		expect(first.transient).toBe(true);
		expect(first.retryAfterMs).toBe(30_000);
		expect(sentTargets).toEqual(['web', 'fcm']);

		failFcm = false;
		const second = await deliverToAccount(sql, uid, msg, first.sentIds);
		expect(second.sentIds).toHaveLength(1);
		expect(second.transient).toBe(false);
		expect(sentTargets).toEqual(['web', 'fcm', 'fcm']);
	});
});
