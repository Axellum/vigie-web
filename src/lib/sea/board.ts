// The sea board of the home map's side panel: how many spots are good, possible or poor for the activity (the bar of the
// verdicts), and for each of the best spots its slot on the next 24 hours (the track under its figures). Only the API's verdicts
// and slots are drawn; nothing here is guessed, and nothing is for safety.
import type { Verdict } from '../activities';
import { SURF_TIME_ZONE } from '../surf';
import type { SeaRow } from './overview';
import { dateFormat } from '../intl';

export interface VerdictCounts {
	good: number;
	possible: number;
	poor: number;
	/** The spots the API could not judge for the activity. */
	none: number;
	total: number;
}

/** How many of the rows have each verdict. */
export function verdictCounts(rows: SeaRow[]): VerdictCounts {
	const c: VerdictCounts = { good: 0, possible: 0, poor: 0, none: 0, total: rows.length };
	for (const { activity } of rows) {
		if (activity.verdict) c[activity.verdict]++;
		else c.none++;
	}
	return c;
}

/** The parts of the bar of the verdicts, in order, as shares of the spots judged (0 to 1); a verdict nobody has is left out. */
export function verdictBar(c: VerdictCounts): { verdict: Verdict; n: number; share: number }[] {
	const judged = c.good + c.possible + c.poor;
	if (!judged) return [];
	return (['good', 'possible', 'poor'] as const)
		.filter((v) => c[v] > 0)
		.map((verdict) => ({ verdict, n: c[verdict], share: c[verdict] / judged }));
}

/** The hours the track of a spot covers, from the time of the verdicts. */
export const TRACK_HOURS = 24;

/** Where a slot sits on the track that starts at `from`, as shares of its width; null when it is not in those hours. */
export function slotOnTrack(
	slot: { start: number; end: number } | null,
	from: number,
	hours = TRACK_HOURS
): { x: number; w: number } | null {
	if (!slot) return null;
	const span = hours * 3600;
	const a = Math.max(slot.start, from);
	const b = Math.min(slot.end, from + span);
	if (b <= a) return null;
	return { x: (a - from) / span, w: (b - a) / span };
}

/** The hour of a time in the spots' time zone (0 to 23). */
function hourIn(t: number): number {
	const h = dateFormat('en-GB', { timeZone: SURF_TIME_ZONE, hour: '2-digit', hourCycle: 'h23' })
		.formatToParts(t * 1000)
		.find((p) => p.type === 'hour');
	return Number(h?.value ?? 0);
}

/** The ticks of a track: every full hour of the spots' time zone divisible by `every`, as shares of its width with the hour. */
export function trackTicks(from: number, hours = TRACK_HOURS, every = 6): { x: number; hour: number }[] {
	const span = hours * 3600;
	const ticks: { x: number; hour: number }[] = [];
	for (let t = Math.ceil(from / 3600) * 3600; t < from + span; t += 3600) {
		const hour = hourIn(t);
		if (hour % every === 0) ticks.push({ x: (t - from) / span, hour });
	}
	return ticks;
}

/** The length of the arc of a rating ring of radius `r`, for its share of points (`stroke-dasharray`). */
export function ringArc(points: number, outOf: number, r: number): number {
	const share = outOf > 0 ? Math.min(1, Math.max(0, points / outOf)) : 0;
	return 2 * Math.PI * r * share;
}
