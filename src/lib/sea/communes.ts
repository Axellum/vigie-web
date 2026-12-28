// The communes of the coast and their beaches (vigie-api `GET /v1/sea/communes`, its ADR 0130): what the page of a commune shows
// (`/sea/communes/<id>`), worked out from the one answer of the commune and from the lists the site already keeps for every visitor
// (the weather of the towns, the tides of the beaches, the verdicts of the spots). Pure functions, shared by the server and the
// page. A value the sources did not give is left out, never guessed; nothing here is for safety.
import type { Verdict } from '../activities';
import { distanceKm } from '../near';
import { fold, sameName } from '../places';
import { beachKey, beachTides, type BeachTidesAnswer } from '../placeMarks';
import type { TideExtreme } from '../tides';
import { townNowReading, townsNowTooOld, type TownsNowAnswer } from '../townsNow';
import { cellKey, type TownReading } from '../townWeather';
import type { SeaOverview } from './overview';
import { placeFromApi, type Quality, type SeaPlace } from './places';
import { tideHoldsAtSite, type SeaShores } from './shores';

/** A commune has a page from this many bathing sites: under it, the page of the site itself says as much. */
export const MIN_BEACHES = 3;

export interface Commune {
	/** The words of the name and the INSEE code, which alone decides: `soorts-hossegor-40304`. */
	id: string;
	code: string;
	name: string;
	department: string;
	lat: number;
	lon: number;
	bathing: number;
}

/**
 * Whether a beach is on the open sea, for its waves and its tide: `sheltered` is a lagoon, a sea lake or a closed bay, where those of
 * the sea outside are wrong; null when the API does not say.
 */
export type Exposure = 'open' | 'sheltered' | null;

export interface CommuneSite {
	place: SeaPlace;
	/** The beach of the API's list of beaches beside the site, by which its weather and its tide are found; null: none within 300 m. */
	beach: { name: string; lat: number; lon: number; exposure: Exposure } | null;
}

export interface CommuneAnswer {
	commune: Commune;
	sites: CommuneSite[];
	ports: SeaPlace[];
	attribution: string | null;
}

const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v.trim() : null);

/** The address of a commune: words and the INSEE code, in lower case (`ajaccio-2a004`). */
const COMMUNE_ID = /^(?:[a-z0-9-]{1,80}-)?(\d{5}|2[ab]\d{3})$/;

/** The INSEE code an address ends with, in lower case; null when it cannot be one. */
export const communeCode = (id: string): string | null => COMMUNE_ID.exec(id)?.[1] ?? null;

export const communePath = (id: string) => `/sea/communes/${id}`;

/** The pages of the communes, for the sitemap; an id that cannot be one is ignored. */
export const communePaths = (communes: readonly Pick<Commune, 'id'>[]): string[] =>
	[...new Set(communes.filter((c) => communeCode(c.id)).map((c) => communePath(c.id)))].sort();

function communeFromApi(raw: unknown): Commune | null {
	const c = obj(raw);
	const [id, code, name, department] = [str(c.id), str(c.code), str(c.name), str(c.department)];
	const [lat, lon, bathing] = [num(c.lat), num(c.lon), num(c.bathing)];
	if (!id || !code || !name || !department || lat == null || lon == null || bathing == null) return null;
	return communeCode(id) === code.toLowerCase() ? { id, code, name, department, lat, lon, bathing } : null;
}

/** The communes of the API's list; null when it is not one, or not whole: a list cut short decides nothing. */
export function communeListFromApi(body: unknown): Commune[] | null {
	const b = obj(body);
	if (!Array.isArray(b.communes)) return null;
	const communes = b.communes.map(communeFromApi).filter((c): c is Commune => c != null);
	return communes.length && communes.length === num(b.count) ? communes : null;
}

/** The one reading of "open or sheltered" in what the API says of a beach: anything it does not state is not known. */
export function exposureOf(beach: unknown): Exposure {
	const b = obj(beach);
	if (b.water !== 'sea') return null;
	return b.exposure === 'open' || b.exposure === 'sheltered' ? b.exposure : null;
}

/** Whether a site faces the open sea: its own answer, or that of the beach beside it from an API that gives the sites none. */
export const siteExposure = ({ place, beach }: Pick<CommuneSite, 'place' | 'beach'>): Exposure =>
	place.exposure !== undefined ? place.exposure : (beach?.exposure ?? null);

const COVES = ['', 'anse ', 'baie ', 'crique ', 'calanque ', 'conche '];
const OF = ['', 'de ', 'de la ', "de l'", 'du ', 'des ', "d'"];

