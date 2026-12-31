import { createVerify, generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { PushMessage } from './push';

const env: Record<string, string | undefined> = {};
// Getters, so that each test sees the settings it has just set.
vi.mock('$app/env/private', () => ({
	get VIGIE_FCM_SERVICE_ACCOUNT() {
		return env.VIGIE_FCM_SERVICE_ACCOUNT;
	},
	get VIGIE_FCM_BASE_URL() {
		return env.VIGIE_FCM_BASE_URL;
	}
}));

const {
	assertion,
	collapseKey,
	fcmMessage,
	isFcmToken,
	parseRetryAfter,
	resetFcm,
	sendFcm,
	sendFcmDetailed,
	CHANNEL_OTHER,
	CHANNEL_RED
} = await import('./fcm');

const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const SA = {
	projectId: 'vigie-test',
	clientEmail: 'push@vigie-test.iam.gserviceaccount.com',
	privateKey: privateKey.export({ type: 'pkcs8', format: 'pem' }).toString(),
	tokenUri: 'https://oauth2.example.org/token'
};
const TOKEN = `dGVzdA:APA91b${'x'.repeat(140)}`;
const MESSAGE = { title: 'Rouge · Vent violent', body: 'Zone : Maison', url: '/warning/fr/1', tag: 'w:FR:1' };

function useAccount(): void {
	const dir = mkdtempSync(join(tmpdir(), 'vigie-fcm-'));
	const path = join(dir, 'sa.json');
	writeFileSync(
		path,
		JSON.stringify({
			type: 'service_account',
			project_id: SA.projectId,
			client_email: SA.clientEmail,
			private_key: SA.privateKey,
			token_uri: SA.tokenUri
		})
	);
	env.VIGIE_FCM_SERVICE_ACCOUNT = path;
	env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
}

/** A fake fetch: the token endpoint, then FCM's answer for each send. */
function fakeFetch(...sends: Response[]) {
	const calls: { url: string; init: RequestInit }[] = [];
	const fn = vi.fn(async (url: string | URL, init: RequestInit = {}) => {
		calls.push({ url: String(url), init });
		if (String(url) === SA.tokenUri) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
		return sends.shift() ?? new Response(null, { status: 500 });
	});
	vi.stubGlobal('fetch', fn);
	return calls;
}

afterEach(() => {
	vi.unstubAllGlobals();
	delete env.VIGIE_FCM_SERVICE_ACCOUNT;
	delete env.VIGIE_FCM_BASE_URL;
	resetFcm();
});

describe('isFcmToken', () => {
	it('accepts a registration token and refuses anything else', () => {
		expect(isFcmToken(TOKEN)).toBe(true);
		expect(isFcmToken('short')).toBe(false);
		expect(isFcmToken(`${TOKEN} `)).toBe(false);
		expect(isFcmToken(`https://fcm.googleapis.com/${TOKEN}`)).toBe(false);
		expect(isFcmToken('x'.repeat(4097))).toBe(false);
		expect(isFcmToken(42)).toBe(false);
	});
});

describe('assertion', () => {
	it('is a JWT signed with the service account’s key, for the messaging scope, one hour long', () => {
		const jwt = assertion(SA, Date.UTC(2026, 9, 26, 12));
		const [header, claims, signature] = jwt.split('.');
		expect(JSON.parse(Buffer.from(header, 'base64url').toString())).toEqual({ alg: 'RS256', typ: 'JWT' });
		expect(JSON.parse(Buffer.from(claims, 'base64url').toString())).toEqual({
			iss: SA.clientEmail,
			scope: 'https://www.googleapis.com/auth/firebase.messaging',
			aud: SA.tokenUri,
			iat: 1793016000,
			exp: 1793019600
		});
		const ok = createVerify('RSA-SHA256')
			.update(`${header}.${claims}`)
			.verify(publicKey, Buffer.from(signature, 'base64url'));
		expect(ok).toBe(true);
	});
});

describe('fcmMessage', () => {
	it('lets Android show the notification, with its page in data, urgent, for a day', () => {
		expect(fcmMessage(TOKEN, { ...MESSAGE, level: 'RED' })).toEqual({
			message: {
				token: TOKEN,
				notification: { title: MESSAGE.title, body: MESSAGE.body },
				data: { url: MESSAGE.url, tag: MESSAGE.tag },
				android: {
					ttl: '86400s',
					priority: 'HIGH',
					collapse_key: MESSAGE.tag,
					notification: { tag: MESSAGE.tag, channel_id: CHANNEL_RED, color: '#e53935' }
				}
			}
		});
	});

	it('puts every other level, and the test, on the other channel', () => {
		const channel = (m: Record<string, unknown>) =>
			(m as { message: { android: { notification: { channel_id: string } } } }).message.android.notification
				.channel_id;
		expect(channel(fcmMessage(TOKEN, { ...MESSAGE, level: 'ORANGE' }))).toBe(CHANNEL_OTHER);
		expect(channel(fcmMessage(TOKEN, MESSAGE))).toBe(CHANNEL_OTHER);
	});

	it('gives a warning the colour of its level, and leaves the others to the app', () => {
		const color = (extra: Partial<PushMessage>) =>
			(
				fcmMessage(TOKEN, { ...MESSAGE, ...extra }) as {
					message: { android: { notification: { color?: string } } };
				}
			).message.android.notification.color;
		const levels = ['RED', 'ORANGE', 'YELLOW'] as const;
		// FCM refuses a message whose colour is not written #rrggbb.
		for (const level of levels) expect(color({ level })).toMatch(/^#[0-9a-f]{6}$/);
		expect(new Set(levels.map((level) => color({ level }))).size).toBe(3);
		// YELLOW is only the channel of the alerts Vigie calculates, and a trip is ORANGE for a heavy rain too, without a warning;
		// it is RED under a red warning only.
		expect(color({ level: 'YELLOW', kind: 'rain_soon' })).toBeUndefined();
		expect(color({ level: 'ORANGE', kind: 'route_alert' })).toBeUndefined();
		expect(color({ level: 'RED', kind: 'route_alert' })).toBe('#e53935');
		// The end of a warning, the test.
		expect(color({ level: 'GREEN' })).toBeUndefined();
		expect(color({})).toBeUndefined();
	});

	it('names the place of the app the alert fell in, when there is one', () => {
		const data = (m: Record<string, unknown>) =>
			(m as { message: { data: Record<string, string> } }).message.data;
		expect(data(fcmMessage(TOKEN, { ...MESSAGE, place: '42.31,9.15' }))).toEqual({
			url: MESSAGE.url,
			tag: MESSAGE.tag,
			place: '42.31,9.15'
		});
		expect(data(fcmMessage(TOKEN, MESSAGE))).not.toHaveProperty('place');
	});
});

describe('sendFcm', () => {
	it('trades the JWT for an access token once, then posts to the project’s endpoint', async () => {
		useAccount();
		const calls = fakeFetch(Response.json({ name: 'projects/vigie-test/messages/1' }), Response.json({}));
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('sent');
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('sent');
		expect(calls.map((c) => c.url)).toEqual([
			SA.tokenUri,
			'https://fcm.example.org/v1/projects/vigie-test/messages:send',
			'https://fcm.example.org/v1/projects/vigie-test/messages:send'
		]);
		const form = new URLSearchParams(String(calls[0].init.body));
		expect(form.get('grant_type')).toBe('urn:ietf:params:oauth:grant-type:jwt-bearer');
		expect(form.get('assertion')?.split('.')).toHaveLength(3);
		expect((calls[1].init.headers as Record<string, string>).authorization).toBe('Bearer ya29.test');
		expect(JSON.parse(String(calls[1].init.body)).message.token).toBe(TOKEN);
		expect(calls.every((c) => c.init.redirect === 'manual')).toBe(true);
	});

	it('says "gone" when FCM no longer knows the device', async () => {
		useAccount();
		fakeFetch(
			Response.json(
				{ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } },
				{ status: 404 }
			)
		);
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('gone');
	});

	it('blames the server, not the device, when it has no access token', async () => {
		useAccount();
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => new Response(null, { status: 400 }))
		);
		vi.spyOn(console, 'error').mockImplementation(() => {});
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('server');
	});

	it('asks for a new access token after a 401', async () => {
		useAccount();
		const calls = fakeFetch(new Response(null, { status: 401 }), Response.json({}));
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('server');
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('sent');
		expect(calls.filter((c) => c.url === SA.tokenUri)).toHaveLength(2);
	});

	it('gives any other status as it is', async () => {
		useAccount();
		fakeFetch(Response.json({ error: { status: 'INVALID_ARGUMENT' } }, { status: 400 }));
		expect(await sendFcm(TOKEN, MESSAGE)).toBe(400);
	});

	it('sends nothing without a service account', async () => {
		const calls = fakeFetch();
		expect(await sendFcm(TOKEN, MESSAGE)).toBe('server');
		expect(calls).toHaveLength(0);
	});
});

