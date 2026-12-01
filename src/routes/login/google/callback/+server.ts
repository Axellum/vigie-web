import { error, redirect } from '@sveltejs/kit';
import { openSession } from '#lib/server/accounts.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { googleCookie, googleFinish } from '#lib/server/google.js';
import { signupsMade } from '#lib/server/signup.js';
import { signupSettings } from '#lib/server/signupEnv.js';
import { accountForEmail, SignInError } from '#lib/server/signIn.js';
import { googleSettings } from '#lib/server/signInEnv.js';
import type { RequestHandler } from './$types';

// Google sends the browser back here. The cookie of the start is read once and removed whatever happens; the identity is
// checked (google.ts), then the account of the address is found or opened (signIn.ts) and a session opened.
export const GET: RequestHandler = async ({ cookies, url, locals, getClientAddress, setHeaders }) => {
	const config = googleSettings();
	if (!accountsEnabled() || !config) error(404, 'Google sign-in is not open on this server');
	setHeaders({ 'cache-control': 'private, no-store' });
	const secure = url.protocol === 'https:';
	const name = googleCookie(secure);
	const cookie = cookies.get(name);
	cookies.delete(name, { path: '/', secure });
	let created: boolean;
	try {
		const who = await googleFinish(config, {
			query: url.searchParams,
			cookie,
			redirectUri: `${url.origin}/login/google/callback`
		});
		const sql = await db();
		const signed = await sql.begin((tx) =>
			accountForEmail(tx, who.email, {
				lang: locals.lang,
				newAccounts: { config: signupSettings(), makeAllowed: () => signupsMade.take(getClientAddress()) },
				link: { provider: 'google', subject: who.subject }
			})
		);
		await openSession(sql, signed.userId, cookies, secure);
		created = signed.created;
	} catch (e) {
		if (e instanceof SignInError) redirect(303, `/login?error=${e.code}`);
		throw e;
	}
	redirect(303, created ? '/account?welcome=google' : '/account');
};
