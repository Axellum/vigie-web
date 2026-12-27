// Search of the places by name (GeoNames). Pure functions: the server reads the file and keeps the list.

export interface PlaceMatch {
	name: string;
	/** Its name in French when French speakers name it otherwise (« Genève » for Geneva): places of 50,000 people or more. */
	nameFr?: string;
	region: string | null;
	/** The region's name in French when it differs (« Bretagne » for Brittany, « Genève » for Geneva). */
	regionFr?: string;
	cc: string;
	lat: number;
	lon: number;
	population: number | null;
}

export interface PlaceEntry extends PlaceMatch {
	/** The name and the other names, folded (`fold`). */
	keys: string[];
}

export const PLACES_ATTRIBUTION = 'Places: GeoNames (https://www.geonames.org/), CC BY 4.0';

/** Lowercase, without accents, apostrophes and dashes made plain, spaces squeezed. */
export function fold(text: string): string {
	return text
		.normalize('NFD')
		.replace(/\p{M}/gu, '')
		.toLowerCase()
		.replace(/[’‘`]/g, "'")
		.replace(/[-‐‑–]/g, ' ')
		.replace(/\s+/g, ' ')
		.trim();
}

/** One line of `data/places.tsv.gz` (scripts/build-places.mjs); null when it cannot be read. */
export function parsePlaceLine(line: string): PlaceEntry | null {
	const [name, others, cc, region, lat, lon, population, nameFr, regionFr] = line.split('\t');
	const la = Number(lat),
		lo = Number(lon);
	if (!name || !cc || !Number.isFinite(la) || !Number.isFinite(lo)) return null;
	const keys = [...new Set([name, ...(others ? others.split('|') : [])].map(fold))];
	const pop = Number(population);
	return {
		name,
		...(nameFr ? { nameFr } : {}),
		region: region || null,
		...(region && regionFr ? { regionFr } : {}),
		cc,
		lat: la,
		lon: lo,
		population: Number.isFinite(pop) && pop > 0 ? pop : null,
		keys
	};
}

/** The name of a place to show in a language: its French name in French when it has one. */
export function placeName(place: Pick<PlaceMatch, 'name' | 'nameFr'>, lang: string): string {
	return (lang === 'fr' && place.nameFr) || place.name;
}

/**
 * The region of a place to show in a language, in French in French when it has a French name; null when the place has no
 * region or when the region bears the name shown for the place (« Genève, Suisse » rather than « Genève, Genève, Suisse »).
 */
export function placeRegion(
	place: Pick<PlaceMatch, 'name' | 'nameFr' | 'region' | 'regionFr'>,
	lang: string
): string | null {
	const region = (lang === 'fr' && place.regionFr) || place.region;
	return region && fold(region) !== fold(placeName(place, lang)) ? region : null;
}

const KM_PER_DEGREE = 111.2;

/** How much farther than the nearest place a more populated one may be and still name the point. */
const NAMING_SLACK_KM = 1.5;

/** Beyond this, no place names a point (the open sea, an empty land). */
export const NAMING_MAX_KM = 25;

/**
 * The place that names a point, for the Android app's place "Ici" that follows the phone: among the places
 * within 1.5 km of the nearest one, the most populated, so that a city wins over its districts ("Paris"
 * rather than "Paris 04 Hôtel-de-Ville", "Marseille" rather than "Belsunce"); null when no place is within
 * 25 km (`maxKm`: a farther place is no candidate, however populated). A flat distance is enough at that range.
 */
export function nearestPlace(
	entries: readonly (PlaceMatch | PlaceEntry)[],
	lat: number,
	lon: number,
	maxKm = NAMING_MAX_KM
): PlaceMatch | null {
	const shrink = Math.cos((lat * Math.PI) / 180);
	const near: { entry: PlaceMatch | PlaceEntry; km: number }[] = [];
	let nearest = Infinity;
	for (const entry of entries) {
		const dLat = entry.lat - lat;
		if (Math.abs(dLat) * KM_PER_DEGREE > maxKm) continue;
		let dLon = Math.abs(entry.lon - lon);
		if (dLon > 180) dLon = 360 - dLon;
		const km = Math.hypot(dLat, dLon * shrink) * KM_PER_DEGREE;
		if (km > maxKm) continue;
		near.push({ entry, km });
		nearest = Math.min(nearest, km);
	}
	let best: { entry: PlaceMatch | PlaceEntry; km: number } | null = null;
	for (const n of near) {
		if (n.km > nearest + NAMING_SLACK_KM) continue;
		const people = n.entry.population ?? 0;
		const bestPeople = best?.entry.population ?? 0;
		if (!best || people > bestPeople || (people === bestPeople && n.km < best.km)) best = n;
	}
	if (!best) return null;
	return withoutKeys(best.entry);
}

/** A place as it is sent, without the folded names of the search. */
function withoutKeys(entry: PlaceMatch | PlaceEntry): PlaceMatch {
	const { keys: _keys, ...match } = entry as PlaceEntry;
	return match;
}

/** The farthest a point of a cell of the weather grid (0.05°) may be from its node, km (at the equator, where it is widest). */
const CELL_REACH_KM = Math.SQRT2 * 0.025 * KM_PER_DEGREE;

/**
 * The places among which the one that names a point is, for any point of the cell of the weather grid around the node `lat`, `lon`:
 * the browser sends the node only and chooses (`nearestPlace`) with the exact point, which it keeps. A point of the cell is at most
 * `CELL_REACH_KM` from the node, so its nearest place is within that of the node's nearest one, twice, and the slack is added.
 */
export function placesOfCell(entries: readonly PlaceEntry[], lat: number, lon: number): PlaceMatch[] {
	const reach = NAMING_MAX_KM + CELL_REACH_KM;
	const shrink = Math.cos((lat * Math.PI) / 180);
	const near: { entry: PlaceEntry; km: number }[] = [];
	let nearest = Infinity;
	for (const entry of entries) {
		const dLat = entry.lat - lat;
		if (Math.abs(dLat) * KM_PER_DEGREE > reach) continue;
		let dLon = Math.abs(entry.lon - lon);
		if (dLon > 180) dLon = 360 - dLon;
		const km = Math.hypot(dLat, dLon * shrink) * KM_PER_DEGREE;
		if (km > reach) continue;
		near.push({ entry, km });
		nearest = Math.min(nearest, km);
	}
	// A tenth of a kilometre more: the distances of the point and of the node are not shrunk at quite the same latitude.
	const limit = nearest + 2 * CELL_REACH_KM + NAMING_SLACK_KM + 0.1;
	return near.filter((n) => n.km <= limit).map((n) => withoutKeys(n.entry));
}

/** The countries of GeoNames that are France: the overseas departments and collectivities have a code of their own. */
export const FRANCE = new Set(['FR', 'GP', 'MQ', 'GF', 'RE', 'YT', 'PM', 'BL', 'MF', 'NC', 'PF', 'WF']);

/** With France first, how many times its people a place of France counts: a namesake abroad larger than that stays before it. */
const FRANCE_WEIGHT = 20;

/**
 * The places whose name (or another name) matches the query: the same name first, then a name that starts
 * with it, then a word of the name that starts with it; the most populated first within each. "Paris,
 * Texas" or "Paris, US" keeps the places whose region or country matches the part after the comma. With `franceFirst` (the search
 * in French), the same places, those of France, overseas included, before the others of the same kind of match, unless the
 * other one is far larger (`FRANCE_WEIGHT`): « Valence » is the one of the Drôme before the one of Spain, « Montréal » stays the
 * city of Canada, not the village of the Aude, and « Bern » stays Bern, not Bernay.
 */
export function searchPlaces(
	entries: PlaceEntry[],
	query: string,
	countryNames: (cc: string) => string[] = () => [],
	limit = 8,
	franceFirst = false
): PlaceMatch[] {
	const [rawName, rawWhere = ''] = query.split(',', 2);
	const q = fold(rawName);
	const where = fold(rawWhere);
	if (q.length < 2) return [];
	const scored: { entry: PlaceEntry; score: number }[] = [];
	for (const entry of entries) {
		let score = 0;
		for (const key of entry.keys) {
			if (key === q) score = Math.max(score, 3);
			else if (key.startsWith(q)) score = Math.max(score, 2);
			else if (key.includes(' ' + q)) score = Math.max(score, 1);
			if (score === 3) break;
		}
		if (score === 0) continue;
		if (where) {
			const places = [
				entry.cc.toLowerCase(),
				fold(entry.region ?? ''),
				fold(entry.regionFr ?? ''),
				...countryNames(entry.cc).map(fold)
			];
			if (!places.some((p) => p && p.startsWith(where))) continue;
		}
		scored.push({ entry, score });
	}
	scored.sort((a, b) => b.score - a.score || (b.entry.population ?? 0) - (a.entry.population ?? 0));
	const out: { match: PlaceMatch; score: number }[] = [];
	const seen = new Set<string>();
	for (const { entry, score } of scored) {
		const key = `${entry.name}|${entry.region}|${entry.cc}`;
		if (seen.has(key)) continue;
		seen.add(key);
		const { keys: _keys, ...match } = entry;
		out.push({ match, score });
		if (out.length >= limit) break;
	}
	if (franceFirst) {
		const weight = (p: PlaceMatch) => (p.population ?? 0) * (FRANCE.has(p.cc) ? FRANCE_WEIGHT : 1);
		out.sort((a, b) => b.score - a.score || weight(b.match) - weight(a.match));
	}
	return out.map((o) => o.match);
}

/** Whether two names are of one place: the same, or one that begins or ends the other ("Hossegor", "Soorts-Hossegor"). */
export function sameName(a: string, b: string): boolean {
	const [x, y] = [fold(a), fold(b)];
	if (!x || !y) return false;
	return (
		x === y || x.startsWith(`${y} `) || x.endsWith(` ${y}`) || y.startsWith(`${x} `) || y.endsWith(` ${x}`)
	);
}
