// The temperature now of each followed place, for the chips of the ribbon at the top of the pages. Read
// from `/data/point.json` at the place's cell of the weather grid (the site's cache answers for every visitor), then kept
// ten minutes in this tab (sessionStorage), so that going from page to page asks nothing more.
import { snapToGrid } from './near';

export const FAVORITES_NOW_KEY = 'vigie-favorites-now';
/** How long a reading stays in the tab. */
export const FAVORITES_NOW_TTL_MS = 10 * 60_000;
/** The chips that get a temperature: the first ones of the ribbon, the others show their name only. */
export const FAVORITES_NOW_MAX = 5;

export interface FavoriteNow {
	/** The temperature now (°C), null when the API gave none. */
	tempC: number | null;
	/** When it was read (ms since the epoch). */
	at: number;
}

/** The key of a place in the tab's store: its cell of the weather grid. */
export function cellKey(place: { lat: number; lon: number }): string {
	const cell = snapToGrid(place);
	return `${cell.lat},${cell.lon}`;
}

/** The address that reads the weather of a place, at its cell of the weather grid. */
export function pointUrl(place: { lat: number; lon: number }): string {
	const cell = snapToGrid(place);
	return `/data/point.json?lat=${cell.lat}&lon=${cell.lon}`;
}

/** What a chip shows of an answer of `/data/point.json`; nothing is made up when a field is missing. */
export function fromPoint(answer: unknown, at: number): FavoriteNow {
	const t = (answer as { current?: { tempC?: unknown } | null } | null)?.current?.tempC;
	return { tempC: typeof t === 'number' && Number.isFinite(t) ? t : null, at };
}

/** The readings kept in the tab that are still fresh at `now`. */
export function parseStore(raw: string | null, now: number): Record<string, FavoriteNow> {
	let data: unknown;
	try {
		data = JSON.parse(raw ?? '{}');
	} catch {
		return {};
	}
	const out: Record<string, FavoriteNow> = {};
	if (!data || typeof data !== 'object' || Array.isArray(data)) return out;
	for (const [key, value] of Object.entries(data as Record<string, unknown>)) {
		if (!value || typeof value !== 'object') continue;
		const v = value as Record<string, unknown>;
		if (typeof v.at !== 'number' || !(now - v.at < FAVORITES_NOW_TTL_MS) || v.at > now) continue;
		out[key] = fromPoint({ current: { tempC: v.tempC } }, v.at);
	}
	return out;
}
