// A stand-in for a browser's push service in the end-to-end tests: it keeps what the site sends to it, and
// the tests read it back (GET /received). A device whose address contains "gone" has unsubscribed: 410.
// It also stands in for Firebase Cloud Messaging: POST /token gives an access token, and a message to
// /v1/projects/<id>/messages:send is kept under the path /fcm/<token>; a token containing "gone": 404.
// And for Google's sign-in, under /google (VIGIE_GOOGLE_BASE_URL): its page is a small form where the test types the
// address it signs in with ("Continuer", or "Refuser"); its token endpoint checks the secret, the code and the PKCE proof,
// and answers an identity token signed with a key made at start (published at /google/oauth2/v3/certs). An address that
// contains "unverified" comes back with email_verified false.
import { createHash, randomBytes } from 'node:crypto';
import { createServer } from 'node:http';
import { exportJWK, generateKeyPair, SignJWT } from 'jose';

const port = Number(process.env.MOCK_PUSH_PORT || 18282);
const received = [];
const flakyAttempts = new Map();

const GOOGLE = `http://127.0.0.1:${port}/google`;
const GOOGLE_SECRET = 'e2e-secret';
const { privateKey, publicKey } = await generateKeyPair('RS256');
const jwk = { ...(await exportJWK(publicKey)), kid: 'e2e', alg: 'RS256', use: 'sig' };
// The codes given on the page, until the site exchanges them.
const grants = new Map();

const escape = (s) =>
	String(s).replace(
		/[&<>"']/g,
		(c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]
	);

function googleGet(req, res) {
	const url = new URL(req.url, `http://127.0.0.1:${port}`);
	const q = url.searchParams;
	if (url.pathname === '/google/oauth2/v3/certs') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ keys: [jwk] }));
		return true;
	}
	if (url.pathname === '/google/o/oauth2/v2/auth') {
		const hidden = ['client_id', 'redirect_uri', 'state', 'nonce', 'code_challenge', 'scope']
			.map((k) => `<input type="hidden" name="${k}" value="${escape(q.get(k) ?? '')}">`)
			.join('');
		res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
		res.end(`<!doctype html><html lang="fr"><meta charset="utf-8"><title>Google (tests)</title>
			<h1>Google (tests)</h1><form action="/google/approve">${hidden}
			<label>Adresse du compte Google <input name="email" type="email"></label>
			<button name="answer" value="yes">Continuer</button><button name="answer" value="no">Refuser</button></form>`);
		return true;
	}
	if (url.pathname === '/google/approve') {
		const back = new URL(q.get('redirect_uri') ?? '');
		back.searchParams.set('state', q.get('state') ?? '');
		if (q.get('answer') !== 'yes') back.searchParams.set('error', 'access_denied');
		else {
			const code = randomBytes(12).toString('base64url');
			grants.set(code, {
				clientId: q.get('client_id'),
				challenge: q.get('code_challenge'),
				nonce: q.get('nonce'),
				email: q.get('email') ?? ''
			});
			back.searchParams.set('code', code);
		}
		res.writeHead(302, { location: back.toString() });
		res.end();
		return true;
	}
	return false;
}

async function googleToken(body, res) {
	const form = new URLSearchParams(body.toString('utf-8'));
	const grant = grants.get(form.get('code') ?? '');
	grants.delete(form.get('code') ?? '');
	const proof = createHash('sha256')
		.update(form.get('code_verifier') ?? '')
		.digest('base64url');
	if (
		!grant ||
		form.get('client_secret') !== GOOGLE_SECRET ||
		form.get('client_id') !== grant.clientId ||
		proof !== grant.challenge
	) {
		res.writeHead(400, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ error: 'invalid_grant' }));
		return;
	}
	const idToken = await new SignJWT({
		nonce: grant.nonce,
		email: grant.email,
		email_verified: !grant.email.includes('unverified')
	})
		.setProtectedHeader({ alg: 'RS256', kid: 'e2e' })
		.setIssuer(GOOGLE)
		.setAudience(grant.clientId)
		.setSubject(`g-${createHash('sha256').update(grant.email).digest('hex').slice(0, 16)}`)
		.setIssuedAt()
		.setExpirationTime('5m')
		.sign(privateKey);
	res.writeHead(200, { 'content-type': 'application/json' });
	res.end(
		JSON.stringify({ id_token: idToken, access_token: 'unused', token_type: 'Bearer', expires_in: 3599 })
	);
}

createServer((req, res) => {
	if (req.method === 'GET' && req.url === '/received') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify(received));
		return;
	}
	if (req.method === 'GET' && req.url.startsWith('/google/') && googleGet(req, res)) return;
	if (req.method !== 'POST') {
		res.writeHead(req.url === '/' ? 200 : 405);
		res.end();
		return;
	}
	const chunks = [];
	req.on('data', (chunk) => chunks.push(chunk));
	req.on('end', () => {
		const body = Buffer.concat(chunks);
		if (req.url === '/google/token') {
			googleToken(body, res);
			return;
		}
		if (req.url === '/token') {
			res.writeHead(200, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ access_token: 'mock-access-token', expires_in: 3599, token_type: 'Bearer' }));
			return;
		}
		if (/^\/v1\/projects\/[^/]+\/messages:send$/.test(req.url)) {
			const token = JSON.parse(body.toString('utf-8')).message?.token ?? '';
			if (token.includes('gone')) {
				res.writeHead(404, { 'content-type': 'application/json' });
				res.end(JSON.stringify({ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } }));
				return;
			}
			if (token.includes('flaky503-')) {
				const hits = (flakyAttempts.get(token) ?? 0) + 1;
				flakyAttempts.set(token, hits);
				if (hits === 1) {
					res.writeHead(503, { 'retry-after': '1' });
					res.end();
					return;
				}
			}
			received.push({ path: `/fcm/${token}`, headers: req.headers, body: body.toString('base64') });
			res.writeHead(200, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ name: 'projects/vigie-e2e/messages/1' }));
			return;
		}
		if (req.url.includes('gone')) {
			res.writeHead(410);
			res.end();
			return;
		}
		received.push({ path: req.url, headers: req.headers, body: body.toString('base64') });
		res.writeHead(201);
		res.end();
	});
}).listen(port, '127.0.0.1', () => console.log(`mock push service on http://127.0.0.1:${port}`));
