// Subscriptions: what an account may do (its entitlement, the one answer the pages, the app and the alerts read), the days
// or months given by hand or by a code, and the passing of time (a due date reached). The tables, and the functions that
// change a subscription given by hand or by a code, are in migrations/015_subscriptions.sql, so that the owner's script
// (scripts/subscription.mjs) and the site write the same rows; the events of a payment provider are applied by billing.ts.
import { digest } from './accounts';
import type { Query, Sql } from './db';
import { AddressLimits } from './signup';

export const FREE_PLAN = 'free';
export type SubscriptionStatus = 'trialing' | 'active' | 'past_due' | 'canceled' | 'expired';
export type SubscriptionSource = 'manual' | 'code' | 'stripe' | 'paddle' | 'google_play';
/** The statuses of a subscription that is not over (one at most for an account). */
export const LIVE_STATUSES: readonly SubscriptionStatus[] = ['trialing', 'active', 'past_due'];

/** What a plan may limit; a name that a plan does not give is not limited. */
export const LIMIT_NAMES = ['places', 'beaches', 'ski_areas', 'routes'] as const;
export type LimitName = (typeof LIMIT_NAMES)[number];
export type Limits = Partial<Record<LimitName, number>>;

const DAY_MS = 86_400_000;
/** A renewal the provider has not reported yet: the access goes on this long after the due date. */
export const RENEWAL_LEEWAY_MS = DAY_MS;
/** A renewal the provider never reported: the subscription waits this many days as 'past_due', then expires. */
export const OVERDUE_GRACE_DAYS = 7;

export interface Plan {
	code: string;
	rank: number;
	limits: Limits;
	modules: string[];
}

export interface Subscription {
	id: string;
	plan: string;
	status: SubscriptionStatus;
	source: SubscriptionSource;
	startedAt: Date;
	periodStart: Date;
	/** The due date. */
	periodEnd: Date;
	autoRenew: boolean;
	cancelAtPeriodEnd: boolean;
	graceUntil: Date | null;
	endedAt: Date | null;
}

export interface Entitlement {
	/** The plan whose limits apply: the live subscription's while it gives access, 'free' otherwise. */
	plan: string;
	/** The live subscription that gives the plan, or null on the free plan. */
	subscription: Subscription | null;
	/** Until when the access is sure (the due date, or the end of the grace), or null on the free plan. */
	until: Date | null;
	/** Days left until `until`, a day begun counting as one; null on the free plan. */
	daysLeft: number | null;
	limits: Limits;
	modules: string[];
	/** Whether the limits are applied (VIGIE_PLAN_LIMITS=on); while they are not, they are only shown. */
	enforced: boolean;
}

export class SubscriptionError extends Error {
	constructor(
		public code: 'unknown_plan' | 'length' | 'provider' | 'other_plan' | 'none' | 'invalid' | 'used'
	) {
		super(code);
	}
}

/** The errors of the SQL functions (their SQLSTATE), as the site names them. */
const SQL_ERRORS: Record<string, SubscriptionError['code']> = {
	VG001: 'unknown_plan',
	VG002: 'length',
	VG003: 'provider',
	VG004: 'other_plan',
	VG005: 'none'
};

function asSubscriptionError(err: unknown): unknown {
	const code = (err as { code?: unknown })?.code;
	return typeof code === 'string' && code in SQL_ERRORS ? new SubscriptionError(SQL_ERRORS[code]) : err;
}

/** Whether the setting asks the limits to be applied: only "on" does (docs/configuration.md). */
export function limitsEnforced(setting: unknown): boolean {
	return (
		String(setting ?? '')
			.trim()
			.toLowerCase() === 'on'
	);
}

/** The limits as the database keeps them, with only the known names and whole numbers of 0 or more. */
export function readLimits(value: unknown): Limits {
	const limits: Limits = {};
	if (!value || typeof value !== 'object' || Array.isArray(value)) return limits;
	for (const name of LIMIT_NAMES) {
		const n = (value as Record<string, unknown>)[name];
		if (typeof n === 'number' && Number.isInteger(n) && n >= 0) limits[name] = n;
	}
	return limits;
}

