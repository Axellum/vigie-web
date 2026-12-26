// Signing in by a code sent by e-mail and with Google, against a real schema: every migration applied to PostgreSQL
// (PGlite, in memory, reached through the PostgreSQL protocol like the site does), messages kept in memory instead of
// sent, and a stand-in for Google on a local port that signs its tokens with a key of its own. Then: the addresses, the
// codes (sent, replaced, tried, spent, limited), one account per address, the sign-up rules, the Google sign-in checked
// from end to end, the export, the deletion, the cleaning and the way back of 016.
import { createHash } from 'node:crypto';
import { readdirSync, readFileSync } from 'node:fs';
import { createServer, type Server } from 'node:http';
import { createServer as createNetServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import { exportJWK, generateKeyPair, SignJWT, type JWK } from 'jose';
import postgres from 'postgres';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanUp, deleteUser, exportUser } from './accounts';
import {
	ASKER,
	checkCode,
	CODE_TRIES,
	CodeAskers,
	MISSES_BEFORE_ONE_TRY,
	normalizeDigits,
	sendCode,
	UNUSED_PER_ADDRESS_DAY,
	type CodeSending
} from './emailCodes';
import {
	googleConfig,
	googleCookie,
	googleFinish,
	googleStart,
	GOOGLE,
	verifyGoogleIdToken,
	type GoogleConfig
} from './google';
import { codeMessage, spacedCode, type MailMessage } from './mail';
import { accountForEmail, normalizeEmail, SignInError, startingName, type NewAccounts } from './signIn';
import type { SignupConfig } from './signup';

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;

async function freePort(): Promise<number> {
	return new Promise((resolve, reject) => {
		const probe = createNetServer();
		probe.once('error', reject);
		probe.listen(0, '127.0.0.1', () => {
			const { port } = probe.address() as { port: number };
			probe.close(() => resolve(port));
		});
	});
}

// The messages "sent", newest last. Unless a test gives its own, each code is asked for with shares nobody has used.
const sent: MailMessage[] = [];
const HERE = '192.0.2.1';
const ELSEWHERE = '198.51.100.7';
const sending = (over: Partial<CodeSending> = {}): CodeSending => ({
	mailer: { send: async (m) => void sent.push(m) },
	host: 'vigie.example.org',
	perDay: 100_000,
	asker: HERE,
	askers: new CodeAskers(),
	...over
});
/** The code of the last message, as the person reads it. */
const lastCode = (): string => sent.at(-1)!.subject.slice(0, 7).replace(' ', '');

const open = (over: Partial<SignupConfig> = {}): SignupConfig => ({
	mode: 'open',
	maxAccounts: 100_000,
	perDay: 100_000,
	...over
});
const newAccounts = (config = open(), makes = true): NewAccounts => ({ config, makeAllowed: () => makes });

async function signInByCode(email: string, accounts = newAccounts()) {
	const { id } = await sendCode(sql, email, { lang: 'fr' }, sending());
	return checkCode(sql, id, lastCode(), { lang: 'fr', newAccounts: accounts, signedIn: null, asker: HERE });
}

async function failure(promise: Promise<unknown>): Promise<SignInError> {
	try {
		await promise;
	} catch (e) {
		if (e instanceof SignInError) return e;
		throw e;
	}
	throw new Error('expected a SignInError');
}

beforeAll(async () => {
	pg = await PGlite.create({ extensions: { postgis } });
	const port = await freePort();
	server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
	await server.start();
	sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 1, onnotice: () => {} });
	await sql.unsafe(
		'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
	);
	for (const f of files) {
		await sql.unsafe(read(f));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	}
}, 120_000);

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
});

describe('the addresses', () => {
	it('are kept trimmed and in lower case', () => {
		expect(normalizeEmail('  Camille.Dupont@Exemple.FR ')).toBe('camille.dupont@exemple.fr');
		expect(normalizeEmail('a+vigie@mail.example.org')).toBe('a+vigie@mail.example.org');
	});

	it('refuse what cannot be an address someone reads', () => {
		for (const bad of [
			'',
			'camille',
			'@exemple.fr',
			'camille@',
			'camille@exemple',
			'camille@exemple.f',
			'ca mille@exemple.fr',
			'camille@@exemple.fr',
			'a@b@exemple.fr',
			'camille@exemple..fr',
			'"camille"@exemple.fr',
			'camille@exemple.fr​',
			`${'a'.repeat(65)}@exemple.fr`,
			`a@${'b'.repeat(250)}.fr`,
			42,
			null
		])
			expect(normalizeEmail(bad), String(bad)).toBeNull();
	});

	it('give an account its first name, which only its owner sees', () => {
		expect(startingName('camille.dupont@exemple.fr')).toBe('camille dupont');
		expect(startingName('a_b+c-d@exemple.fr')).toBe('a b c d');
		expect(startingName('...@exemple.fr')).toBe('Vigie');
	});
});

