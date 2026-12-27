// The localities, resorts and natural places of France that the IGN names and GeoNames does not hold (Hossegor,
// Avoriaz, La Mongie, Cap Ferret...), from the completion service of the Géoplateforme. Pure functions: the server
// asks the service (src/lib/server/ignPlaces.ts) and puts these places below those of GeoNames, as a group of their own.
import { fold, type PlaceMatch } from '#lib/places.js';

export const IGN_PLACES_ATTRIBUTION = 'Localities: IGN, Géoplateforme (data.geopf.fr), Licence Ouverte 2.0';

/** The kinds of the IGN kept, by the word of its `poiType`; any other (a church, a post office, a river) is left out. */
export const IGN_KINDS = {
	'lieu-dit habité': 'locality',
	quartier: 'district',
	plage: 'beach',
	ile: 'island',
	cap: 'cape',
	dune: 'dune',
	baie: 'bay'
} as const;
export type IgnKind = (typeof IGN_KINDS)[keyof typeof IGN_KINDS];

/** A place of the IGN, in the shape of a place of GeoNames; `region` is its department or overseas territory. */
export interface IgnPlace extends PlaceMatch {
	source: 'ign';
	kind: IgnKind;
	/** The town it is part of, when the IGN gives one. */
	commune: string | null;
	/** The IGN gave neither its town nor its postcode, found beside it: the village of a town merged into another. */
	merged?: true;
}

/** One result of the completion service (`/geocodage/completion`, `type=PositionOfInterest`). */
export interface IgnCompletion {
	x: number;
	y: number;
	names?: string[];
	poiType?: string[];
	city?: string | null;
	zipcode?: string | null;
}

/** At most this many places of the IGN under those of GeoNames. */
export const IGN_LIMIT = 5;
/** A place of the IGN of the same name as a place of GeoNames this close is that place. */
export const SAME_PLACE_KM = 3;
/** A place the IGN gives without a town is that of the town it gives this close in the same answer (Conques, 1.7 km from the middle of
 *  Conques-en-Rouergue: the villages of the towns merged since 2016 have no town nor postcode). */
export const TOWN_KM = 3;
/** Two places of the IGN of the same name this close are one (a beach drawn twice). */
export const TWIN_KM = 1;

// The departments and the overseas territories, by the start of their postcode.
const DEPARTMENTS: Record<string, string> = {
	'01': 'Ain', '02': 'Aisne', '03': 'Allier', '04': 'Alpes-de-Haute-Provence', '05': 'Hautes-Alpes',
	'06': 'Alpes-Maritimes', '07': 'Ardèche', '08': 'Ardennes', '09': 'Ariège', '10': 'Aube', '11': 'Aude',
	'12': 'Aveyron', '13': 'Bouches-du-Rhône', '14': 'Calvados', '15': 'Cantal', '16': 'Charente',
	'17': 'Charente-Maritime', '18': 'Cher', '19': 'Corrèze', '21': "Côte-d'Or", '22': "Côtes-d'Armor",
	'23': 'Creuse', '24': 'Dordogne', '25': 'Doubs', '26': 'Drôme', '27': 'Eure', '28': 'Eure-et-Loir',
	'29': 'Finistère', '30': 'Gard', '31': 'Haute-Garonne', '32': 'Gers', '33': 'Gironde', '34': 'Hérault',
	'35': 'Ille-et-Vilaine', '36': 'Indre', '37': 'Indre-et-Loire', '38': 'Isère', '39': 'Jura', '40': 'Landes',
	'41': 'Loir-et-Cher', '42': 'Loire', '43': 'Haute-Loire', '44': 'Loire-Atlantique', '45': 'Loiret', '46': 'Lot',
	'47': 'Lot-et-Garonne', '48': 'Lozère', '49': 'Maine-et-Loire', '50': 'Manche', '51': 'Marne',
	'52': 'Haute-Marne', '53': 'Mayenne', '54': 'Meurthe-et-Moselle', '55': 'Meuse', '56': 'Morbihan',
	'57': 'Moselle', '58': 'Nièvre', '59': 'Nord', '60': 'Oise', '61': 'Orne', '62': 'Pas-de-Calais',
	'63': 'Puy-de-Dôme', '64': 'Pyrénées-Atlantiques', '65': 'Hautes-Pyrénées', '66': 'Pyrénées-Orientales',
	'67': 'Bas-Rhin', '68': 'Haut-Rhin', '69': 'Rhône', '70': 'Haute-Saône', '71': 'Saône-et-Loire', '72': 'Sarthe',
	'73': 'Savoie', '74': 'Haute-Savoie', '75': 'Paris', '76': 'Seine-Maritime', '77': 'Seine-et-Marne',
	'78': 'Yvelines', '79': 'Deux-Sèvres', '80': 'Somme', '81': 'Tarn', '82': 'Tarn-et-Garonne', '83': 'Var',
	'84': 'Vaucluse', '85': 'Vendée', '86': 'Vienne', '87': 'Haute-Vienne', '88': 'Vosges', '89': 'Yonne',
	'90': 'Territoire de Belfort', '91': 'Essonne', '92': 'Hauts-de-Seine', '93': 'Seine-Saint-Denis',
	'94': 'Val-de-Marne', '95': "Val-d'Oise", '971': 'Guadeloupe', '972': 'Martinique', '973': 'Guyane',
	'974': 'La Réunion', '975': 'Saint-Pierre-et-Miquelon', '976': 'Mayotte', '977': 'Saint-Barthélemy',
	'978': 'Saint-Martin'
}; // prettier-ignore

