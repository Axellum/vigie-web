import { json } from '@sveltejs/kit';
import { APP_NO_STORE, appAccountSnapshot, requireAppSession } from '#lib/server/appAuth.js';
import { redeemCode, redeemTries, SubscriptionError } from '#lib/server/subscriptions.js';
import type { RequestHandler } from './$types';

// Redeems a gift subscription code for a signed-in Android user and returns the updated account snapshot.
export const POST: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	if (!redeemTries.take(user.id)) {
		return json({ error: 'rate' }, { status: 429, headers: APP_NO_STORE });
	}
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	try {
		await redeemCode(sql, user.id, body?.code);
		return json({ account: await appAccountSnapshot(sql, user.id) }, { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof SubscriptionError) {
			return json({ error: e.code }, { status: 400, headers: APP_NO_STORE });
		}
		throw e;
	}
};
