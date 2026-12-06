import { error, json } from '@sveltejs/kit';
import { createAppSession } from '#lib/server/accounts.js';
import { cleanDeviceLabel } from '#lib/server/androidAuth.js';
import { androidOrigins } from '#lib/server/androidAuthEnv.js';
import { APP_NO_STORE, appAccountSnapshot, appAuthTries } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { authenticate, PasskeyError } from '#lib/server/passkeys.js';
import type { RequestHandler } from './$types';

// Verifies a passkey assertion from Android Credential Manager (origin `android:apk-key-hash:...`) and opens a session.
export const POST: RequestHandler = async ({ request, url, getClientAddress }) => {
	const origins = androidOrigins();
	if (!accountsEnabled() || origins.length === 0) {
		error(404, 'Android passkeys are not configured on this server');
	}
	if (!appAuthTries.take(getClientAddress())) {
		return json({ error: 'slow' }, { status: 429, headers: APP_NO_STORE });
	}
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body) return json({ error: 'refused' }, { status: 400, headers: APP_NO_STORE });
	const label = cleanDeviceLabel(body.label);
	const sql = await db();
	try {
		const userId = await authenticate(sql, url, body.id, body.response as never, origins);
		const session = await createAppSession(sql, userId, label);
		const account = await appAccountSnapshot(sql, userId);
		return json({ token: session.token, created: false, account }, { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof PasskeyError) {
			return json({ error: e.code }, { status: 400, headers: APP_NO_STORE });
		}
		throw e;
	}
};