/**
 * The names a cove would have, in small letters, if it bore the name of a beach: "Anse Caritan" for "Caritan : Face Hotel". Whole
 * names only: a cove that shares one word with a beach ("Baie de Saint-Brieuc", "Saint Michel") is another place.
 */
export function coveNames(beaches: readonly string[]): string[] {
	const names = new Set<string>();
	for (const beach of beaches) {
		const own = beach
			.split(/[:(]/)[0]
			.trim()
			.toLowerCase()
			.replaceAll('’', "'")
			.replace(/^plage (de la |de l'|des |du |de |d')?/, '');
		if (own) for (const cove of COVES) for (const of of cove ? OF : ['']) names.add(cove + of + own);
	}
	return [...names];
}

/** A bathing site is taken for the nearest beach of the catalogue within this distance, as in the API's `/v1/sea/communes`. */
export const BESIDE_KM = 0.3;

/** Whether a bathing site faces the open sea; `judged` is false when the API does not say it (an older one, another country). */
export interface SiteSea {
	judged: boolean;
	exposure: Exposure;
}

/**
 * Read from the beaches nearest to a bathing site (`GET /v1/beaches`, however far they are, so that the answer tells whether the API
 * judges). The distances are measured again: the API rounds and sorts them to 100 m here, and to 10 m in its `/v1/sea/communes`.
 */
export function siteSeaFromApi(body: unknown, site: { lat: number; lon: number }): SiteSea {
	const list = obj(body).beaches;
	const nearest = (Array.isArray(list) ? list.map(obj) : [])
		.flatMap((beach) => {
			const [lat, lon] = [num(beach.lat), num(beach.lon)];
			return lat != null && lon != null ? [{ beach, km: distanceKm(site, { lat, lon }) }] : [];
		})
		.sort((a, b) => a.km - b.km)[0];
	const judged = nearest != null && 'exposure' in nearest.beach && nearest.beach.country === 'FR';
	return {
		judged,
		exposure: judged && Math.round(nearest.km * 100) / 100 <= BESIDE_KM ? exposureOf(nearest.beach) : null
	};
}

export function communeAnswerFromApi(body: unknown): CommuneAnswer | null {
	const b = obj(body);
	const commune = communeFromApi(b.commune);
	if (!commune || !Array.isArray(b.bathing)) return null;
	const sites = b.bathing.flatMap((raw): CommuneSite[] => {
		const place = placeFromApi(obj(raw).place);
		if (!place || place.type !== 'bathing' || !place.name) return [];
		const beach = obj(obj(raw).beach);
		const [name, lat, lon] = [str(beach.name), num(beach.lat), num(beach.lon)];
		return [
			{
				place,
				beach: name && lat != null && lon != null ? { name, lat, lon, exposure: exposureOf(beach) } : null
			}
		];
	});
	if (!sites.length) return null;
	const ports = (Array.isArray(b.ports) ? b.ports : [])
		.map(placeFromApi)
		.filter((p): p is SeaPlace => p?.type === 'port' && p.name != null);
	return { commune, sites, ports, attribution: str(b.attribution) };
}

// --- the beaches as the page shows them ----------------------------------------------------------------------------------------

const plain = (s: string) => s.normalize('NFKD').replace(/\p{M}/gu, '').toLowerCase();

/**
 * The name of a bathing site with the accents its source left out ("La Graviere"), taken word for word from the name of the beach
 * beside it ("Plage de la Gravière"). A word the beach does not have stays as it is.
 */
export function accented(name: string, beach: string | null | undefined): string {
	const words = new Map<string, string>();
	for (const w of beach?.match(/\p{L}+/gu) ?? []) if (plain(w) !== w.toLowerCase()) words.set(plain(w), w);
	return name.replace(/\p{L}+/gu, (w) => {
		const known = words.get(w.toLowerCase());
		if (!known) return w;
		// "Anse A l'Ane": the little word stays little. A name in capitals stays in capitals.
		if (w.length === 1) return known.toLowerCase();
		if (w === w.toUpperCase()) return known.toUpperCase();
		const upper = w[0] !== w[0].toLowerCase();
		return (upper ? known[0].toUpperCase() : known[0].toLowerCase()) + known.slice(1);
	});
}

/** A verdict of the surf at a beach, of the spot that is the beach itself. */
export interface BeachSurf {
	spot: { id: string; name: string };
	verdict: Verdict;
	slot: { start: number; end: number } | null;
}

/** A beach of the commune, with what is known of it now. */
export interface CommuneBeach {
	/** The page of the site (`/sea/places/<id>`). */
	id: string;
	/** Its part of the page's address (`#la-graviere-0480`). */
	slug: string;
	name: string;
	lat: number;
	lon: number;
	quality: Quality | null;
	exposure: Exposure;
	/** The weather of its cell now, with when it was read; null when it is not known. */
	weather: (BeachWeather & { timeUtc: number }) | null;
	/** The turns of the sea, only at a beach known to be on the open sea, or where its tide holds without its waves. */
	turns: TideExtreme[] | null;
	/** Not known to face the open sea, and the tide holds there: the waves alone are not told (ADR 0139 of vigie-api). */
	tideOnly: boolean;
	surf: BeachSurf | null;
}

export interface BeachWeather {
	reading: TownReading;
	weatherCode: number | null;
	windKmh: number | null;
	windDeg: number | null;
	gustKmh: number | null;
}

/** A spot of the surf is the beach itself within this distance (Vigie's choice). At Hossegor the beaches of the sea lake are 930 m
 *  from the nearest spot of the ocean: a kilometre would give them its waves. */
export const SAME_BEACH_KM = 0.3;

/** The weather of the cells the beaches are in, from the snapshot of the towns, which has a row for the cell of every beach. */
function weatherByCell(now: TownsNowAnswer): Map<string, BeachWeather & { timeUtc: number }> {
	const out = new Map<string, BeachWeather & { timeUtc: number }>();
	if (!now.usable) return out;
	const { fields } = now;
	for (const row of now.towns) {
		const at = (name: string) => num(row[fields.indexOf(name)]);
		const [lat, lon, timeUtc] = [at('lat'), at('lon'), at('timeUtc')];
		const reading = townNowReading(row, fields);
		if (lat == null || lon == null || timeUtc == null || !reading) continue;
		out.set(cellKey({ lat, lon }), {
			reading,
			timeUtc,
			weatherCode: at('weatherCode'),
			windKmh: at('windKmh'),
			windDeg: at('windDeg'),
			gustKmh: at('gustKmh')
		});
	}
	return out;
}

const slugOf = (id: string) => id.replace(/^bathing-/, '');

/** A beach of the open sea without a tide of its own takes that of the nearest one within this distance: about a cell of the
 *  model of the tide (1/30 of a degree: 3.7 km north to south, 2.4 km west to east in the north of France). */
export const SAME_TIDE_KM = 3;

/** The turns at the beach beside a site of the open sea, else at the nearest beach that has some. */
function turnsNear(
	{ place, beach }: CommuneSite,
	turns: ReadonlyMap<string, TideExtreme[]>,
	points: readonly { lat: number; lon: number }[]
): TideExtreme[] | null {
	const own = beach && turns.get(beachKey(beach));
	if (own) return own;
	let best: { lat: number; lon: number } | null = null;
	let nearest = SAME_TIDE_KM;
	for (const point of points) {
		const km = distanceKm(place, point);
		if (km <= nearest) [best, nearest] = [point, km];
	}
	return best && (turns.get(beachKey(best)) ?? null);
}

/** The beaches of a commune with their weather, their tide and the verdict of the surf, from answers every visitor shares. */
export function communeBeaches(
	answer: CommuneAnswer,
	now: TownsNowAnswer,
	tides: BeachTidesAnswer,
	overview: SeaOverview | null,
	shores: SeaShores | null = null
): CommuneBeach[] {
	const cells = weatherByCell(now);
	const turns = beachTides(tides);
	const points = tides.usable ? tides.beaches.map(([lat, lon]) => ({ lat, lon })) : [];
	return answer.sites.map((site) => {
		const { place, beach } = site;
		const exposure = siteExposure(site);
		const open = exposure === 'open';
		const tideOnly = exposure === null && shores !== null && tideHoldsAtSite(shores, place);
		let surf: BeachSurf | null = null;
		if (open && overview) {
			let nearest = SAME_BEACH_KM;
			for (const spot of overview.spots) {
				const km = distanceKm(place, spot);
				const found = spot.activities.find((a) => a.id === 'surf');
				if (km > nearest || !found?.available || !found.verdict) continue;
				nearest = km;
				surf = { spot: { id: spot.id, name: spot.name }, verdict: found.verdict, slot: found.slot };
			}
		}
		return {
			id: place.id,
			slug: slugOf(place.id),
			name: accented(place.name ?? '', beach?.name),
			lat: place.lat,
			lon: place.lon,
			quality: place.quality,
			exposure,
			weather: (beach && cells.get(cellKey(beach))) ?? cells.get(cellKey(place)) ?? null,
			turns: open || tideOnly ? turnsNear(site, turns, points) : null,
			tideOnly,
			surf
		};
	});
}

/** The weather of a beach while it is still "now": a page kept open, or a copy, does not show an old one as the weather of now. */
export const freshWeather = (beach: Pick<CommuneBeach, 'weather'>, nowS: number) =>
	beach.weather && !townsNowTooOld(beach.weather.timeUtc, nowS) ? beach.weather : null;

/**
 * The turns for the hours a page may stay open, from the last one before `atS` however old it is: where the sea hardly moves, two turns
 * may be seventeen hours apart, and without the one before the page would not see that there is next to no tide.
 */
export function turnsAround(turns: readonly TideExtreme[], atS: number, hours = 37): TideExtreme[] {
	const last = turns.findLastIndex((e) => e.t <= atS);
	return turns.slice(Math.max(last, 0)).filter((e) => e.t < atS + hours * 3600);
}

/** The groups of the list: the open sea, the sheltered waters, then the beaches not known; empty ones left out. */
export function byExposure(
	beaches: readonly CommuneBeach[]
): { exposure: Exposure; beaches: CommuneBeach[] }[] {
	return (['open', 'sheltered', null] as const)
		.map((exposure) => ({ exposure, beaches: beaches.filter((b) => b.exposure === exposure) }))
		.filter((g) => g.beaches.length);
}

/** How many beaches have each class of water, best first; the sites without one left out. */
export function qualities(
	beaches: readonly Pick<CommuneBeach, 'quality'>[]
): { quality: Quality; count: number }[] {
	return (['excellent', 'good', 'sufficient', 'poor'] as const)
		.map((quality) => ({ quality, count: beaches.filter((b) => b.quality === quality).length }))
		.filter((q) => q.count);
}

/** The best verdict of the surf among the beaches; null when none has one. */
export function bestSurf(beaches: readonly CommuneBeach[]): BeachSurf | null {
	const rank: Record<Verdict, number> = { good: 0, possible: 1, poor: 2 };
	return beaches.reduce<BeachSurf | null>(
		(best, b) => (b.surf && (!best || rank[b.surf.verdict] < rank[best.verdict]) ? b.surf : best),
		null
	);
}

/**
 * The waves and the water are read once for the whole page, at one beach of the open sea: they are shown at the beaches of the open
 * sea within this distance of it (about a cell of the wave model), and left out farther along the coast.
 */
export const SAME_SEA_KM = 5;

/** The beach the waves are read at: the one of the open sea with the most others of the open sea around it; null without any. */
export function seaPoint(beaches: readonly CommuneBeach[]): CommuneBeach | null {
	const open = beaches.filter((b) => b.exposure === 'open');
	const around = (b: CommuneBeach) => open.filter((o) => distanceKm(b, o) <= SAME_SEA_KM).length;
	return open.reduce<CommuneBeach | null>((best, b) => (!best || around(b) > around(best) ? b : best), null);
}

/** The box that holds the beaches: west, south, east, north. */
export function boxOf(points: readonly { lat: number; lon: number }[]): [number, number, number, number] {
	const [lats, lons] = [points.map((p) => p.lat), points.map((p) => p.lon)];
	return [Math.min(...lons), Math.min(...lats), Math.max(...lons), Math.max(...lats)];
}

/** A town and a place of the spots whose names say the same are one within this distance, km. */
const COMMUNE_KM = 8;

/**
 * The communes that have a page, by the name of the place the spots give ("Lacanau-Océan" is at Lacanau); a place without one is left
 * out. The page of a commune says all its beaches, where the map only has those the waves are worked out for.
 */
export function communesOfSpots(
	spots: readonly { place?: string | null; lat: number; lon: number }[],
	communes: readonly Commune[]
): Record<string, { id: string; name: string }> {
	const out: Record<string, { id: string; name: string }> = {};
	for (const s of spots) {
		if (!s.place || out[s.place]) continue;
		const near = communes.filter(
			(c) => c.bathing >= MIN_BEACHES && sameName(c.name, s.place!) && distanceKm(c, s) <= COMMUNE_KM
		);
		const it = near.find((c) => fold(c.name) === fold(s.place!)) ?? near[0];
		if (it) out[s.place] = { id: it.id, name: it.name };
	}
	return out;
}
