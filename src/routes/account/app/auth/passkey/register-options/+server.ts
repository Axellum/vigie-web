import { error, json } from '@sveltejs/kit';
import { androidOrigins } from '#lib/server/androidAuthEnv.js';
import { APP_NO_STORE, requireAppSession } from '#lib/server/appAuth.js';
import { PasskeyError, registrationOptions } from '#lib/server/passkeys.js';
import type { RequestHandler } from './$types';

// Passkey creation options for a signed-in Android user (adds a passkey to their account via Credential Manager).
export const POST: RequestHandler = async ({ request, url }) => {
	if (androidOrigins().length === 0) error(404, 'Android passkeys are not configured on this server');
	const { sql, user } = await requireAppSession(request);
	try {
		return json(await registrationOptions(sql, url, { lang: user.lang, user }), { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof PasskeyError) return json({ error: e.code }, { status: 400, headers: APP_NO_STORE });
		throw e;
	}
};
