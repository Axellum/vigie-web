// The code of 6 digits sent by e-mail: to sign in (the account of the address, opened the first time) or to prove an
// address the account signed in wants as its own. A code works 10 minutes, once, with 5 tries, and only on the page that
// asked for it: another code asked for the same address leaves it alone. Only a fingerprint of it is kept (the SHA-256 of
// the row's id and the code). The site never says whether an address has an account: the same answer, "a code was sent",
// whatever the case; what follows is told only to whoever read the code.
// Limits, so that everybody keeps a way in: a share of the codes of an address and of the site for each network address
// (CodeAskers, in memory), a ceiling a day of the codes left unused for an address, a ceiling a day for the whole site
// (the sending costs), and one try a code instead of 5 for an address that had many wrong ones in the day.
import { randomInt, randomUUID, timingSafeEqual } from 'node:crypto';
import type { Lang } from '#lib/i18n.js';
import { digest } from './accounts';
import { addressKey } from './addressKey';
import { BoundedBudgetMap } from './budget';
import type { Sql } from './db';
import { codeMessage, mailFailure, type Mailer } from './mail';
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
/** The wrong tries on the unused codes of an address in 24 hours from which a code of it has a single try. */
export const MISSES_BEFORE_ONE_TRY = 10;
/** The codes sent to an address in 24 hours and left unused, at most, whoever asks. */
export const UNUSED_PER_ADDRESS_DAY = 20;
export const DEFAULT_MAILS_PER_DAY = 250;

/** The codes one network address may ask for. */
export const ASKER = {
	/** All addresses together: 10 requests an hour, 40 codes a day, 5 once half of the site's day is used. */
	hour: 10,
	day: 40,
	dayOnceHalfUsed: 5,
	/** For one e-mail address: 5 codes an hour, 8 a day, until one of them is typed right. */
	addressHour: 5,
	addressDay: 8
} as const;

const HOUR_MS = 3_600_000;
const DAY_MS = 24 * HOUR_MS;
const networkOf = (asker: string): string => addressKey(asker, 56);
/** The key of a network address and an e-mail address together, neither of them kept in clear. */
const pairOf = (asker: string, email: string): string =>
	digest(`${networkOf(asker)} ${email}`).toString('base64');

/** The share of each network address (an IPv6 one by its /56), kept in memory like the other limits (AddressLimits) and
 *  forgotten with the window. */
export class CodeAskers {
	private readonly hour: BoundedBudgetMap;
	private readonly day: BoundedBudgetMap;
	private readonly addressHour: BoundedBudgetMap;
	private readonly addressDay: BoundedBudgetMap;

	constructor(now: () => number = Date.now) {
		this.hour = new BoundedBudgetMap(ASKER.hour, HOUR_MS, now);
		this.day = new BoundedBudgetMap(ASKER.day, DAY_MS, now);
		this.addressHour = new BoundedBudgetMap(ASKER.addressHour, HOUR_MS, now);
		this.addressDay = new BoundedBudgetMap(ASKER.addressDay, DAY_MS, now);
	}

	/** Counts one request, before anything is read for it; false when the hour's share is used up. */
	mayAsk(asker: string): boolean {
		return this.hour.take(networkOf(asker));
	}

	/** Counts one code about to be sent to `email`, or returns false and counts nothing when a share is used up. */
	maySend(asker: string, email: string, siteHalfUsed: boolean): boolean {
		const network = networkOf(asker);
		const pair = pairOf(asker, email);
		if (
			this.day.used(network) >= (siteHalfUsed ? ASKER.dayOnceHalfUsed : ASKER.day) ||
			this.addressHour.used(pair) >= ASKER.addressHour ||
			this.addressDay.used(pair) >= ASKER.addressDay
		)
			return false;
		this.day.take(network);
		this.addressHour.take(pair);
		this.addressDay.take(pair);
		return true;
	}

	/** The last code counted for `email` could not be sent: it is taken back from this network address's share for it. */
	notSent(asker: string, email: string): void {
		const pair = pairOf(asker, email);
		this.addressHour.undo(pair);
		this.addressDay.undo(pair);
	}

	/** A code sent to `email` was typed right from this network address: its share for that address starts afresh. */
	proved(asker: string, email: string): void {
		const pair = pairOf(asker, email);
		this.addressHour.forget(pair);
		this.addressDay.forget(pair);
	}
}

export const codeAskers = new CodeAskers();
/** Codes typed: 30 an hour for a network address (each code has its own 5 tries besides). */
export const codeChecks = new AddressLimits(30, HOUR_MS);

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const fingerprint = (id: string, code: string): Buffer => digest(`${id}:${code}`);

