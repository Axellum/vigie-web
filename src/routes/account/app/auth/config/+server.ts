import { error, json } from '@sveltejs/kit';
import { androidOrigins } from '#lib/server/androidAuthEnv.js';
import { APP_NO_STORE } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { codeMailer, googleSettings } from '#lib/server/signInEnv.js';
import { signupStatus } from '#lib/server/signup.js';
import { signupSettings } from '#lib/server/signupEnv.js';
import type { RequestHandler } from './$types';

// What sign-in methods this server supports for the Android app (no secret is ever returned).
export const GET: RequestHandler = async () => {
	if (!accountsEnabled()) error(404, 'Accounts are not open on this server');
	const sql = await db();
	const google = googleSettings();
	return json(
		{
			googleClientId: google?.clientId ?? null,
			passkey: androidOrigins().length > 0,
			email: codeMailer() !== null,
			signup: await signupStatus(sql, signupSettings())
		},
		{ headers: APP_NO_STORE }
	);
};
