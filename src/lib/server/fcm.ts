// Firebase Cloud Messaging (HTTP v1): the notifications of the Android app. The server signs a short JWT with
// the key of a Google service account, trades it for an access token (one hour), and posts one message per
// device. Optional: without VIGIE_FCM_SERVICE_ACCOUNT, nothing is sent through FCM.
//
// Unlike Web Push, the message is not encrypted for the device: Google carries its title and body in clear, as
// it does for the notifications of any Android app. The privacy page says so.
import { createHash, createSign } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { VIGIE_FCM_SERVICE_ACCOUNT, VIGIE_FCM_BASE_URL } from '$app/env/private';
import { recordPushDelivery } from './metrics';
import type { Level } from '#lib/types.js';
import type { PushMessage } from './push';

const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
const GOOGLE_TOKEN_URI = 'https://oauth2.googleapis.com/token';

/** The notification channels the app creates (android/), by importance. */
export const CHANNEL_RED = 'vigie-red';
export const CHANNEL_OTHER = 'vigie-alerts';

/** The colour of the icon and of the name of the app over an official warning, that of its level: readable on a light shade and on
 *  a dark one, where Android lightens it. Without one, the phone showed a red warning in grey. */
export const WARNING_INKS: Partial<Record<Level, string>> = {
	RED: '#e53935',
	ORANGE: '#f57c00',
	YELLOW: '#f9b000'
};

/** The colour of a message: that of a warning's level. An alert calculated by Vigie (`kind`) keeps the accent of the app: YELLOW
 *  is its channel only, and a trip is ORANGE for a rain or gusts too; RED is only ever a trip under a red warning. */
function inkOf({ level, kind }: PushMessage): string | undefined {
	return level && (!kind || level === 'RED') ? WARNING_INKS[level] : undefined;
}

interface ServiceAccount {
	projectId: string;
	clientEmail: string;
	privateKey: string;
	tokenUri: string;
}

let account: { path: string; value: ServiceAccount } | null = null;

/** The service account of the file VIGIE_FCM_SERVICE_ACCOUNT, read once; null when FCM is off. */
function serviceAccount(): ServiceAccount | null {
	const path = VIGIE_FCM_SERVICE_ACCOUNT;
	if (!path) return null;
	if (account?.path === path) return account.value;
	const raw = JSON.parse(readFileSync(path, 'utf8')) as Record<string, unknown>;
	const { project_id, client_email, private_key, token_uri } = raw;
	if (typeof project_id !== 'string' || typeof client_email !== 'string' || typeof private_key !== 'string')
		throw new Error('VIGIE_FCM_SERVICE_ACCOUNT is not the JSON key of a service account');
	const value = {
		projectId: project_id,
		clientEmail: client_email,
		privateKey: private_key,
		tokenUri: typeof token_uri === 'string' ? token_uri : GOOGLE_TOKEN_URI
	};
	account = { path, value };
	return value;
}

export function fcmEnabled(): boolean {
	return Boolean(VIGIE_FCM_SERVICE_ACCOUNT);
}

/** A registration token as the app gives it. */
export function isFcmToken(value: unknown): value is string {
	return typeof value === 'string' && /^[A-Za-z0-9_:-]{32,4096}$/.test(value);
}

const base64url = (data: string | Buffer) => Buffer.from(data).toString('base64url');

/** The signed JWT a service account trades for an access token (RFC 7523). */
export function assertion(sa: ServiceAccount, now = Date.now()): string {
	const iat = Math.floor(now / 1000);
	const header = base64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
	const claims = base64url(
		JSON.stringify({ iss: sa.clientEmail, scope: SCOPE, aud: sa.tokenUri, iat, exp: iat + 3600 })
	);
	const signature = createSign('RSA-SHA256').update(`${header}.${claims}`).sign(sa.privateKey);
	return `${header}.${claims}.${base64url(signature)}`;
}

let cached: { token: string; until: number } | null = null;
let inFlight: Promise<string> | null = null;

