// How the alerts Vigie calculates (rainAlerts.ts, gustAlerts.ts, auroraAlerts.ts, spotAlerts.ts) are told, whatever their kind.
// A run decides in one transaction: there, the notification is queued in the outbox and the history written, both or neither.
// It is pushed after that transaction, by the same loop as the official warnings (dispatchDeliveries, notify.ts), which writes
// what became of it. A database lost while a run is under way, or while the push leaves, neither sends it twice nor loses it.
import type postgres from 'postgres';
import type { Query } from './db';
import { fcmEnabled } from './fcm';
import { inQuietHours } from './notify';
import { webPushEnabled, type PushMessage } from './push';

/** The notifications of the alerts on criteria an owner gets at most in 24 hours, whatever their kind (a proposal, to be
 *  measured in lot 5). */
export const ALERTS_PER_DAY = 6;

/** 'pending': queued, not sent yet. */
export type RuleOutcome = 'sent' | 'quiet' | 'capped' | 'none' | 'failed' | 'pending';

/** Who a rule belongs to: an account, or a device of the app (one of the two). */
export interface RuleOwner {
	user_id: string | null;
	device_id: string | null;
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
/** A notification that leaves this long after it was decided no longer says "in 14 min" nor "now". */
const LATE_S = 60;

/** The notifications an owner was sent, or has waiting, in the 24 hours before `now` (the rows of one share `told_at`), but for
 *  those that a new one `replaces`. */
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
			and (delivery_id is null or delivery_id <> all(${replaces}::uuid[]))`;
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
export interface RuleNews<T> {
	event: ToldEvent;
	/** The end of its news: `triedUntil`. */
	until: number | null;
	/** The rule asks to wake the person: the quiet hours do not end its tries. */
	wakes?: boolean;
	/** What the words of its kind need. */
	said: T;
}

/** The same, kept with a notification that waits, until when it is tried (UTC epoch seconds). */
interface KeptNews<T> {
	event: ToldEvent;
	said: T;
	last: number;
}

type RuleMessage = Omit<PushMessage, 'tag'> & { kind: string };

/** What a notification says instead when it leaves from `from` on (UTC epoch seconds), and the rules it no longer tells. */
export interface LaterMessage extends RuleMessage {
	from: number;
	gone: string[];
}

/**
 * What a notification of these news says if it leaves later: after a minute, words without "in 14 min" nor "now" (`late`); past
 * the end of one of its news, the others alone.
 */
function sayLater<T>(
	news: KeptNews<T>[],
	now: RuleMessage,
	nowS: number,
	say: (said: T[], nowS: number, late: boolean) => RuleMessage
): LaterMessage[] {
	const ends = [...new Set(news.map((n) => n.last))].sort((a, b) => a - b);
	// Past the last of them it expires.
	ends.pop();
	const later: LaterMessage[] = [];
	let before = JSON.stringify(now);
	for (const from of [nowS + LATE_S, ...ends].sort((a, b) => a - b)) {
		const still = news.filter((n) => n.last > from);
		const message = say(
			still.map((n) => n.said),
			from,
			from >= nowS + LATE_S
		);
		if (JSON.stringify(message) === before) continue;
		before = JSON.stringify(message);
		later.push({
			...message,
			from,
			gone: news.filter((n) => n.last <= from).map((n) => n.event.ruleId)
		});
	}
	return later;
}

/**
 * Tells an owner what its rules found, in one notification: queued, or kept only in the history (the quiet hours, the ceiling of
 * the day, no device). In the transaction that writes the state of the rules. A notification of the same tag that could not
 * leave yet goes; what it told of other rules, and is still ahead, is told in the new one.
 */
export async function tellOwner<T extends { place: string }>(
	tx: Query,
	owner: RuleOwner,
	what: {
		at: Date;
		/** The quiet hours keep it silent. */
		quiet?: boolean;
		/** A new notification replaces the last one of its tag on the device. */
		tag: string;
		news: RuleNews<T>[];
		/** The notification of these news, the soonest first, as it is said at `nowS`. `late`: it could not leave at once. */
		say: (said: T[], nowS: number, late: boolean) => RuleMessage;
	}
): Promise<RuleOutcome> {
	const { at, tag, say } = what;
	const nowS = Math.floor(at.getTime() / 1000);
	const recipient = owner.user_id ? `u:${owner.user_id}` : `d:${owner.device_id}`;
	const waiting = await tx<{ id: string; news: KeptNews<T>[] | null }[]>`
		select id, payload -> 'news' as news from notification_deliveries
		where recipient_key = ${recipient} and from_rule and tag = ${tag} and status = 'pending'
		order by created_at desc
		for update`;
	const waited = waiting.flatMap((w) => w.news ?? []);
	// A rule removed since the run read it (its device forgotten, its place gone) tells nothing. The others are held: the run
	// has just written them.
	const held = await tx<{ id: string }[]>`
		select id from alert_rules
		where id = any(${[...what.news, ...waited].map((n) => n.event.ruleId)}::uuid[])`;
	const there = (n: { event: ToldEvent }) => held.some((r) => r.id === n.event.ruleId);
	const found = what.news.filter(there);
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
		const news: KeptNews<T>[] = found.map(({ event, until, wakes, said }) => ({
			event,
			said,
			last: Math.floor(triedUntil(at, until, owner.quiet_hours && !wakes && owner.time_zone).getTime() / 1000)
		}));
		// One line for each rule, the newest.
		for (const n of waited)
			if (n.last > nowS && there(n) && !news.some((k) => k.event.ruleId === n.event.ruleId)) news.push(n);
		const kept = news.slice(found.length);
		news.sort((a, b) => a.event.eventUtc - b.event.eventUtc || a.said.place.localeCompare(b.said.place));
		const message = say(
			news.map((n) => n.said),
			nowS,
			false
		);
		const payload = {
			kind: message.kind,
			...(message.at !== undefined ? { at: message.at } : {}),
			...(message.target ? { target: message.target } : {}),
			...(message.activity ? { activity: message.activity } : {}),
			news,
			later: sayLater(news, message, nowS, say)
		};
		// Never red: YELLOW is the channel of the other alerts on the phone.
		[{ id: delivery }] = await tx<{ id: string }[]>`
			insert into notification_deliveries (
				user_id, device_id, recipient_key, alert_key, level, title, body, url, tag, place, payload, from_rule,
				next_retry_at, expires_at, created_at, updated_at
			)
			values (
				${owner.user_id}, ${owner.device_id}, ${recipient}, ${`rule:${message.kind}:${at.getTime()}`}, 'YELLOW',
				${message.title}, ${message.body}, ${message.url}, ${tag}, ${message.place ?? null},
				${tx.json(payload as unknown as postgres.JSONValue)}, true, ${at},
				${new Date(Math.max(...news.map((n) => n.last)) * 1000)}, ${at}, ${at}
			)
			returning id`;
		// Told now, with the others: it counts once in the day.
		for (const { event } of kept)
			await tx`
				update alert_events set delivery_id = ${delivery}, told_at = ${at}
				where rule_id = ${event.ruleId} and event_utc = ${new Date(event.eventUtc * 1000)} and outcome = 'pending'`;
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