type SubscriptionRow = {
	id: string;
	plan_code: string;
	status: SubscriptionStatus;
	source: SubscriptionSource;
	started_at: Date;
	current_period_start: Date;
	current_period_end: Date;
	auto_renew: boolean;
	cancel_at_period_end: boolean;
	grace_until: Date | null;
	ended_at: Date | null;
};

export function subscriptionOf(row: SubscriptionRow): Subscription {
	return {
		id: row.id,
		plan: row.plan_code,
		status: row.status,
		source: row.source,
		startedAt: row.started_at,
		periodStart: row.current_period_start,
		periodEnd: row.current_period_end,
		autoRenew: row.auto_renew,
		cancelAtPeriodEnd: row.cancel_at_period_end,
		graceUntil: row.grace_until,
		endedAt: row.ended_at
	};
}

/**
 * Until when a subscription gives access, or null when it gives none. A renewing one goes on a day past its due date,
 * the time for the provider to report the renewal; a failed renewal ('past_due') until the end of its grace.
 */
export function accessUntil(sub: Subscription): Date | null {
	if (sub.status === 'past_due') return sub.graceUntil;
	if (sub.status !== 'active' && sub.status !== 'trialing') return null;
	if (sub.autoRenew && !sub.cancelAtPeriodEnd) return new Date(sub.periodEnd.getTime() + RENEWAL_LEEWAY_MS);
	return sub.periodEnd;
}

/** The plans, by code. */
export async function listPlans(q: Query): Promise<Map<string, Plan>> {
	const rows = await q<{ code: string; rank: number; limits: unknown; modules: string[] }[]>`
		select code, rank, limits, modules from plans order by rank`;
	return new Map(
		rows.map((r) => [
			r.code,
			{ code: r.code, rank: r.rank, limits: readLimits(r.limits), modules: r.modules }
		])
	);
}

/** The live subscription of an account (trialing, active or past due), or null. */
export async function liveSubscription(q: Query, userId: string): Promise<Subscription | null> {
	const [row] = await q<SubscriptionRow[]>`
		select * from subscriptions
		where user_id = ${userId} and status in ('trialing', 'active', 'past_due')`;
	return row ? subscriptionOf(row) : null;
}

/** What the account may do now. `enforced`: whether the limits are applied (the server's setting). */
export async function entitlement(
	q: Query,
	userId: string,
	enforced: boolean,
	now: Date = new Date()
): Promise<Entitlement> {
	const [plans, sub] = await Promise.all([listPlans(q), liveSubscription(q, userId)]);
	const until = sub ? accessUntil(sub) : null;
	const giving = sub && until && until > now && plans.has(sub.plan) ? sub : null;
	const plan = plans.get(giving ? giving.plan : FREE_PLAN) ?? {
		code: FREE_PLAN,
		rank: 0,
		limits: {},
		modules: []
	};
	return {
		plan: plan.code,
		subscription: giving,
		until: giving ? until : null,
		daysLeft: giving && until ? Math.ceil((until.getTime() - now.getTime()) / DAY_MS) : null,
		limits: plan.limits,
		modules: plan.modules,
		enforced
	};
}

/** Whether one more of `name` may be added when the account holds `count` of them already. */
export function mayAdd(ent: Entitlement, name: LimitName, count: number): boolean {
	const limit = ent.limits[name];
	return !ent.enforced || limit === undefined || count < limit;
}

/** Whether the plan of the account opens a module. Every module is open while the limits are not applied. */
export function hasModule(ent: Entitlement, module: string): boolean {
	return !ent.enforced || ent.modules.includes(module);
}

/** Days or months of a plan given to an account by the owner (scripts/subscription.mjs calls the same SQL function). */
export async function give(
	q: Query,
	userId: string,
	plan: string,
	length: { days: number } | { months: number },
	note: string | null = null
): Promise<Subscription> {
	return callGive(q, userId, plan, length, 'manual', 'owner', note);
}

async function callGive(
	q: Query,
	userId: string,
	plan: string,
	length: { days: number } | { months: number },
	source: 'manual' | 'code',
	actor: 'owner' | 'person',
	note: string | null
): Promise<Subscription> {
	const days = 'days' in length ? length.days : null;
	const months = 'months' in length ? length.months : null;
	try {
		const [row] = await q<SubscriptionRow[]>`
			select * from subscription_give(${userId}, ${plan}, ${days}, ${months}, ${source}, ${actor}, ${note})`;
		return subscriptionOf(row);
	} catch (err) {
		throw asSubscriptionError(err);
	}
}