// The locks of the counts below, each held until its transaction ends: what is counted is still true when it is written.
// The number is this file's own; the second one is 0 for the sending of codes, and the address for the tries.
const LOCK = 20261226;

/** How the codes leave: the mailer, the site's host name written in them, the ceiling a day and who asks. */
export interface CodeSending {
	mailer: Mailer;
	host: string;
	perDay: number;
	/** The network address of the visitor. */
	asker: string;
	askers?: CodeAskers;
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
	const askers = sending.askers ?? codeAskers;
	if (!askers.mayAsk(sending.asker)) throw new SignInError('slow');
	const id = randomUUID();
	const code = String(randomInt(0, 1_000_000)).padStart(6, '0');
	await sql.begin(async (tx) => {
		await tx.unsafe('select pg_advisory_xact_lock($1::int, 0)', [LOCK]);
		const [counts] = await tx.unsafe<{ unused: number; site: number }[]>(
			`select count(*) filter (where email = $1 and used_at is null)::int as unused, count(*)::int as site
			 from email_codes where created_at > now() - interval '24 hours'`,
			[email]
		);
		if (counts.unused >= UNUSED_PER_ADDRESS_DAY) throw new SignInError('slow');
		if (counts.site >= sending.perDay) throw new SignInError('busy');
		if (!askers.maySend(sending.asker, email, counts.site >= sending.perDay / 2))
			throw new SignInError('slow');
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
		// The row stays, spent, so that a relay that refuses is not asked again and again; nobody received this code, so it
		// counts in the site's day only.
		await sql`update email_codes set expires_at = now(), used_at = now() where id = ${id}`;
		askers.notSent(sending.asker, email);
		console.error(`[mail] sending a code failed (${mailFailure(e)})`);
		throw new SignInError('sending');
	}
	return { id, email };
}

/**
 * Checks the digits typed for a code. A code to sign in: the account of its address (opened the first time, within the
 * sign-up rules). A code to prove an address: that address given to the account signed in, which must be the one that
 * asked. A wrong code uses one try; the last one spends it. A code has 5 tries, and a single one once the codes of its
 * address had many wrong ones in the day.
 */
export async function checkCode(
	sql: Sql,
	id: unknown,
	input: unknown,
	options: {
		lang: Lang;
		newAccounts: NewAccounts;
		signedIn: string | null;
		/** The network address of the visitor. */
		asker: string;
		askers?: CodeAskers;
	}
): Promise<Signed & { email: string; proved: boolean }> {
	if (typeof id !== 'string' || !ID.test(id)) throw new SignInError('expired');
	const code = normalizeDigits(input);
	const outcome = await sql.begin(async (tx) => {
		const [asked] = await tx.unsafe<{ email: string }[]>('select email from email_codes where id = $1', [id]);
		if (!asked) return { failed: 'expired' as const };
		await tx.unsafe('select pg_advisory_xact_lock($1::int, hashtext($2))', [LOCK, asked.email]);
		const [row] = await tx.unsafe<
			{ email: string; code_hash: Buffer; user_id: string | null; attempts: number; missed: number }[]
		>(
			`select c.email, c.code_hash, c.user_id, c.attempts,
				(select coalesce(sum(o.attempts), 0)::int from email_codes o
				 where o.email = c.email and o.used_at is null and o.created_at > now() - interval '24 hours') as missed
			 from email_codes c where c.id = $1 and c.used_at is null and c.expires_at > now() for update`,
			[id]
		);
		const tries = row && row.missed >= MISSES_BEFORE_ONE_TRY ? 1 : CODE_TRIES;
		if (!row || row.attempts >= tries) return { failed: 'expired' as const };
		const right = code !== null && timingSafeEqual(row.code_hash, fingerprint(id, code));
		if (!right) {
			const attempts = row.attempts + 1;
			await tx.unsafe(
				`update email_codes set attempts = $2::smallint,
					expires_at = case when $3::boolean then now() else expires_at end
				 where id = $1`,
				[id, attempts, attempts >= tries]
			);
			return { failed: 'wrong' as const, left: tries - attempts };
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
		// The code is the account's from now on: it goes with it, even once the account has another address (deleteUser).
		await tx.unsafe('update email_codes set user_id = $2 where id = $1', [id, signed.userId]);
		return { ...signed, email: row.email, proved: false };
	});
	if ('failed' in outcome) {
		// A try that was used is kept (the transaction above is over) before the answer says it was wrong.
		if (outcome.failed === 'wrong') throw new SignInError('wrong', outcome.left);
		throw new SignInError('expired');
	}
	(options.askers ?? codeAskers).proved(options.asker, outcome.email);
	return outcome;
}