describe('the message of a code', () => {
	it('carries the code in two groups, its life and the site’s own name, in the person’s language', () => {
		expect(spacedCode('482713')).toBe('482 713');
		const fr = codeMessage('fr', '482713', 'vigie.example.org', 10);
		expect(fr.subject).toBe('482 713 est votre code Vigie');
		expect(fr.text).toContain('10 minutes');
		expect(fr.text).toContain('seulement sur vigie.example.org');
		const en = codeMessage('en', '482713', 'vigie.example.org', 10);
		expect(en.subject).toBe('482 713 is your Vigie code');
		expect(en.text).toContain('only on vigie.example.org');
	});

	it('is typed as 6 digits, spaces and hyphens ignored', () => {
		expect(normalizeDigits(' 482 713 ')).toBe('482713');
		expect(normalizeDigits('482-713')).toBe('482713');
		for (const bad of ['48271', '4827133', 'abcdef', '', 482713, null])
			expect(normalizeDigits(bad)).toBeNull();
	});
});

describe('a code sent by e-mail', () => {
	beforeEach(() => {
		sent.length = 0;
	});

	it('opens an account the first time, with its address proven, and finds it the next times', async () => {
		const first = await signInByCode('Nouvelle@Exemple.fr');
		expect(first).toMatchObject({ created: true, email: 'nouvelle@exemple.fr', proved: false });
		const [row] =
			await sql`select name, lang, email, email_verified_at from users where id = ${first.userId}`;
		expect(row).toMatchObject({ name: 'nouvelle', lang: 'fr', email: 'nouvelle@exemple.fr' });
		expect(row.email_verified_at).toBeInstanceOf(Date);
		const again = await signInByCode('nouvelle@exemple.fr');
		expect(again).toMatchObject({ userId: first.userId, created: false });
		expect(sent.map((m) => m.to)).toEqual(['nouvelle@exemple.fr', 'nouvelle@exemple.fr']);
	});

	it('keeps only a fingerprint of the code, and works once', async () => {
		const { id } = await sendCode(sql, 'une-fois@exemple.fr', { lang: 'en' }, sending());
		const code = lastCode();
		const [row] =
			await sql`select code_hash, lang, expires_at - created_at as life from email_codes where id = ${id}`;
		expect(Buffer.from(row.code_hash).toString('hex')).toBe(
			createHash('sha256').update(`${id}:${code}`).digest('hex')
		);
		expect(Buffer.from(row.code_hash).toString()).not.toContain(code);
		expect(row.lang).toBe('en');
		const options = { lang: 'en' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		await checkCode(sql, id, code, options);
		expect((await failure(checkCode(sql, id, code, options))).code).toBe('expired');
	});

	it('gives 5 tries, says how many are left, and is spent by the last wrong one', async () => {
		const { id } = await sendCode(sql, 'essais@exemple.fr', { lang: 'fr' }, sending());
		const code = lastCode();
		const wrong = code === '000000' ? '111111' : '000000';
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		for (let left = CODE_TRIES - 1; left >= 0; left--) {
			const e = await failure(checkCode(sql, id, wrong, options));
			expect([e.code, e.left]).toEqual(['wrong', left]);
		}
		expect((await failure(checkCode(sql, id, code, options))).code).toBe('expired');
	});

	it('counts what is not 6 digits as a wrong try', async () => {
		const { id } = await sendCode(sql, 'mal-tape@exemple.fr', { lang: 'fr' }, sending());
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		const e = await failure(checkCode(sql, id, 'abc', options));
		expect([e.code, e.left]).toEqual(['wrong', CODE_TRIES - 1]);
		expect((await failure(checkCode(sql, 'not-an-id', '123456', options))).code).toBe('expired');
	});

	it('stops working after 10 minutes, and another one asked for the same address leaves it alone', async () => {
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		const mine = await sendCode(sql, 'deux@exemple.fr', { lang: 'fr' }, sending());
		const myCode = lastCode();
		const other = await sendCode(sql, 'deux@exemple.fr', { lang: 'fr' }, sending({ asker: ELSEWHERE }));
		const otherCode = lastCode();
		// Each works on the page that asked for it only.
		if (myCode !== otherCode)
			expect((await failure(checkCode(sql, other.id, myCode, options))).code).toBe('wrong');
		expect(await checkCode(sql, mine.id, myCode, options)).toMatchObject({ email: 'deux@exemple.fr' });
		await sql`update email_codes set expires_at = now() - interval '1 second' where id = ${other.id}`;
		expect((await failure(checkCode(sql, other.id, otherCode, options))).code).toBe('expired');
	});

	it('is sent within the share of a network address, which leaves some for the others', async () => {
		let now = 0;
		const askers = new CodeAskers(() => now);
		const ask = (asker: string) =>
			sendCode(sql, 'souvent@exemple.fr', { lang: 'fr' }, sending({ asker, askers }));
		for (let i = 0; i < ASKER.addressHour; i++) await ask(ELSEWHERE);
		expect((await failure(ask(ELSEWHERE))).code).toBe('slow');
		// The next hours: the share of the day ends too, and it never was the whole day of the address.
		now += 3_600_000;
		for (let i = ASKER.addressHour; i < ASKER.addressDay; i++) await ask(ELSEWHERE);
		expect((await failure(ask(ELSEWHERE))).code).toBe('slow');
		expect(sent).toHaveLength(ASKER.addressDay);
		expect(ASKER.addressDay).toBeLessThan(UNUSED_PER_ADDRESS_DAY / 2);
		const { id } = await ask(HERE);
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE, askers };
		expect(await checkCode(sql, id, lastCode(), options)).toMatchObject({ created: true });
	});

	it('gives its share back to the network address where a code is typed right', async () => {
		const askers = new CodeAskers(() => 0);
		const ask = (asker = HERE) =>
			sendCode(sql, 'souvent-ici@exemple.fr', { lang: 'fr' }, sending({ asker, askers }));
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE, askers };
		for (let i = 0; i < ASKER.addressHour; i++) await ask(ELSEWHERE);
		for (let i = 1; i < ASKER.addressHour; i++) await ask();
		const { id } = await ask();
		await checkCode(sql, id, lastCode(), options);
		await ask();
		expect((await failure(ask(ELSEWHERE))).code).toBe('slow');
	});

	it('is sent a number of times a day at most to an address, whoever asks, those that were used aside', async () => {
		const ask = () => sendCode(sql, 'plafond@exemple.fr', { lang: 'fr' }, sending());
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		const { id } = await ask();
		await checkCode(sql, id, lastCode(), options);
		// Asked for together (one connection here: the lock that holds this with several was tried by hand).
		const results = await Promise.allSettled(Array.from({ length: UNUSED_PER_ADDRESS_DAY + 5 }, ask));
		expect(results.filter((r) => r.status === 'fulfilled')).toHaveLength(UNUSED_PER_ADDRESS_DAY);
		for (const r of results) if (r.status === 'rejected') expect(r.reason.code).toBe('slow');
		expect(sent).toHaveLength(1 + UNUSED_PER_ADDRESS_DAY);
		await sendCode(sql, 'autre@exemple.fr', { lang: 'fr' }, sending());
		await sql`update email_codes set created_at = now() - interval '25 hours' where email = 'plafond@exemple.fr'`;
		await ask();
	});

	it('has a single try once the codes of its address had many wrong ones in the day', async () => {
		const email = 'souvent-faux@exemple.fr';
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		const ask = async () => ({
			...(await sendCode(sql, email, { lang: 'fr' }, sending())),
			code: lastCode()
		});
		// The wrong tries of a code typed right in the end are its owner's: they are not counted.
		const mine = await ask();
		for (let i = 1; i < CODE_TRIES; i++) await failure(checkCode(sql, mine.id, 'abc', options));
		await checkCode(sql, mine.id, mine.code, options);
		const [first, second, begun, before, spare] = [
			await ask(),
			await ask(),
			await ask(),
			await ask(),
			await ask()
		];
		expect(MISSES_BEFORE_ONE_TRY).toBe(2 * CODE_TRIES);
		expect((await failure(checkCode(sql, begun.id, 'abc', options))).left).toBe(CODE_TRIES - 1);
		for (let i = 0; i < CODE_TRIES; i++) await failure(checkCode(sql, first.id, 'abc', options));
		for (let i = 1; i < CODE_TRIES; i++)
			expect((await failure(checkCode(sql, second.id, 'abc', options))).left).toBe(CODE_TRIES - i);
		// From here a code has one, even sent before: spent by a wrong one, good for the right one.
		expect((await failure(checkCode(sql, begun.id, begun.code, options))).code).toBe('expired');
		const e = await failure(checkCode(sql, before.id, 'abc', options));
		expect([e.code, e.left]).toEqual(['wrong', 0]);
		const [spent] = await sql`select expires_at <= now() as spent from email_codes where id = ${before.id}`;
		expect(spent).toEqual({ spent: true });
		expect((await failure(checkCode(sql, before.id, before.code, options))).code).toBe('expired');
		expect(await checkCode(sql, spare.id, spare.code, options)).toMatchObject({ email });
		const after = await ask();
		expect((await failure(checkCode(sql, after.id, 'abc', options))).left).toBe(0);
		// Another address keeps its 5 tries, and so does this one a day later.
		const other = await sendCode(sql, 'autre@exemple.fr', { lang: 'fr' }, sending());
		expect((await failure(checkCode(sql, other.id, 'abc', options))).left).toBe(CODE_TRIES - 1);
		await sql`update email_codes set created_at = now() - interval '25 hours' where email = ${email}`;
		expect((await failure(checkCode(sql, (await ask()).id, 'abc', options))).left).toBe(CODE_TRIES - 1);
	});

	it('is sent within the ceiling of the site, whose second half is for those who asked for few', async () => {
		await sql`delete from email_codes`;
		const askers = new CodeAskers(() => 0);
		const perDay = 2 * ASKER.dayOnceHalfUsed;
		const ask = (n: number, asker: string, over = {}) =>
			sendCode(sql, `site-${n}@exemple.fr`, { lang: 'fr' }, sending({ asker, askers, perDay, ...over }));
		for (let i = 0; i < ASKER.dayOnceHalfUsed; i++) await ask(i, ELSEWHERE);
		// Half of the day is used: this one has had its share, which was larger before.
		expect((await failure(ask(100, ELSEWHERE))).code).toBe('slow');
		const rest = await Promise.allSettled(
			Array.from({ length: ASKER.dayOnceHalfUsed + 3 }, (_, i) => ask(200 + i, `203.0.113.${i}`))
		);
		expect(rest.filter((r) => r.status === 'fulfilled')).toHaveLength(ASKER.dayOnceHalfUsed);
		expect((await failure(ask(300, HERE))).code).toBe('busy');
		expect(sent).toHaveLength(perDay);
		expect(sent.map((m) => m.to)).not.toContain('site-300@exemple.fr');
		await ask(301, ELSEWHERE, { perDay: 100 });
	});

	it('is asked for a number of times an hour at most, whatever became of the requests', async () => {
		const askers = new CodeAskers(() => 0);
		const unsent = sending({ askers, perDay: 0 });
		for (let i = 0; i < ASKER.hour; i++)
			expect((await failure(sendCode(sql, `heure-${i}@exemple.fr`, { lang: 'fr' }, unsent))).code).toBe(
				'busy'
			);
		expect((await failure(sendCode(sql, 'heure@exemple.fr', { lang: 'fr' }, unsent))).code).toBe('slow');
	});

	it('refuses an address it cannot read, before anything is sent', async () => {
		expect((await failure(sendCode(sql, 'pas une adresse', { lang: 'fr' }, sending()))).code).toBe('address');
		expect(sent).toHaveLength(0);
	});

	it('is spent when the relay refuses it, and says so, without the address in the journal', async () => {
		const refusing = sending({
			mailer: {
				send: async () => {
					throw new Error('550 relay refused <refus@exemple.fr>');
				}
			}
		});
		const journal = vi.spyOn(console, 'error').mockImplementation(() => {});
		const e = await failure(sendCode(sql, 'refus@exemple.fr', { lang: 'fr' }, refusing));
		// Nobody received it: the next ones are not held back by it, here or for the address.
		for (let i = 1; i < ASKER.hour; i++)
			await failure(sendCode(sql, 'refus@exemple.fr', { lang: 'fr' }, refusing));
		const lines = journal.mock.calls.map((args) => args.join(' '));
		journal.mockRestore();
		expect(e.code).toBe('sending');
		expect(lines).toEqual(Array(ASKER.hour).fill('[mail] sending a code failed (Error)'));
		const [row] = await sql`
			select count(*)::int as n, bool_and(expires_at <= now() and used_at is not null) as spent
			from email_codes where email = 'refus@exemple.fr'`;
		expect(row).toEqual({ n: ASKER.hour, spent: true });
	});

	it('opens no account when the site keeps its invitations or is full, and tells only who read the code', async () => {
		expect(
			(await failure(signInByCode('ferme@exemple.fr', newAccounts({ ...open(), mode: 'invitation' })))).code
		).toBe('closed');
		expect(
			(await failure(signInByCode('ferme@exemple.fr', newAccounts(open({ maxAccounts: 0 }))))).code
		).toBe('full');
		expect((await failure(signInByCode('ferme@exemple.fr', newAccounts(open(), false)))).code).toBe('slow');
		expect(await sql`select 1 from users where email = 'ferme@exemple.fr'`).toHaveLength(0);
		// An account that exists signs in whatever the sign-up settings say.
		const { userId } = await signInByCode('existe@exemple.fr');
		const closed = await signInByCode('existe@exemple.fr', newAccounts({ ...open(), mode: 'invitation' }));
		expect(closed).toMatchObject({ userId, created: false });
	});

	it('proves an address for the account signed in, which must be the one that asked, unless another account has it', async () => {
		const [{ id: userId }] = await sql`
			insert into users (id, name) values (gen_random_uuid(), 'Invitée') returning id`;
		const first = await sendCode(sql, 'invitee@exemple.fr', { lang: 'fr', userId }, sending());
		const code = lastCode();
		const options = { lang: 'fr' as const, newAccounts: newAccounts() };
		expect(
			(await failure(checkCode(sql, first.id, code, { ...options, signedIn: null, asker: HERE }))).code
		).toBe('expired');
		const proved = await checkCode(sql, first.id, code, { ...options, signedIn: userId, asker: HERE });
		expect(proved).toMatchObject({ userId, created: false, proved: true, email: 'invitee@exemple.fr' });
		expect((await sql`select email from users where id = ${userId}`)[0].email).toBe('invitee@exemple.fr');
		const taken = await sendCode(sql, 'existe@exemple.fr', { lang: 'fr', userId }, sending());
		expect(
			(await failure(checkCode(sql, taken.id, lastCode(), { ...options, signedIn: userId, asker: HERE })))
				.code
		).toBe('taken');
		expect((await sql`select email from users where id = ${userId}`)[0].email).toBe('invitee@exemple.fr');
	});

	it('keeps one account per address in the database itself', async () => {
		await expect(
			sql`insert into users (id, name, email, email_verified_at) values (gen_random_uuid(), 'X', 'existe@exemple.fr', now())`
		).rejects.toThrow();
		await expect(
			sql`insert into users (id, name, email, email_verified_at) values (gen_random_uuid(), 'X', 'Maj@exemple.fr', now())`
		).rejects.toThrow();
		await expect(
			sql`insert into users (id, name, email) values (gen_random_uuid(), 'X', 'sans-preuve@exemple.fr')`
		).rejects.toThrow();
	});
});

