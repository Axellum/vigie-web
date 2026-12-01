import { error, redirect } from '@sveltejs/kit';
import { sessionUser } from '#lib/server/accounts.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { GOOGLE_COOKIE_SECONDS, googleCookie, googleStart } from '#lib/server/google.js';
import { googleSettings } from '#lib/server/signInEnv.js';
import type { RequestHandler } from './$types';

// "Continue with Google": a plain link to here (the page runs no script of Google's), which sends the browser to Google
// with a cookie that only this browser holds (google.ts).
export const GET: RequestHandler = async ({ cookies, url }) => {
	const config = googleSettings();
	if (!accountsEnabled() || !config) error(404, 'Google sign-in is not open on this server');
	const secure = url.protocol === 'https:';
	if (await sessionUser(await db(), cookies, secure)) redirect(303, '/account');
	const start = googleStart(config, `${url.origin}/login/google/callback`);
	cookies.set(googleCookie(secure), start.cookie, {
		path: '/',
		httpOnly: true,
		sameSite: 'lax',
		secure,
		maxAge: GOOGLE_COOKIE_SECONDS
	});
	// SvelteKit 3 refuses a redirect to another site unless it is named: only Google's sign-in host is.
	redirect(303, start.url, { external: [config.authorizationEndpoint] });
};