// The country code GeoNames gives the overseas territories, so that both lists name them the same way.
const OVERSEAS_CC: Record<string, string> = {
	'971': 'GP', '972': 'MQ', '973': 'GF', '974': 'RE', '975': 'PM', '976': 'YT', '977': 'BL', '978': 'MF'
}; // prettier-ignore

/** The department of a postcode: `20` is Corsica (two departments, told apart by the third figure). */
export function departmentOf(zipcode: string | null | undefined): { name: string; cc: string } | null {
	const zip = (zipcode ?? '').trim();
	if (!/^\d{5}$/.test(zip)) return null;
	if (zip.startsWith('97') || zip.startsWith('98')) {
		const code = zip.slice(0, 3);
		return DEPARTMENTS[code] ? { name: DEPARTMENTS[code], cc: OVERSEAS_CC[code] ?? 'FR' } : null;
	}
	if (zip.startsWith('20')) return { name: Number(zip) < 20200 ? 'Corse-du-Sud' : 'Haute-Corse', cc: 'FR' };
	const name = DEPARTMENTS[zip.slice(0, 2)];
	return name ? { name, cc: 'FR' } : null;
}

// South, west, north, east of the overseas territories, for a place the IGN gives without a postcode (an island, a cape):
// its territory is told by where it is. Anywhere else is metropolitan France, whose department is then not known.
const OVERSEAS_BOXES: [string, number, number, number, number][] = [
	['975', 46.7, -56.5, 47.2, -56.1], ['977', 17.85, -62.95, 17.97, -62.78], ['978', 18.0, -63.2, 18.13, -62.95],
	['971', 15.8, -61.85, 16.55, -60.95], ['972', 14.35, -61.25, 14.9, -60.8], ['973', 2.1, -54.7, 5.9, -51.5],
	['974', -21.45, 55.2, -20.85, 55.85], ['976', -13.05, 44.95, -12.6, 45.35]
]; // prettier-ignore

/** The overseas territory a point is in, as `departmentOf` names it, or null (metropolitan France, or not known). */
export function territoryAt(lat: number, lon: number): { name: string; cc: string } | null {
	const box = OVERSEAS_BOXES.find(([, s, w, n, e]) => s <= lat && lat <= n && w <= lon && lon <= e);
	return box ? { name: DEPARTMENTS[box[0]], cc: OVERSEAS_CC[box[0]] } : null;
}

const KM_PER_DEGREE = 111.195;
function km(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
	const x = (b.lon - a.lon) * Math.cos((((a.lat + b.lat) / 2) * Math.PI) / 180);
	return Math.hypot(b.lat - a.lat, x) * KM_PER_DEGREE;
}

/** Whether a name answers a query, as the search of GeoNames does: the same name, or a word of it that starts so. */
function answers(name: string, q: string): boolean {
	const key = fold(name);
	return key === q || key.startsWith(q) || key.includes(' ' + q);
}

// The order of the kinds among places of the same rank: an inhabited place, then a natural one, then a district of a town.
const KIND_ORDER: Record<IgnKind, number> = {
	locality: 0,
	beach: 1,
	island: 1,
	cape: 1,
	dune: 1,
	bay: 1,
	district: 2
};

/**
 * The places of the IGN to show under those of GeoNames for a query: the kinds of `IGN_KINDS` whose name answers it,
 * not already among the places of GeoNames, one per name and spot. The same name first; then a place in a town whose
 * name holds the query (« Hossegor » of Soorts-Hossegor before the hamlet of Geloux); then by kind (`KIND_ORDER`); the
 * order of the service otherwise.
 */
