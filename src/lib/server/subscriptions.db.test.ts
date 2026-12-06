// Subscriptions against a real schema (every migration applied to PGlite, reached through the PostgreSQL protocol like the
// site does): the plans of 30/11/2026, the entitlement, days and months given and taken off, the codes, the passing of
// the due dates, a fake payment provider playing a whole year, the owner's script, the export, the deletion and the way
// back of 015.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { newAccessCode, parseLength, run, showAccessCode } from '../../../scripts/subscription.mjs';
import { cleanUp, deleteUser, exportUser } from './accounts';
import { applyBillingEvent, providerSubscription, type BillingEvent } from './billing';
import {
	accessUntil,
	endGiven,
	entitlement,
	give,
	hasModule,
	limitsEnforced,
	liveSubscription,
	mayAdd,
	normalizeAccessCode,
	OVERDUE_GRACE_DAYS,
	readLimits,
	redeemCode,
	settleSubscriptions,
	shorten,
	SubscriptionError
} from './subscriptions';

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');
const DAY = 86_400_000;
/** A span in days, rounded: a day across a change of the clocks lasts 23 or 25 hours in the database's time zone. */
const days = (ms: number) => Math.round(ms / DAY);

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;

async function freePort(): Promise<number> {
	return new Promise((resolve, reject) => {
		const probe = createServer();
		probe.once('error', reject);
		probe.listen(0, '127.0.0.1', () => {
			const { port } = probe.address() as { port: number };
			probe.close(() => resolve(port));
		});
	});
}

