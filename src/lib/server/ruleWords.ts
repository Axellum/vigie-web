// What the notification of the alerts Vigie calculates says, by kind. It is written when the notification is queued
// (ruleAlerts.ts), and again when it leaves (notify.ts), which can be up to two hours later: of what is still ahead by then,
// for the rules that are still there.
import { t, type Lang } from '#lib/i18n.js';
import { auroraMessage, type ToldAurora } from '#lib/auroraAlert.js';
import { gustHailMessage, type ToldGustHail } from '#lib/gustHail.js';
import { rainMessage, type ToldRain } from '#lib/rainSoon.js';
import { slotMessage, snowMessage, type ToldSlot, type ToldSnow } from '#lib/spotAlerts.js';
import { clockLabel } from '#lib/widget/model.js';
import type { PushMessage } from './push';

/** The point of the place, for a device of the app: it opens there. */
interface AtPoint {
	point?: string;
}
/** The API's id of the spot or area: the app opens its tab (Mer, Pistes). */
interface OfTarget {
	id: string;
	eventUtc: number;
}

/** What the words need, by the tag of the notification: a new one replaces the last one of its tag on the device. */
export interface Said {
	'rain-soon': ToldRain & AtPoint;
	'gust-hail-soon': ToldGustHail & AtPoint;
	'aurora-visible': ToldAurora & AtPoint;
	'activity-slot': ToldSlot & OfTarget;
	'fresh-snow': ToldSnow & OfTarget;
}
export type RuleTag = keyof Said;

/** What one rule tells in a notification, kept with it in the outbox (UTC epoch seconds). */
export interface KeptNews<K extends RuleTag = RuleTag> {
	ruleId: string;
	/** The start of what is told: with the rule, its line of the history. */
	eventUtc: number;
	/** When a run found it, and until when it is told. */
	at: number;
	last: number;
	said: Said[K];
}

/** Who reads it: `app`, a device of the app without an account. */
export interface Reader {
	lang: Lang;
	time_zone: string | null;
	app: boolean;
}

export type RuleMessage = Omit<PushMessage, 'tag'> & { kind: string };

/** News told this long after they were found no longer say "in 14 min" nor "now". */
const LATE_S = 60;
/** News told this long after they were found say when that was: what they tell may have changed since. */
export const OLD_S = 15 * 60;

const WORDS: {
	[K in RuleTag]: (to: Reader, said: Said[K][], nowS: number, late: boolean) => RuleMessage;
} = {
	'rain-soon': (to, said, _, late) => ({
		...rainMessage(to.lang, said, to.time_zone, late),
		// The home map: the radar and the rain to come.
		url: '/',
		kind: 'rain_soon',
		at: said[0].start,
		// The app opens its first place named.
		place: said[0].point
	}),
	'gust-hail-soon': (to, said, nowS, late) => ({
		...gustHailMessage(to.lang, said, to.time_zone, late ? 0 : nowS),
		// The home map: the forecast of the next hours.
		url: '/',
		kind: said[0].kind,
		at: said[0].episode.start,
		// The app opens its first place named, on Details.
		place: said[0].point
	}),
	'aurora-visible': (to, said, nowS) => ({
		...auroraMessage(to.lang, said, to.time_zone, nowS),
		// The sky page: NOAA's data, the oval and the estimate of a place.
		url: '/sky',
		kind: 'aurora_visible',
		at: said[0].told.start,
		// The app opens « Mes alertes » on its first place named.
		place: said[0].point
	}),
	'activity-slot': (to, said, nowS) => ({
		...slotMessage(to.lang, said, to.time_zone, nowS),
		url: `/surf/${encodeURIComponent(said[0].id)}`,
		kind: 'activity_slot',
		at: said[0].eventUtc,
		...(to.app ? { target: said[0].id, activity: said[0].activity } : {})
	}),
	'fresh-snow': (to, said, nowS) => ({
		...snowMessage(to.lang, said, to.time_zone, nowS),
		// The site has a page per spot; the ski areas are only in the app.
		url: '/',
		kind: 'fresh_snow',
		at: said[0].eventUtc,
		...(to.app ? { target: said[0].id } : {})
	})
};

/** The notification that tells these news at `nowS`, the soonest first, then by name. */
export function ruleWords<K extends RuleTag>(
	tag: K,
	to: Reader,
	news: KeptNews<K>[],
	nowS: number
): RuleMessage {
	const sorted = [...news].sort(
		(a, b) => a.eventUtc - b.eventUtc || a.said.place.localeCompare(b.said.place)
	);
	const message = WORDS[tag](
		to,
		sorted.map((n) => n.said),
		nowS,
		news.some((n) => nowS - n.at >= LATE_S)
	);
	const found = Math.min(...news.map((n) => n.at));
	if (nowS - found < OLD_S) return message;
	const time = clockLabel(to.lang, found, to.time_zone || 'Europe/Paris');
	return { ...message, body: `${message.body} ${t(to.lang, 'ruleAlert.old', { time })}` };
}
