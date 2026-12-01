// "Continue with Google", without any script of Google's on the site's pages: the browser goes to Google's page, which
// sends it back with a one-time code; the server exchanges the code for an identity token (with the site's secret and the
// PKCE proof of the browser that started) and checks it before trusting a word of it: Google's signature, the issuer,
// the site's own client id as audience, the nonce of this sign-in, and an address Google says it has checked. Only
// `openid email` is asked for: Google's number for the person and their address, no name, no picture, no contacts.
// The state, the PKCE verifier and the nonce wait in a cookie of 10 minutes, so the server keeps nothing until the end.
// Nothing here reads the environment: src/lib/server/googleEnv.ts does, so that tests can give a configuration of their own.
import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';
import { createRemoteJWKSet, jwtVerify } from 'jose';
import { SignInError } from './signIn';

export interface GoogleConfig {
	clientId: string;
	clientSecret: string;
	authorizationEndpoint: string;
	tokenEndpoint: string;
	jwksUri: string;
	/** The issuers an identity token may name. */
	issuers: string[];
}

/** Google's addresses, from https://accounts.google.com/.well-known/openid-configuration (read on 1 December 2026). */
export const GOOGLE = {
	authorizationEndpoint: 'https://accounts.google.com/o/oauth2/v2/auth',
	tokenEndpoint: 'https://oauth2.googleapis.com/token',
	jwksUri: 'https://www.googleapis.com/oauth2/v3/certs',
	issuers: ['https://accounts.google.com', 'accounts.google.com']
};

/**
 * The settings, or null when Google is off (no client id or no secret). A base address (the tests only) stands in for
 * all of Google's, with its own name as issuer.
 */
export function googleConfig(env: {
	clientId?: unknown;
	clientSecret?: unknown;
	baseUrl?: unknown;
}): GoogleConfig | null {
	const clientId = String(env.clientId ?? '').trim();
	const clientSecret = String(env.clientSecret ?? '').trim();
	if (!clientId || !clientSecret) return null;
	const base = String(env.baseUrl ?? '')
		.trim()
		.replace(/\/+$/, '');
	if (!base) return { clientId, clientSecret, ...GOOGLE };
	return {
		clientId,
		clientSecret,
		authorizationEndpoint: `${base}/o/oauth2/v2/auth`,
		tokenEndpoint: `${base}/token`,
		jwksUri: `${base}/oauth2/v3/certs`,
		issuers: [base]
	};
}

/** The cookie that holds a sign-in under way. On https the __Host- prefix keeps another site of the domain from setting it. */
export const googleCookie = (secure: boolean): string => (secure ? '__Host-vigie-google' : 'vigie-google');
export const GOOGLE_COOKIE_SECONDS = 600;

const random = (): string => randomBytes(32).toString('base64url');
const challengeOf = (verifier: string): string => createHash('sha256').update(verifier).digest('base64url');

/** Where to send the browser, and the cookie to set before (state, verifier and nonce, joined by dots). */
export function googleStart(config: GoogleConfig, redirectUri: string): { url: string; cookie: string } {
	const state = random();
	const verifier = random();
	const nonce = random();
	const url = new URL(config.authorizationEndpoint);
	url.search = new URLSearchParams({
		client_id: config.clientId,
		redirect_uri: redirectUri,
		response_type: 'code',
		scope: 'openid email',
		state,
		nonce,
		code_challenge: challengeOf(verifier),
		code_challenge_method: 'S256',
		prompt: 'select_account'
	}).toString();
	return { url: url.toString(), cookie: `${state}.${verifier}.${nonce}` };
}

export interface GoogleIdentity {
	/** Google's own number for the person: it never changes, unlike the address. */
	subject: string;
	/** The address, in lower case, that Google says it has checked. */
	email: string;
}

const keySets = new Map<string, ReturnType<typeof createRemoteJWKSet>>();

/**
 * Checks an identity token of Google (from the exchange below, or later from the Android app) and returns who it is.
 * `nonce` is the one this sign-in sent; a token without it, or with another, is refused.
 */
export async function verifyGoogleIdToken(
	config: GoogleConfig,
	token: string,
	nonce: string
): Promise<GoogleIdentity> {
	let keys = keySets.get(config.jwksUri);
	if (!keys) {
		keys = createRemoteJWKSet(new URL(config.jwksUri), { timeoutDuration: 10_000 });
		keySets.set(config.jwksUri, keys);
	}
	let payload;
	try {
		({ payload } = await jwtVerify(token, keys, {
			issuer: config.issuers,
			audience: config.clientId,
			algorithms: ['RS256'],
			requiredClaims: ['sub', 'exp', 'iat']
		}));
	} catch {
		throw new SignInError('google');
	}
	if (payload.nonce !== nonce || typeof payload.sub !== 'string' || !payload.sub)
		throw new SignInError('google');
	const email = typeof payload.email === 'string' ? payload.email.trim().toLowerCase() : '';
	if (!email || payload.email_verified !== true) throw new SignInError('unverified');
	return { subject: payload.sub, email };
}

function same(a: string, b: string): boolean {
	const x = Buffer.from(a);
	const y = Buffer.from(b);
	return x.length === y.length && timingSafeEqual(x, y);
}

/**
 * The end of a sign-in: the query Google sent the browser back with, and the cookie set at the start. Returns who signed
 * in, checked; throws SignInError ('cancelled' when the person said no on Google's page, 'google' for anything else).
 */
export async function googleFinish(
	config: GoogleConfig,
	request: { query: URLSearchParams; cookie: string | undefined; redirectUri: string },
	fetcher: typeof fetch = fetch
): Promise<GoogleIdentity> {
	const [state, verifier, nonce] = (request.cookie ?? '').split('.');
	const sentState = request.query.get('state') ?? '';
	if (!state || !verifier || !nonce || !same(state, sentState)) throw new SignInError('google');
	if (request.query.get('error')) {
		throw new SignInError(request.query.get('error') === 'access_denied' ? 'cancelled' : 'google');
	}
	const code = request.query.get('code');
	if (!code) throw new SignInError('google');
	let token: unknown;
	try {
		const response = await fetcher(config.tokenEndpoint, {
			method: 'POST',
			headers: { 'content-type': 'application/x-www-form-urlencoded', accept: 'application/json' },
			body: new URLSearchParams({
				grant_type: 'authorization_code',
				code,
				redirect_uri: request.redirectUri,
				client_id: config.clientId,
				client_secret: config.clientSecret,
				code_verifier: verifier
			}),
			signal: AbortSignal.timeout(10_000)
		});
		if (!response.ok) {
			console.error('[google] the exchange of the code was refused:', response.status);
			throw new SignInError('google');
		}
		token = ((await response.json()) as { id_token?: unknown }).id_token;
	} catch (e) {
		if (e instanceof SignInError) throw e;
		console.error('[google] the exchange of the code failed:', e instanceof Error ? e.message : e);
		throw new SignInError('google');
	}
	if (typeof token !== 'string') throw new SignInError('google');
	return verifyGoogleIdToken(config, token, nonce);
}