async function user(name: string): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into users (id, name) values (gen_random_uuid(), ${name}) returning id`;
	return row.id;
}

async function history(userId: string): Promise<string[]> {
	const rows = await sql<{ kind: string }[]>`
		select kind from subscription_events where user_id = ${userId} order by at, id`;
	return rows.map((r) => r.kind);
}

/** Moves the dates of an account's live subscription back by `days`, as if that time had passed. */
async function age(userId: string, days: number): Promise<void> {
	const span = `${days} days`;
	await sql`
		update subscriptions set started_at = started_at - ${span}::interval,
			current_period_start = current_period_start - ${span}::interval,
			current_period_end = current_period_end - ${span}::interval,
			grace_until = grace_until - ${span}::interval
		where user_id = ${userId} and status in ('trialing', 'active', 'past_due')`;
}

async function makeCode(args: string[]): Promise<string> {
	const lines: string[] = [];
	await run(sql, ['--code', ...args], (l: string) => lines.push(l));
	return lines[0];
}

async function rejects(p: Promise<unknown>, code: SubscriptionError['code']): Promise<void> {
	await expect(p).rejects.toSatisfy((e) => e instanceof SubscriptionError && e.code === code);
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

describe('the plans', () => {
	it('are those of 30/11/2026 + routes: one place, two beaches, two ski areas and one route without a subscription', async () => {
		const plans = await sql<
			{ code: string; limits: unknown; modules: string[] }[]
		>`select code, limits, modules from plans order by rank`;
		expect(plans.map((p) => p.code)).toEqual(['free', 'member']);
		expect(readLimits(plans[0].limits)).toEqual({ places: 1, beaches: 2, ski_areas: 2, routes: 1 });
		expect(readLimits(plans[1].limits)).toEqual({});
		expect(plans[1].modules).toEqual(expect.arrayContaining(['route_alerts', 'route_window_30m']));
	});

	it('read only the known limits, as whole numbers of 0 or more', () => {
		expect(readLimits({ places: 3, beaches: -1, ski_areas: 1.5, other: 4 })).toEqual({ places: 3 });
		expect(readLimits(null)).toEqual({});
		expect(readLimits([1, 2])).toEqual({});
	});

	it('are applied only when the server says "on"', () => {
		expect(limitsEnforced('on')).toBe(true);
		expect(limitsEnforced(' ON ')).toBe(true);
		for (const v of ['', 'off', 'yes', '1', 'true', undefined, null]) expect(limitsEnforced(v)).toBe(false);
	});
});

describe('the entitlement', () => {
	it('is the free plan for an account without a subscription, its limits shown but not applied by default', async () => {
		const u = await user('free');
		const ent = await entitlement(sql, u, false);
		expect(ent).toMatchObject({
			plan: 'free',
			subscription: null,
			until: null,
			daysLeft: null,
			enforced: false
		});
		expect(ent.limits).toEqual({ places: 1, beaches: 2, ski_areas: 2, routes: 1 });
		expect(mayAdd(ent, 'places', 5)).toBe(true);
		expect(mayAdd(ent, 'routes', 5)).toBe(true);
		expect(hasModule(ent, 'surf')).toBe(true);
		expect(hasModule(ent, 'route_alerts')).toBe(true);
	});

	it('applies the limits when the server asks it', async () => {
		const u = await user('free-enforced');
		const ent = await entitlement(sql, u, true);
		expect(mayAdd(ent, 'places', 0)).toBe(true);
		expect(mayAdd(ent, 'places', 1)).toBe(false);
		expect(mayAdd(ent, 'beaches', 1)).toBe(true);
		expect(mayAdd(ent, 'beaches', 2)).toBe(false);
		expect(mayAdd(ent, 'routes', 0)).toBe(true);
		expect(mayAdd(ent, 'routes', 1)).toBe(false);
		expect(hasModule(ent, 'surf')).toBe(false);
		expect(hasModule(ent, 'route_alerts')).toBe(false);
		expect(hasModule(ent, 'route_window_30m')).toBe(false);
	});

	it('gives the plan of a live subscription until its due date, then the free plan even before it is settled', async () => {
		const u = await user('member');
		await give(sql, u, 'member', { days: 10 });
		const now = new Date();
		const ent = await entitlement(sql, u, true, now);
		expect(ent.plan).toBe('member');
		expect(ent.daysLeft).toBe(10);
		expect(ent.limits).toEqual({});
		expect(mayAdd(ent, 'places', 50)).toBe(true);
		expect(mayAdd(ent, 'routes', 50)).toBe(true);
		expect(hasModule(ent, 'route_alerts')).toBe(true);
		expect(hasModule(ent, 'route_window_30m')).toBe(true);
		const later = await entitlement(sql, u, true, new Date(now.getTime() + 11 * DAY));
		expect(later).toMatchObject({ plan: 'free', subscription: null });
	});
});

describe('days and months given by the owner', () => {
	it('start now, then extend from the due date, and every change is in the history', async () => {
		const u = await user('given');
		const first = await give(sql, u, 'member', { days: 10 }, 'test');
		expect(first).toMatchObject({ plan: 'member', status: 'active', source: 'manual', autoRenew: false });
		expect(days(first.periodEnd.getTime() - first.periodStart.getTime())).toBe(10);
		const second = await give(sql, u, 'member', { days: 5 });
		expect(second.id).toBe(first.id);
		expect(days(second.periodEnd.getTime() - first.periodEnd.getTime())).toBe(5);
		expect(await history(u)).toEqual(['started', 'extended']);
		const [note] =
			await sql`select note, actor, days from subscription_events where user_id = ${u} order by id limit 1`;
		expect(note).toMatchObject({ note: 'test', actor: 'owner', days: 10 });
	});

	it('count months as months of the calendar', async () => {
		const u = await user('months');
		await give(sql, u, 'member', { months: 1 });
		const [row] = await sql`
			select current_period_end = current_period_start + interval '1 month' as calendar
			from subscriptions where user_id = ${u}`;
		expect(row.calendar).toBe(true);
	});

	it('extend from now when the due date has passed and nothing settled it yet', async () => {
		const u = await user('late');
		await give(sql, u, 'member', { days: 3 });
		await age(u, 5);
		const sub = await give(sql, u, 'member', { days: 4 });
		expect(days(sub.periodEnd.getTime() - Date.now())).toBe(4);
	});

	it('refuse a length that is not days or months, an unknown plan and another plan than the live one', async () => {
		const u = await user('refused');
		await rejects(give(sql, u, 'member', { days: 0 }), 'length');
		await rejects(give(sql, u, 'gold', { days: 3 }), 'unknown_plan');
		await give(sql, u, 'member', { days: 3 });
		await sql`insert into plans (code, rank) values ('patron', 20)`;
		await rejects(give(sql, u, 'patron', { days: 3 }), 'other_plan');
		await sql`delete from plans where code = 'patron'`;
	});

	it('can be shortened, and expire when the due date passes now', async () => {
		const u = await user('shortened');
		await give(sql, u, 'member', { days: 10 });
		const sub = await shorten(sql, u, 4);
		expect(days(sub.periodEnd.getTime() - sub.periodStart.getTime())).toBe(6);
		const gone = await shorten(sql, u, 30);
		expect(gone.status).toBe('expired');
		expect(await liveSubscription(sql, u)).toBeNull();
		expect(await history(u)).toEqual(['started', 'shortened', 'shortened', 'expired']);
		await rejects(shorten(sql, u, 1), 'none');
	});

	it('can be ended now', async () => {
		const u = await user('ended');
		await give(sql, u, 'member', { months: 2 });
		const sub = await endGiven(sql, u, 'test');
		expect(sub.status).toBe('canceled');
		expect((await entitlement(sql, u, true)).plan).toBe('free');
		await rejects(endGiven(sql, u), 'none');
	});
});

describe('the codes', () => {
	it('are written for a hand: twelve characters in three groups, misread letters forgiven', () => {
		const code = newAccessCode();
		expect(code).toMatch(/^[0-9A-HJKMNP-TV-Z]{12}$/);
		expect(showAccessCode(code)).toMatch(/^.{4}-.{4}-.{4}$/);
		expect(normalizeAccessCode(showAccessCode(code).toLowerCase())).toBe(code);
		expect(normalizeAccessCode('oooo-iiii-llll')).toBe('000011111111');
		expect(normalizeAccessCode('ABCD-EFGH')).toBeNull();
		expect(normalizeAccessCode(42)).toBeNull();
	});

	it('give their days once per account, up to their number of uses', async () => {
		const shown = await makeCode(['30d', '--uses', '2', 'family']);
		const [a, b, c] = [await user('code-a'), await user('code-b'), await user('code-c')];
		const sub = await redeemCode(sql, a, shown.toLowerCase());
		expect(sub).toMatchObject({ plan: 'member', source: 'code' });
		expect(days(sub.periodEnd.getTime() - sub.periodStart.getTime())).toBe(30);
		await rejects(redeemCode(sql, a, shown), 'used');
		await redeemCode(sql, b, shown);
		await rejects(redeemCode(sql, c, shown), 'invalid');
		const [row] = await sql`select uses, max_uses, note from access_codes order by created_at desc limit 1`;
		expect(row).toMatchObject({ uses: 2, max_uses: 2, note: 'family' });
		const [event] = await sql`select actor, note from subscription_events where user_id = ${a}`;
		expect(event).toEqual({ actor: 'person', note: null });
	});

	it('add their months to what an account was given before', async () => {
		const u = await user('code-adds');
		const before = await give(sql, u, 'member', { days: 10 });
		const after = await redeemCode(sql, u, await makeCode(['1m']));
		expect(after.id).toBe(before.id);
		expect(after.periodEnd.getTime()).toBeGreaterThan(before.periodEnd.getTime() + 27 * DAY);
	});

	it('answer the same for a wrong, an expired and a revoked code', async () => {
		const u = await user('code-bad');
		await rejects(redeemCode(sql, u, 'ABCD-EFGH-JKMN'), 'invalid');
		await rejects(redeemCode(sql, u, 'not a code'), 'invalid');
		const expired = await makeCode(['7d']);
		await sql`update access_codes set expires_at = now() - interval '1 minute'
			where id = (select id from access_codes order by created_at desc limit 1)`;
		await rejects(redeemCode(sql, u, expired), 'invalid');
		const revoked = await makeCode(['7d']);
		const [last] = await sql`select id from access_codes order by created_at desc limit 1`;
		await run(sql, ['--revoke-code', last.id], () => {});
		await rejects(redeemCode(sql, u, revoked), 'invalid');
		expect(await liveSubscription(sql, u)).toBeNull();
	});

	it('are forgotten 90 days after they ended', async () => {
		await makeCode(['7d', 'old']);
		await sql`update access_codes set expires_at = now() - interval '91 days' where note = 'old'`;
		await cleanUp(sql);
		expect(await sql`select 1 from access_codes where note = 'old'`).toHaveLength(0);
	});
});

describe('the passing of time', () => {
	it('expires a subscription that does not renew at its due date', async () => {
		const u = await user('settle-expire');
		await give(sql, u, 'member', { days: 2 });
		await age(u, 3);
		const settled = await settleSubscriptions(sql);
		expect(settled.expired).toBeGreaterThanOrEqual(1);
		expect(await liveSubscription(sql, u)).toBeNull();
		expect((await history(u)).at(-1)).toBe('expired');
	});

	it('waits for a renewal the provider did not report, then expires it after the grace', async () => {
		const u = await user('settle-overdue');
		const now = Date.now();
		await applyBillingEvent(sql, 'stripe', {
			type: 'started',
			eventId: 'evt-overdue-1',
			subscriptionId: 'sub-overdue',
			userId: u,
			plan: 'member',
			periodStart: new Date(now - 30 * DAY),
			periodEnd: new Date(now - 2 * DAY),
			autoRenew: true
		});
		const sub = (await liveSubscription(sql, u))!;
		expect(accessUntil(sub)!.getTime()).toBe(sub.periodEnd.getTime() + DAY);
		await settleSubscriptions(sql);
		const waiting = (await liveSubscription(sql, u))!;
		expect(waiting.status).toBe('past_due');
		expect(days(waiting.graceUntil!.getTime() - waiting.periodEnd.getTime())).toBe(OVERDUE_GRACE_DAYS);
		expect((await entitlement(sql, u, true)).plan).toBe('member');
		await settleSubscriptions(sql, new Date(now + OVERDUE_GRACE_DAYS * DAY));
		expect(await liveSubscription(sql, u)).toBeNull();
		expect(await history(u)).toEqual(['started', 'renewal_overdue', 'expired']);
	});
});

describe('a fake payment provider', () => {
	const start = new Date('2027-01-01T10:00:00Z');
	const month = (n: number) => new Date(Date.UTC(2027, n, 1, 10));
	const pay = (id: string, n: number, succeeded = true) => ({
		id,
		amountCents: 200,
		taxCents: 33,
		currency: 'EUR',
		succeeded,
		periodStart: month(n),
		periodEnd: month(n + 1),
		paidAt: month(n)
	});

	it('plays a year: start, renewals, a failed payment and its recovery, a stop asked, the end', async () => {
		const u = await user('paying');
		const ev = async (e: BillingEvent) => applyBillingEvent(sql, 'paddle', e);
		const id = 'sub-paying';
		expect(
			await ev({
				type: 'started',
				eventId: 'e1',
				subscriptionId: id,
				userId: u,
				plan: 'member',
				customerId: 'cus-1',
				periodStart: start,
				periodEnd: month(1),
				autoRenew: true,
				payment: pay('pay-0', 0)
			})
		).toBe('applied');
		expect(
			await ev({
				type: 'started',
				eventId: 'e1',
				subscriptionId: id,
				userId: u,
				plan: 'member',
				periodStart: start,
				periodEnd: month(1),
				autoRenew: true
			})
		).toBe('repeated');
		expect(
			await ev({
				type: 'renewed',
				eventId: 'e2',
				subscriptionId: id,
				periodStart: month(1),
				periodEnd: month(2),
				payment: pay('pay-1', 1)
			})
		).toBe('applied');
		const graceUntil = new Date(month(2).getTime() + 7 * DAY);
		expect(
			await ev({
				type: 'payment_failed',
				eventId: 'e3',
				subscriptionId: id,
				graceUntil,
				payment: pay('pay-2a', 2)
			})
		).toBe('applied');
		let sub = (await providerSubscription(sql, 'paddle', id))!;
		expect(sub).toMatchObject({ status: 'past_due', autoRenew: true });
		expect((await entitlement(sql, u, true, new Date(month(2).getTime() + 2 * DAY))).plan).toBe('member');
		expect((await entitlement(sql, u, true, new Date(month(2).getTime() + 8 * DAY))).plan).toBe('free');
		expect(
			await ev({
				type: 'renewed',
				eventId: 'e4',
				subscriptionId: id,
				periodStart: month(2),
				periodEnd: month(3),
				payment: pay('pay-2b', 2)
			})
		).toBe('applied');
		sub = (await providerSubscription(sql, 'paddle', id))!;
		expect(sub).toMatchObject({ status: 'active', graceUntil: null });
		expect(await ev({ type: 'cancel_requested', eventId: 'e5', subscriptionId: id })).toBe('applied');
		expect(await ev({ type: 'resumed', eventId: 'e6', subscriptionId: id })).toBe('applied');
		expect(await ev({ type: 'cancel_requested', eventId: 'e7', subscriptionId: id })).toBe('applied');
		sub = (await providerSubscription(sql, 'paddle', id))!;
		expect(sub).toMatchObject({ cancelAtPeriodEnd: true, autoRenew: false });
		expect(accessUntil(sub)!.getTime()).toBe(month(3).getTime());
		await settleSubscriptions(sql, month(3));
		expect((await providerSubscription(sql, 'paddle', id))!.status).toBe('expired');
		expect(await history(u)).toEqual([
			'started',
			'renewed',
			'payment_failed',
			'renewed',
			'cancel_requested',
			'resumed',
			'cancel_requested',
			'expired'
		]);
		const payments =
			await sql`select status from payments where user_id = ${u} order by paid_at, provider_payment_id`;
		expect(payments.map((p) => p.status)).toEqual(['succeeded', 'succeeded', 'failed', 'succeeded']);
	});

	it('replaces days given by hand, refuses a second paid subscription, and is never changed by the owner', async () => {
		const u = await user('given-then-paid');
		await give(sql, u, 'member', { days: 20 });
		const started: BillingEvent = {
			type: 'started',
			eventId: 'g1',
			subscriptionId: 'sub-g',
			userId: u,
			plan: 'member',
			periodStart: new Date(),
			periodEnd: new Date(Date.now() + 30 * DAY),
			autoRenew: true
		};
		expect(await applyBillingEvent(sql, 'stripe', started)).toBe('applied');
		expect(await history(u)).toEqual(['started', 'replaced', 'started']);
		expect((await liveSubscription(sql, u))!.source).toBe('stripe');
		expect(
			await applyBillingEvent(sql, 'google_play', { ...started, eventId: 'g2', subscriptionId: 'play-g' })
		).toBe('conflict');
		await rejects(give(sql, u, 'member', { days: 5 }), 'provider');
		await rejects(shorten(sql, u, 5), 'provider');
		await rejects(endGiven(sql, u), 'provider');
		await rejects(redeemCode(sql, u, await makeCode(['7d'])), 'provider');
	});

	it('ends early as canceled, records a refund, and answers "unknown" for a subscription it never started', async () => {
		const u = await user('refunded');
		const now = Date.now();
		await applyBillingEvent(sql, 'stripe', {
			type: 'started',
			eventId: 'r1',
			subscriptionId: 'sub-r',
			userId: u,
			plan: 'member',
			periodStart: new Date(now),
			periodEnd: new Date(now + 365 * DAY),
			autoRenew: true,
			payment: { id: 'pay-r', amountCents: 2000, currency: 'EUR', succeeded: true }
		});
		expect(
			await applyBillingEvent(sql, 'stripe', {
				type: 'refunded',
				eventId: 'r2',
				subscriptionId: 'sub-r',
				paymentId: 'pay-r',
				amountCents: 2000,
				currency: 'EUR'
			})
		).toBe('applied');
		expect(
			await applyBillingEvent(sql, 'stripe', {
				type: 'ended',
				eventId: 'r3',
				subscriptionId: 'sub-r',
				at: new Date(now + DAY)
			})
		).toBe('applied');
		expect((await providerSubscription(sql, 'stripe', 'sub-r'))!.status).toBe('canceled');
		const [p] = await sql`select status, refunded_at from payments where provider_payment_id = 'pay-r'`;
		expect(p.status).toBe('refunded');
		expect(p.refunded_at).not.toBeNull();
		expect(
			await applyBillingEvent(sql, 'stripe', {
				type: 'renewed',
				eventId: 'x1',
				subscriptionId: 'nope',
				periodStart: new Date(),
				periodEnd: new Date(now + DAY)
			})
		).toBe('unknown');
	});
});

describe('the owner’s script', () => {
	const lines: string[] = [];
	const out = (l: string) => lines.push(l);

	it('reads lengths as days, months or years', () => {
		expect(parseLength('15d')).toEqual({ days: 15 });
		expect(parseLength('3M')).toEqual({ months: 3 });
		expect(parseLength('1y')).toEqual({ months: 12 });
		for (const bad of ['0d', '3w', 'd', '', undefined, '12345d']) expect(parseLength(bad)).toBeNull();
	});

	it('gives, shows, lists and ends with the same functions as the site', async () => {
		const u = await user('scripted');
		lines.length = 0;
		await run(sql, ['--give', u, '2m', 'for', 'the', 'parents'], out);
		expect(lines[0]).toMatch(/^scripted: member active from manual, due .* \(\d+ day\(s\) left\)$/);
		lines.length = 0;
		await run(sql, ['--show', u], out);
		expect(lines[1]).toContain('started (member, manual, by owner) +2 month(s)');
		expect(lines[1]).toContain('"for the parents"');
		lines.length = 0;
		await run(sql, ['--list'], out);
		expect(lines.some((l) => l.startsWith(u) && l.includes('member active'))).toBe(true);
		await run(sql, ['--end', u], () => {});
		expect((await entitlement(sql, u, true)).plan).toBe('free');
	});

	it('changes the limits of a plan', async () => {
		lines.length = 0;
		await run(sql, ['--set-plan', 'free', 'places=2', 'beaches=none', 'modules=surf,sky'], out);
		expect(lines[0]).toBe('free  rank 0  places=2 beaches=none ski_areas=2 routes=1  modules=surf,sky');
		await run(sql, ['--set-plan', 'free', 'places=1', 'beaches=2', 'modules='], () => {});
		const [free] = await sql`select limits, modules from plans where code = 'free'`;
		expect(readLimits(free.limits)).toEqual({ places: 1, beaches: 2, ski_areas: 2, routes: 1 });
		expect(free.modules).toEqual([]);
	});

	it('says what is wrong in words, and never touches a paid subscription', async () => {
		const u = await user('script-errors');
		await expect(run(sql, ['--give', u, '3w'], () => {})).rejects.toThrow('give a length');
		await expect(run(sql, ['--give', 'nobody', '3d'], () => {})).rejects.toThrow('give an account id');
		await expect(run(sql, ['--end', u], () => {})).rejects.toThrow('no live subscription');
		await expect(run(sql, ['--set-plan', 'free', 'colour=red'], () => {})).rejects.toThrow('unknown limit');
		await expect(run(sql, ['--nothing'], () => {})).rejects.toThrow('usage');
		await applyBillingEvent(sql, 'stripe', {
			type: 'started',
			eventId: 's1',
			subscriptionId: 'sub-s',
			userId: u,
			plan: 'member',
			periodStart: new Date(),
			periodEnd: new Date(Date.now() + 30 * DAY),
			autoRenew: true
		});
		await expect(run(sql, ['--give', u, '3d'], () => {})).rejects.toThrow('pays through a provider');
	});

	it('lists the codes without the codes themselves', async () => {
		const shown = await makeCode(['6m', '--uses', '5', '--valid-days', '30', 'newsletter']);
		lines.length = 0;
		await run(sql, ['--codes'], out);
		const text = lines.join('\n');
		expect(text).toContain('6 month(s) of member  used 0/5');
		expect(text).toContain('"newsletter"');
		expect(text).not.toContain(shown);
		expect(text).not.toContain(shown.replaceAll('-', ''));
	});
});

describe('the account', () => {
	it('exports its subscriptions, history and payments, and its deletion keeps only an anonymous payment', async () => {
		const u = await user('exported');
		await give(sql, u, 'member', { days: 9 }, 'thanks');
		await applyBillingEvent(sql, 'stripe', {
			type: 'started',
			eventId: 'x-started',
			subscriptionId: 'sub-x',
			userId: u,
			plan: 'member',
			periodStart: new Date(),
			periodEnd: new Date(Date.now() + 30 * DAY),
			autoRenew: true,
			payment: { id: 'pay-x', amountCents: 300, currency: 'EUR', succeeded: true }
		});
		const exported = await exportUser(sql, u);
		expect(exported.subscriptions).toHaveLength(2);
		expect((exported.subscription_history as unknown[]).length).toBe(3);
		expect(exported.payments).toHaveLength(1);
		await deleteUser(sql, u);
		expect(await sql`select 1 from subscriptions where user_id = ${u}`).toHaveLength(0);
		expect(await sql`select 1 from subscription_events where user_id = ${u}`).toHaveLength(0);
		const [payment] =
			await sql`select user_id, subscription_id from payments where provider_payment_id = 'pay-x'`;
		expect(payment).toEqual({ user_id: null, subscription_id: null });
	});
});

describe('the way back of 015', () => {
	it('is kept out of the loader, drops the tables and functions, and the migration can be applied again', async () => {
		const loader = readFileSync(join(import.meta.dirname, 'db.ts'), 'utf-8');
		expect(loader).not.toContain('down/');
		await sql.unsafe(read('down', '015_subscriptions.down.sql'));
		for (const t of ['plans', 'prices', 'subscriptions', 'subscription_events', 'payments', 'access_codes'])
			expect((await sql`select to_regclass(${t}) as t`)[0].t).toBeNull();
		expect(await sql`select 1 from pg_proc where proname like 'subscription_%'`).toHaveLength(0);
		expect(await sql`select id from schema_migrations where id = '015_subscriptions'`).toHaveLength(0);
		await sql.unsafe(read('015_subscriptions.sql'));
		expect((await sql`select count(*)::int as n from plans`)[0].n).toBe(2);
	});
});
