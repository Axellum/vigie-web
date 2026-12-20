// Zones to watch, as a person sets them in their account: a circle, a drawn polygon, a country or an
// official warning area, with the lowest level and the kinds of alert wanted. Pure functions: the server
// checks a form with them before anything reaches the database.
import { cleanName } from './names';
import { asProfile, type Profile } from './profiles';
import type { Level } from './types';

/** 'VIGILANCE' is the official warnings; the others are the API's categories of hazard. */
export const ALERT_KINDS = [
	'VIGILANCE',
	'EARTHQUAKE',
	'TSUNAMI',
	'VOLCANO',
	'HURRICANE',
	'TORNADO',
	'FLOOD',
	'EXTREME_RAIN',
	'WILDFIRE',
	'SOLAR_STORM'
] as const;
export type AlertKind = (typeof ALERT_KINDS)[number];

export const ZONE_RADII_KM = [5, 10, 25, 50, 100, 300, 500, 1000];
export const MIN_LEVELS: Level[] = ['YELLOW', 'ORANGE', 'RED'];
export const MAX_ZONES = 10;
export const MAX_CORNERS = 200;

export type ZoneShape =
	| { kind: 'circle'; lat: number; lon: number; radiusKm: number }
	| { kind: 'polygon'; corners: [number, number][] }
	| { kind: 'country'; country: string }
	| { kind: 'area'; country: string; area: string };

/** `profile` only orders the cards of "near me" for the zone; the alerts follow the level and the kinds. */
export type ZoneInput = ZoneShape & {
	name: string;
	minLevel: Level;
	kinds: AlertKind[];
	profile: Profile | null;
};

export type ZoneError = 'name' | 'shape' | 'level' | 'kinds';

const round3 = (v: number) => Math.round(v * 1000) / 1000 + 0;

function coordinate(value: unknown, limit: number): number | null {
	const n = typeof value === 'string' && value.trim() !== '' ? Number(value) : NaN;
	return Number.isFinite(n) && Math.abs(n) <= limit ? round3(n) : null;
}

function corners(value: unknown): [number, number][] | null {
	if (typeof value !== 'string' || value.length > 20_000) return null;
	let parsed: unknown;
	try {
		parsed = JSON.parse(value);
	} catch {
		return null;
	}
	if (!Array.isArray(parsed) || parsed.length < 3 || parsed.length > MAX_CORNERS) return null;
	const out: [number, number][] = [];
	for (const c of parsed) {
		if (!Array.isArray(c) || c.length !== 2) return null;
		const [lon, lat] = c;
		if (typeof lon !== 'number' || typeof lat !== 'number') return null;
		if (!Number.isFinite(lon) || !Number.isFinite(lat) || Math.abs(lon) > 180 || Math.abs(lat) > 85)
			return null;
		out.push([round3(lon), round3(lat)]);
	}
	return out;
}

/** Reads a zone from a form; the first problem found otherwise. The shape's own checks (a polygon that
 *  crosses itself, a country with no border) are the server's. */
export function parseZone(form: {
	get(name: string): unknown;
	getAll(name: string): unknown[];
}): { ok: true; zone: ZoneInput } | { ok: false; error: ZoneError } {
	const name = cleanName(form.get('name'));
	if (!name) return { ok: false, error: 'name' };
	const level = form.get('minLevel');
	if (typeof level !== 'string' || !(MIN_LEVELS as string[]).includes(level))
		return { ok: false, error: 'level' };
	const kinds = [...new Set(form.getAll('kinds'))].filter((k): k is AlertKind =>
		(ALERT_KINDS as readonly unknown[]).includes(k)
	);
	if (kinds.length === 0) return { ok: false, error: 'kinds' };
	// No profile, or one the site does not know, is no profile: never a refused zone.
	const base = { name, minLevel: level as Level, kinds, profile: asProfile(form.get('profile')) };

	const country =
		typeof form.get('country') === 'string' ? (form.get('country') as string).toUpperCase() : '';
	switch (form.get('kind')) {
		case 'circle': {
			const lat = coordinate(form.get('lat'), 90);
			const lon = coordinate(form.get('lon'), 180);
			const radiusKm = Number(form.get('radiusKm'));
			if (lat == null || lon == null || !ZONE_RADII_KM.includes(radiusKm))
				return { ok: false, error: 'shape' };
			return { ok: true, zone: { ...base, kind: 'circle', lat, lon, radiusKm } };
		}
		case 'polygon': {
			const c = corners(form.get('corners'));
			return c ? { ok: true, zone: { ...base, kind: 'polygon', corners: c } } : { ok: false, error: 'shape' };
		}
		case 'country':
			return /^[A-Z]{2}$/.test(country)
				? { ok: true, zone: { ...base, kind: 'country', country } }
				: { ok: false, error: 'shape' };
		case 'area': {
			const area = cleanName(form.get('area'), 120);
			return /^[A-Z]{2}$/.test(country) && area
				? { ok: true, zone: { ...base, kind: 'area', country, area } }
				: { ok: false, error: 'shape' };
		}
		default:
			return { ok: false, error: 'shape' };
	}
}

