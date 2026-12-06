// The subscriptions of the accounts, for the person who runs the site: see the plans and their limits, give days or months
// of a plan to an account, take days off, end what was given, make the codes that give days or months, and read the
// history. Run where the site's database is reachable, with the site's settings, e.g. in the site's container:
//   podman exec vigie-web node scripts/subscription.mjs --plans
//   podman exec vigie-web node scripts/subscription.mjs --set-plan free places=1 beaches=2 ski_areas=2 modules=
//   podman exec vigie-web node scripts/subscription.mjs --list
//   podman exec vigie-web node scripts/subscription.mjs --show <account id>
//   podman exec vigie-web node scripts/subscription.mjs --give <account id> 3m [--plan member] [note]
//   podman exec vigie-web node scripts/subscription.mjs --shorten <account id> 10d [note]
//   podman exec vigie-web node scripts/subscription.mjs --end <account id> [note]
//   podman exec vigie-web node scripts/subscription.mjs --code 30d [--plan member] [--uses 10] [--valid-days 90] [note]
//   podman exec vigie-web node scripts/subscription.mjs --codes
//   podman exec vigie-web node scripts/subscription.mjs --revoke-code <code id>
// A length is days or months: 15d, 3m, 1y (12 months). Giving, taking off and ending go through the SQL functions of
// migration 015, which the site uses too: the same rows, the same history. A subscription paid through a provider is the
// provider's: this script reads it and never changes it. A code is printed once; only its SHA-256 is kept.
import { createHash, randomBytes } from 'node:crypto';
import { pathToFileURL } from 'node:url';
import postgres from 'postgres';

const ID = /^[0-9a-f-]{36}$/;
const LIMITS = ['places', 'beaches', 'ski_areas', 'routes'];
/** Crockford's base32 (no I, L, O or U), as src/lib/server/subscriptions.ts reads the codes. */
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const DAY_MS = 86_400_000;

/** A new code: 12 characters, 60 bits; 256 is a multiple of 32, so each byte gives one character without bias. */
export function newAccessCode() {
	let code = '';
	for (const byte of randomBytes(12)) code += ALPHABET[byte & 31];
	return code;
}
/** @param {string} code */
export const showAccessCode = (code) => (code.match(/.{4}/g) ?? []).join('-');
/** @param {string} code */
const digest = (code) => createHash('sha256').update(code).digest();

/**
 * "15d", "3m" or "1y" as { days } or { months }, or null.
 * @param {string | undefined} text
 * @returns {{ days?: number, months?: number } | null}
 */
export function parseLength(text) {
	const m = /^(\d{1,4})([dmy])$/i.exec(text ?? '');
	if (!m || Number(m[1]) < 1) return null;
	const n = Number(m[1]);
	const unit = m[2].toLowerCase();
	return unit === 'd' ? { days: n } : { months: unit === 'y' ? n * 12 : n };
}

/** @type {Record<string, string>} */
const SQL_ERRORS = {
	VG001: 'this plan does not exist (--plans lists them)',
	VG002: 'give a length: 15d, 3m or 1y',
	VG003: 'this account pays through a provider: its subscription is the provider’s, nothing was changed',
	VG004: 'this account has another plan now: end it first (--end), then give the new one',
	VG005: 'this account has no live subscription'
};

/**
 * Splits the options (--plan x, --uses n, --valid-days n) from the words that are left.
 * @param {string[]} words
 */
function options(words) {
	/** @type {Record<string, string>} */
	const opts = {};
	/** @type {string[]} */
	const rest = [];
	for (let i = 0; i < words.length; i++) {
		const w = words[i];
		if (w === '--plan' || w === '--uses' || w === '--valid-days') {
			if (words[i + 1] === undefined) throw new Error(`${w} needs a value`);
			opts[w.slice(2)] = words[++i];
		} else rest.push(w);
	}
	return { opts, rest };
}

/** @param {Date | null | undefined} d */
const day = (d) => (d ? d.toISOString().slice(0, 16).replace('T', ' ') + ' UTC' : '-');
/** @param {{ days?: number | null, months?: number | null }} r */
const length = (r) => (r.days ? `${r.days} d` : r.months ? `${r.months} month(s)` : '');

/**
 * @param {Record<string, any> | null} sub a row of subscriptions
 * @param {Date} [now]
 */
