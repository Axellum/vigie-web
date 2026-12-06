import { error, json } from '@sveltejs/kit';
import { closeAppSession } from '#lib/server/accounts.js';
import { APP_NO_STORE, appAccountSnapshot, requireAppSession } from '#lib/server/appAuth.js';
import { fcmEnabled, isFcmToken } from '#lib/server/fcm.js';
import { removeDevice, saveNativeDevice } from '#lib/server/push.js';
import type { RequestHandler } from './$types';

// A signed-in Android phone (`Authorization: Bearer <session token>`):
// GET the account's name, email, quiet hours, zones and subscription;
// PUT `{ token }` to register or refresh its Firebase Cloud Messaging token;
// DELETE signs out this phone session (and removes its optional FCM `{ token }` when passed).
export const GET: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	return json(await appAccountSnapshot(sql, user.id), { headers: APP_NO_STORE });
};

export const PUT: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	if (!fcmEnabled()) return json({ ok: false }, { headers: APP_NO_STORE });
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const fcmToken = body?.token;
	if (!isFcmToken(fcmToken)) error(400, 'Bad request (token)');
	await saveNativeDevice(sql, user.id, fcmToken);
	return json({ ok: true }, { headers: APP_NO_STORE });
};

export const DELETE: RequestHandler = async ({ request }) => {
	const { sql, user, token } = await requireAppSession(request);
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const fcmToken = body?.token;
	if (typeof fcmToken === 'string' && isFcmToken(fcmToken)) {
		await removeDevice(sql, user.id, { token: fcmToken });
	}
	await closeAppSession(sql, token);
	return json({ ok: true }, { headers: APP_NO_STORE });
};