// A stand-in for Google: its authorization page is skipped (the test reads the address it would be sent to), its token
// endpoint checks what a real one checks (the secret, the code, the PKCE proof) and answers a token signed with its key.
const CLIENT_ID = 'vigie-test.apps.googleusercontent.com';
const SECRET = 'test-secret';
let google: Server;
let base: string;
let config: GoogleConfig;
let signing: CryptoKey;
let jwk: JWK;
const pending = new Map<string, { challenge: string; nonce: string; claims: Record<string, unknown> }>();
let tokenStatus = 200;

beforeAll(async () => {
	const pair = await generateKeyPair('RS256');
	signing = pair.privateKey;
	jwk = { ...(await exportJWK(pair.publicKey)), kid: 'k1', alg: 'RS256', use: 'sig' };
	google = createServer(async (req, res) => {
		if (req.url === '/oauth2/v3/certs') {
			res.setHeader('content-type', 'application/json');
			return res.end(JSON.stringify({ keys: [jwk] }));
		}
		if (req.url === '/token' && req.method === 'POST') {
			let body = '';
			for await (const chunk of req) body += chunk;
			const form = new URLSearchParams(body);
			const grant = pending.get(form.get('code') ?? '');
			const proof = createHash('sha256')
				.update(form.get('code_verifier') ?? '')
				.digest('base64url');
			if (
				tokenStatus !== 200 ||
				!grant ||
				form.get('client_secret') !== SECRET ||
				form.get('client_id') !== CLIENT_ID ||
				form.get('grant_type') !== 'authorization_code' ||
				proof !== grant.challenge
			) {
				res.statusCode = tokenStatus === 200 ? 400 : tokenStatus;
				return res.end(JSON.stringify({ error: 'invalid_grant' }));
			}
			pending.delete(form.get('code')!);
			const idToken = await new SignJWT({ nonce: grant.nonce, ...grant.claims })
				.setProtectedHeader({ alg: 'RS256', kid: 'k1' })
				.setIssuer(base)
				.setAudience(CLIENT_ID)
				.setIssuedAt()
				.setExpirationTime('5m')
				.sign(signing);
			res.setHeader('content-type', 'application/json');
			return res.end(JSON.stringify({ id_token: idToken, access_token: 'unused', token_type: 'Bearer' }));
		}
		res.statusCode = 404;
		res.end();
	});
	const port = await freePort();
	await new Promise<void>((resolve) => google.listen(port, '127.0.0.1', resolve));
	base = `http://127.0.0.1:${port}`;
	config = googleConfig({ clientId: CLIENT_ID, clientSecret: SECRET, baseUrl: base })!;
});

