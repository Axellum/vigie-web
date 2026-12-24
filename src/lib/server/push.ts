// The devices of an account and what is sent to them. A browser's device gets Web Push: the message is
// encrypted for it (RFC 8291) and carried by the push service of its browser, which cannot read it. A device of
// the Android app gets Firebase Cloud Messaging (fcm.ts). Each is optional: without VIGIE_VAPID_PUBLIC_KEY and
// VIGIE_VAPID_PRIVATE_KEY, no Web Push; without VIGIE_FCM_SERVICE_ACCOUNT, no FCM.
import { randomUUID } from 'node:crypto';
import webpush from 'web-push';

import {
	VIGIE_VAPID_PUBLIC_KEY,
	VIGIE_VAPID_PRIVATE_KEY,
	VIGIE_PUSH_EXTRA_HOSTS,
	ORIGIN,
	VIGIE_VAPID_SUBJECT
} from '$app/env/private';

import type { Level } from '#lib/types.js';
import type { Query, Sql } from './db';
import { fcmEnabled, parseRetryAfter, sendFcmDetailed, type DeliveryResult } from './fcm';
import { recordPushDelivery } from './metrics';

/** What a notification shows; the service worker draws it. */
export interface PushMessage {
	title: string;
	body: string;
	url: string;
	/** Notifications with the same tag replace each other on the device. */
	tag: string;
	/** The alert's level, for the app's notification channel (a test has none). */
	level?: Level;
	/** Remaining lifetime in seconds until the alert expires (capped at 24h). */
	ttlSeconds?: number;
	/** For a place of the app without an account: its point (`lat,lon`, two decimals), so that the app opens its
	 *  warnings when the notification is touched. */
	place?: string;
	/** An alert calculated by Vigie (rainAlerts.ts), for the app: its kind (`rain_soon`) and the time it is about (UTC epoch
	 *  seconds), so that the app opens the place at that time. Absent for an official warning. */
	kind?: string;
	at?: number;
	/** An alert on a spot or a ski area (spotAlerts.ts), for the app: the API's id of the spot or area, and the activity of a
	 *  slot, so that the app opens its tab (Mer, Pistes) on it. */
	target?: string;
	activity?: string;
	/** Recommended departure offset in minutes for a route_alert (`-15..+15`). */
	offsetMin?: number;
}

// The push services of the browsers. A subscription is a URL the server will POST to: only these hosts are
// accepted, so that an account cannot make the server call an address of its choosing.
const PUSH_HOSTS = [
	/^fcm\.googleapis\.com$/,
	/^updates\.push\.services\.mozilla\.com$/,
	/^([a-z0-9-]+\.)*push\.apple\.com$/,
	/^([a-z0-9-]+\.)*notify\.windows\.com$/
];

export function webPushEnabled(): boolean {
	return Boolean(VIGIE_VAPID_PUBLIC_KEY && VIGIE_VAPID_PRIVATE_KEY);
}

/** Whether the server sends notifications at all, to browsers or to the app. */
export function pushEnabled(): boolean {
	return webPushEnabled() || fcmEnabled();
}

/** The public key the browser subscribes with; null when Web Push is off. */
export function vapidPublicKey(): string | null {
	return webPushEnabled() ? (VIGIE_VAPID_PUBLIC_KEY ?? null) : null;
}

function extraHosts(): string[] {
	return (VIGIE_PUSH_EXTRA_HOSTS ?? '')
		.split(',')
		.map((h) => h.trim().toLowerCase())
		.filter(Boolean);
}

/** Whether an address is one of a push service (https), or one of the extra hosts set for tests. */
export function isPushEndpoint(value: unknown): value is string {
	if (typeof value !== 'string' || value.length > 2000) return false;
	let url: URL;
	try {
		url = new URL(value);
	} catch {
		return false;
	}
	if (extraHosts().includes(url.host.toLowerCase())) return true;
	return url.protocol === 'https:' && url.port === '' && PUSH_HOSTS.some((re) => re.test(url.hostname));
}

