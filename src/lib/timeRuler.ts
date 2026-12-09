// The ruler of time under the home map: one instant for every layer of the map (the rain, the wind, the clouds, the towns'
// weather). Its notches go 5 minutes apart for the first hour (Météo-France's radar, observed then forecast by PIAF), 15
// minutes apart up to 6 hours (AROME-PI), an hour apart up to 48 hours (AROME, then ARPEGE), then 6-hour steps up to day 7
// and daily steps up to day 14 (ARPEGE / ECMWF IFS). Each stretch takes a fixed share of the ruler, so that the next hour
// reads wide while reaching two weeks ahead. Pure: TimeRuler.svelte draws what these functions place, and mapMoment.svelte.ts
// keeps the instant chosen.
import { t as tr, type Key, type Lang } from './i18n';

export type RulerZoneKey = 'nowcast' | 'short' | 'hourly' | 'extended';

export interface RulerZone {
	key: RulerZoneKey;
	/** The step of its notches, in seconds. */
	stepS: number;
	/** Where it ends, in seconds after the anchor of the ruler. */
	endS: number;
	/** The share of the ruler's width it takes. */
	share: number;
}

const EXTENDED_MID_S = 7 * 86_400;
const EXTENDED_MID_SHARE = 0.2;

/** The four stretches of the ruler, in order. */
export const RULER_ZONES: readonly RulerZone[] = [
	{ key: 'nowcast', stepS: 300, endS: 3600, share: 0.16 },
	{ key: 'short', stepS: 900, endS: 6 * 3600, share: 0.18 },
	{ key: 'hourly', stepS: 3600, endS: 48 * 3600, share: 0.3 },
	{ key: 'extended', stepS: 6 * 3600, endS: 14 * 86_400, share: 0.36 }
];

export interface Notch {
	/** Epoch seconds (UTC). */
	t: number;
	zone: RulerZoneKey;
}

/**
 * The first notch of the ruler, "now": the last 5 minutes passed. The radar's images and PIAF's are on the 5 minutes of
 * the clock, so the first hour's notches fall on them.
 */
export const rulerAnchor = (now: number) => Math.floor(now / 300) * 300;

/**
 * The notches of the ruler from `now` (epoch seconds): every 5 minutes up to the anchor + 1 h (13 notches, now
 * included), on the quarter hours up to + 6 h (20), on the whole hours up to + 48 h (42), every 6 h UTC up to + 7 d (20),
 * and daily at 12:00 UTC from + 7 d to + 14 d (7). Total: 102 notches.
 */
export function rulerNotches(now: number): Notch[] {
	const anchor = rulerAnchor(now);
	const out: Notch[] = [];
	for (const z of RULER_ZONES) {
		if (z.key !== 'extended') {
			const end = anchor + z.endS;
			const last = out.at(-1);
			let t = last ? Math.floor(last.t / z.stepS) * z.stepS + z.stepS : anchor;
			for (; t <= end; t += z.stepS) out.push({ t, zone: z.key });
			continue;
		}
		const midEnd = anchor + EXTENDED_MID_S;
		const lastHourly = out.at(-1);
		let t = lastHourly ? Math.floor(lastHourly.t / (6 * 3600)) * (6 * 3600) + 6 * 3600 : anchor;
		for (; t <= midEnd; t += 6 * 3600) out.push({ t, zone: 'extended' });
		const end = anchor + z.endS;
		const noonFirst = Math.floor((midEnd - 12 * 3600) / 86_400) * 86_400 + 12 * 3600 + 86_400;
		for (let d = noonFirst; d <= end; d += 86_400) out.push({ t: d, zone: 'extended' });
	}
	return out;
}

/** The bounds in time of each stretch (epoch seconds) and in share of the ruler, splitting 'extended' at +7 d. */
function stretches(anchor: number) {
	let start = anchor;
	let x = 0;
	const out: { key: RulerZoneKey; from: number; to: number; x0: number; x1: number }[] = [];
	for (const z of RULER_ZONES) {
		if (z.key === 'extended') {
			const mid = anchor + EXTENDED_MID_S;
			const xMid = Math.round((x + EXTENDED_MID_SHARE) * 1e9) / 1e9;
			out.push({ key: 'extended', from: start, to: mid, x0: x, x1: xMid });
			out.push({ key: 'extended', from: mid, to: anchor + z.endS, x0: xMid, x1: 1 });
			start = anchor + z.endS;
			x = 1;
		} else {
			const x1 = Math.round((x + z.share) * 1e9) / 1e9;
			out.push({ key: z.key, from: start, to: anchor + z.endS, x0: x, x1 });
			start = anchor + z.endS;
			x = x1;
		}
	}
	return out;
}