afterAll(() => {
	google?.close();
});

const REDIRECT = 'https://vigie.example.org/login/google/callback';

/** A sign-in started, then approved on "Google's page" for a person with these claims; returns what the site receives. */
function approved(claims: Record<string, unknown>, code = `code-${Math.random()}`) {
	const start = googleStart(config, REDIRECT);
	const url = new URL(start.url);
	pending.set(code, {
		challenge: url.searchParams.get('code_challenge')!,
		nonce: url.searchParams.get('nonce')!,
		claims
	});
	return {
		cookie: start.cookie,
		query: new URLSearchParams({ code, state: url.searchParams.get('state')! }),
		redirectUri: REDIRECT
	};
}

describe('the settings of Google', () => {
	it('are off without a client id and its secret, and use Google’s own addresses otherwise', () => {
		expect(googleConfig({})).toBeNull();
		expect(googleConfig({ clientId: 'x' })).toBeNull();
		expect(googleConfig({ clientId: ' ', clientSecret: 'y' })).toBeNull();
		expect(googleConfig({ clientId: 'x', clientSecret: 'y' })).toEqual({
			clientId: 'x',
			clientSecret: 'y',
			...GOOGLE
		});
		expect(GOOGLE.issuers).toContain('https://accounts.google.com');
	});

	it('name the cookie so that another site of the domain cannot set it on https', () => {
		expect(googleCookie(true)).toBe('__Host-vigie-google');
		expect(googleCookie(false)).toBe('vigie-google');
	});
});

