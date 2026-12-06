import { error, json } from '@sveltejs/kit';
import { androidOrigins } from '#lib/server/androidAuthEnv.js';
import { APP_NO_STORE } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { authenticationOptions } from '#lib/server/passkeys.js';
import type { RequestHandler } from './$types';

// Passkey sign-in options for Android Credential Manager (`GetPublicKeyCredentialOption`).
export const POST: RequestHandler = async ({ url }) => {
	if (!accountsEnabled() || androidOrigins().length === 0) {
		error(404, 'Android passkeys are not configured on this server');
	}
	return json(await authenticationOptions(await db(), url), { headers: APP_NO_STORE });
};
