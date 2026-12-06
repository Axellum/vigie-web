import { error, json } from '@sveltejs/kit';
import { APP_NO_STORE, appLang } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { codeRequests, sendCode } from '#lib/server/emailCodes.js';
import { SignInError } from '#lib/server/signIn.js';
import { codeMailer, mailsPerDay } from '#lib/server/signInEnv.js';
import type { RequestHandler } from './$types';

// Sends a 6-digit sign-in code by e-mail for the Android app (same rate limits and answer as the web page).
export const POST: RequestHandler = async ({ request, url, getClientAddress }) => {
	const mailer = codeMailer();
	if (!accountsEnabled() || !mailer) error(404, 'Codes by e-mail are not open on this server');
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const typed = typeof body?.email === 'string' ? body.email.slice(0, 320) : '';
	const lang = appLang(body?.lang);
	try {
		const { id, email } = await sendCode(
			await db(),
			typed,
			{ lang },
			{
				mailer,
				host: url.hostname,
				perDay: mailsPerDay(),
				tryAllowed: () => codeRequests.take(getClientAddress())
			}
		);
		return json({ id, email }, { headers: APP_NO_STORE });
	} catch (e) {
		if (e instanceof SignInError) {
			return json({ error: e.code }, { status: e.code === 'slow' ? 429 : 400, headers: APP_NO_STORE });
		}
		throw e;
	}
};
