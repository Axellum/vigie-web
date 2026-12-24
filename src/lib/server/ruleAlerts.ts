// How the alerts Vigie calculates (rainAlerts.ts, gustAlerts.ts, auroraAlerts.ts, spotAlerts.ts) are told, whatever their kind.
// A run decides in one transaction: there, the notification is queued in the outbox and the history written, both or neither.
// It is pushed after that transaction, by the same loop as the official warnings (dispatchDeliveries, notify.ts), which writes
// what became of it. A database lost while a run is under way, or while the push leaves, neither sends it twice nor loses it.
import type postgres from 'postgres';
import type { Lang } from '#lib/i18n.js';
import type { Query } from './db';
import { fcmEnabled } from './fcm';
import { inQuietHours } from './notify';
import { webPushEnabled } from './push';
import { ruleWords, type KeptNews, type RuleTag, type Said } from './ruleWords';

/** The notifications of the alerts on criteria an owner gets at most in 24 hours, whatever their kind (a proposal, to be
 *  measured in lot 5). */
export const ALERTS_PER_DAY = 6;

/** 'pending': queued, not sent yet. */
export type RuleOutcome = 'sent' | 'quiet' | 'capped' | 'none' | 'failed' | 'pending';

/** Who a rule belongs to: an account, or a device of the app (one of the two). */
export interface RuleOwner {
	user_id: string | null;
	device_id: string | null;
	lang: Lang;
	quiet_hours: boolean;
	time_zone: string | null;
}

/** What one rule tells: a line of its history. */
export interface ToldEvent {
	ruleId: string;
	kind: string;
	/** The start of what is told, its end, and its amount (the km/h, the kg/m², the cm or the %; the mm/h of a rain apart). */
	eventUtc: number;
	endUtc?: number | null;
	amount?: number | null;
	maxMmH?: number | null;
	source: string | null;
	readUtc: number;
}

/** The point of a rule's place, for a device of the app: it opens there. */
export const pointOf = (rule: { device_id: string | null; lat: number; lon: number }): string | undefined =>
	rule.device_id ? `${rule.lat},${rule.lon}` : undefined;

const DAY_MS = 86_400_000;
const STEP_MS = 5 * 60_000;
/** A push that fails is tried again for this long at most: its words name a day ("tomorrow") and a reading. */
const RETRY_MAX_MS = 2 * 3_600_000;

/** The notifications an owner was sent, or has waiting, in the 24 hours before `now` (the rows of one share `told_at`), but for
 *  those that a new one `replaces` and that no phone of the account has yet. */
export async function sentInADay(
	tx: Query,
	owner: { user_id: string | null; device_id: string | null },
	now: Date,
	replaces: string[] = []
): Promise<number> {
	const whose = owner.user_id ? tx`user_id = ${owner.user_id}` : tx`device_id = ${owner.device_id}`;
	const [{ n }] = await tx<{ n: number }[]>`
		select count(distinct told_at)::int as n from alert_events
		where ${whose} and outcome in ('sent', 'pending') and told_at > ${new Date(now.getTime() - DAY_MS)}
			and (outcome = 'sent' or delivery_id is null or delivery_id <> all(${replaces}::uuid[]))`;
	return n;
}

/**
 * Until when a push that fails is tried again: while what it tells is ahead (`until`, epoch seconds; null when it has no known
 * end), at most two hours, at least five minutes; not into the quiet hours of who has them, unless the rule wakes them.
 */
export function triedUntil(at: Date, until: number | null, quietZone: string | null | false): Date {
	const least = at.getTime() + STEP_MS;
	let last = Math.max(least, Math.min(at.getTime() + RETRY_MAX_MS, (until ?? Infinity) * 1000));
	while (quietZone !== false && last > least && inQuietHours(quietZone, new Date(last))) last -= STEP_MS;
	return new Date(Math.max(least, last));
}

/** Whether a notification can reach the owner now: the app's messages are on, or the account has a device. */
async function reachable(tx: Query, owner: RuleOwner): Promise<boolean> {
	if (!owner.user_id) return fcmEnabled();
	const [{ there }] = await tx<{ there: boolean }[]>`
		select exists (
			select 1 from push_subscriptions
			where user_id = ${owner.user_id}
				and ((endpoint is not null and ${webPushEnabled()}) or (fcm_token is not null and ${fcmEnabled()}))
		) as there`;
	return there;
}

/** What one rule of an owner tells, as a run found it. */
export interface RuleNews<K extends RuleTag> {
	event: ToldEvent;
	/** The end of its news: `triedUntil`. */
	until: number | null;
	/** The rule asks to wake the person: the quiet hours do not end its tries. */
	wakes?: boolean;
	/** What the words of its kind need. */
	said: Said[K];
}

/**
 * Tells an owner what its rules found, in one notification: queued, or kept only in the history (the quiet hours, the ceiling of
 * the day, no device). In the transaction that writes the state of the rules. A notification of the same tag that could not
 * leave yet goes; what it told of other rules, and is still ahead, is told in the new one.
 */
