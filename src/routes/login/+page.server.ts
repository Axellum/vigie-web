import { error, fail, redirect } from '@sveltejs/kit';
import { openSession, sessionUser } from '#lib/server/accounts.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { checkCode, codeChecks, codeRequests, sendCode } from '#lib/server/emailCodes.js';
import { signupsMade, signupStatus } from '#lib/server/signup.js';
import { signupSettings } from '#lib/server/signupEnv.js';
import { SignInError } from '#lib/server/signIn.js';
import { codeMailer, googleSettings, mailsPerDay } from '#lib/server/signInEnv.js';
import type { Actions, PageServerLoad } from './$types';

// The codes of the Google sign-in that ended here (login/google/callback), shown once.
const GOOGLE_ERRORS = new Set(['cancelled', 'google', 'unverified', 'closed', 'full', 'slow']);

export const load: PageServerLoad = async ({ cookies, url, setHeaders }) => {
	if (!accountsEnabled()) error(404, 'Accounts are not open on this server');
	setHeaders({ 'cache-control': 'private, no-store' });
	const sql = await db();
	if (await sessionUser(sql, cookies, url.protocol === 'https:')) redirect(303, '/account');
	const failed = url.searchParams.get('error');
	return {
		deleted: url.searchParams.has('deleted'),
		signup: await signupStatus(sql, signupSettings()),
		byEmail: codeMailer() !== null,
		byGoogle: googleSettings() !== null,
		googleError: failed && GOOGLE_ERRORS.has(failed) ? failed : null
	};
};

export const actions: Actions = {
	// An address typed: a code is sent to it (the same answer whether it has an account or not).
	code: async ({ request, url, locals, getClientAddress }) => {
		const mailer = codeMailer();
		if (!accountsEnabled() || !mailer) error(404, 'Codes by e-mail are not open on this server');
		const form = await request.formData();
		const typed = String(form.get('email') ?? '').slice(0, 320);
		// "Send another code" from the screen of the code: a refusal keeps that screen and its code.
		const resend = form.get('resend') === '1';
		const shownId = String(form.get('id') ?? '');
		try {
			const { id, email } = await sendCode(
				await db(),
				typed,
				{ lang: locals.lang },
				{
					mailer,
					host: url.hostname,
					perDay: mailsPerDay(),
					tryAllowed: () => codeRequests.take(getClientAddress())
				}
			);
			return { step: 'code' as const, id, email, resent: resend };
		} catch (e) {
			if (e instanceof SignInError)
				return resend && shownId
					? fail(400, { step: 'code' as const, id: shownId, email: typed, error: e.code })
					: fail(400, { step: 'email' as const, error: e.code, email: typed });
			throw e;
		}
	},
	// The 6 digits typed: the account of the address is opened (the first time) and signed in.
	verify: async ({ request, url, cookies, locals, getClientAddress }) => {
		if (!accountsEnabled() || !codeMailer()) error(404, 'Codes by e-mail are not open on this server');
		const form = await request.formData();
		const id = String(form.get('id') ?? '');
		const email = String(form.get('email') ?? '').slice(0, 320);
		const again = (code: string, left?: number, status = 400) =>
			fail(status, { step: 'code' as const, id, email, error: code, left });
		if (!codeChecks.take(getClientAddress())) return again('slow', undefined, 429);
		const sql = await db();
		let created: boolean;
		try {
			const signed = await checkCode(sql, id, form.get('code'), {
				lang: locals.lang,
				newAccounts: { config: signupSettings(), makeAllowed: () => signupsMade.take(getClientAddress()) },
				signedIn: null
			});
			await openSession(sql, signed.userId, cookies, url.protocol === 'https:');
			created = signed.created;
		} catch (e) {
			if (e instanceof SignInError) return again(e.code, e.left);
			throw e;
		}
		redirect(303, created ? '/account?welcome' : '/account');
	}
};
