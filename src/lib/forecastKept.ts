// What Vigie announced for the next day at the places a visitor keeps, to be set against what a station measured (« And yesterday, was
// Vigie right? »). In this browser only (localStorage), never sent to the site: for a cell of the weather grid (about 5 km) and a height,
// the warmest of the next day, as last read the day before. A day is let go after `KEPT_DAYS`, at the next visit of any page.
import { snapToGrid } from './near';

export const FORECASTS_KEY = 'vigie-forecasts';
/** The seven days shown end four days ago at the latest (`analysis.ts`). */
const KEPT_DAYS = 11;
const HEIGHT_STEP_M = 50;

/** The warmest announced (°C), by the date it was announced for. */
export type Announced = Record<string, number>;
type Kept = Record<string, Announced>;
/** The browser refused the last writing (a private window, a full storage). */
let refused = false;

const cellOf = (at: { lat: number; lon: number }) => {
	const cell = snapToGrid(at);
	return `${cell.lat},${cell.lon}`;
};
const keyOf = (at: { lat: number; lon: number }, elevationM: number) =>
	`${cellOf(at)},${Math.round(elevationM / HEIGHT_STEP_M) * HEIGHT_STEP_M}`;

/** The next date of the calendar, by its name alone: no clock, so no change of hour. */
const dayAfter = (iso: string, days = 1) =>
	new Date(Date.parse(`${iso}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10);

/** What the storage holds; an entry that cannot be read is dropped. */
export function parseForecasts(raw: string | null): Kept {
	let all: unknown;
	try {
		all = JSON.parse(raw ?? '{}');
	} catch {
		return {};
	}
	const out: Kept = {};
	if (!all || typeof all !== 'object') return out;
	for (const [key, days] of Object.entries(all)) {
		if (!days || typeof days !== 'object') continue;
		const known = Object.entries(days).filter(
			(d): d is [string, number] => /^\d{4}-\d{2}-\d{2}$/.test(d[0]) && Number.isFinite(d[1])
		);
		if (known.length) out[key] = Object.fromEntries(known);
	}
	return out;
}

/** Keeps the warmest announced for the day after `today` (the date at the place); the last reading of a day is the one that stays. */
export function keepForecast(
	at: { lat: number; lon: number },
	elevationM: number,
	today: string,
	daily: { date: string; tmaxC: number | null }[]
): void {
	const next = daily.find((d) => d.date === dayAfter(today));
	if (next?.tmaxC == null) return;
	try {
		const all = parseForecasts(localStorage.getItem(FORECASTS_KEY));
		const key = keyOf(at, elevationM);
		all[key] = { ...all[key], [next.date]: next.tmaxC };
		write(all, today);
		refused = false;
	} catch {
		refused = true;
	}
}

/** Writes what is kept without the days gone by, and nothing at all once none is left. */
function write(all: Kept, today: string) {
	const oldest = dayAfter(today, -KEPT_DAYS);
	const recent = Object.entries(all).flatMap(([key, days]) => {
		const some = Object.entries(days).filter(([date]) => date >= oldest);
		return some.length ? [[key, Object.fromEntries(some)] as const] : [];
	});
	if (recent.length) localStorage.setItem(FORECASTS_KEY, JSON.stringify(Object.fromEntries(recent)));
	else localStorage.removeItem(FORECASTS_KEY);
}

/** On any page, whatever place is still followed: the days gone by are let go. */
export function dropOldForecasts(now = Date.now()): void {
	try {
		const raw = localStorage.getItem(FORECASTS_KEY);
		if (raw != null) write(parseForecasts(raw), new Date(now).toISOString().slice(0, 10));
	} catch {
		// Nothing was kept.
	}
}

/** What was announced for this place; null when this browser keeps nothing. */
export function announcedAt(at: { lat: number; lon: number }, elevationM: number): Announced | null {
	try {
		const all = parseForecasts(localStorage.getItem(FORECASTS_KEY));
		return refused ? null : (all[keyOf(at, elevationM)] ?? {});
	} catch {
		return null;
	}
}

/** A place let go takes what was kept for it, unless another place still kept shares its cell. */
export function forgetForecasts(
	at: { lat: number; lon: number },
	still: { lat: number; lon: number }[]
): void {
	const cell = cellOf(at);
	if (still.some((p) => cellOf(p) === cell)) return;
	try {
		const all = parseForecasts(localStorage.getItem(FORECASTS_KEY));
		for (const key of Object.keys(all)) if (key.startsWith(`${cell},`)) delete all[key];
		if (Object.keys(all).length) localStorage.setItem(FORECASTS_KEY, JSON.stringify(all));
		else localStorage.removeItem(FORECASTS_KEY);
	} catch {
		// Nothing was kept.
	}
}

/** The end of an account's visit: the next person of this browser finds no trace of its places. */
export function forgetAllForecasts(): void {
	try {
		localStorage.removeItem(FORECASTS_KEY);
	} catch {
		// Nothing was kept.
	}
}