const KEY = /^[A-Za-z0-9_-]{16,200}$/;

export type Subscription = { endpoint: string; keys: { p256dh: string; auth: string } };

/** A subscription as the browser gives it (`PushSubscription.toJSON()`), or null when it is not one. */
export function parseSubscription(value: unknown): Subscription | null {
	const o = value && typeof value === 'object' ? (value as Record<string, unknown>) : null;
	const keys = o?.keys && typeof o.keys === 'object' ? (o.keys as Record<string, unknown>) : null;
	if (!o || !keys || !isPushEndpoint(o.endpoint)) return null;
	const { p256dh, auth } = keys;
	if (typeof p256dh !== 'string' || typeof auth !== 'string' || !KEY.test(p256dh) || !KEY.test(auth))
		return null;
	return { endpoint: o.endpoint, keys: { p256dh, auth } };
}

/** Five devices at most per account: the oldest goes when a sixth is added. */
const MAX_DEVICES = 5;

/** A device, as the account page's script names it: a browser's push address or the app's FCM token. */
export type Device = { endpoint: string } | { token: string };

/** The condition that selects a device's row. */
function byDevice(sql: Query, device: Device) {
	return 'endpoint' in device ? sql`endpoint = ${device.endpoint}` : sql`fcm_token = ${device.token}`;
}

export async function keepLatest(tx: Query, userId: string): Promise<void> {
	await tx`
		delete from push_subscriptions where user_id = ${userId} and id not in (
			select id from push_subscriptions where user_id = ${userId} order by created_at desc limit ${MAX_DEVICES})`;
}

export async function saveSubscription(sql: Sql, userId: string, sub: Subscription): Promise<void> {
	await sql.begin(async (tx) => {
		// The same device subscribed again (or handed to another account): one row, the latest owner.
		await tx`delete from push_subscriptions where endpoint = ${sub.endpoint}`;
		await tx`
			insert into push_subscriptions (id, user_id, endpoint, p256dh, auth)
			values (${randomUUID()}, ${userId}, ${sub.endpoint}, ${sub.keys.p256dh}, ${sub.keys.auth})`;
		await keepLatest(tx, userId);
	});
}

/** A device of the Android app, by its FCM registration token. */
export async function saveNativeDevice(sql: Sql, userId: string, token: string): Promise<void> {
	await sql.begin(async (tx) => {
		await tx`delete from push_subscriptions where fcm_token = ${token}`;
		await tx`insert into push_subscriptions (id, user_id, fcm_token) values (${randomUUID()}, ${userId}, ${token})`;
		await keepLatest(tx, userId);
	});
}

export async function removeDevice(sql: Sql, userId: string, device: Device): Promise<void> {
	await sql`delete from push_subscriptions where user_id = ${userId} and ${byDevice(sql, device)}`;
}

/** The id of a device in the account's list, or null when the server does not know it. */
export async function deviceId(sql: Sql, userId: string, device: Device): Promise<string | null> {
	const [row] = await sql<{ id: string }[]>`
		select id from push_subscriptions where user_id = ${userId} and ${byDevice(sql, device)}`;
	return row?.id ?? null;
}

export async function listDevices(
	sql: Sql,
	userId: string
): Promise<{ id: string; service: string | null; created_at: Date; last_sent_at: Date | null }[]> {
	const rows = await sql<
		{ id: string; endpoint: string | null; created_at: Date; last_sent_at: Date | null }[]
	>`
		select id, endpoint, created_at, last_sent_at from push_subscriptions
		where user_id = ${userId} order by created_at`;
	// The address itself is a secret of the device; the page only names its service (null: the app).
	return rows.map(({ endpoint, ...r }) => ({ ...r, service: endpoint ? new URL(endpoint).hostname : null }));
}