async function fetchToken(sa: ServiceAccount): Promise<string> {
	const answer = await fetch(sa.tokenUri, {
		method: 'POST',
		headers: { 'content-type': 'application/x-www-form-urlencoded' },
		body: new URLSearchParams({
			grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
			assertion: assertion(sa)
		}),
		redirect: 'manual',
		signal: AbortSignal.timeout(15_000)
	});
	if (!answer.ok) {
		await answer.body?.cancel();
		throw new Error(`token ${answer.status}`);
	}

	const { access_token, expires_in } = (await answer.json()) as {
		access_token?: string;
		expires_in?: number;
	};

	if (!access_token) throw new Error('token without access_token');
	// Renewed one minute before it ends.
	cached = { token: access_token, until: Date.now() + Math.max(60, (expires_in ?? 3600) - 60) * 1000 };
	return access_token;
}

/** The access token, cached until a minute before it ends; one request at a time. */
async function accessToken(sa: ServiceAccount): Promise<string> {
	if (cached && cached.until > Date.now()) return cached.token;
	inFlight ??= fetchToken(sa).finally(() => (inFlight = null));
	return inFlight;
}

export type DeliveryDisposition = 'sent' | 'gone' | 'transient' | 'permanent';

export interface DeliveryResult {
	disposition: DeliveryDisposition;
	status: number | string;
	retryAfterMs: number | null;
}

const MAX_RETRY_AFTER_MS = 3_600_000;

/** Parses an HTTP Retry-After header (integer seconds or HTTP-date), bounded to one hour. */
export function parseRetryAfter(header: string | null, nowMs = Date.now()): number | null {
	if (!header) return null;
	const trimmed = header.trim();
	if (!trimmed) return null;
	if (/^\d+$/.test(trimmed)) return Math.min(MAX_RETRY_AFTER_MS, Math.max(0, Number(trimmed) * 1000));
	// Reject signed or decimal numeric strings (e.g. "-5") before Date.parse, which V8 parses as negative years.
	if (/^[+-]?\d+(?:\.\d+)?$/.test(trimmed)) return null;
	const ts = Date.parse(trimmed);
	if (!Number.isFinite(ts)) return null;
	return Math.min(MAX_RETRY_AFTER_MS, Math.max(0, ts - nowMs));
}

/** Deterministic FCM collapse key (at most 64 chars), collision-resistant when tags share a long prefix. */
export function collapseKey(tag: string): string {
	if (tag.length <= 64) return tag;
	return `${tag.slice(0, 51)}:${createHash('sha256').update(tag).digest('hex').slice(0, 12)}`;
}

/** The FCM message for one device: shown by Android itself when the app is closed, its page in `data`. */
export function fcmMessage(token: string, message: PushMessage): Record<string, unknown> {
	const ttl =
		message.ttlSeconds !== undefined
			? `${Math.max(1, Math.min(86_400, Math.floor(message.ttlSeconds)))}s`
			: '86400s';
	const color = inkOf(message);
	return {
		message: {
			token,
			notification: { title: message.title, body: message.body },
			data: {
				url: message.url,
				tag: message.tag,
				...(message.place ? { place: message.place } : {}),
				...(message.kind ? { kind: message.kind } : {}),
				...(message.target ? { target: message.target } : {}),
				...(message.activity ? { activity: message.activity } : {}),
				// FCM's data are strings only.
				...(message.at !== undefined ? { at: String(message.at) } : {}),
				...(message.offsetMin !== undefined ? { offset_min: String(message.offsetMin) } : {})
			},
			android: {
				// An alert that waited a day on a phone that was off is no longer news (as for Web Push).
				ttl,
				priority: 'HIGH',
				collapse_key: collapseKey(message.tag),
				notification: {
					tag: message.tag,
					channel_id: message.level === 'RED' ? CHANNEL_RED : CHANNEL_OTHER,
					...(color ? { color } : {})
				}
			}
		}
	};
}

/**
 * Sends one FCM message and classifies the outcome:
 * - 'sent': accepted by FCM.
 * - 'gone': the registration token is invalid or unregistered (device may be removed).
 * - 'transient': 429, 5xx, 408, network/timeout error, or server auth/config fault (retry; keep device).
 * - 'permanent': invalid message payload (do not retry; keep device).
 */