describe('collapseKey and parseRetryAfter', () => {
	it('keeps short tags unchanged and hashes long tags deterministically within 64 chars without collisions', () => {
		expect(collapseKey('w:FR:1')).toBe('w:FR:1');
		const prefix = `w:FR:2.49.0.0.250.0.FR.${'0'.repeat(50)}`;
		const a = collapseKey(`${prefix}~FR089`);
		const b = collapseKey(`${prefix}~FR090`);
		expect(a.length).toBeLessThanOrEqual(64);
		expect(b.length).toBeLessThanOrEqual(64);
		expect(a).not.toBe(b);
		expect(collapseKey(`${prefix}~FR089`)).toBe(a);
	});

	it('parses Retry-After integer seconds and HTTP dates, bounded to 1 hour', () => {
		const now = Date.UTC(2026, 11, 4, 12, 0, 0);
		expect(parseRetryAfter(null, now)).toBeNull();
		expect(parseRetryAfter('', now)).toBeNull();
		expect(parseRetryAfter('invalid', now)).toBeNull();
		expect(parseRetryAfter('-5', now)).toBeNull();
		expect(parseRetryAfter('-120', now)).toBeNull();
		expect(parseRetryAfter('1.5', now)).toBeNull();
		expect(parseRetryAfter('+5', now)).toBeNull();
		expect(parseRetryAfter('0', now)).toBe(0);
		expect(parseRetryAfter('45', now)).toBe(45_000);
		expect(parseRetryAfter('99999', now)).toBe(3_600_000);
		expect(parseRetryAfter(new Date(now + 90_000).toUTCString(), now)).toBe(90_000);
		expect(parseRetryAfter(new Date(now - 10_000).toUTCString(), now)).toBe(0);
	});

	it('respects ttlSeconds and collapseKey in fcmMessage', () => {
		const longTag = `w:FR:${'x'.repeat(80)}`;
		const built = fcmMessage(TOKEN, { ...MESSAGE, tag: longTag, ttlSeconds: 300 }) as {
			message: {
				data: { tag: string };
				android: { ttl: string; collapse_key: string; notification: { tag: string } };
			};
		};
		expect(built.message.android.ttl).toBe('300s');
		expect(built.message.android.collapse_key).toBe(collapseKey(longTag));
		expect(built.message.android.collapse_key.length).toBeLessThanOrEqual(64);
		expect(built.message.data.tag).toBe(longTag);
		expect(built.message.android.notification.tag).toBe(longTag);
	});
});

