import { error, json } from '@sveltejs/kit';
import { createAppSession } from '#lib/server/accounts.js';
import { cleanDeviceLabel } from '#lib/server/androidAuth.js';
import { APP_NO_STORE, appAccountSnapshot, appAuthTries, appLang } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { verifyGoogleIdToken } from '#lib/server/google.js';
import { accountForEmail, SignInError } from '#lib/server/signIn.js';
import { googleSettings } from '#lib/server/signInEnv.js';
import { signupsMade } from '#lib/server/signup.js';
import { signupSettings } from '#lib/server/signupEnv.js';
import type { RequestHandler } from './$types';

// Signs in (or creates) an account from a Google identity token obtained by Android Credential Manager.
export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	const config = googleSettings();
	if (!accountsEnabled() || !config) error(404, 'Google sign-in is not open on this server');
	if (!appAuthTries.take(getClientAddress())) {
		return json({ error: 'slow' }, { status: 429, headers: APP_NO_STORE });
	}
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const idToken = typeof body?.idToken === 'string' ? body.idToken.trim() : '';
	const nonce = typeof body?.nonce === 'string' ? body.nonce.trim() : '';
	if (!idToken || !nonce) return json({ error: 'google' }, { status: 400, headers: APP_NO_STORE });
	const label = cleanDeviceLabel(body?.label);
	const lang = appLang(body?.lang);
	try {
		const who = await verifyGoogleIdToken(config, idToken, nonce);
		const sql = await db();
		const signed = await sql.begin((tx) =>
			accountForEmail(tx, who.email, {
				lang,
				newAccounts: { config: signupSettings(), makeAllowed: () => signupsMade.take(getClientAddress()) },
				link: { provider: 'google', subject: who.subject }
			})
		);
		const session = await createAppSession(sql, signed.userId, label);
		const account = await appAccountSnapshot(sql, signed.userId);
		return json({ token: session.token, created: signed.created, account }, { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof SignInError) {
			return json({ error: e.code }, { status: e.code === 'slow' ? 429 : 400, headers: APP_NO_STORE });
		}
		throw e;
	}
};