function vapidSubject(): string {
	// Who sends, for the push service: an https: or mailto: address (a site on plain http gives the project's).
	const origin = ORIGIN?.startsWith('https://') ? ORIGIN : null;
	return VIGIE_VAPID_SUBJECT || origin || 'https://github.com/Axellum/vigie-web';
}

export interface AccountDeliveryResult {
	sentIds: string[];
	goneIds: string[];
	enabledTargetCount: number;
	transient: boolean;
	permanentFailure: boolean;
	retryAfterMs: number | null;
	lastError: string | null;
}

/**
 * Delivers one notification to an account's remaining devices outside any PostgreSQL transaction,
 * skipping `alreadySucceededIds`. Only permanent token errors delete subscriptions. Once `signal` is aborted (the site stops),
 * the devices not reached yet are left for another time, as after a passing failure.
 */
export async function deliverToAccount(
	sql: Sql,
	userId: string,
	message: PushMessage,
	alreadySucceededIds: readonly string[] = [],
	signal?: AbortSignal
): Promise<AccountDeliveryResult> {
	if (!pushEnabled()) {
		return {
			sentIds: [],
			goneIds: [],
			enabledTargetCount: 0,
			transient: false,
			permanentFailure: false,
			retryAfterMs: null,
			lastError: null
		};
	}
	const subject = vapidSubject();
	const rows = await sql<
		{
			id: string;
			endpoint: string | null;
			p256dh: string;
			auth: string;
			fcm_token: string | null;
		}[]
	>`
		select id, endpoint, p256dh, auth, fcm_token from push_subscriptions
		where user_id = ${userId}`;

	const enabled = rows.filter(
		(row) => (row.fcm_token && fcmEnabled()) || (!row.fcm_token && row.endpoint && webPushEnabled())
	);
	const doneSet = new Set(alreadySucceededIds);
	const sentIds: string[] = [];
	const goneIds: string[] = [];
	let transient = false;
	let permanentFailure = false;
	let retryAfterMs: number | null = null;
	let lastError: string | null = null;

	for (const row of enabled) {
		if (doneSet.has(row.id)) continue;
		if (signal?.aborted) {
			transient = true;
			break;
		}
		const res = row.fcm_token
			? await sendFcmDetailed(row.fcm_token, message)
			: await sendWebPushDetailed(row as WebRow, message, subject);

		if (res.disposition === 'sent') {
			sentIds.push(row.id);
			continue;
		}
		if (res.disposition === 'gone') {
			goneIds.push(row.id);
			console.error(`push: a device of an account unsubscribed (${res.status})`);
			continue;
		}
		if (res.disposition === 'transient') {
			transient = true;
			if (res.retryAfterMs !== null) {
				retryAfterMs = retryAfterMs === null ? res.retryAfterMs : Math.max(retryAfterMs, res.retryAfterMs);
			}
		} else {
			permanentFailure = true;
		}
		lastError ??= String(res.status);
		console.error(`push: a device of an account failed (${res.status})`);
	}

	// The pushes have left: a database lost now does not hide them from the caller, which would send them again. A device that
	// is gone and stays in the list says so again at the next push.
	const notNoted = (e: Error) =>
		console.error(`push: the devices of an account were reached, not noted (${e.message})`);
	if (sentIds.length) {
		await sql`
			update push_subscriptions set last_sent_at = now(), failures = 0
			where id = any(${sentIds}::uuid[])`.catch(notNoted);
	}
	if (goneIds.length) {
		await sql`delete from push_subscriptions where id = any(${goneIds}::uuid[])`.catch(notNoted);
	}

	return {
		sentIds,
		goneIds,
		enabledTargetCount: enabled.length,
		transient,
		permanentFailure,
		retryAfterMs,
		lastError
	};
}