/** Takes days off the subscription given by hand or by a code; it expires when its due date passes now. */
export async function shorten(
	q: Query,
	userId: string,
	days: number,
	note: string | null = null
): Promise<Subscription> {
	try {
		const [row] = await q<SubscriptionRow[]>`
			select * from subscription_shorten(${userId}, ${days}, 'owner', ${note})`;
		return subscriptionOf(row);
	} catch (err) {
		throw asSubscriptionError(err);
	}
}

/** Ends now the subscription given by hand or by a code. */
export async function endGiven(q: Query, userId: string, note: string | null = null): Promise<Subscription> {
	try {
		const [row] = await q<SubscriptionRow[]>`select * from subscription_end(${userId}, 'owner', ${note})`;
		return subscriptionOf(row);
	} catch (err) {
		throw asSubscriptionError(err);
	}
}

// The codes the owner gives (scripts/subscription.mjs makes them): 12 characters of Crockford's base32, 60 bits, shown in
// three groups of four. Only the SHA-256 of the code as below (capitals, no hyphen) is kept.
const CODE_ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const CODE_SHAPE = new RegExp(`^[${CODE_ALPHABET}]{12}$`);

/** What a person typed, as the code it stands for (case, spaces, hyphens and the look-alike characters ignored). */
export function normalizeAccessCode(input: unknown): string | null {
	if (typeof input !== 'string' || input.length > 40) return null;
	const code = input.toUpperCase().replace(/[\s-]/g, '').replace(/O/g, '0').replace(/[IL]/g, '1');
	return CODE_SHAPE.test(code) ? code : null;
}

/**
 * A person uses a code: the days or months it gives are added to their account, once per account. Throws
 * SubscriptionError: 'invalid' for a code unknown, expired, revoked or used up (the same answer for all), 'used' when this
 * account used it already, 'provider' when the account pays through a provider, 'other_plan' when it has another plan.
 */
export async function redeemCode(sql: Sql, userId: string, input: unknown): Promise<Subscription> {
	const code = normalizeAccessCode(input);
	if (!code) throw new SubscriptionError('invalid');
	return sql.begin(async (tx) => {
		const [row] = await tx<{ id: string; plan_code: string; days: number | null; months: number | null }[]>`
			select id, plan_code, days, months from access_codes
			where code_hash = ${digest(code)} and revoked_at is null and expires_at > now() and uses < max_uses
			for update`;
		if (!row) throw new SubscriptionError('invalid');
		const [used] = await tx`
			select 1 from access_code_uses where code_id = ${row.id} and user_id = ${userId}`;
		if (used) throw new SubscriptionError('used');
		const length = row.days !== null ? { days: row.days } : { months: row.months ?? 0 };
		const sub = await callGive(tx, userId, row.plan_code, length, 'code', 'person', null);
		await tx`insert into access_code_uses (code_id, user_id) values (${row.id}, ${userId})`;
		await tx`update access_codes set uses = uses + 1 where id = ${row.id}`;
		return sub;
	});
}

export interface Settled {
	/** Due date passed without renewal: expired. */
	expired: number;
	/** Renewing, but the provider said nothing a day past the due date: past due for the grace. */
	overdue: number;
	/** Past due, and the grace is over: expired. */
	graceOver: number;
}

/**
 * The passing of time, run with the cleaning of the accounts: a subscription that does not renew expires at its due date,
 * one that should renew and was not reported waits OVERDUE_GRACE_DAYS as 'past_due', then expires. Each change goes to
 * the history. The entitlement does not wait for this run: it reads the dates itself.
 */
