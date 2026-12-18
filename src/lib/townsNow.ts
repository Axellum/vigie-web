// The pills of the home map at "now", drawn from ONE answer: the API keeps the weather of a fixed list of about 2,200 towns ready
// (`GET /v1/towns/weather`, ADR 0052 of vigie-api, read once an hour), and the site serves it, shortened, as `/data/towns-now.json`.
// The page used to ask `/data/towns.json` for the cells of the towns in view, five or six requests over France and Europe, each
// waiting for the API to work out ten cells. Pure functions, shared by the server (which reads the API's answer) and the page
// (which turns a row into what a pill shows).
//
// What this answer is NOT: a forecast. It holds the conditions of each cell now and the rain of the next 3 hours, nothing else:
// the other moments of the bar, the short card under the pointer and the whole card read the cell through `/data/towns.json`.
// The rain of a pill drawn from a row is the sum of the hours of the model (`rain_3h_mm`), the same as the Home Assistant card
// draws; once the cell of a town is read in full (a hover, a card, another moment and back) the pill shows the 5-minute rain of
// PIAF over France (`nowcastRainMm`) as before, which can differ (up to 8.6 mm at Nice on 2026-12-18, 4 pills in 25 French towns
// changing their drop; note of parity of the same day). The gap is accepted and bounded: it is only the rain of a pill.
import { WEATHER_GRID_DEG } from './near';
import { cellKey, GUST_SHOWN_KMH, WIND_SHOWN_KMH, type TownReading } from './townWeather';
import { atNight, wmoKind } from './widget/board';

/** The fields of a row of the answer of the site, in this order. A row is read by the position of its name in `fields`. */
export const TOWNS_NOW_FIELDS = [
	'lat',
	'lon',
	'timeUtc',
	'tempC',
	'weatherCode',
	'isDay',
	'windKmh',
	'windDeg',
	'gustKmh',
	'rain3hMm'
] as const;

export type TownsNowField = (typeof TOWNS_NOW_FIELDS)[number];
type Cell = number | boolean | null;

/**
 * The answer of `/data/towns-now.json`. `usable` false says the page must read the towns as before (`/data/towns.json`): the
 * API's snapshot is not there, is old, or does not carry the rain of the next 3 hours (an API older than this site).
 */
export type TownsNowAnswer =
	| { usable: false; reason: TownsNowReason }
	| {
			usable: true;
			/** When the API read the towns (epoch seconds). */
			generatedUtc: number;
			fields: readonly string[];
			/** One row per cell of the weather grid, in the order of `fields`; a value the source did not give is null. */
			towns: Cell[][];
			attribution: string | null;
	  };

export type TownsNowReason = 'not_ok' | 'stale' | 'no_rain_3h' | 'unreadable' | 'empty';

/** A reading older than this when the site works it out is left out (its cell is read as before): the API's own limit of "stale". */
export const TOWNS_NOW_MAX_AGE_S = 7200;

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);
const num = (v: unknown): number | null => (finite(v) ? v : null);

/** Python's `round()`: a half goes to the even number (JavaScript's `Math.round` takes it up, which is another cell for 22 towns of 2,165). */
const roundHalfEven = (x: number) => {
	const floor = Math.floor(x);
	const rest = x - floor;
	if (rest !== 0.5) return rest < 0.5 ? floor : floor + 1;
	return floor % 2 === 0 ? floor : floor + 1;
};

/**
 * The node of the grid of a town of the API's list, worked out exactly as the API does (`snap_to_grid` of
 * `app/collectors/grid.py`, Python's rounding). Only for an answer that does not publish the node itself (`grid_lat`, `grid_lon`):
 * the site never works out the cell of a town of that list in any other way.
 */
export function apiGridNode(lat: number, lon: number): { lat: number; lon: number } {
	const snap = (v: number) =>
		Math.round(roundHalfEven(v / WEATHER_GRID_DEG) * WEATHER_GRID_DEG * 1e4) / 1e4 + 0;
	let lonNode = snap(lon);
	if (lonNode > 180) lonNode -= 360;
	else if (lonNode < -180) lonNode += 360;
	// Rounded to 4 decimals once more after the turn, as the API does (no 179.95000000000002).
	return { lat: Math.min(90, Math.max(-90, snap(lat))), lon: Math.round(lonNode * 1e4) / 1e4 + 0 };
}

/**
 * The answer of the API's `GET /v1/towns/weather` as the site serves it. Every value is read by the NAME of its field, never by
 * its position (the API adds fields at the end). A value the API did not give stays null: no zero, no default. Left out of the
 * answer: a town with no temperature (no pill is drawn without it), a reading older than `TOWNS_NOW_MAX_AGE_S`, and the towns
 * of a cell already given (two towns of one cell share their reading; the first, the most populated, stands).
 */
