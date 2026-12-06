import { error, json } from '@sveltejs/kit';
import { androidOrigins } from '#lib/server/androidAuthEnv.js';
import { APP_NO_STORE, appAccountSnapshot, requireAppSession } from '#lib/server/appAuth.js';
import { PasskeyError, register } from '#lib/server/passkeys.js';
import type { RequestHandler } from './$types';

// Registers a new passkey created on Android Credential Manager for the signed-in account.
export const POST: RequestHandler = async ({ request, url }) => {
	const origins = androidOrigins();
	if (origins.length === 0) error(404, 'Android passkeys are not configured on this server');
	const { sql, user } = await requireAppSession(request);
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body) return json({ error: 'refused' }, { status: 400, headers: APP_NO_STORE });
	try {
		await register(sql, url, body.id, body.response as never, user, origins);
		return json({ ok: true, account: await appAccountSnapshot(sql, user.id) }, { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof PasskeyError) return json({ error: e.code }, { status: 400, headers: APP_NO_STORE });
		throw e;
	}
};