export async function tellOwner<K extends RuleTag>(
	tx: Query,
	owner: RuleOwner,
	what: {
		at: Date;
		/** The quiet hours keep it silent. */
		quiet?: boolean;
		tag: K;
		news: RuleNews<K>[];
	}
): Promise<RuleOutcome> {
	const { at, tag } = what;
	const nowS = Math.floor(at.getTime() / 1000);
	const recipient = owner.user_id ? `u:${owner.user_id}` : `d:${owner.device_id}`;
	const waiting = await tx<{ id: string; news: KeptNews<K>[] | null }[]>`
		select id, payload -> 'news' as news from notification_deliveries
		where recipient_key = ${recipient} and from_rule and tag = ${tag} and status = 'pending'
		order by created_at desc
		for update`;
	// A rule removed since the run read it (its device forgotten, its place gone) tells nothing. The others are held: the run
	// has just written them.
	const held = await tx<{ id: string }[]>`
		select id from alert_rules where id = any(${what.news.map((n) => n.event.ruleId)}::uuid[])`;
	const found = what.news.filter((n) => held.some((r) => r.id === n.event.ruleId));
	const events = found.map((n) => n.event);
	if (!events.length) return 'none';
	const replaced = waiting.map((w) => w.id);
	const outcome: RuleOutcome = what.quiet
		? 'quiet'
		: (await sentInADay(tx, owner, at, replaced)) >= ALERTS_PER_DAY
			? 'capped'
			: (await reachable(tx, owner))
				? 'pending'
				: 'none';
	let delivery: string | null = null;
	if (outcome === 'pending') {
		const news: KeptNews<K>[] = found.map(({ event, until, wakes, said }) => ({
			ruleId: event.ruleId,
			eventUtc: event.eventUtc,
			at: nowS,
			last: Math.floor(
				triedUntil(at, until, owner.quiet_hours && !wakes && owner.time_zone).getTime() / 1000
			),
			said
		}));
		// One line for each rule, the newest. One that was removed is left out as it leaves (notify.ts).
		for (const n of waiting.flatMap((w) => w.news ?? []))
			if (n.last > nowS && !news.some((k) => k.ruleId === n.ruleId)) news.push(n);
		const kept = news.slice(found.length);
		const to = { lang: owner.lang, time_zone: owner.time_zone };
		const message = ruleWords(tag, { ...to, app: !!owner.device_id }, news, nowS);
		// Never red: YELLOW is the channel of the other alerts on the phone.
		[{ id: delivery }] = await tx<{ id: string }[]>`
			insert into notification_deliveries (
				user_id, device_id, recipient_key, alert_key, level, title, body, url, tag, place, payload, from_rule,
				next_retry_at, expires_at, created_at, updated_at
			)
			values (
				${owner.user_id}, ${owner.device_id}, ${recipient}, ${`rule:${message.kind}:${at.getTime()}`}, 'YELLOW',
				${message.title}, ${message.body}, ${message.url}, ${tag}, ${message.place ?? null},
				${tx.json({ to, news } as unknown as postgres.JSONValue)}, true, ${at},
				${new Date(Math.max(...news.map((n) => n.last)) * 1000)}, ${at}, ${at}
			)
			returning id`;
		// Told now, with the others: it counts once in the day. One that a phone of the account already has keeps its time.
		for (const { ruleId, eventUtc } of kept)
			await tx`
				update alert_events
				set delivery_id = ${delivery}, told_at = case when outcome = 'pending' then ${at} else told_at end
				where rule_id = ${ruleId} and event_utc = ${new Date(eventUtc * 1000)} and outcome in ('pending', 'sent')`;
		if (replaced.length) {
			await tx`
				update notification_deliveries set status = 'cancelled', updated_at = ${at}, last_error = 'superseded'
				where id = any(${replaced}::uuid[])`;
			await tx`
				update alert_events set outcome = 'failed'
				where delivery_id = any(${replaced}::uuid[]) and outcome = 'pending'`;
		}
	}
	const time = (s: number | null | undefined) => (s == null ? null : new Date(s * 1000));
	for (const e of events)
		// An event told before under the same start stays as it was told, unless it is told again.
		await tx`
			insert into alert_events (rule_id, user_id, device_id, kind, event_utc, event_end_utc, amount, max_mm_h, source,
				read_utc, told_at, outcome, delivery_id)
			values (${e.ruleId}, ${owner.user_id}, ${owner.device_id}, ${e.kind}, ${time(e.eventUtc)}, ${time(e.endUtc)},
				${e.amount ?? null}, ${e.maxMmH ?? null}, ${e.source}, ${time(e.readUtc)}, ${at}, ${outcome}, ${delivery})
			on conflict (rule_id, event_utc) do update set
				event_end_utc = excluded.event_end_utc, amount = excluded.amount, max_mm_h = excluded.max_mm_h,
				source = excluded.source, read_utc = excluded.read_utc, told_at = excluded.told_at, outcome = excluded.outcome,
				delivery_id = excluded.delivery_id
			where excluded.outcome = 'pending'`;
	return outcome;
}