function describe(sub, now = new Date()) {
	if (!sub) return 'free (no subscription)';
	const left = Math.ceil((sub.current_period_end.getTime() - now.getTime()) / DAY_MS);
	return (
		`${sub.plan_code} ${sub.status} from ${sub.source}, due ${day(sub.current_period_end)}` +
		(left > 0 ? ` (${left} day(s) left)` : '') +
		(sub.auto_renew ? ', renews' : '') +
		(sub.cancel_at_period_end ? ', stops at the due date' : '') +
		(sub.grace_until ? `, grace until ${day(sub.grace_until)}` : '')
	);
}

/**
 * @param {import('postgres').Sql} sql
 * @param {string} userId
 */
async function liveOf(sql, userId) {
	const [sub] = await sql`
		select * from subscriptions where user_id = ${userId} and status in ('trialing', 'active', 'past_due')`;
	return sub ?? null;
}

/**
 * @param {import('postgres').Sql} sql
 * @param {string | undefined} userId
 * @returns {Promise<string>}
 */
async function accountName(sql, userId) {
	if (!ID.test(userId ?? '')) throw new Error('give an account id (--list shows them)');
	const [user] = await sql`select name from users where id = ${userId}`;
	if (!user) throw new Error(`no account ${userId}`);
	return user.name;
}

/**
 * Runs one command against the database; `out` prints a line. Throws an Error with a readable message.
 * @param {import('postgres').Sql} sql
 * @param {string[]} argv
 * @param {(line: string) => void} [out]
 */