export function townsNowFromApi(body: unknown, nowS: number): TownsNowAnswer {
	const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : null;
	if (!b || !Array.isArray(b.fields) || !Array.isArray(b.towns))
		return { usable: false, reason: 'unreadable' };
	if (b.status !== 'ok') return { usable: false, reason: 'not_ok' };
	if (b.stale !== false) return { usable: false, reason: 'stale' };
	const index = new Map<string, number>();
	b.fields.forEach((name, i) => typeof name === 'string' && !index.has(name) && index.set(name, i));
	// The rain of 3 hours is what the pill's drop is made of: an API that does not give it is not used (the page reads as before).
	if (!index.has('rain_3h_mm')) return { usable: false, reason: 'no_rain_3h' };
	if (!index.has('lat') || !index.has('lon') || !index.has('temp_c'))
		return { usable: false, reason: 'unreadable' };
	// The cells of the page are those of a 0.05° grid: an API on another grid is not read.
	if (finite(b.grid_deg) && Math.abs(b.grid_deg - WEATHER_GRID_DEG) > 1e-9)
		return { usable: false, reason: 'unreadable' };
	const at = (row: unknown[], name: string) => (index.has(name) ? row[index.get(name)!] : null);
	const cells = new Map<string, Cell[]>();
	for (const raw of b.towns) {
		if (!Array.isArray(raw)) continue;
		const lat = at(raw, 'lat');
		const lon = at(raw, 'lon');
		const temp = num(at(raw, 'temp_c'));
		if (!finite(lat) || !finite(lon) || temp === null) continue;
		const timeUtc = num(at(raw, 'time_utc'));
		if (timeUtc === null || nowS - timeUtc > TOWNS_NOW_MAX_AGE_S) continue;
		// The cell the API published for the town, else the one it works out (`apiGridNode`): never the page's own rounding.
		const gridLat = num(at(raw, 'grid_lat'));
		const gridLon = num(at(raw, 'grid_lon'));
		const node =
			gridLat !== null && gridLon !== null ? { lat: gridLat, lon: gridLon } : apiGridNode(lat, lon);
		const key = cellKey(node);
		if (cells.has(key)) continue;
		const code = num(at(raw, 'weather_code'));
		const day = at(raw, 'is_day');
		cells.set(key, [
			node.lat,
			node.lon,
			timeUtc,
			temp,
			code === null ? null : Math.round(code),
			typeof day === 'boolean' ? day : null,
			num(at(raw, 'wind_kmh')),
			num(at(raw, 'wind_dir_deg')),
			num(at(raw, 'gust_kmh')),
			num(at(raw, 'rain_3h_mm'))
		]);
	}
	if (!cells.size) return { usable: false, reason: 'empty' };
	const generated = num(b.generated_utc);
	return {
		usable: true,
		generatedUtc: generated ?? nowS,
		fields: TOWNS_NOW_FIELDS,
		towns: [...cells.values()],
		attribution: typeof b.attribution === 'string' ? b.attribution : null
	};
}

/**
 * What a pill shows of a row, by the name of its fields (a row of another order, or with more fields, is read the same); null
 * when the row has no temperature. The rain is the 3 hours of the model, and a drop is drawn from `RAIN_SHOWN_MM` as for any
 * pill: a rain the API did not give is no drop (the pill has no zero of its own to show). The wind is the strongest gust, else
 * the mean wind, only when it is strong. A day or night the API did not give is read as day, as `readAt` does.
 */
export function townNowReading(row: readonly unknown[], fields: readonly string[]): TownReading | null {
	const at = (name: TownsNowField): unknown => {
		const i = fields.indexOf(name);
		return i >= 0 ? row[i] : null;
	};
	const temp = num(at('tempC'));
	if (temp === null) return null;
	const day = at('isDay') !== false;
	const gust = num(at('gustKmh'));
	const wind = num(at('windKmh'));
	return {
		kind: atNight(wmoKind(num(at('weatherCode'))), day),
		temp,
		tempMin: null,
		rainMm: num(at('rain3hMm')) ?? 0,
		wind: (gust ?? 0) >= GUST_SHOWN_KMH || (wind ?? 0) >= WIND_SHOWN_KMH ? (gust ?? wind) : null,
		windDeg: num(at('windDeg')),
		day
	};
}

/** The readings of an answer by cell of the weather grid (`cellKey`): what the page looks a town up in. */
export function townsNowReadings(answer: TownsNowAnswer): Map<string, TownReading> {
	const readings = new Map<string, TownReading>();
	if (!answer.usable) return readings;
	const lat = answer.fields.indexOf('lat');
	const lon = answer.fields.indexOf('lon');
	if (lat < 0 || lon < 0) return readings;
	for (const row of answer.towns) {
		const la = row[lat];
		const lo = row[lon];
		if (!finite(la) || !finite(lo)) continue;
		const reading = townNowReading(row, answer.fields);
		if (reading) readings.set(cellKey({ lat: la, lon: lo }), reading);
	}
	return readings;
}