describe('signing in with Google', () => {
	it('sends the browser to Google with the site’s id, its return address, PKCE, a state and a nonce, for openid and email only', () => {
		const start = googleStart(config, REDIRECT);
		const url = new URL(start.url);
		expect(`${url.origin}${url.pathname}`).toBe(`${base}/o/oauth2/v2/auth`);
		const q = url.searchParams;
		expect(q.get('client_id')).toBe(CLIENT_ID);
		expect(q.get('redirect_uri')).toBe(REDIRECT);
		expect(q.get('response_type')).toBe('code');
		expect(q.get('scope')).toBe('openid email');
		expect(q.get('code_challenge_method')).toBe('S256');
		const [state, verifier, nonce] = start.cookie.split('.');
		expect(q.get('state')).toBe(state);
		expect(q.get('nonce')).toBe(nonce);
		expect(q.get('code_challenge')).toBe(createHash('sha256').update(verifier).digest('base64url'));
		expect(q.has('client_secret')).toBe(false);
		expect(start.url).not.toContain(verifier);
		expect(googleStart(config, REDIRECT).cookie).not.toBe(start.cookie);
	});

	it('returns who signed in once the token is checked, the address in lower case', async () => {
		const back = approved({ sub: '1001', email: 'Camille@Gmail.com', email_verified: true });
		expect(await googleFinish(config, back)).toEqual({ subject: '1001', email: 'camille@gmail.com' });
	});

	it('refuses a return that is not the one this browser started', async () => {
		const back = approved({ sub: '1002', email: 'x@gmail.com', email_verified: true });
		const other = googleStart(config, REDIRECT).cookie;
		expect((await failure(googleFinish(config, { ...back, cookie: other }))).code).toBe('google');
		expect((await failure(googleFinish(config, { ...back, cookie: undefined }))).code).toBe('google');
	});

	it('says when the person said no on Google’s page', async () => {
		const start = googleStart(config, REDIRECT);
		const state = new URL(start.url).searchParams.get('state')!;
		const query = new URLSearchParams({ error: 'access_denied', state });
		expect(
			(await failure(googleFinish(config, { query, cookie: start.cookie, redirectUri: REDIRECT }))).code
		).toBe('cancelled');
	});

	it('refuses a code Google does not exchange, and a token of another issuer, another sign-in or another site', async () => {
		tokenStatus = 500;
		const refused = approved({ sub: '1003', email: 'x@gmail.com', email_verified: true });
		expect((await failure(googleFinish(config, refused))).code).toBe('google');
		tokenStatus = 200;
		const issuer = approved({ sub: '1003', email: 'x@gmail.com', email_verified: true });
		expect((await failure(googleFinish({ ...config, issuers: GOOGLE.issuers }, issuer))).code).toBe('google');
		const nonce = approved({ sub: '1003', email: 'x@gmail.com', email_verified: true, nonce: 'another' });
		expect((await failure(googleFinish(config, nonce))).code).toBe('google');
		const token = (audience: string) =>
			new SignJWT({ sub: '1003', email: 'x@gmail.com', email_verified: true, nonce: 'n' })
				.setProtectedHeader({ alg: 'RS256', kid: 'k1' })
				.setIssuer(base)
				.setAudience(audience)
				.setIssuedAt()
				.setExpirationTime('5m')
				.sign(signing);
		expect(await verifyGoogleIdToken(config, await token(CLIENT_ID), 'n')).toEqual({
			subject: '1003',
			email: 'x@gmail.com'
		});
		expect(
			(await failure(verifyGoogleIdToken(config, await token('other.apps.googleusercontent.com'), 'n'))).code
		).toBe('google');
		expect((await failure(verifyGoogleIdToken(config, await token(CLIENT_ID), 'other'))).code).toBe('google');
	});

	it('refuses a token that Google did not sign', async () => {
		const forged = await new SignJWT({ sub: '1003', email: 'x@gmail.com', email_verified: true, nonce: 'n' })
			.setProtectedHeader({ alg: 'HS256' })
			.setIssuer(base)
			.setAudience(CLIENT_ID)
			.setIssuedAt()
			.setExpirationTime('5m')
			.sign(new TextEncoder().encode('a guessed secret that is long enough'));
		expect((await failure(verifyGoogleIdToken(config, forged, 'n'))).code).toBe('google');
		const stranger = (await generateKeyPair('RS256')).privateKey;
		const unknown = await new SignJWT({ sub: '1003', email: 'x@gmail.com', email_verified: true, nonce: 'n' })
			.setProtectedHeader({ alg: 'RS256', kid: 'k1' })
			.setIssuer(base)
			.setAudience(CLIENT_ID)
			.setIssuedAt()
			.setExpirationTime('5m')
			.sign(stranger);
		expect((await failure(verifyGoogleIdToken(config, unknown, 'n'))).code).toBe('google');
		const old = await new SignJWT({ sub: '1003', email: 'x@gmail.com', email_verified: true, nonce: 'n' })
			.setProtectedHeader({ alg: 'RS256', kid: 'k1' })
			.setIssuer(base)
			.setAudience(CLIENT_ID)
			.setIssuedAt(Math.floor(Date.now() / 1000) - 7200)
			.setExpirationTime(Math.floor(Date.now() / 1000) - 3600)
			.sign(signing);
		expect((await failure(verifyGoogleIdToken(config, old, 'n'))).code).toBe('google');
	});

	it('refuses an address Google has not checked', async () => {
		const back = approved({ sub: '1004', email: 'pas-verifiee@exemple.fr', email_verified: false });
		expect((await failure(googleFinish(config, back))).code).toBe('unverified');
		const none = approved({ sub: '1005', email_verified: true });
		expect((await failure(googleFinish(config, none))).code).toBe('unverified');
	});
});