/** Where an instant stands on the ruler of `anchor`, from 0 (left) to 1 (right); before or after it, at its edge. */
export function positionOf(t: number, anchor: number): number {
	if (t <= anchor) return 0;
	for (const s of stretches(anchor)) {
		if (t <= s.to) return s.x0 + ((t - s.from) / (s.to - s.from)) * (s.x1 - s.x0);
	}
	return 1;
}

/** The instant under a point of the ruler (the inverse of `positionOf`). */
export function timeAt(p: number, anchor: number): number {
	const ss = stretches(anchor);
	if (p <= 0) return anchor;
	for (const s of ss) {
		if (p <= s.x1) return s.from + ((p - s.x0) / (s.x1 - s.x0)) * (s.to - s.from);
	}
	return ss[ss.length - 1].to;
}

/** The index of the notch nearest a point of the ruler (0 to 1); -1 without notches. */
export function nearestNotch(notches: readonly Notch[], p: number): number {
	if (!notches.length) return -1;
	const anchor = notches[0].t;
	let best = 0;
	let gap = Infinity;
	notches.forEach((n, i) => {
		const d = Math.abs(positionOf(n.t, anchor) - p);
		if (d < gap) {
			gap = d;
			best = i;
		}
	});
	return best;
}

/** The index of the notch nearest an instant, the earlier one on a tie; before the ruler its first, after it its last. */
export function notchAtTime(notches: readonly Notch[], t: number): number {
	if (!notches.length) return -1;
	let best = 0;
	let gap = Infinity;
	notches.forEach((n, i) => {
		const d = Math.abs(n.t - t);
		if (d < gap) {
			gap = d;
			best = i;
		}
	});
	return best;
}

/** The first and last index of the notches of a stretch; [-1, -1] when it has none. */
export function zoneRange(notches: readonly Notch[], zone: RulerZoneKey): [number, number] {
	const first = notches.findIndex((n) => n.zone === zone);
	if (first < 0) return [-1, -1];
	let last = first;
	while (last + 1 < notches.length && notches[last + 1].zone === zone) last++;
	return [first, last];
}

/** The step of the ruler at a notch, in seconds. */
export const stepOf = (zone: RulerZoneKey) => RULER_ZONES.find((z) => z.key === zone)!.stepS;

// ——— The words of the ruler, at the clock of the place (`offsetS`: its offset from UTC, in seconds) ———

const parts = (t: number, offsetS: number) => {
	const d = new Date((t + offsetS) * 1000);
	return { day: Math.floor((t + offsetS) / 86_400), h: d.getUTCHours(), m: d.getUTCMinutes(), date: d };
};

/** A clock time: "23 h 00" in French, "23:00" in English. */
export function clockTime(lang: Lang, t: number, offsetS: number): string {
	const { h, m } = parts(t, offsetS);
	const mm = String(m).padStart(2, '0');
	return lang === 'fr' ? `${h} h ${mm}` : `${String(h).padStart(2, '0')}:${mm}`;
}

/** An hour of the clock for a label of the ruler: "8 h" in French, "08:00" in English. */
export function clockHour(lang: Lang, t: number, offsetS: number): string {
	const { h, m } = parts(t, offsetS);
	if (lang === 'en') return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
	return m ? `${h} h ${String(m).padStart(2, '0')}` : `${h} h`;
}

const LOCALE: Record<Lang, string> = { fr: 'fr-FR', en: 'en-GB' };

const weekday = (lang: Lang, t: number, offsetS: number, style: 'long' | 'short') =>
	new Intl.DateTimeFormat(LOCALE[lang], { weekday: style, timeZone: 'UTC' }).format(parts(t, offsetS).date);

const capital = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/**
 * The day of an instant as one says it from `now`: "Ce soir", "Cet après-midi", "Ce matin", "Cette nuit" for today (and for
 * the small hours after an evening), "Demain", the weekday name within the week, then weekday + short calendar date from +7 d.
 */
