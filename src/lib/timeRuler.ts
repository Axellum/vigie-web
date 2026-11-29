// The ruler of time under the home map: one instant for every layer of the map (the rain, the wind, the clouds, the towns'
// weather). Its notches go 5 minutes apart for the first hour (Météo-France's radar, observed then forecast by PIAF), 15
// minutes apart up to 6 hours (AROME-PI), then an hour apart up to 48 hours (AROME, then ARPEGE). Each stretch takes a
// fixed share of the ruler, so that the next hour reads as wide as the two days. Pure: TimeRuler.svelte draws what these
// functions place, and mapMoment.svelte.ts keeps the instant chosen.
import { t as tr, type Key, type Lang } from './i18n';

export type RulerZoneKey = 'nowcast' | 'short' | 'hourly';

export interface RulerZone {
	key: RulerZoneKey;
	/** The step of its notches, in seconds. */
	stepS: number;
	/** Where it ends, in seconds after the anchor of the ruler. */
	endS: number;
	/** The share of the ruler's width it takes. */
	share: number;
}

/** The three stretches of the ruler, in order. */
export const RULER_ZONES: readonly RulerZone[] = [
	{ key: 'nowcast', stepS: 300, endS: 3600, share: 0.28 },
	{ key: 'short', stepS: 900, endS: 6 * 3600, share: 0.3 },
	{ key: 'hourly', stepS: 3600, endS: 48 * 3600, share: 0.42 }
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
 * included), then on the quarter hours up to + 6 h (about 20), then on the whole hours up to + 48 h (42). The quarters and
 * the hours are those of UTC, which are those of the forecasts' images.
 */
export function rulerNotches(now: number): Notch[] {
	const anchor = rulerAnchor(now);
	const out: Notch[] = [];
	for (const z of RULER_ZONES) {
		const end = anchor + z.endS;
		const last = out.at(-1);
		let t = last ? Math.floor(last.t / z.stepS) * z.stepS + z.stepS : anchor;
		for (; t <= end; t += z.stepS) out.push({ t, zone: z.key });
	}
	return out;
}

/** The bounds in time of each stretch (epoch seconds) and in share of the ruler. */
function stretches(anchor: number) {
	let start = anchor;
	let x = 0;
	return RULER_ZONES.map((z) => {
		const s = { key: z.key, from: start, to: anchor + z.endS, x0: x, x1: x + z.share };
		start = s.to;
		x = s.x1;
		return s;
	});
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
 * the small hours after an evening), "Demain", then the day's name.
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
	return capital(weekday(lang, t, offsetS, 'long'));
}

/** The big words of the ruler: "Ce soir 23 h 00", "Demain 08:00", "Mardi 10 h 00". */
export const momentTitle = (lang: Lang, t: number, now: number, offsetS: number) =>
	`${dayWord(lang, t, now, offsetS)} ${clockTime(lang, t, offsetS)}`;

/** A span of minutes: "20 min", "1 h 15", "14 h" (English: "1 h 15 min"). */
function span(lang: Lang, minutes: number): string {
	if (minutes < 60) return `${minutes} min`;
	const h = Math.floor(minutes / 60);
	const m = minutes % 60;
	if (!m || minutes >= 6 * 60) return `${h} h`;
	return lang === 'fr' ? `${h} h ${String(m).padStart(2, '0')}` : `${h} h ${m} min`;
}

/**
 * How far an instant is from now: "maintenant" within 5 minutes before (the last radar image is that old), "dans 20
 * min", "dans 1 h 15", "dans 14 h"; earlier, "il y a 10 min".
 */
export function fromNow(lang: Lang, t: number, now: number): string {
	const minutes = Math.round((t - now) / 60);
	if (minutes <= 0 && minutes > -5) return tr(lang, 'ruler.now');
	if (minutes < 0) return tr(lang, 'ruler.ago', { d: span(lang, -minutes) });
	return tr(lang, 'ruler.in', { d: span(lang, minutes) });
}

/** What draws the map's rain at an instant of the ruler: the observed radar, its forecast (PIAF), AROME-PI or AROME/ARPEGE. */
export function sourceKey(t: number, now: number): Key {
	const anchor = rulerAnchor(now);
	if (t <= now) return 'ruler.src.observed';
	if (t <= anchor + 3600) return 'ruler.src.nowcast';
	if (t <= anchor + 6 * 3600) return 'ruler.src.short';
	return 'ruler.src.hourly';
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
	const cands: { t: number; text: string }[] = [
		{ t: anchor, text: tr(lang, 'ruler.tick.now') },
		{ t: anchor + 3600, text: '+1 h' },
		{ t: anchor + 6 * 3600, text: '+6 h' },
		{ t: anchor + 48 * 3600, text: '+48 h' },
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
	const kept: RulerTick[] = [];
	const span = (text: string, pos: number): [number, number] => {
		const w = widthPx ?? 0;
		const len = text.length * TICK_CHAR_PX;
		const x = pos * w;
		return pos === 0 ? [0, len] : pos === 1 ? [w - len, w] : [x - len / 2, x + len / 2];
	};
	const apart = (a: RulerTick, text: string, pos: number): boolean => {
		if (Math.abs(a.pos - pos) < minGap) return false;
		if (widthPx === undefined) return true;
		const [a0, a1] = span(a.text, a.pos);
		const [b0, b1] = span(text, pos);
		return a1 + TICK_SPACE_PX <= b0 || b1 + TICK_SPACE_PX <= a0;
	};
	for (const c of cands) {
		const pos = positionOf(c.t, anchor);
		if (kept.every((k) => apart(k, c.text, pos))) kept.push({ ...c, pos });
	}
	return kept.sort((a, b) => a.pos - b.pos);
}

/** Whether a notch gets a long mark: the quarters of the first hour, the hours of the next ones, every 6 hours after. */
export function isMajor(n: Notch, offsetS: number): boolean {
	const { h, m } = parts(n.t, offsetS);
	if (n.zone === 'nowcast') return m % 15 === 0;
	if (n.zone === 'short') return m === 0;
	return h % 6 === 0 && m === 0;
}

export type ShortcutKey = 'now' | 'inOneHour' | 'tomorrowMorning' | 'tomorrowAfternoon';

/** The shortcuts of the ruler and the notch each one goes to: now, in 1 h, tomorrow at 8 h and at 14 h (the place's clock). */
export function rulerShortcuts(
	notches: readonly Notch[],
	now: number,
	offsetS: number
): { key: ShortcutKey; index: number }[] {
	if (!notches.length) return [];
	const tomorrow = (parts(now, offsetS).day + 1) * 86_400 - offsetS;
	return [
		{ key: 'now', index: 0 },
		{ key: 'inOneHour', index: notchAtTime(notches, notches[0].t + 3600) },
		{ key: 'tomorrowMorning', index: notchAtTime(notches, tomorrow + 8 * 3600) },
		{ key: 'tomorrowAfternoon', index: notchAtTime(notches, tomorrow + 14 * 3600) }
	];
}
