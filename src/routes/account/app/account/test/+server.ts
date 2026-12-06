import { error, json } from '@sveltejs/kit';
import { t } from '#lib/i18n.js';
import { APP_NO_STORE, appTestTries, requireAppSession } from '#lib/server/appAuth.js';
import { fcmEnabled, isFcmToken } from '#lib/server/fcm.js';
import { sendToUser } from '#lib/server/push.js';
import type { RequestHandler } from './$types';

// A test notification to a signed-in Android phone (`Authorization: Bearer <session token>`).
export const POST: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	if (!fcmEnabled()) error(404, 'The app’s notifications are not open on this server');
	if (!appTestTries.take(user.id)) error(429, 'Too many tests for this account');
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const fcmToken = body?.token;
	const target = typeof fcmToken === 'string' && isFcmToken(fcmToken) ? { token: fcmToken } : undefined;
	const result = await sendToUser(
		sql,
		user.id,
		{
			title: t(user.lang, 'notify.testTitle'),
			body: t(user.lang, 'notify.testBody'),
			url: '/account',
			tag: 'test'
		},
		target
	);
	return json({ sent: result?.sent ?? 0, failed: result?.failed ?? 0 }, { headers: APP_NO_STORE });
};