describe('sendFcmDetailed', () => {
	it('classifies permanent token errors as gone', async () => {
		useAccount();
		fakeFetch(
			Response.json(
				{ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } },
				{ status: 404 }
			),
			new Response(null, { status: 410 }),
			Response.json(
				{ error: { status: 'PERMISSION_DENIED', details: [{ errorCode: 'SENDER_ID_MISMATCH' }] } },
				{ status: 403 }
			),
			Response.json(
				{
					error: {
						status: 'INVALID_ARGUMENT',
						message: 'The registration token is not a valid FCM registration token',
						details: [{ fieldViolations: [{ field: 'message.token', description: 'Invalid' }] }]
					}
				},
				{ status: 400 }
			)
		);
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'gone',
			status: 404,
			retryAfterMs: null
		});
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'gone',
			status: 410,
			retryAfterMs: null
		});
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'gone',
			status: 403,
			retryAfterMs: null
		});
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'gone',
			status: 400,
			retryAfterMs: null
		});
	});

	it('classifies payload 400 INVALID_ARGUMENT as permanent without blaming the token', async () => {
		useAccount();
		fakeFetch(
			Response.json({ error: { status: 'INVALID_ARGUMENT', message: 'Invalid TTL' } }, { status: 400 })
		);
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'permanent',
			status: 400,
			retryAfterMs: null
		});
	});

	it('classifies 429, 5xx, timeouts, network errors, 401, and THIRD_PARTY_AUTH_ERROR as transient with Retry-After', async () => {
		useAccount();
		fakeFetch(
			new Response(null, { status: 429, headers: { 'retry-after': '45' } }),
			new Response(null, { status: 503, headers: { 'retry-after': '12' } }),
			new Response(null, { status: 500 }),
			new Response(null, { status: 401 }),
			Response.json(
				{ error: { status: 'UNAUTHENTICATED', details: [{ errorCode: 'THIRD_PARTY_AUTH_ERROR' }] } },
				{ status: 401 }
			)
		);
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'transient',
			status: 429,
			retryAfterMs: 45_000
		});
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'transient',
			status: 503,
			retryAfterMs: 12_000
		});
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'transient',
			status: 500,
			retryAfterMs: null
		});
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'transient',
			status: 'server',
			retryAfterMs: null
		});

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				if (String(url) === SA.tokenUri)
					return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				throw new TypeError('fetch failed');
			})
		);
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'transient',
			status: 'TypeError',
			retryAfterMs: null
		});

		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				if (String(url) === SA.tokenUri)
					return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
				throw Object.assign(new Error('timed out'), { name: 'TimeoutError' });
			})
		);
		expect(await sendFcmDetailed(TOKEN, MESSAGE)).toEqual({
			disposition: 'transient',
			status: 'TimeoutError',
			retryAfterMs: null
		});
	});
});
