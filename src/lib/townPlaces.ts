// The beaches and the ski areas of France that the API's list of towns holds (`GET /v1/towns/weather`, columns `kind` and
// `place_id`, ADR 0095 of vigie-api), drawn on the home map as pills of the "Weather" layer among the towns, sorted and spaced by
// a ski area from the zoom the base map names a town at, a beach from a village's (the Home Assistant card's zooms, vigie-api#353).
// They come after every town the base map names, so that none of them takes a town's place; the ski areas first, the biggest
// first (their lifts, then their drop, read in the API's catalogue `GET /v1/ski/snow-summary`), then the beaches. The site serves
// them, shortened, as `/data/town-places.json?kind=<kind>`: their position and their name, and for a ski area its id in the
// API's catalogue (its Mountain page) and its size. Their weather is that of their cell, read as a town's (the snapshot
// `/data/towns-now.json` at "now", `/data/towns.json` otherwise).
// Pure functions, shared by the server (which reads the API's answer) and the page.

/** The kinds of places of the list drawn as towns, in the order a page asks them (the ski areas come at a farther zoom). */
export const TOWN_PLACE_KINDS = ['ski_area', 'beach'] as const;
export type TownPlaceKind = (typeof TOWN_PLACE_KINDS)[number];

export const isTownPlaceKind = (value: unknown): value is TownPlaceKind =>
	typeof value === 'string' && (TOWN_PLACE_KINDS as readonly string[]).includes(value);

/**
 * The fields of a row of the answer of the site for each kind, in this order. A row is read by the position of its name in
 * `fields`. A beach has no id: its button opens the page of the surf spot nearest to it, not a page of its own. A ski area has
 * its id (its Mountain page) and its size: its lifts and its drop (m), null when the API's catalogue does not give them.
 */
export const TOWN_PLACES_FIELDS: Record<TownPlaceKind, readonly string[]> = {
	beach: ['lat', 'lon', 'name'],
	ski_area: ['lat', 'lon', 'id', 'name', 'lifts', 'drop_m']
};

/** The size of a ski area as the API's catalogue gives it: its lifts and its drop (m, top less foot), null when it lacks one. */
export interface SkiAreaSize {
	lifts: number | null;
	dropM: number | null;
}

/**
 * The answer of `/data/town-places.json?kind=<kind>`. `usable` false: the API's list cannot be read, or does not hold the kinds
 * of places (an API older than ADR 0095); the map then draws the towns alone.
 */
export type TownPlacesAnswer =
	| { usable: false; kind: TownPlaceKind }
	| {
			usable: true;
			kind: TownPlaceKind;
			fields: readonly string[];
			/** One row per place of that kind, in the order of `fields`. */
			places: (number | string | null)[][];
			/** The credit of the list of places (the catalogues they come from); null when the API did not give it. */
			attribution: string | null;
	  };

/**
 * A beach or a ski area as the map draws it. `id` is a ski area's id in the API's catalogue (`/v1/ski/areas`), null for a beach;
 * `lifts` and `dropM` are a ski area's size (null when unknown, and for a beach).
 */
export interface TownPlace {
	kind: TownPlaceKind;
	id: string | null;
	name: string;
	lat: number;
	lon: number;
	lifts: number | null;
	dropM: number | null;
}

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/**
 * The size of each ski area of the API's catalogue (`GET /v1/ski/snow-summary`, as the site reads it), by its id: its lifts, and
 * its drop when its top and its foot are both known. The ski triangles of the "Mountain & Snow" layer rank them by lifts too.
 */
export function skiAreaSizes(
	areas: readonly { id: string; lifts: number | null; footM: number | null; topM: number | null }[]
): Map<string, SkiAreaSize> {
	const out = new Map<string, SkiAreaSize>();
	for (const a of areas) {
		const lifts = finite(a.lifts) && a.lifts >= 0 ? a.lifts : null;
		const dropM =
			finite(a.topM) && finite(a.footM) && a.topM >= a.footM ? Math.round(a.topM - a.footM) : null;
		out.set(a.id, { lifts, dropM });
	}
	return out;
}

/**
 * The part of the API's credit that names the list (`Towns: …`, with its catalogues of beaches and ski areas): the credit less
 * the credits of the weather sources (`sources`), which the pills name through the weather they draw. Null without one.
 */