export function dayWord(lang: Lang, t: number, now: number, offsetS: number): string {
	const at = parts(t, offsetS);
	const from = parts(now, offsetS);
	const days = at.day - from.day;
	if (days === 0 || (days === 1 && at.h < 5 && from.h >= 18)) {
		if (days === 1 || at.h < 5) return tr(lang, 'ruler.day.night');
		if (at.h < 12) return tr(lang, 'ruler.day.morning');
		if (at.h < 18) return tr(lang, 'ruler.day.afternoon');
		return tr(lang, 'ruler.day.evening');
	}
	if (days === 1) return tr(lang, 'ruler.day.tomorrow');
	if (days >= 7) {
		const s = new Intl.DateTimeFormat(LOCALE[lang], {
			weekday: 'short',
			day: 'numeric',
			month: 'short',
			timeZone: 'UTC'
		}).format(at.date);
		return capital(s);
	}
	return capital(weekday(lang, t, offsetS, 'long'));
}

/** The big words of the ruler: "Ce soir 23 h 00", "Demain 08:00", "Mardi 10 h 00". */
export const momentTitle = (lang: Lang, t: number, now: number, offsetS: number) =>
	`${dayWord(lang, t, now, offsetS)} ${clockTime(lang, t, offsetS)}`;

/** A span of minutes: "20 min", "1 h 15", "14 h", or "3 j" beyond 48 h (English: "1 h 15 min", "3 d"). */
function span(lang: Lang, minutes: number): string {
	if (minutes < 60) return `${minutes} min`;
	if (minutes > 48 * 60) return tr(lang, 'time.d', { n: Math.round(minutes / 1440) });
	const h = Math.floor(minutes / 60);
	const m = minutes % 60;
	if (!m || minutes >= 6 * 60) return `${h} h`;
	return lang === 'fr' ? `${h} h ${String(m).padStart(2, '0')}` : `${h} h ${m} min`;
}

/**
 * How far an instant is from now: "maintenant" within 5 minutes before (the last radar image is that old), "dans 20
 * min", "dans 1 h 15", "dans 14 h", "dans 3 j"; earlier, "il y a 10 min".
 */
export function fromNow(lang: Lang, t: number, now: number): string {
	const minutes = Math.round((t - now) / 60);
	if (minutes <= 0 && minutes > -5) return tr(lang, 'ruler.now');
	if (minutes < 0) return tr(lang, 'ruler.ago', { d: span(lang, -minutes) });
	return tr(lang, 'ruler.in', { d: span(lang, minutes) });
}

/** What draws the map's weather at an instant of the ruler: observed radar, PIAF, AROME-PI, AROME/ARPEGE, or medium range. */
export function sourceKey(t: number, now: number): Key {
	const anchor = rulerAnchor(now);
	if (t <= now) return 'ruler.src.observed';
	if (t <= anchor + 3600) return 'ruler.src.nowcast';
	if (t <= anchor + 6 * 3600) return 'ruler.src.short';
	if (t <= anchor + 48 * 3600) return 'ruler.src.hourly';
	return 'ruler.src.extended';
}

/** The words a screen reader says for the instant: "Ce soir 23 h 00, dans 20 min, prévision du radar". */
export const momentValueText = (lang: Lang, t: number, now: number, offsetS: number) =>
	`${momentTitle(lang, t, now, offsetS)}, ${fromNow(lang, t, now)}, ${tr(lang, sourceKey(t, now))}`;

export interface RulerTick {
	t: number;
	/** From 0 to 1 on the ruler. */
	pos: number;
	text: string;
}

/** About the width of a character of a label under the ruler (11.5 px digits and letters), and the room left between two. */
const TICK_CHAR_PX = 6.6;
const TICK_SPACE_PX = 6;

/**
 * The labels under the ruler, the most useful first, each kept only if it stands at least `minGap` (a share of the width)
 * from those kept: the start, + 1 h, + 6 h and + 48 h; the quarters of the first hour and the next hours; the days (at
 * the place's midnight); then noon with its day, 6 h and 18 h. With `widthPx`, the width of the ruler in pixels, a label is
 * also left out where its text would touch one kept (the first stands from the start, the last ends at the end, the others
 * are centred on their place).
 */
