// The beaches and the ski areas of France that the API's list of towns holds (`GET /v1/towns/weather`, columns `kind` and
// `place_id`, ADR 0095 of vigie-api), drawn on the home map as pills of the "Weather" layer among the towns, sorted and spaced by
// the same rule, as the Home Assistant card draws them (vigie-api#353): a ski area from the zoom the base map names a town at, a
// beach from a village's, each after the towns and before the villages. The site serves them, shortened, as
// `/data/town-places.json?kind=<kind>`: their position, their kind, their id in the API's catalogue and their name. Their weather
// is that of their cell, read as a town's (the snapshot `/data/towns-now.json` at "now", `/data/towns.json` otherwise).
// Pure functions, shared by the server (which reads the API's answer) and the page.

/** The kinds of places of the list drawn as towns, in the order a page asks them (the ski areas come at a farther zoom). */
export const TOWN_PLACE_KINDS = ['ski_area', 'beach'] as const;
export type TownPlaceKind = (typeof TOWN_PLACE_KINDS)[number];

export const isTownPlaceKind = (value: unknown): value is TownPlaceKind =>
	typeof value === 'string' && (TOWN_PLACE_KINDS as readonly string[]).includes(value);

/** The fields of a row of the answer of the site, in this order. A row is read by the position of its name in `fields`. */
export const TOWN_PLACES_FIELDS = ['lat', 'lon', 'id', 'name'] as const;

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
			places: (number | string)[][];
			/** The credit of the list of places (the catalogues they come from); null when the API did not give it. */
			attribution: string | null;
	  };

/** A beach or a ski area as the map draws it. `id` is its id in the API's catalogue (`/v1/beaches/map`, `/v1/ski/areas`). */
export interface TownPlace {
	kind: TownPlaceKind;
	id: string;
	name: string;
	lat: number;
	lon: number;
}

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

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
 * nothing is made up. An answer without `kind` (an API older than ADR 0095) is not usable.
 */
export function townPlacesFromApi(body: unknown, kind: TownPlaceKind): TownPlacesAnswer {
	const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : null;
	if (!b || !Array.isArray(b.fields) || !Array.isArray(b.towns)) return { usable: false, kind };
	const index = new Map<string, number>();
	b.fields.forEach((name, i) => typeof name === 'string' && !index.has(name) && index.set(name, i));
	if (!['lat', 'lon', 'name', 'kind', 'place_id'].every((name) => index.has(name)))
		return { usable: false, kind };
	const at = (row: unknown[], name: string) => row[index.get(name)!];
	const places: (number | string)[][] = [];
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
		places.push([lat, lon, id, name.trim()]);
	}
	return {
		usable: true,
		kind,
		fields: TOWN_PLACES_FIELDS,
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
	const [la, lo, i, n] = TOWN_PLACES_FIELDS.map((name) => (a.fields as unknown[]).indexOf(name));
	if ([la, lo, i, n].some((x) => x < 0)) return [];
	const out: TownPlace[] = [];
	for (const row of a.places) {
		if (!Array.isArray(row)) continue;
		const lat = row[la];
		const lon = row[lo];
		const id = row[i];
		const name = row[n];
		if (!finite(lat) || !finite(lon) || typeof id !== 'string' || !id || typeof name !== 'string' || !name)
			continue;
		out.push({ kind, id, name, lat, lon });
	}
	return out;
}

/** The surf spot whose Sea page a beach's button opens: the nearest one, this far at most (km); the Home Assistant card's rule. */
export const BEACH_SPOT_KM = 5;

/** The address of the page a place's button opens, its Sea page or its Mountain page. */
export const placePagePath = (kind: TownPlaceKind, id: string) =>
	`${kind === 'beach' ? '/surf' : '/mountain'}/${encodeURIComponent(id)}`;
