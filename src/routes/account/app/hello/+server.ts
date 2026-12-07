import { error } from '@sveltejs/kit';
import { countHello, hellos, parseHello } from '#lib/server/appUsage.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { recordRateLimit429 } from '#lib/server/metrics.js';
import type { RequestHandler } from './$types';

// The daily hello of the Android app (appUsage.ts): POST { platform, version, surface }, without a secret, answered 204
// with nothing. It adds one to a count and keeps nothing about the phone. Under /account because the site's proxy lets
// only /account write; the app says `Content-Type: application/json`, as SvelteKit wants of a write from elsewhere.
const NO_STORE = { 'cache-control': 'private, no-store', 'x-robots-tag': 'noindex, nofollow' };

export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	if (!accountsEnabled()) error(404, 'The app is not counted on this server');
	const hello = parseHello(await request.json().catch(() => null));
	if (!hello) error(400, 'Bad request');
	if (!hellos.take(getClientAddress())) {
		recordRateLimit429('app_hello');
		error(429, 'Too many hellos from this address');
	}
	await countHello(await db(), hello);
	return new Response(null, { status: 204, headers: NO_STORE });
};