describe('one account, whichever way', () => {
	const viaGoogle = (subject: string, email: string, accounts = newAccounts()) =>
		sql.begin((tx) =>
			accountForEmail(tx, email, { lang: 'en', newAccounts: accounts, link: { provider: 'google', subject } })
		);

	it('opens an account at the first Google sign-in, linked to it, and finds it by Google’s number afterwards', async () => {
		const first = await viaGoogle('2001', 'leo@gmail.com');
		expect(first.created).toBe(true);
		const [row] = await sql`select lang, email from users where id = ${first.userId}`;
		expect(row).toMatchObject({ lang: 'en', email: 'leo@gmail.com' });
		// The address changed at Google: the same account, and the link remembers the new address.
		const moved = await viaGoogle('2001', 'leo.nouveau@gmail.com');
		expect(moved).toEqual({ userId: first.userId, created: false });
		const [link] = await sql`select email from identities where provider = 'google' and subject = '2001'`;
		expect(link.email).toBe('leo.nouveau@gmail.com');
	});

	it('links Google to the account a code opened with the same address', async () => {
		sent.length = 0;
		const byCode = await signInByCode('meme@exemple.fr');
		const byGoogle = await viaGoogle('2002', 'meme@exemple.fr');
		expect(byGoogle).toEqual({ userId: byCode.userId, created: false });
		expect(await sql`select subject from identities where user_id = ${byCode.userId}`).toHaveLength(1);
	});

	it('opens no account with Google when the site does not let one be opened', async () => {
		expect((await failure(viaGoogle('2003', 'non@gmail.com', newAccounts(open({ perDay: 0 }))))).code).toBe(
			'full'
		);
		expect(await sql`select 1 from identities where subject = '2003'`).toHaveLength(0);
	});
});