export async function run(sql, argv, out = console.log) {
	const [action, ...words] = argv;
	try {
		switch (action) {
			case '--plans': {
				const plans = await sql`select code, rank, limits, modules from plans order by rank`;
				for (const p of plans) {
					const limits = LIMITS.map((n) => `${n}=${p.limits[n] ?? 'none'}`).join(' ');
					out(`${p.code}  rank ${p.rank}  ${limits}  modules=${p.modules.join(',') || '-'}`);
				}
				return;
			}
			case '--set-plan': {
				const [code, ...pairs] = words;
				const [plan] = await sql`select limits, modules from plans where code = ${code ?? ''}`;
				if (!plan) throw new Error('give a plan that exists (--plans lists them)');
				const limits = { ...plan.limits };
				/** @type {string[]} */
				let modules = plan.modules;
				if (pairs.length === 0) throw new Error('give name=value pairs: places=1 beaches=none modules=a,b');
				for (const pair of pairs) {
					const [name, value] = pair.split('=');
					if (name === 'modules') {
						modules = (value ?? '').split(',').filter(Boolean);
						if (modules.some((m) => !/^[a-z][a-z0-9_]{0,30}$/.test(m)))
							throw new Error('a module is a short name in lower case');
					} else if (LIMITS.includes(name)) {
						if (value === 'none') delete limits[name];
						else if (/^\d{1,6}$/.test(value ?? '')) limits[name] = Number(value);
						else throw new Error(`${name}: a whole number or "none"`);
					} else throw new Error(`unknown limit ${name} (${LIMITS.join(', ')}, modules)`);
				}
				await sql`update plans set limits = ${sql.json(limits)}, modules = ${modules} where code = ${code}`;
				return run(sql, ['--plans'], out);
			}
			case '--list': {
				const rows = await sql`
					select u.id, u.name, s.plan_code, s.status, s.source, s.current_period_end, s.auto_renew,
						s.cancel_at_period_end, s.grace_until
					from users u left join subscriptions s
						on s.user_id = u.id and s.status in ('trialing', 'active', 'past_due')
					order by u.created_at`;
				for (const r of rows) out(`${r.id}  ${r.name}  ${describe(r.plan_code ? r : null)}`);
				out(`${rows.length} account(s)`);
				return;
			}
			case '--show': {
				const [userId] = words;
				const name = await accountName(sql, userId);
				out(`${name}: ${describe(await liveOf(sql, userId))}`);
				const events = await sql`
					select e.at, e.kind, e.actor, e.days, e.months, e.period_end, e.amount_cents, e.currency, e.note,
						s.plan_code, s.source
					from subscription_events e join subscriptions s on s.id = e.subscription_id
					where e.user_id = ${userId} order by e.at, e.id`;
				for (const e of events)
					out(
						`  ${day(e.at)}  ${e.kind} (${e.plan_code}, ${e.source}, by ${e.actor})` +
							(e.days ? ` ${e.days > 0 ? '+' : ''}${e.days} d` : '') +
							(e.months ? ` +${e.months} month(s)` : '') +
							(e.amount_cents !== null ? ` ${(e.amount_cents / 100).toFixed(2)} ${e.currency}` : '') +
							` → due ${day(e.period_end)}` +
							(e.note ? `  "${e.note}"` : '')
					);
				if (events.length === 0) out('  no history');
				return;
			}
			case '--give': {
				const { opts, rest } = options(words);
				const [userId, lengthText, ...note] = rest;
				const name = await accountName(sql, userId);
				const span = parseLength(lengthText);
				if (!span) throw new Error('give a length: 15d, 3m or 1y');
				const [sub] = await sql`
					select * from subscription_give(${userId}, ${opts.plan ?? 'member'}, ${span.days ?? null},
						${span.months ?? null}, 'manual', 'owner', ${note.join(' ').trim() || null})`;
				out(`${name}: ${describe(sub)}`);
				return;
			}
			case '--shorten': {
				const [userId, lengthText, ...note] = words;
				const name = await accountName(sql, userId);
				const span = parseLength(lengthText);
				if (!span?.days) throw new Error('give a number of days: 10d');
				const [sub] = await sql`
					select * from subscription_shorten(${userId}, ${span.days}, 'owner', ${note.join(' ').trim() || null})`;
				out(`${name}: ${sub.status === 'expired' ? 'expired now' : describe(sub)}`);
				return;
			}
			case '--end': {
				const [userId, ...note] = words;
				const name = await accountName(sql, userId);
				await sql`select * from subscription_end(${userId}, 'owner', ${note.join(' ').trim() || null})`;
				out(`${name}: ended now, free plan`);
				return;
			}
			case '--code': {
				const { opts, rest } = options(words);
				const [lengthText, ...note] = rest;
				const span = parseLength(lengthText);
				if (!span) throw new Error('give a length: 15d, 3m or 1y');
				const uses = Number(opts.uses ?? 1);
				const validDays = Number(opts['valid-days'] ?? 90);
				if (!Number.isInteger(uses) || uses < 1 || uses > 100_000) throw new Error('--uses: 1 to 100000');
				if (!Number.isInteger(validDays) || validDays < 1 || validDays > 3660)
					throw new Error('--valid-days: 1 to 3660');
				const code = newAccessCode();
				const expires = new Date(Date.now() + validDays * DAY_MS);
				const [made] = await sql`
					insert into access_codes (code_hash, plan_code, days, months, max_uses, note, expires_at)
					values (${digest(code)}, ${opts.plan ?? 'member'}, ${span.days ?? null}, ${span.months ?? null}, ${uses},
						${note.join(' ').trim() || null}, ${expires})
					returning id`;
				out(showAccessCode(code));
				out(
					`${length(span)} of ${opts.plan ?? 'member'}, ${uses} account(s), valid until ${day(expires)} ` +
						`(id ${made.id}); shown once, only its fingerprint is kept`
				);
				return;
			}
			case '--codes': {
				const codes = await sql`
					select id, plan_code, days, months, uses, max_uses, note, created_at, expires_at, revoked_at
					from access_codes order by created_at`;
				for (const c of codes)
					out(
						`${c.id}  ${length(c)} of ${c.plan_code}  used ${c.uses}/${c.max_uses}  ` +
							(c.revoked_at ? `revoked ${day(c.revoked_at)}` : `until ${day(c.expires_at)}`) +
							(c.note ? `  "${c.note}"` : '')
					);
				out(`${codes.length} code(s)`);
				return;
			}
			case '--revoke-code': {
				const [id] = words;
				if (!ID.test(id ?? '')) throw new Error('give a code id (--codes shows them)');
				const done = await sql`
					update access_codes set revoked_at = now() where id = ${id} and revoked_at is null`;
				if (done.count === 0) throw new Error(`no code ${id} that can still be used`);
				out(`code ${id} revoked`);
				return;
			}
			default:
				throw new Error(
					'usage: subscription.mjs --plans | --set-plan <plan> name=value… | --list | --show <id> | ' +
						'--give <id> <15d|3m|1y> [--plan p] [note] | --shorten <id> <10d> [note] | --end <id> [note] | ' +
						'--code <15d|3m|1y> [--plan p] [--uses n] [--valid-days n] [note] | --codes | --revoke-code <id>'
				);
		}
	} catch (err) {
		const message = SQL_ERRORS[/** @type {{ code?: string }} */ (err)?.code ?? ''];
		throw message ? new Error(message) : err;
	}
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
	const { DATABASE_URL } = process.env;
	if (!DATABASE_URL) throw new Error('DATABASE_URL must be set (the site settings)');
	const sql = postgres(DATABASE_URL, { max: 1, onnotice: () => {} });
	try {
		await run(sql, process.argv.slice(2));
	} catch (err) {
		console.error(/** @type {Error} */ (err).message);
		process.exitCode = 1;
	} finally {
		await sql.end();
	}
}
