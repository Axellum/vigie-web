import { error, json } from '@sveltejs/kit';
import { createAppSession } from '#lib/server/accounts.js';
import { cleanDeviceLabel } from '#lib/server/androidAuth.js';
import { APP_NO_STORE, appAccountSnapshot, appLang } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { checkCode, codeChecks } from '#lib/server/emailCodes.js';
import { SignInError } from '#lib/server/signIn.js';
import { codeMailer } from '#lib/server/signInEnv.js';
import { signupsMade } from '#lib/server/signup.js';
import { signupSettings } from '#lib/server/signupEnv.js';
import type { RequestHandler } from './$types';

// Verifies the 6-digit code sent by e-mail and opens an Android app session.
export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	if (!accountsEnabled() || !codeMailer()) error(404, 'Codes by e-mail are not open on this server');
	if (!codeChecks.take(getClientAddress())) {
		return json({ error: 'slow' }, { status: 429, headers: APP_NO_STORE });
	}
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const id = typeof body?.id === 'string' ? body.id : '';
	const code = body?.code;
	const label = cleanDeviceLabel(body?.label);
	const lang = appLang(body?.lang);
	const sql = await db();
	try {
		const signed = await checkCode(sql, id, code, {
			lang,
			newAccounts: { config: signupSettings(), makeAllowed: () => signupsMade.take(getClientAddress()) },
			signedIn: null,
			asker: getClientAddress()
		});
		const session = await createAppSession(sql, signed.userId, label);
		const account = await appAccountSnapshot(sql, signed.userId);
		return json({ token: session.token, created: signed.created, account }, { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof SignInError) {
			return json(
				{ error: e.code, left: e.left },
				{ status: e.code === 'slow' ? 429 : 400, headers: APP_NO_STORE }
			);
		}
		throw e;
	}
};
