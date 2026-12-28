// The rain from now on, as the Android app reads it (`HomeBoard.rainSlots`): the hour the radar sees dry, then the quarter hours of
// AROME-PI, then the hours; each only where the one before says nothing. The site, the app and the Home Assistant card answer the same cases,
// `e2e/fixtures/rain-sentence.json`.
import type { DayHour } from './dayPage';
import type { ShortTermStep } from './types';

const HOUR = 3600;
const QUARTER = 900;
/** From this rain on (mm in the hour) an hour is wet. */
export const WET = 0.1;
/** From this rain on (mm) a quarter hour without a kind is wet: the rule of the app and of the card. */
const WET_QUARTER = 0.05;
export const SNOW = new Set([71, 73, 75, 77, 85, 86]);
const SNOW_KINDS = new Set(['snow', 'wet_snow', 'snow_pellets']);

interface Slot {
	from: number;
	to: number;
	wet: boolean;
	snow: boolean;
	/** The rate, mm/h; null where the model gives a kind and no amount. */
	rate: number | null;
}

/** What falls now, or until when it stays dry (`until` null: to the end of the time asked) and whether snow ends it. */
export type RainAhead =
	{ dry: false; snow: boolean; rate: number | null } | { dry: true; until: number | null; snow: boolean };

/**
 * The rain from `now` to `end`; null where it is not known up to the first rain, or up to `end` when none comes: nothing is said dry
 * without data. `dryTo`: until when the radar sees none.
 */
export function rainAhead(
	hours: (DayHour | null)[],
	quarters: ShortTermStep[],
	dryTo: number | null,
	now: number,
	end: number
): RainAhead | null {
	const slots: Slot[] = [];
	// Only the time no finer source has said: past the last one, and the holes between two, never before the first.
	const push = (slot: Slot) => {
		let from = Math.max(slot.from, slots[0]?.from ?? now);
		for (const s of [...slots]) {
			if (s.to <= from) continue;
			if (s.from >= slot.to) break;
			if (s.from > from) slots.push({ ...slot, from, to: s.from });
			from = s.to;
		}
		if (slot.to > from) slots.push({ ...slot, from });
		slots.sort((a, b) => a.from - b.from);
	};
	if (dryTo != null) push({ from: now, to: dryTo, wet: false, snow: false, rate: 0 });
	for (const q of quarters) {
		if (q.precipitation == null) continue;
		// The API dates a quarter hour by its end.
		push({
			from: q.t - QUARTER,
			to: q.t,
			wet: q.precipitation !== 'none' || (q.rainMm ?? 0) >= WET_QUARTER,
			snow: SNOW_KINDS.has(q.precipitation),
			rate: q.rainMm == null ? null : (q.rainMm * HOUR) / QUARTER
		});
	}
	for (const h of hours)
		if (h?.mm != null)
			push({ from: h.t, to: h.t + HOUR, wet: h.mm >= WET, snow: SNOW.has(h.code ?? -1), rate: h.mm });
	// A quarter hour or an hour to come says nothing of now: the rain is known from now on, or not said.
	let reached = now;
	for (const s of slots) {
		if (s.from >= end) break;
		if (s.from > reached) return null;
		if (s.wet)
			return s === slots[0]
				? { dry: false, snow: s.snow, rate: s.rate }
				: { dry: true, until: s.from, snow: s.snow };
		reached = s.to;
	}
	return slots.length && reached >= end ? { dry: true, until: null, snow: false } : null;
}

/** From this chance of rain (%), rain is the likelier of the two: an hour without an amount is not said dry. */
export const LIKELY_PCT = 50;

/** Hours where rain is likely though the forecast has no amount; `pct`: their highest chance. */
export interface LikelyRain {
	from: number;
	to: number;
	pct: number;
}

/**
 * The first hours in a row, of a time said dry from `from` to `to`, where rain is likelier than not. The amount and the chance come
 * from different models (Chamonix, 2026-12-27: 0 mm and 77 % at 9 h). An hour that has an amount is no such hour: a finer source
 * said it dry. Nor is a time shorter than a quarter of an hour. Where a radar sees it dry, `from` is the end of what it sees.
 */
export function likelyRain(hours: (DayHour | null)[], from: number, to: number): LikelyRain | null {
	let run = null as LikelyRain | null;
	for (const h of hours) {
		if (!h) continue;
		const a = Math.max(h.t, from);
		const b = Math.min(h.t + HOUR, to);
		if (b <= a) continue;
		const pct = (h.mm ?? 0) >= WET ? 0 : (h.chance ?? 0);
		if (run && (pct < LIKELY_PCT || a > run.to)) {
			if (run.to - run.from >= QUARTER) break;
			run = null;
		}
		if (pct < LIKELY_PCT) continue;
		run = { from: run?.from ?? a, to: b, pct: Math.max(run?.pct ?? 0, pct) };
	}
	return run && run.to - run.from >= QUARTER ? run : null;
}