export async function sendFcmDetailed(token: string, message: PushMessage): Promise<DeliveryResult> {
	const finish = (result: DeliveryResult): DeliveryResult => {
		recordPushDelivery('fcm', result.disposition);
		return result;
	};
	const sa = serviceAccount();
	if (!sa) return finish({ disposition: 'transient', status: 'server', retryAfterMs: null });
	let bearer: string;
	try {
		bearer = await accessToken(sa);
	} catch (err) {
		console.error(`fcm: no access token (${(err as Error).message})`);
		return finish({ disposition: 'transient', status: 'server', retryAfterMs: null });
	}
	const base = VIGIE_FCM_BASE_URL || 'https://fcm.googleapis.com';
	try {
		const answer = await fetch(`${base}/v1/projects/${encodeURIComponent(sa.projectId)}/messages:send`, {
			method: 'POST',
			headers: { 'content-type': 'application/json', authorization: `Bearer ${bearer}` },
			body: JSON.stringify(fcmMessage(token, message)),
			redirect: 'manual',
			signal: AbortSignal.timeout(15_000)
		});
		if (answer.ok) {
			await answer.body?.cancel();
			return finish({ disposition: 'sent', status: 200, retryAfterMs: null });
		}

		const retryAfterMs = parseRetryAfter(answer.headers.get('retry-after'));
		const detail = (await answer.json().catch(() => null)) as {
			error?: {
				status?: string;
				message?: string;
				details?: { errorCode?: string; fieldViolations?: { field?: string; description?: string }[] }[];
			};
		} | null;

		const codes = [detail?.error?.status, ...(detail?.error?.details ?? []).map((d) => d.errorCode)];
		const fields = (detail?.error?.details ?? [])
			.flatMap((d) => d.fieldViolations ?? [])
			.map((v) => v.field ?? '');
		const errMsg = detail?.error?.message ?? '';

		// A refused access token is this server's fault: the next send asks for another one.
		if (answer.status === 401) {
			cached = null;
			return finish({ disposition: 'transient', status: 'server', retryAfterMs });
		}
		if (
			answer.status === 404 ||
			answer.status === 410 ||
			codes.includes('UNREGISTERED') ||
			codes.includes('SENDER_ID_MISMATCH')
		) {
			return finish({ disposition: 'gone', status: answer.status, retryAfterMs: null });
		}
		if (answer.status === 400 || codes.includes('INVALID_ARGUMENT')) {
			const isBadToken =
				fields.some((f) => f === 'message.token' || f === 'token') || /registration token/i.test(errMsg);
			if (isBadToken) return finish({ disposition: 'gone', status: answer.status, retryAfterMs: null });
			return finish({ disposition: 'permanent', status: answer.status, retryAfterMs: null });
		}
		if (codes.includes('THIRD_PARTY_AUTH_ERROR')) {
			return finish({ disposition: 'transient', status: 'server', retryAfterMs });
		}
		if (
			answer.status === 429 ||
			answer.status === 408 ||
			answer.status >= 500 ||
			codes.some((c) => c === 'QUOTA_EXCEEDED' || c === 'UNAVAILABLE' || c === 'INTERNAL')
		) {
			return finish({ disposition: 'transient', status: answer.status, retryAfterMs });
		}
		return finish({ disposition: 'permanent', status: answer.status, retryAfterMs: null });
	} catch (err) {
		return finish({ disposition: 'transient', status: (err as Error).name, retryAfterMs: null });
	}
}

/**
 * Sends one message. The answer: 'sent'; 'gone' when FCM says the device no longer exists (it is then
 * forgotten); 'server' when the fault is this server's (no access token): the device is not blamed; else the
 * HTTP status or the error's name.
 */
export async function sendFcm(
	token: string,
	message: PushMessage
): Promise<'sent' | 'gone' | 'server' | number | string> {
	const result = await sendFcmDetailed(token, message);
	if (result.disposition === 'sent') return 'sent';
	if (result.disposition === 'gone') return 'gone';
	if (result.status === 'server') return 'server';
	return result.status;
}

/** For the tests: forgets the service account and the access token. */
export function resetFcm(): void {
	account = null;
	cached = null;
	inFlight = null;
}