/**
 * Hundredths of a degree of `v` by PostgreSQL's numeric, the one rule of the site and of its database: a float8 is written
 * with 15 significant digits (`v::numeric`), then rounded half away from zero (`round`), or floored, or ceiled.
 * `Math.round(v * 100)` differs on half a hundredth: -1.445 is -1.45 in PostgreSQL, -1.44 by Math.round.
 */
function keptHundredths(v: number, way: 'round' | 'floor' | 'ceil'): number {
	const written = Math.abs(v).toPrecision(15);
	let whole = 0;
	let two = 0;
	let third = 0;
	let rest = false;
	if (written.includes('e')) {
		if (Math.abs(v) >= 1) return Math.round(v * 100); // no degree
		rest = v !== 0; // below a millionth: some of a hundredth, never half of one
	} else {
		const [w, d = ''] = written.split('.');
		whole = Number(w);
		two = Number(d.slice(0, 2).padEnd(2, '0'));
		third = Number(d[2] ?? '0');
		rest = /[1-9]/.test(d.slice(2));
	}
	const down = whole * 100 + two;
	const away = down + (rest ? 1 : 0);
	const n = way === 'round' ? down + (third >= 5 ? 1 : 0) : (way === 'floor') === v >= 0 ? down : away;
	return v < 0 ? -n : n;
}

/**
 * A kept point (a place, the centre of a circle zone) is kept to 0.01°, about 1 km: never the person's own position (Axel's
 * decision of 2026-12-20). PostgreSQL's `round(v::numeric, 2)::float8`; the database refuses a finer one (migration 022).
 */
export const roundKeptDeg = (v: number): number => keptHundredths(v, 'round') / 100 + 0;

const hundredthsDeg = (v: number, way: 'round' | 'floor' | 'ceil') => keptHundredths(v, way) / 100 + 0;

/** The box of 0.01° around corners: its lowest corner floored, its highest ceiled, in the order of ST_MakeEnvelope. */
export function keptBox(corners: [number, number][]): [number, number][] {
	const lons = corners.map(([lon]) => lon);
	const lats = corners.map(([, lat]) => lat);
	const [w, s] = [hundredthsDeg(Math.min(...lons), 'floor'), hundredthsDeg(Math.min(...lats), 'floor')];
	const [e, n] = [hundredthsDeg(Math.max(...lons), 'ceil'), hundredthsDeg(Math.max(...lats), 'ceil')];
	return [
		[w, s],
		[w, n],
		[e, n],
		[e, s]
	];
}

/**
 * The corners of a drawn zone kept to 0.01°, about 1 km: each moved out from the middle of the zone's box to the grid (floored
 * below the middle, ceiled above, rounded on it), so that the zone grows by less than 0.01° rather than shrinks; repeated
 * corners dropped. Fewer than three left: the box of 0.01° around it (keptBox), as for a shape that is no longer a valid
 * polygon (said by the database). Migration 022 does the same to the zones drawn before; the database refuses a finer corner.
 */
export function keptCorners(corners: [number, number][]): [number, number][] {
	const lons = corners.map(([lon]) => lon);
	const lats = corners.map(([, lat]) => lat);
	const midLon = (Math.min(...lons) + Math.max(...lons)) / 2;
	const midLat = (Math.min(...lats) + Math.max(...lats)) / 2;
	const out = (v: number, mid: number) => hundredthsDeg(v, v < mid ? 'floor' : v > mid ? 'ceil' : 'round');
	const moved: [number, number][] = [];
	for (const [lon, lat] of corners) {
		const c: [number, number] = [out(lon, midLon), out(lat, midLat)];
		const last = moved.at(-1);
		if (!last || last[0] !== c[0] || last[1] !== c[1]) moved.push(c);
	}
	while (moved.length > 1 && moved[0][0] === moved.at(-1)![0] && moved[0][1] === moved.at(-1)![1])
		moved.pop();
	return moved.length >= 3 ? moved : keptBox(corners);
}

/** The polygon as WKT, closed (PostGIS reads it). */
export function polygonWkt(c: [number, number][]): string {
	const ring = [...c, c[0]].map(([lon, lat]) => `${lon} ${lat}`).join(', ');
	return `POLYGON((${ring}))`;
}