/** Every device of an account, or one; null when push is off. A device whose kind is off is left out. */
export async function sendToUser(
	sql: Query,
	userId: string,
	message: PushMessage,
	device?: Device
): Promise<{ sent: number; failed: number } | null> {
	if (!pushEnabled()) return null;
	const subject = vapidSubject();

	const rows = await sql<
		{
			id: string;
			endpoint: string | null;
			p256dh: string;
			auth: string;
			fcm_token: string | null;
		}[]
	>`
		select id, endpoint, p256dh, auth, fcm_token from push_subscriptions
		where user_id = ${userId} ${device ? sql`and ${byDevice(sql, device)}` : sql``}`;
	let sent = 0;
	let failed = 0;
	for (const row of rows) {
		let res: DeliveryResult;
		if (row.fcm_token) {
			if (!fcmEnabled()) continue;
			res = await sendFcmDetailed(row.fcm_token, message);
		} else if (row.endpoint && webPushEnabled()) {
			res = await sendWebPushDetailed(row as WebRow, message, subject);
		} else continue;

		if (res.disposition === 'sent') {
			sent++;
			await sql`update push_subscriptions set last_sent_at = now(), failures = 0 where id = ${row.id}`;
			continue;
		}
		failed++;
		// Only permanent token errors (404 / 410 / UNREGISTERED / bad token) remove the subscription;
		// transient errors (429 / 5xx / timeouts) and payload errors never blame or delete the device.
		if (res.disposition === 'gone') await sql`delete from push_subscriptions where id = ${row.id}`;
		console.error(`push: a device of an account failed (${res.status})`);
	}
	return { sent, failed };
}

type WebRow = { endpoint: string; p256dh: string; auth: string };

/** One Web Push message, classified with Retry-After support. */
export async function sendWebPushDetailed(
	row: WebRow,
	message: PushMessage,
	subject = vapidSubject()
): Promise<DeliveryResult> {
	const finish = (result: DeliveryResult): DeliveryResult => {
		recordPushDelivery('webpush', result.disposition);
		return result;
	};
	// The browser's message keeps its four fields; the level only chooses the app's channel.
	const payload = { title: message.title, body: message.body, url: message.url, tag: message.tag };
	const ttl =
		message.ttlSeconds !== undefined
			? Math.max(1, Math.min(24 * 3600, Math.floor(message.ttlSeconds)))
			: 24 * 3600;
	try {
		// web-push encrypts and signs; the request itself is sent here, without following a redirect.
		const request = webpush.generateRequestDetails(
			{ endpoint: row.endpoint, keys: { p256dh: row.p256dh, auth: row.auth } },
			JSON.stringify(payload),
			{
				vapidDetails: {
					subject,
					publicKey: VIGIE_VAPID_PUBLIC_KEY!,
					privateKey: VIGIE_VAPID_PRIVATE_KEY!
				},
				// An alert that waited a day on a phone that was off is no longer news.
				TTL: ttl,
				urgency: 'high'
			}
		);
		const answer = await fetch(request.endpoint, {
			method: request.method,
			headers: request.headers as Record<string, string>,
			body: request.body ? new Uint8Array(request.body) : undefined,
			redirect: 'manual',
			signal: AbortSignal.timeout(15_000)
		});
		const retryAfterMs = parseRetryAfter(answer.headers.get('retry-after'));
		await answer.body?.cancel();
		if (answer.status >= 200 && answer.status < 300) {
			return finish({ disposition: 'sent', status: answer.status, retryAfterMs: null });
		}
		if (answer.status === 404 || answer.status === 410) {
			return finish({ disposition: 'gone', status: answer.status, retryAfterMs: null });
		}
		if (answer.status === 408 || answer.status === 429 || answer.status >= 500) {
			return finish({ disposition: 'transient', status: answer.status, retryAfterMs });
		}
		return finish({ disposition: 'permanent', status: answer.status, retryAfterMs: null });
	} catch (err) {
		return finish({ disposition: 'transient', status: (err as Error).name, retryAfterMs: null });
	}
}