export function listCredit(attribution: unknown, sources: unknown): string | null {
	if (typeof attribution !== 'string' || !attribution.trim()) return null;
	const weather = new Set(
		sources && typeof sources === 'object'
			? Object.values(sources as Record<string, unknown>).filter((s): s is string => typeof s === 'string')
			: []
	);
	const parts = attribution
		.split(' | ')
		.map((p) => p.trim())
		.filter((p) => p && !weather.has(p));
	return parts.length ? parts.join(' | ') : null;
}

/**
 * The places of one kind of the API's answer of `GET /v1/towns/weather`, as the site serves them. Every value is read by the NAME
 * of its field, never by its position (the API adds fields at the end). A row without a position, an id or a name is left out:
 * nothing is made up. An answer without `kind` (an API older than ADR 0095) is not usable. `sizes` gives the size of a ski area
 * by its id (the API's catalogue of the ski areas); one it does not hold has a null size.
 */
export function townPlacesFromApi(
	body: unknown,
	kind: TownPlaceKind,
	sizes: ReadonlyMap<string, SkiAreaSize> = new Map()
): TownPlacesAnswer {
	const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : null;
	if (!b || !Array.isArray(b.fields) || !Array.isArray(b.towns)) return { usable: false, kind };
	const index = new Map<string, number>();
	b.fields.forEach((name, i) => typeof name === 'string' && !index.has(name) && index.set(name, i));
	if (!['lat', 'lon', 'name', 'kind', 'place_id'].every((name) => index.has(name)))
		return { usable: false, kind };
	const at = (row: unknown[], name: string) => row[index.get(name)!];
	const places: (number | string | null)[][] = [];
	const seen = new Set<string>();
	for (const raw of b.towns) {
		if (!Array.isArray(raw) || at(raw, 'kind') !== kind) continue;
		const lat = at(raw, 'lat');
		const lon = at(raw, 'lon');
		const id = at(raw, 'place_id');
		const name = at(raw, 'name');
		if (!finite(lat) || !finite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) continue;
		if (typeof id !== 'string' || !id || typeof name !== 'string' || !name.trim() || seen.has(id)) continue;
		seen.add(id);
		if (kind === 'beach') places.push([lat, lon, name.trim()]);
		else {
			const size = sizes.get(id);
			places.push([lat, lon, id, name.trim(), size?.lifts ?? null, size?.dropM ?? null]);
		}
	}
	return {
		usable: true,
		kind,
		fields: TOWN_PLACES_FIELDS[kind],
		places,
		attribution: listCredit(b.attribution, b.sources)
	};
}

/** The places of an answer of the site, read by the names of its fields; none when it is not usable or not of its kind. */
export function townPlacesOf(answer: unknown): TownPlace[] {
	const a = answer && typeof answer === 'object' ? (answer as Record<string, unknown>) : null;
	if (
		!a ||
		a.usable !== true ||
		!isTownPlaceKind(a.kind) ||
		!Array.isArray(a.fields) ||
		!Array.isArray(a.places)
	)
		return [];
	const kind = a.kind;
	const fields = a.fields as unknown[];
	const [la, lo, n] = ['lat', 'lon', 'name'].map((name) => fields.indexOf(name));
	if ([la, lo, n].some((x) => x < 0)) return [];
	// A ski area needs its id (its Mountain page); a beach has none. The size is read when it is there.
	const [i, li, dr] = ['id', 'lifts', 'drop_m'].map((name) => fields.indexOf(name));
	if (kind === 'ski_area' && i < 0) return [];
	const size = (v: unknown) => (finite(v) && v >= 0 ? v : null);
	const out: TownPlace[] = [];
	for (const row of a.places) {
		if (!Array.isArray(row)) continue;
		const lat = row[la];
		const lon = row[lo];
		const name = row[n];
		const id = kind === 'ski_area' ? row[i] : null;
		if (!finite(lat) || !finite(lon) || typeof name !== 'string' || !name) continue;
		if (kind === 'ski_area' && (typeof id !== 'string' || !id)) continue;
		out.push({
			kind,
			id: typeof id === 'string' ? id : null,
			name,
			lat,
			lon,
			lifts: kind === 'ski_area' && li >= 0 ? size(row[li]) : null,
			dropM: kind === 'ski_area' && dr >= 0 ? size(row[dr]) : null
		});
	}
	return out;
}

/** The surf spot whose Sea page a beach's button opens: the nearest one, this far at most (km); the Home Assistant card's rule. */
export const BEACH_SPOT_KM = 5;

/** The address of the page a place's button opens, its Sea page or its Mountain page. */
export const placePagePath = (kind: TownPlaceKind, id: string) =>
	`${kind === 'beach' ? '/surf' : '/mountain'}/${encodeURIComponent(id)}`;