describe('the account', () => {
	it('exports its address and the Google account linked, and its deletion takes them with the codes sent to it', async () => {
		sent.length = 0;
		const { userId } = await signInByCode('partir@exemple.fr');
		await sql.begin((tx) =>
			accountForEmail(tx, 'partir@exemple.fr', {
				lang: 'fr',
				newAccounts: newAccounts(),
				link: { provider: 'google', subject: '3001' }
			})
		);
		const { id } = await sendCode(sql, 'partir@exemple.fr', { lang: 'fr' }, sending());
		const code = lastCode();
		await sendCode(sql, 'partir-ailleurs@exemple.fr', { lang: 'fr', userId }, sending());
		const count = async () => (await sql`select count(*)::int as n from email_codes`)[0].n;
		const mails = await count();
		const data = await exportUser(sql, userId);
		expect(data.account).toMatchObject({ email: 'partir@exemple.fr' });
		expect(data.linked_accounts).toEqual([
			expect.objectContaining({ provider: 'google', subject: '3001', email: 'partir@exemple.fr' })
		]);
		await deleteUser(sql, userId);
		expect(await sql`select 1 from identities where subject = '3001'`).toHaveLength(0);
		expect(
			await sql`select 1 from email_codes where email like 'partir%' or user_id = ${userId}`
		).toHaveLength(0);
		// The mails of the day are still counted, by rows that say nothing of the person and work no more.
		expect(await count()).toBe(mails);
		expect(
			await sql`
				select count(*)::int as n, bool_and(length(code_hash) = 0 and expires_at <= now()) as empty
				from email_codes where email = 'deleted'`
		).toEqual([{ n: 3, empty: true }]);
		const options = { lang: 'fr' as const, newAccounts: newAccounts(), signedIn: null, asker: HERE };
		expect((await failure(checkCode(sql, id, code, options))).code).toBe('expired');
	});

	it('takes with it, once deleted, the code that signed in with an address it had before', async () => {
		const { userId } = await signInByCode('avant@exemple.fr');
		const { id } = await sendCode(sql, 'apres@exemple.fr', { lang: 'fr', userId }, sending());
		await checkCode(sql, id, lastCode(), {
			lang: 'fr',
			newAccounts: newAccounts(),
			signedIn: userId,
			asker: HERE
		});
		expect(await sql`select email from users where id = ${userId}`).toEqual([{ email: 'apres@exemple.fr' }]);
		await deleteUser(sql, userId);
		expect(
			await sql`select 1 from email_codes where email in ('avant@exemple.fr', 'apres@exemple.fr')`
		).toHaveLength(0);
	});

	it('forgets the codes after a day', async () => {
		await sendCode(sql, 'vieux@exemple.fr', { lang: 'fr' }, sending());
		await sql`update email_codes set created_at = now() - interval '25 hours' where email = 'vieux@exemple.fr'`;
		await cleanUp(sql);
		expect(await sql`select 1 from email_codes where email = 'vieux@exemple.fr'`).toHaveLength(0);
	});
});

describe('the way back of 016', () => {
	it('is kept out of the loader, removes the addresses, codes and links, and the migration can be applied again', async () => {
		const loader = readFileSync(join(import.meta.dirname, 'db.ts'), 'utf-8');
		expect(loader).not.toContain('down/');
		await sql.unsafe(read('down', '016_email_sign_in.down.sql'));
		for (const t of ['email_codes', 'identities'])
			expect((await sql`select to_regclass(${t}) as t`)[0].t).toBeNull();
		expect(
			await sql`select 1 from information_schema.columns where table_name = 'users' and column_name like 'email%'`
		).toHaveLength(0);
		expect(await sql`select id from schema_migrations where id = '016_email_sign_in'`).toHaveLength(0);
		await sql.unsafe(read('016_email_sign_in.sql'));
		expect((await sql`select to_regclass('email_codes') as t`)[0].t).toBe('email_codes');
	});
});
