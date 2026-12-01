// One account per proven e-mail address. The code sent by e-mail and Google both end here: the address finds the account
// that has it, a Google account already linked finds its own, and otherwise an account is opened, within the sign-up rules
// of the site (signup.ts: open or not, the ceilings, the share of each address). No password anywhere.
import { randomUUID } from 'node:crypto';
import type { TransactionSql } from 'postgres';
import type { Lang } from '#lib/i18n.js';
import { cleanName } from '#lib/names.js';
import { claimSignup, type SignupConfig } from './signup';

/** Why signing in failed, as a code the page turns into words. */
export class SignInError extends Error {
	constructor(
		public code:
			| 'address'
			| 'slow'
			| 'busy'
			| 'sending'
			| 'expired'
			| 'wrong'
			| 'closed'
			| 'full'
			| 'taken'
			| 'cancelled'
			| 'google'
			| 'unverified'
			| 'off',
		/** For a wrong code: the tries it has left. */
		public left?: number
	) {
		super(code);
	}
}

// One @, something before it, a domain with a dot and an ending of two characters or more; none of the characters an
// address cannot hold unquoted (and quoted addresses are refused: nobody types one).
const EMAIL = /^[^\s@<>()[\]\\,;:"]+@[^\s@<>()[\]\\,;:"]+\.[^\s@.<>()[\]\\,;:"]{2,}$/u;

/** An address as it is kept: trimmed, in lower case, of a plausible shape; null otherwise. */
export function normalizeEmail(input: unknown): string | null {
	if (typeof input !== 'string' || input.length > 320) return null;
	const email = input.trim().normalize('NFC').toLowerCase();
	if (email.length > 254 || email.includes('..') || /[\p{Cc}\p{Cf}]/u.test(email)) return null;
	const at = email.indexOf('@');
	if (at < 1 || at > 64) return null;
	return EMAIL.test(email) ? email : null;
}

/** An account opened without an invitation: the settings of the site and the share of the address asking. */
export interface NewAccounts {
	config: SignupConfig;
	/** Counts one account made by the address; false when its share is used up. */
	makeAllowed: () => boolean;
}

export interface Signed {
	userId: string;
	/** True when the account was opened now. */
	created: boolean;
}

/** The name an account starts with, until its owner gives one: what comes before the @, which only they see. */
export const startingName = (email: string): string =>
	cleanName(email.slice(0, email.indexOf('@')).replace(/[._+-]+/g, ' ')) ?? 'Vigie';

/**
 * The account of a proven address, opened if there is none and the site lets one be opened; with `link`, the Google
 * account that proved it is linked to it (and finds it first the next times, whatever its address becomes).
 */
export async function accountForEmail(
	tx: TransactionSql,
	email: string,
	options: { lang: Lang; newAccounts: NewAccounts; link?: { provider: 'google'; subject: string } }
): Promise<Signed> {
	const { link } = options;
	if (link) {
		const [linked] = await tx.unsafe<{ user_id: string }[]>(
			`update identities set last_used_at = now(), email = $3 where provider = $1 and subject = $2 returning user_id`,
			[link.provider, link.subject, email]
		);
		if (linked) return { userId: linked.user_id, created: false };
	}
	const found = async (): Promise<string | null> => {
		const [row] = await tx.unsafe<{ id: string }[]>('select id from users where email = $1', [email]);
		return row?.id ?? null;
	};
	let userId = await found();
	let created = false;
	if (!userId) {
		// The lock of the sign-ups is held until the end of the transaction: two first sign-ins with the same address,
		// or at the last place, cannot both open an account.
		const status = await claimSignup(tx, options.newAccounts.config);
		userId = await found();
		if (!userId) {
			if (status !== 'open') throw new SignInError(status === 'full' ? 'full' : 'closed');
			if (!options.newAccounts.makeAllowed()) throw new SignInError('slow');
			userId = randomUUID();
			await tx.unsafe(
				'insert into users (id, name, lang, email, email_verified_at) values ($1, $2, $3, $4, now())',
				[userId, startingName(email), options.lang, email]
			);
			created = true;
		}
	}
	if (link)
		await tx.unsafe(
			`insert into identities (provider, subject, user_id, email) values ($1, $2, $3, $4)
			 on conflict (provider, subject) do nothing`,
			[link.provider, link.subject, userId, email]
		);
	return { userId, created };
}

/** Gives the account signed in an address it has just proven, unless another account has it. */
export async function setEmail(tx: TransactionSql, userId: string, email: string): Promise<void> {
	const [other] = await tx.unsafe<{ id: string }[]>('select id from users where email = $1 and id <> $2', [
		email,
		userId
	]);
	if (other) throw new SignInError('taken');
	await tx.unsafe('update users set email = $2, email_verified_at = now() where id = $1', [userId, email]);
}