export function ignPlaces(
	results: IgnCompletion[],
	query: string,
	geonames: PlaceMatch[],
	limit = IGN_LIMIT
): IgnPlace[] {
	const q = fold(query.split(',', 1)[0]);
	if (q.length < 2) return [];
	const found: IgnPlace[] = [];
	const towns = results.flatMap((r) => {
		const name = r.names?.[0]?.trim();
		const at = { lat: Number(r.y), lon: Number(r.x) };
		return name && r.poiType?.includes('commune') && r.zipcode ? [{ name, zipcode: r.zipcode, ...at }] : [];
	});
	for (const r of results) {
		const name = r.names?.[0]?.trim();
		const lat = Number(r.y),
			lon = Number(r.x);
		if (!name || !Number.isFinite(lat) || !Number.isFinite(lon) || !answers(name, q)) continue;
		const word = (r.poiType ?? []).find((t) => t in IGN_KINDS) as keyof typeof IGN_KINDS | undefined;
		if (!word) continue;
		const at = { lat, lon };
		const key = fold(name);
		if (
			geonames.some((g) => [g.name, g.nameFr].some((n) => n && fold(n) === key) && km(g, at) <= SAME_PLACE_KM)
		)
			continue;
		if (found.some((f) => fold(f.name) === key && km(f, at) <= TWIN_KM)) continue;
		const town =
			r.city?.trim() || r.zipcode
				? null
				: towns.filter((t) => km(t, at) <= TOWN_KM).sort((a, b) => km(a, at) - km(b, at))[0];
		const department = departmentOf(r.zipcode ?? town?.zipcode) ?? territoryAt(lat, lon);
		found.push({
			source: 'ign',
			kind: IGN_KINDS[word],
			name,
			commune: r.city?.trim() || town?.name || null,
			region: department?.name ?? null,
			cc: department?.cc ?? 'FR',
			lat: Math.round(lat * 1e4) / 1e4,
			lon: Math.round(lon * 1e4) / 1e4,
			population: null,
			...(town && { merged: true as const })
		});
	}
	const rank = (p: IgnPlace) => [
		fold(p.name) === q ? 0 : 1,
		p.commune && fold(p.commune).includes(q) ? 0 : 1,
		KIND_ORDER[p.kind]
	];
	return found
		.map((p, i) => ({ p, i, r: rank(p) }))
		.sort((a, b) => a.r[0] - b.r[0] || a.r[1] - b.r[1] || a.r[2] - b.r[2] || a.i - b.i)
		.map(({ p }) => p)
		.slice(0, limit);
}

/**
 * The places of a search in their order: those of GeoNames, then those of the IGN; but a village that has the very name asked, in a town
 * named after it, comes first when GeoNames has no place of that name (« Conques », of Conques-en-Rouergue, before Conques-sur-Orbiel).
 * Only a village of a merged town (`merged`), once a town itself: the hamlet of Rueil, of Rueil-la-Gadelière, stays after Rueil-Malmaison.
 */
export function inOrder(query: string, geonames: PlaceMatch[], ign: IgnPlace[]): PlaceMatch[] {
	const q = fold(query.split(',', 1)[0]);
	const first = ign[0];
	const village =
		first?.merged === true &&
		first.kind === 'locality' &&
		fold(first.name) === q &&
		fold(first.commune ?? '').includes(q);
	if (!village || geonames.some((g) => [g.name, g.nameFr].some((n) => n && fold(n) === q)))
		return [...geonames, ...ign];
	return [first, ...geonames, ...ign.slice(1)];
}

/**
 * « de » and a town's name as French writes it: « d'Embrun », « du Bourget », « des Contamines-Montjoie », « de La Clusaz ».
 * A town starting with an H is elided too (« d'Hossegor »), as for most French towns.
 */
export function ofTown(commune: string): string {
	const le = /^Le (.+)$/.exec(commune);
	if (le) return `du ${le[1]}`;
	const les = /^Les (.+)$/.exec(commune);
	if (les) return `des ${les[1]}`;
	return /^[AEIOUYHÀÂÉÈÊËÎÏÔÛÜ]/i.test(commune) ? `d'${commune}` : `de ${commune}`;
}

/** Whether a place of the search is one of the IGN. */
export function isIgnPlace(place: PlaceMatch): place is IgnPlace {
	return (place as Partial<IgnPlace>).source === 'ign';
}
