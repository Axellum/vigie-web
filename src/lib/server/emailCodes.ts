// The code of 6 digits sent by e-mail: to sign in (the account of the address, opened the first time) or to prove an
// address the account signed in wants as its own. A code works 10 minutes, once, with 5 tries; a new one replaces the one
// before. Only a fingerprint of it is kept (the SHA-256 of the row's id and the code). The site never says whether an
// address has an account: the same answer, "a code was sent", whatever the case; what follows is told only to whoever
// read the code. Limits: 5 codes an hour for an address, a share for each network address, and a ceiling a day for the
// whole site (the sending costs, and a script could aim it at strangers).
import { randomInt, randomUUID, timingSafeEqual } from 'node:crypto';
import type { Lang } from '#lib/i18n.js';
import { digest } from './accounts';
import type { Sql } from './db';
import { codeMessage, type Mailer } from './mail';
import { recordMailSend } from './metrics';
import { AddressLimits } from './signup';
import {
	accountForEmail,
	normalizeEmail,
	setEmail,
	SignInError,
	type NewAccounts,
	type Signed
} from './signIn';

export const CODE_MINUTES = 10;
export const CODE_TRIES = 5;
export const CODES_PER_ADDRESS_HOUR = 5;
export const DEFAULT_MAILS_PER_DAY = 250;

const HOUR_MS = 3_600_000;
/** Codes asked for: 10 an hour for a network address. */
export const codeRequests = new AddressLimits(10, HOUR_MS);
/** Codes typed: 30 an hour for a network address (each code has its own 5 tries besides). */
export const codeChecks = new AddressLimits(30, HOUR_MS);

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const fingerprint = (id: string, code: string): Buffer => digest(`${id}:${code}`);

/** How the codes leave: the mailer, the site's host name written in them, the ceiling a day and the share of the asker. */
export interface CodeSending {
	mailer: Mailer;
	host: string;
	perDay: number;
	/** Counts one code asked for by the network address; false when its share is used up. */
	tryAllowed: () => boolean;
}

/** What a person typed, as the 6 digits it stands for (spaces and hyphens ignored); null otherwise. */
export function normalizeDigits(input: unknown): string | null {
	if (typeof input !== 'string' || input.length > 20) return null;
	const code = input.replace(/[\s-]/g, '');
	return /^\d{6}$/.test(code) ? code : null;
}

/**
 * Sends a code to an address. `userId` set: the code will prove the address for that account (signed in) instead of
 * signing in. Returns the id of the code, which the page sends back with the digits.
 */
export async function sendCode(
	sql: Sql,
	input: unknown,
	options: { lang: Lang; userId?: string | null },
	sending: CodeSending
): Promise<{ id: string; email: string }> {
	const email = normalizeEmail(input);
	if (!email) throw new SignInError('address');
	if (!sending.tryAllowed()) throw new SignInError('slow');
	const [counts] = await sql<{ address: number; site: number }[]>`
		select count(*) filter (where email = ${email} and created_at > now() - interval '1 hour')::int as address,
			count(*)::int as site
		from email_codes where created_at > now() - interval '24 hours'`;
	if (counts.address >= CODES_PER_ADDRESS_HOUR) throw new SignInError('slow');
	if (counts.site >= sending.perDay) throw new SignInError('busy');
	const id = randomUUID();
	const code = String(randomInt(0, 1_000_000)).padStart(6, '0');
	await sql.begin(async (tx) => {
		await tx.unsafe(
			'update email_codes set expires_at = now() where email = $1 and used_at is null and expires_at > now()',
			[email]
		);
		await tx.unsafe(
			`insert into email_codes (id, email, code_hash, user_id, lang, expires_at)
			 values ($1, $2, $3, $4, $5, now() + make_interval(mins => $6))`,
			[id, email, fingerprint(id, code), options.userId ?? null, options.lang, CODE_MINUTES]
		);
	});
	try {
		await sending.mailer.send({ to: email, ...codeMessage(options.lang, code, sending.host, CODE_MINUTES) });
		recordMailSend('ok');
	} catch (e) {
		recordMailSend('error');
		// The row stays, spent, so that a relay that refuses is not asked again and again.
		await sql`update email_codes set expires_at = now() where id = ${id}`;
		console.error('[mail] sending a code failed:', e instanceof Error ? e.message : e);
		throw new SignInError('sending');
	}
	return { id, email };
}

/**
 * Checks the digits typed for a code. A code to sign in: the account of its address (opened the first time, within the
 * sign-up rules). A code to prove an address: that address given to the account signed in, which must be the one that
 * asked. A wrong code uses one try; the last one spends it.
 */
export async function checkCode(
	sql: Sql,
	id: unknown,
	input: unknown,
	options: { lang: Lang; newAccounts: NewAccounts; signedIn: string | null }
): Promise<Signed & { email: string; proved: boolean }> {
	if (typeof id !== 'string' || !ID.test(id)) throw new SignInError('expired');
	const code = normalizeDigits(input);
	const outcome = await sql.begin(async (tx) => {
		const [row] = await tx.unsafe<
			{ email: string; code_hash: Buffer; user_id: string | null; attempts: number }[]
		>(
			`select email, code_hash, user_id, attempts from email_codes
			 where id = $1 and used_at is null and expires_at > now() and attempts < $2 for update`,
			[id, CODE_TRIES]
		);
		if (!row) return { failed: 'expired' as const };
		const right = code !== null && timingSafeEqual(row.code_hash, fingerprint(id, code));
		if (!right) {
			const attempts = row.attempts + 1;
			await tx.unsafe(
				`update email_codes set attempts = $2::smallint,
					expires_at = case when $3::boolean then now() else expires_at end
				 where id = $1`,
				[id, attempts, attempts >= CODE_TRIES]
			);
			return { failed: 'wrong' as const, left: CODE_TRIES - attempts };
		}
		await tx.unsafe('update email_codes set used_at = now() where id = $1', [id]);
		if (row.user_id) {
			if (row.user_id !== options.signedIn) throw new SignInError('expired');
			await setEmail(tx, row.user_id, row.email);
			return { userId: row.user_id, created: false, email: row.email, proved: true };
		}
		const signed = await accountForEmail(tx, row.email, {
			lang: options.lang,
			newAccounts: options.newAccounts
		});
		return { ...signed, email: row.email, proved: false };
	});
	if ('failed' in outcome) {
		// A try that was used is kept (the transaction above is over) before the answer says it was wrong.
		if (outcome.failed === 'wrong') throw new SignInError('wrong', outcome.left);
		throw new SignInError('expired');
	}
	return outcome;
}