export async function settleSubscriptions(sql: Sql, now: Date = new Date()): Promise<Settled> {
	const leeway = `${RENEWAL_LEEWAY_MS / 1000} seconds`;
	const grace = `${OVERDUE_GRACE_DAYS} days`;
	return sql.begin(async (tx) => {
		const expired = await tx`
			with changed as (
				update subscriptions set status = 'expired', ended_at = current_period_end, updated_at = now()
				where status in ('trialing', 'active') and (not auto_renew or cancel_at_period_end)
					and current_period_end <= ${now}
				returning id, user_id, current_period_end)
			insert into subscription_events (subscription_id, user_id, kind, actor, period_end)
			select id, user_id, 'expired', 'system', current_period_end from changed`;
		const overdue = await tx`
			with changed as (
				update subscriptions set status = 'past_due',
					grace_until = current_period_end + ${grace}::interval, updated_at = now()
				where status in ('trialing', 'active') and auto_renew and not cancel_at_period_end
					and current_period_end + ${leeway}::interval <= ${now}
				returning id, user_id, current_period_end)
			insert into subscription_events (subscription_id, user_id, kind, actor, period_end, note)
			select id, user_id, 'renewal_overdue', 'system', current_period_end,
				'The provider has not reported the renewal.' from changed`;
		const graceOver = await tx`
			with changed as (
				update subscriptions set status = 'expired', ended_at = grace_until, updated_at = now()
				where status = 'past_due' and grace_until <= ${now}
				returning id, user_id, current_period_end)
			insert into subscription_events (subscription_id, user_id, kind, actor, period_end)
			select id, user_id, 'expired', 'system', current_period_end from changed`;
		return { expired: expired.count, overdue: overdue.count, graceOver: graceOver.count };
	});
}

/** Access codes tried on the account page: 10 an hour for an account (60 bits of code against guessing). */
export const redeemTries = new AddressLimits(10, 3_600_000);

export type SubscriptionEventKind =
	| 'started'
	| 'extended'
	| 'shortened'
	| 'renewed'
	| 'payment_failed'
	| 'renewal_overdue'
	| 'cancel_requested'
	| 'resumed'
	| 'canceled'
	| 'expired'
	| 'refunded'
	| 'replaced';

export type SubscriptionEventActor = 'system' | 'owner' | 'provider' | 'person';

export interface SubscriptionEvent {
	id: number;
	kind: SubscriptionEventKind;
	actor: SubscriptionEventActor;
	days: number | null;
	months: number | null;
	periodEnd: Date | null;
	amountCents: number | null;
	currency: string | null;
	note: string | null;
	at: Date;
}

/** Recent history of an account's subscriptions, newest first. */
export async function listSubscriptionEvents(
	q: Query,
	userId: string,
	limit = 50
): Promise<SubscriptionEvent[]> {
	const rows = await q<
		{
			id: string | number;
			kind: SubscriptionEventKind;
			actor: SubscriptionEventActor;
			days: number | null;
			months: number | null;
			period_end: Date | null;
			amount_cents: number | null;
			currency: string | null;
			note: string | null;
			at: Date;
		}[]
	>`
		select id, kind, actor, days, months, period_end, amount_cents, currency, note, at
		from subscription_events
		where user_id = ${userId}
		order by at desc, id desc
		limit ${limit}`;
	return rows.map((r) => ({
		id: Number(r.id),
		kind: r.kind,
		actor: r.actor,
		days: r.days,
		months: r.months,
		periodEnd: r.period_end,
		amountCents: r.amount_cents,
		currency: r.currency,
		note: r.note,
		at: r.at
	}));
}

/** Whether at least one active price is configured (no "Subscribe" button while payment is closed). */
export async function hasActivePrices(q: Query): Promise<boolean> {
	const [row] = await q<{ ok: boolean }[]>`select exists (select 1 from prices where active) as ok`;
	return Boolean(row?.ok);
}

/** What the database keeps about a person's subscriptions, for the export of the account. */
export async function exportSubscriptions(q: Query, userId: string): Promise<Record<string, unknown>> {
	return {
		subscriptions: await q`
			select plan_code as plan, status, source, started_at, current_period_start, current_period_end, auto_renew,
				cancel_at_period_end, canceled_at, grace_until, ended_at
			from subscriptions where user_id = ${userId} order by started_at`,
		subscription_history: await q`
			select at, kind, actor, days, months, period_end, amount_cents, currency, note
			from subscription_events where user_id = ${userId} order by at, id`,
		payments: await q`
			select provider, status, amount_cents, tax_cents, currency, period_start, period_end, paid_at, refunded_at
			from payments where user_id = ${userId} order by paid_at`,
		access_codes_used: await q`
			select u.used_at, c.plan_code as plan, c.days, c.months,
				'The code itself is not kept, only a fingerprint.' as note
			from access_code_uses u join access_codes c on c.id = u.code_id
			where u.user_id = ${userId} order by u.used_at`
	};
}