export function rulerTicks(
	lang: Lang,
	now: number,
	offsetS: number,
	minGap = 0.045,
	widthPx?: number
): RulerTick[] {
	const anchor = rulerAnchor(now);
	const dayMark = (d: number) => (lang === 'fr' ? `J+${d}` : `D+${d}`);
	const cands: { t: number; text: string }[] = [
		{ t: anchor, text: tr(lang, 'ruler.tick.now') },
		{ t: anchor + 3600, text: '+1 h' },
		{ t: anchor + 6 * 3600, text: '+6 h' },
		{ t: anchor + 48 * 3600, text: '+48 h' },
		{ t: anchor + 14 * 86_400, text: dayMark(14) },
		{ t: anchor + 7 * 86_400, text: dayMark(7) },
		{ t: anchor + 5 * 86_400, text: dayMark(5) },
		{ t: anchor + 10 * 86_400, text: dayMark(10) },
		{ t: anchor + 3 * 86_400, text: dayMark(3) },
		{ t: anchor + 15 * 60, text: '+15 min' },
		{ t: anchor + 30 * 60, text: '+30' },
		{ t: anchor + 45 * 60, text: '+45' },
		{ t: anchor + 2 * 3600, text: '+2 h' },
		{ t: anchor + 3 * 3600, text: '+3 h' }
	];
	const hours: { t: number; text: string }[] = [];
	// The whole hours of the place in the hourly stretch (an offset of 30 or 45 minutes moves them off UTC's).
	const first = Math.ceil((anchor + 6 * 3600 + offsetS) / 3600) * 3600 - offsetS;
	for (let t = first; t < anchor + 48 * 3600; t += 3600) {
		const h = parts(t, offsetS).h;
		if (h === 0) cands.push({ t, text: weekday(lang, t, offsetS, 'short') });
		// Noon says its day too: the first midnight is often before the hourly stretch.
		else if (h === 12)
			hours.push({ t, text: `${weekday(lang, t, offsetS, 'short')} ${clockHour(lang, t, offsetS)}` });
		else if (h % 6 === 0) hours.push({ t, text: clockHour(lang, t, offsetS) });
	}
	cands.push(...hours);
	for (const d of [4, 6, 8, 9, 11, 12, 13]) cands.push({ t: anchor + d * 86_400, text: dayMark(d) });
	const kept: RulerTick[] = [];
	const spanPx = (text: string, pos: number): [number, number] => {
		const w = widthPx ?? 0;
		const len = text.length * TICK_CHAR_PX;
		const x = pos * w;
		return pos === 0 ? [0, len] : pos === 1 ? [w - len, w] : [x - len / 2, x + len / 2];
	};
	const apart = (a: RulerTick, text: string, pos: number): boolean => {
		if (Math.abs(a.pos - pos) < minGap) return false;
		if (widthPx === undefined) return true;
		const [a0, a1] = spanPx(a.text, a.pos);
		const [b0, b1] = spanPx(text, pos);
		return a1 + TICK_SPACE_PX <= b0 || b1 + TICK_SPACE_PX <= a0;
	};
	for (const c of cands) {
		const pos = positionOf(c.t, anchor);
		if (kept.every((k) => apart(k, c.text, pos))) kept.push({ ...c, pos });
	}
	return kept.sort((a, b) => a.pos - b.pos);
}

/** Whether a notch gets a long mark: quarters in nowcast, hours in short, every 6h in hourly, midnights/noons & days in extended. */
export function isMajor(n: Notch, offsetS: number, anchor?: number): boolean {
	const { h, m } = parts(n.t, offsetS);
	if (n.zone === 'nowcast') return m % 15 === 0;
	if (n.zone === 'short') return m === 0;
	if (n.zone === 'hourly') return h % 6 === 0 && m === 0;
	if (anchor !== undefined && n.t > anchor + EXTENDED_MID_S) return true;
	return n.t % 43_200 === 0 || ((h === 0 || h === 12) && m === 0 && offsetS % (6 * 3600) !== 0);
}

export type ShortcutKey = 'now' | 'inOneHour' | 'tomorrowMorning' | 'tomorrowAfternoon' | 'd3' | 'd7' | 'd14';

/** The shortcuts of the ruler and the notch each one goes to: now, in 1 h, tomorrow morning/afternoon, +3 d, +7 d and +14 d. */
export function rulerShortcuts(
	notches: readonly Notch[],
	now: number,
	offsetS: number
): { key: ShortcutKey; index: number }[] {
	if (!notches.length) return [];
	const today = parts(now, offsetS).day * 86_400 - offsetS;
	const tomorrow = today + 86_400;
	return [
		{ key: 'now', index: 0 },
		{ key: 'inOneHour', index: notchAtTime(notches, notches[0].t + 3600) },
		{ key: 'tomorrowMorning', index: notchAtTime(notches, tomorrow + 8 * 3600) },
		{ key: 'tomorrowAfternoon', index: notchAtTime(notches, tomorrow + 14 * 3600) },
		{ key: 'd3', index: notchAtTime(notches, today + 3 * 86_400 + 12 * 3600) },
		{ key: 'd7', index: notchAtTime(notches, today + 7 * 86_400 + 12 * 3600) },
		{ key: 'd14', index: notches.length - 1 }
	];
}
