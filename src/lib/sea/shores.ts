// Whether a place is at a beach that faces the open sea, for the page of a place and the shared screens: the waves and the tide there
// are those of the open sea near, which do not hold for a marine lake, a lagoon or a closed bay (ADR 0131 of vigie-api). The site
// serves every beach and bathing site of France in one list (`/data/sea-shores.json`), and the browser looks for the place in it: its
// position is not sent. Pure functions, shared by the server and the page.
import { distanceKm } from '../near';
import { beachOf } from '../scene/beaches';
import type { SeaPlace } from './places';

/** `open`: known to face the open sea; `calm`: sheltered, on a lake, or not known to face it. */
export type Shore = 'open' | 'calm';

/** A place is at a beach within this distance of its point, as a bathing site is in the API's `/v1/sea/communes`. */
export const AT_BEACH_KM = 0.3;

/** Two beaches as near as that are told apart by nothing: the pages round a place to 0.001 degree. In doubt it is the `calm` one. */
const TIE_KM = 0.05;

/** The answer of `/data/sea-shores.json`: the points, latitude and longitude. */
export interface SeaShores {
	open: [number, number][];
	calm: [number, number][];
	/** Those of `calm` where the tide of the open sea holds all the same, its waves alone being unknown. Left out by an older API. */
	tide?: [number, number][];
	/** The beaches the site draws, by the file of their drawing, at the points of the bathing sites whose page shows them. */
	drawn?: [file: string, lat: number, lon: number][];
}

/** Where the beaches of the list are, by the codes of the borders: France, its overseas departments, Saint-Martin,
 *  Saint-Barthélemy and Saint-Pierre-et-Miquelon. Elsewhere the list says nothing and is not asked. */
const COUNTRIES = new Set(['FR', 'GP', 'MQ', 'GF', 'RE', 'YT', 'MF', 'BL', 'PM']);
export const hasShores = (cc: string): boolean => COUNTRIES.has(cc);

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/**
 * From the API's `GET /v1/beaches/tides`, which names every beach of France and gives a curve to those of the open sea alone, and
 * from the bathing sites the API judges (`exposure`; an older API does not say it, and they are left out). Its `tide_without_waves`
 * names the beaches and the sites where the tide holds without the waves. Null when it is no list.
 */
export function shoresFromApi(tides: unknown, sites: readonly SeaPlace[]): SeaShores | null {
	const b = tides && typeof tides === 'object' ? (tides as Record<string, unknown>) : {};
	if (!Array.isArray(b.fields) || !Array.isArray(b.beaches)) return null;
	const [la, lo, cu] = ['lat', 'lon', 'curve'].map((name) => (b.fields as unknown[]).indexOf(name));
	if ([la, lo, cu].some((i) => i < 0)) return null;
	const id = b.fields.indexOf('place_id');
	const ids = b.tide_without_waves;
	const holds = new Set<unknown>(Array.isArray(ids) ? ids : []);
	const out: SeaShores = { open: [], calm: [], ...(Array.isArray(ids) ? { tide: [] } : {}) };
	const add = (place: unknown, open: boolean, at: [number, number]) => {
		out[open ? 'open' : 'calm'].push(at);
		if (!open && holds.has(place)) out.tide?.push(at);
	};
	for (const row of b.beaches)
		if (Array.isArray(row) && finite(row[la]) && finite(row[lo]))
			add(row[id], finite(row[cu]), [row[la], row[lo]]);
	if (!out.open.length) return null;
	for (const { id: site, lat, lon, exposure } of sites) {
		if (exposure !== undefined) add(site, exposure === 'open', [lat, lon]);
		const file = beachOf(site)?.file;
		if (file) (out.drawn ??= []).push([file, lat, lon]);
	}
	return out;
}

/** A kept place is rounded to 0.01 degree (migration 022): its real point is within half of that. */
const KEPT_DEG = 0.01;
const kept = (v: number) => Math.abs(v / KEPT_DEG - Math.round(v / KEPT_DEG)) < 1e-6;

/** The points of the square of a kilometre a kept place stands for. */
function inSquareOf(place: { lat: number; lon: number }) {
	const half = KEPT_DEG / 2 + 1e-9;
	return ([lat, lon]: [number, number]) =>
		Math.abs(lat - place.lat) <= half && Math.abs(lon - place.lon) <= half;
}

/**
 * What the beach nearest to a place says, within `AT_BEACH_KM`; null when the place is at none. A place given to 0.01 degree, as the
 * kept ones are, can be at any beach of its square of a kilometre: one that is not of the open sea is enough for `calm`.
 */
export function shoreAt(shores: SeaShores, place: { lat: number; lon: number }): Shore | null {
	if (kept(place.lat) && kept(place.lon)) {
		const inSquare = inSquareOf(place);
		return shores.calm.some(inSquare) ? 'calm' : shores.open.some(inSquare) ? 'open' : null;
	}
	const nearest = (points: [number, number][]) => {
		let best = Infinity;
		for (const [lat, lon] of points)
			if (Math.abs(lat - place.lat) <= 0.01) best = Math.min(best, distanceKm(place, { lat, lon }));
		return best;
	};
	const open = nearest(shores.open);
	const calm = nearest(shores.calm);
	if (Math.min(open, calm) > AT_BEACH_KM) return null;
	return calm <= Math.min(open + TIE_KM, AT_BEACH_KM) ? 'calm' : 'open';
}

/**
 * Whether the tide of the open sea holds at a place that is `calm` for `shoreAt`: at every beach that may be its own. A breakwater
 * stops the waves, not the tide (ADR 0139 of vigie-api).
 */
export function tideHoldsAt(shores: SeaShores, place: { lat: number; lon: number }): boolean {
	const holds = new Set(shores.tide?.map(String));
	if (!holds.size) return false;
	let own: [number, number][];
	if (kept(place.lat) && kept(place.lon)) own = shores.calm.filter(inSquareOf(place));
	else {
		const near = shores.calm
			.filter(([lat]) => Math.abs(lat - place.lat) <= 0.01)
			.map((at) => ({ at, km: distanceKm(place, { lat: at[0], lon: at[1] }) }));
		const limit = Math.min(AT_BEACH_KM, Math.min(...near.map((b) => b.km)) + TIE_KM);
		own = near.filter((b) => b.km <= limit).map((b) => b.at);
	}
	return own.length > 0 && own.every((at) => holds.has(String(at)));
}

/** Whether the list names this very site among those where the tide holds without the waves: by its own point, as the API gives it. */
export const tideHoldsAtSite = (shores: SeaShores, { lat, lon }: { lat: number; lon: number }): boolean =>
	shores.tide?.some(([la, lo]) => la === lat && lo === lon) ?? false;

let asked: Promise<SeaShores> | null = null;

/** The list, asked once for a visit; again after a failure. */
export function readShores(): Promise<SeaShores> {
	asked ??= fetch('/data/sea-shores.json')
		.then((r) => (r.ok ? (r.json() as Promise<SeaShores>) : Promise.reject(new Error(String(r.status)))))
		.catch((e) => {
			asked = null;
			throw e;
		});
	return asked;
}

/** Forgets the list (the tests). */
export const resetShores = () => (asked = null);
