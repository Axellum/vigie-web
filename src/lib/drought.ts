// French VigiEau drought restrictions (`GET /v1/point.drought` and `GET /v1/drought`).
// Only defined for French metropolitan and DROM territories (`FR`, `GP`, `MQ`, `GF`, `RE`, `YT`);
// outside coverage or when `outside_coverage` is returned, nothing is fabricated or displayed.
import { type Lang, inLang } from './i18n';
import { edgeDistanceKm, geometryHolds, type Borders, type Place } from './near';
import type { Level } from './types';

export type DroughtLevel = 'vigilance' | 'alerte' | 'alerte_renforcee' | 'crise';
export type DroughtWaterType = 'AEP' | 'SUP' | 'SOU';
export type DroughtPointStatusKind = 'available' | 'confirmed_none' | 'unavailable';
export type DroughtResponseStatusKind =
	DroughtPointStatusKind | 'outside_coverage' | 'ambiguous_commune' | 'invalid_query';

export const DROUGHT_COUNTRIES = new Set(['FR', 'GP', 'MQ', 'GF', 'RE', 'YT']);

const LEVELS = new Set<DroughtLevel>(['vigilance', 'alerte', 'alerte_renforcee', 'crise']);
const WATER_TYPES = new Set<DroughtWaterType>(['AEP', 'SUP', 'SOU']);
const POINT_STATUSES = new Set<DroughtPointStatusKind>(['available', 'confirmed_none', 'unavailable']);
const RESPONSE_STATUSES = new Set<DroughtResponseStatusKind>([
	'available',
	'confirmed_none',
	'unavailable',
	'outside_coverage',
	'ambiguous_commune',
	'invalid_query'
]);

export interface DroughtAvailability {
	status: string;
	asOf: string | null;
	sourceRevision: string | null;
	officialUrl: string | null;
	freshness: string | null;
	pendingSince: string | null;
}

export interface DroughtZoneSummary {
	id: number;
	name: string;
	waterType: DroughtWaterType;
	level: DroughtLevel | null;
	influencedResource: boolean | null;
	decreeValidUntil: string | null;
}

/**
 * Where in the cell VigiEau was read, when the node of the cell is outside its territories and the API read it on the part of the
 * cell inside one (`cell_part`, ADR 0092 of vigie-api): the zone found there may not be the place's.
 */
export interface DroughtCellPart {
	lat: number;
	lon: number;
	country: string | null;
}

export interface DroughtStatus {
	status: DroughtPointStatusKind;
	maxLevel: DroughtLevel | null;
	restrictionsInForce: boolean | null;
	department: string | null;
	zones: DroughtZoneSummary[];
	availability: Record<string, DroughtAvailability>;
	asOf: string | null;
	attribution: string | null;
	cellPart?: DroughtCellPart | null;
}

export interface DroughtDecree {
	id: number | null;
	pdfUrl: string | null;
	frameworkPdfUrl: string | null;
	validFrom: string | null;
	validUntil: string | null;
}

export interface DroughtUsageRestriction {
	id: number | null;
	name: string;
	theme: string;
	description: string | null;
	concernsIndividual: boolean | null;
	concernsBusiness: boolean | null;
	concernsMunicipality: boolean | null;
	concernsFarm: boolean | null;
}

export interface DroughtZone {
	id: number;
	name: string;
	code: string | null;
	waterType: DroughtWaterType;
	department: string | null;
	level: DroughtLevel | null;
	influencedResource: boolean | null;
	sandreId: number | null;
	decree: DroughtDecree | null;
	municipalDecreeUrl: string | null;
	usages: DroughtUsageRestriction[];
}

export interface DroughtResponse {
	status: DroughtResponseStatusKind;
	note: string | null;
	ambiguousWaterTypes: DroughtWaterType[];
	maxLevel: DroughtLevel | null;
	restrictionsInForce: boolean | null;
	department: string | null;
	zones: DroughtZone[];
	availability: Record<string, DroughtAvailability>;
	asOf: string | null;
	stale: boolean;
	attribution: string | null;
	cellPart?: DroughtCellPart | null;
}

const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v.trim() : null);
const bool = (v: unknown): boolean | null => (typeof v === 'boolean' ? v : null);

const levelOf = (v: unknown): DroughtLevel | null => {
	const s = str(v);
	return s && LEVELS.has(s as DroughtLevel) ? (s as DroughtLevel) : null;
};

const waterTypeOf = (v: unknown): DroughtWaterType | null => {
	const s = str(v);
	return s && WATER_TYPES.has(s as DroughtWaterType) ? (s as DroughtWaterType) : null;
};

function cellPartFromApi(raw: unknown): DroughtCellPart | null {
	const c = obj(raw);
	const lat = num(c.lat);
	const lon = num(c.lon);
	return lat == null || lon == null ? null : { lat, lon, country: str(c.country) };
}

function availabilityFromApi(raw: unknown): Record<string, DroughtAvailability> {
	const out: Record<string, DroughtAvailability> = {};
	for (const [k, v] of Object.entries(obj(raw))) {
		const a = obj(v);
		const status = str(a.status);
		if (!status) continue;
		out[k] = {
			status,
			asOf: str(a.as_of),
			sourceRevision: str(a.source_revision),
			officialUrl: str(a.official_url),
			freshness: str(a.freshness),
			pendingSince: str(a.pending_since)
		};
	}
	return out;
}

/** Parse compact drought status embedded in `GET /v1/point`. Null outside FR/DROM coverage or when absent. */
export function droughtStatusFromApi(raw: unknown): DroughtStatus | null {
	if (!raw || typeof raw !== 'object') return null;
	const r = obj(raw);
	const status = str(r.status);
	if (!status || !POINT_STATUSES.has(status as DroughtPointStatusKind)) return null;
	const zones = (Array.isArray(r.zones) ? r.zones : []).flatMap((item): DroughtZoneSummary[] => {
		const z = obj(item);
		const id = num(z.id);
		const name = str(z.name);
		const waterType = waterTypeOf(z.water_type);
		if (id == null || !name || !waterType) return [];
		return [
			{
				id,
				name,
				waterType,
				level: levelOf(z.level),
				influencedResource: bool(z.influenced_resource),
				decreeValidUntil: str(z.decree_valid_until)
			}
		];
	});
	return {
		status: status as DroughtPointStatusKind,
		maxLevel: levelOf(r.max_level),
		restrictionsInForce: bool(r.restrictions_in_force),
		department: str(r.department),
		zones,
		availability: availabilityFromApi(r.availability),
		asOf: str(r.as_of),
		attribution: str(r.attribution),
		cellPart: cellPartFromApi(r.cell_part)
	};
}

/** Parse full response of `GET /v1/drought`. Returns null only for malformed payloads. */
export function droughtFromApi(raw: unknown): DroughtResponse | null {
	if (!raw || typeof raw !== 'object') return null;
	const r = obj(raw);
	const status = str(r.status);
	if (!status || !RESPONSE_STATUSES.has(status as DroughtResponseStatusKind)) return null;
	const zones = (Array.isArray(r.zones) ? r.zones : []).flatMap((item): DroughtZone[] => {
		const z = obj(item);
		const id = num(z.id);
		const name = str(z.name);
		const waterType = waterTypeOf(z.water_type);
		if (id == null || !name || !waterType) return [];
		const dec = z.decree && typeof z.decree === 'object' ? obj(z.decree) : null;
		const usages = (Array.isArray(z.usages) ? z.usages : []).flatMap((uItem): DroughtUsageRestriction[] => {
			const u = obj(uItem);
			const uName = str(u.name);
			const uTheme = str(u.theme);
			if (!uName || !uTheme) return [];
			return [
				{
					id: num(u.id),
					name: uName,
					theme: uTheme,
					description: str(u.description),
					concernsIndividual: bool(u.concerns_individual),
					concernsBusiness: bool(u.concerns_business),
					concernsMunicipality: bool(u.concerns_municipality),
					concernsFarm: bool(u.concerns_farm)
				}
			];
		});
		return [
			{
				id,
				name,
				code: str(z.code),
				waterType,
				department: str(z.department),
				level: levelOf(z.level),
				influencedResource: bool(z.influenced_resource),
				sandreId: num(z.sandre_id),
				decree: dec
					? {
							id: num(dec.id),
							pdfUrl: str(dec.pdf_url),
							frameworkPdfUrl: str(dec.framework_pdf_url),
							validFrom: str(dec.valid_from),
							validUntil: str(dec.valid_until)
						}
					: null,
				municipalDecreeUrl: str(z.municipal_decree_url),
				usages
			}
		];
	});
	const ambiguousWaterTypes = (Array.isArray(r.ambiguous_water_types) ? r.ambiguous_water_types : [])
		.map(waterTypeOf)
		.filter((wt): wt is DroughtWaterType => wt != null);
	return {
		status: status as DroughtResponseStatusKind,
		note: str(r.note),
		ambiguousWaterTypes,
		maxLevel: levelOf(r.max_level),
		restrictionsInForce: bool(r.restrictions_in_force),
		department: str(r.department),
		zones,
		availability: availabilityFromApi(r.availability),
		asOf: str(r.as_of),
		stale: r.stale === true,
		attribution: str(r.attribution),
		cellPart: cellPartFromApi(r.cell_part)
	};
}

/** Map VigiEau native drought level to Vigie badge colours without inventing an official Vigie warning level. */
export function droughtSeverityTone(level: DroughtLevel | null): Level | null {
	switch (level) {
		case 'vigilance':
			return 'YELLOW';
		case 'alerte':
		case 'alerte_renforcee':
			return 'ORANGE';
		case 'crise':
			return 'RED';
		default:
			return null;
	}
}

export function isCoveredDroughtCountry(cc: string | null | undefined): boolean {
	return !!cc && DROUGHT_COUNTRIES.has(cc.toUpperCase());
}

/** An answer read on the French part of the cell is shown for a place this close to France (a territory VigiEau covers). */
export const CELL_PART_NEAR_KM = 2;

/** Whether a territory VigiEau covers holds the place or is within `km` of it, on the site's simplified borders. */
export function nearDroughtTerritory(borders: Borders, place: Place, km = CELL_PART_NEAR_KM): boolean {
	return [...DROUGHT_COUNTRIES].some((cc) => {
		const polygons = borders[cc];
		if (!polygons) return false;
		const shape = { type: 'MultiPolygon' as const, coordinates: polygons };
		if (geometryHolds(shape, place)) return true;
		const d = edgeDistanceKm(shape, place);
		return d != null && d <= km;
	});
}

/** Whether the node of a cell is in no country, on the site's simplified borders: at sea, off a coast rather than past a border. */
export function nodeAtSea(borders: Borders, node: Place): boolean {
	return !Object.values(borders).some((coordinates) =>
		geometryHolds({ type: 'MultiPolygon', coordinates }, node)
	);
}

/**
 * What of an answer the place shows: an answer read at the node itself is the place's; one read on the French part of the cell
 * only for a place near France (`near`: `nearDroughtTerritory`, undefined while the borders load).
 */
export function droughtOfPlace<T extends { cellPart?: DroughtCellPart | null }>(
	value: T | null | undefined,
	near: boolean | undefined
): T | null {
	if (!value) return null;
	return !value.cellPart || near === true ? value : null;
}

/**
 * Whether the bubble of a town, which has no borders to tell on which side the town is, shows the summary of its cell: not one that
 * could not be read on the French part of the cell. The centre of Geneva would be told of a French outage; "Near me", which has the borders, says it.
 */
export function droughtInBubble(
	drought: Pick<DroughtStatus, 'status' | 'cellPart'> | null | undefined
): boolean {
	return !!drought && !(drought.status === 'unavailable' && drought.cellPart != null);
}

/** The order the water types are told in: drinking water, surface water, groundwater. */
const WATER_ORDER: readonly DroughtWaterType[] = ['AEP', 'SUP', 'SOU'];

/** What VigiEau says for each water type, in the order of `WATER_ORDER`. A type VigiEau does not list is in none of them. */
export interface DroughtWaterBreakdown {
	/** VigiEau names zones for these types: their levels are those of the zones. */
	zoned: DroughtWaterType[];
	/** VigiEau checked these types and has no zone in force for them. */
	none: DroughtWaterType[];
	/** VigiEau could not tell for these types: nothing is known of their restrictions. */
	unavailable: DroughtWaterType[];
	/** Some types are known (zoned or none) and some are not: the answer is told type by type. */
	partial: boolean;
}

/** Sorts the `availability` map of the API by what it says, type by type. Keys other than AEP, SUP and SOU are ignored. */
export function droughtWaterBreakdown(
	availability: Record<string, DroughtAvailability> | null | undefined
): DroughtWaterBreakdown {
	const pick = (status: DroughtPointStatusKind) =>
		WATER_ORDER.filter((wt) => availability?.[wt]?.status === status);
	const zoned = pick('available');
	const none = pick('confirmed_none');
	const unavailable = pick('unavailable');
	return { zoned, none, unavailable, partial: unavailable.length > 0 && zoned.length + none.length > 0 };
}

/**
 * The availability of a place: that of the detailed answer (`/v1/drought`) when it lists any type, else that of the summary
 * the weather carries (`/v1/point.drought`).
 */
export function droughtAvailabilityOf(
	detail: Pick<DroughtResponse, 'availability'> | null | undefined,
	status: Pick<DroughtStatus, 'availability'> | null | undefined
): Record<string, DroughtAvailability> {
	if (detail && Object.keys(detail.availability).length) return detail.availability;
	return status?.availability ?? {};
}

/** A list of water types in a sentence: `panel` for the lines of the panel, `brief` for the one-line summary. */
export function waterTypeList(
	lang: Lang,
	types: readonly DroughtWaterType[],
	form: 'panel' | 'brief'
): string {
	const prefix = form === 'panel' ? 'waterLower' : 'waterBrief';
	return types.map((wt) => droughtText(lang, `${prefix}.${wt}` as DroughtTextKey)).join(', ');
}

/**
 * The one-line summary of a place's drought restrictions, or null when there is nothing to say. When VigiEau answers for
 * some water types and not for others it names both, so that a type it could not read is never shown as free of
 * restrictions; when it could read none, the line says the drought is not known.
 */
export function droughtSummary(
	lang: Lang,
	status: string | null | undefined,
	maxLevel: DroughtLevel | null | undefined,
	availability: Record<string, DroughtAvailability> | null | undefined,
	{ cellPart = false, atSea = false }: { cellPart?: boolean; atSea?: boolean } = {}
): { text: string; muted: boolean } | null {
	const line = summaryLine(lang, status, maxLevel, availability);
	if (!line || !cellPart) return line;
	// Read on the French part of the cell, or on its land when its node is at sea: the line says so where it names its source.
	const title = droughtText(lang, 'summaryTitle');
	return line.text.startsWith(title)
		? {
				...line,
				text:
					droughtText(lang, atSea ? 'summaryTitleCellLand' : 'summaryTitleCellPart') +
					line.text.slice(title.length)
			}
		: line;
}

function summaryLine(
	lang: Lang,
	status: string | null | undefined,
	maxLevel: DroughtLevel | null | undefined,
	availability: Record<string, DroughtAvailability> | null | undefined
): { text: string; muted: boolean } | null {
	const b = droughtWaterBreakdown(availability);
	const unavailableFor = b.partial
		? droughtText(lang, 'summaryUnavailableFor', { types: waterTypeList(lang, b.unavailable, 'brief') })
		: null;
	const withUnavailable = (text: string) =>
		unavailableFor ? `${text}${droughtText(lang, 'summaryJoin')}${unavailableFor}` : text;
	if (maxLevel === 'vigilance')
		return { text: withUnavailable(droughtText(lang, 'summaryVigilance')), muted: false };
	if (maxLevel)
		return {
			text: withUnavailable(droughtText(lang, 'summaryActive', { level: droughtLevelLabel(lang, maxLevel) })),
			muted: false
		};
	if (b.partial) {
		const parts = [
			...(b.none.length
				? [droughtText(lang, 'summaryNoneFor', { types: waterTypeList(lang, b.none, 'brief') })]
				: []),
			unavailableFor!
		];
		return {
			text: droughtText(lang, 'summaryParts', { parts: parts.join(droughtText(lang, 'summaryJoin')) }),
			muted: true
		};
	}
	if (status === 'confirmed_none') return { text: droughtText(lang, 'summaryNone'), muted: true };
	if (status === 'unavailable') return { text: droughtText(lang, 'summaryUnavailable'), muted: true };
	return null;
}

const TEXT = {
	fr: {
		title: 'Sécheresse (VigiEau)',
		'level.vigilance': 'Vigilance',
		'level.alerte': 'Alerte',
		'level.alerte_renforcee': 'Alerte renforcée',
		'level.crise': 'Crise',
		'water.AEP': 'Eau potable',
		'water.SUP': 'Eaux superficielles (rivières, plans d’eau)',
		'water.SOU': 'Eaux souterraines (nappes)',
		'waterShort.AEP': 'Eau potable (AEP)',
		'waterShort.SUP': 'Eaux superficielles (SUP)',
		'waterShort.SOU': 'Eaux souterraines (SOU)',
		summaryTitle: 'Sécheresse (VigiEau)',
		summaryTitleCellPart: 'Sécheresse (VigiEau), lue sur la partie française de la maille',
		summaryTitleCellLand: 'Sécheresse (VigiEau), lue sur la partie terrestre de la maille',
		cellLandNote:
			'Lue sur la partie terrestre de la maille de 5 km de ce lieu : la zone de restriction peut ne pas être celle du lieu.',
		cellPartNote:
			'Lue sur la partie française de la maille de 5 km de ce lieu : la zone de restriction peut ne pas être celle du lieu.',
		summaryActive: 'Sécheresse (VigiEau) : {level}',
		summaryVigilance: 'Sécheresse (VigiEau) : vigilance (pas de restriction obligatoire)',
		summaryNone: 'Sécheresse (VigiEau) : aucune restriction en cours',
		summaryUnavailable: 'Sécheresse (VigiEau) : inconnue',
		'waterLower.AEP': 'eau potable',
		'waterLower.SUP': 'eaux superficielles (rivières, plans d’eau)',
		'waterLower.SOU': 'eaux souterraines (nappes)',
		'waterBrief.AEP': 'eau potable',
		'waterBrief.SUP': 'eaux superficielles',
		'waterBrief.SOU': 'eaux souterraines',
		summaryParts: 'Sécheresse (VigiEau) : {parts}',
		summaryNoneFor: 'aucune restriction pour {types}',
		summaryUnavailableFor: 'indisponible pour {types}',
		summaryJoin: ' ; ',
		noneForTypes: 'Aucune restriction en cours pour : {types}.',
		unavailableForType:
			'Indisponible pour : {types}. Pour ce type d’eau, l’absence affichée ne garantit pas l’absence de restriction.',
		unavailableForTypes:
			'Indisponible pour : {types}. Pour ces types d’eau, l’absence affichée ne garantit pas l’absence de restriction.',
		restrictionsYes: 'Des restrictions d’usage de l’eau sont en vigueur (niveau {level}).',
		restrictionsVigilance:
			'Niveau de vigilance : sensibilisation aux économies d’eau, sans restriction obligatoire à ce stade.',
		noneInForce: 'Aucune zone de restriction sécheresse active signalée par VigiEau ici.',
		unavailableNote:
			'VigiEau n’a pas répondu, ou n’a pas tout publié pour ce lieu. Des restrictions d’eau sont possibles.',
		stale: 'Données VigiEau plus anciennes que d’habitude : le service n’a pas répondu.',
		ambiguousNote:
			'Ressource ou secteur partagé pour : {types}. Plusieurs arrêtés ou zones peuvent s’appliquer selon l’origine exacte de votre eau : vérifiez à l’adresse précise sur VigiEau.',
		ambiguousCommune:
			'Cette commune recoupe plusieurs zones VigiEau pour {types} : précisez la position ou vérifiez votre adresse sur VigiEau.',
		influencedResource: 'Ressource réalimentée (retenue ou lâcher en amont)',
		decreePdf: 'Arrêté préfectoral (PDF)',
		frameworkPdf: 'Arrêté-cadre (PDF)',
		municipalDecree: 'Arrêté communal',
		validUntil: 'Valable jusqu’au {date}',
		usages: 'Mesures applicables ({n})',
		'who.individual': 'Particuliers',
		'who.business': 'Entreprises',
		'who.municipality': 'Collectivités',
		'who.farm': 'Exploitations agricoles',
		partialUnavailable: 'Indisponible pour : {types}.',
		officialCheck: 'Consulter les mesures complètes à l’adresse sur VigiEau (beta.gouv.fr)'
	},
	en: {
		title: 'Drought restrictions (VigiEau)',
		'level.vigilance': 'Watch (vigilance)',
		'level.alerte': 'Alert',
		'level.alerte_renforcee': 'Reinforced alert',
		'level.crise': 'Crisis',
		'water.AEP': 'Drinking water',
		'water.SUP': 'Surface water (rivers, lakes)',
		'water.SOU': 'Groundwater (aquifers)',
		'waterShort.AEP': 'Drinking water (AEP)',
		'waterShort.SUP': 'Surface water (SUP)',
		'waterShort.SOU': 'Groundwater (SOU)',
		summaryTitle: 'Drought (VigiEau)',
		summaryTitleCellPart: 'Drought (VigiEau), read on the French part of the 5 km cell',
		summaryTitleCellLand: 'Drought (VigiEau), read on the land part of the 5 km cell',
		cellLandNote:
			'Read on the land part of the 5 km cell of this place: the restriction area may not be the one of the place.',
		cellPartNote:
			'Read on the French part of the 5 km cell of this place: the restriction zone may not be the place’s own.',
		summaryActive: 'Drought (VigiEau): {level}',
		summaryVigilance: 'Drought (VigiEau): watch (no mandatory restriction)',
		summaryNone: 'Drought (VigiEau): no active restriction',
		summaryUnavailable: 'Drought (VigiEau): not known',
		'waterLower.AEP': 'drinking water',
		'waterLower.SUP': 'surface water (rivers, lakes)',
		'waterLower.SOU': 'groundwater (aquifers)',
		'waterBrief.AEP': 'drinking water',
		'waterBrief.SUP': 'surface water',
		'waterBrief.SOU': 'groundwater',
		summaryParts: 'Drought (VigiEau): {parts}',
		summaryNoneFor: 'no restriction for {types}',
		summaryUnavailableFor: 'unavailable for {types}',
		summaryJoin: '; ',
		noneForTypes: 'No restriction in force for: {types}.',
		unavailableForType:
			'Unavailable for: {types}. For this water type, no restriction shown does not guarantee none applies.',
		unavailableForTypes:
			'Unavailable for: {types}. For these water types, no restriction shown does not guarantee none applies.',
		restrictionsYes: 'Water-use restrictions are in force (level: {level}).',
		restrictionsVigilance:
			'Watch level: water-saving awareness only, no mandatory restriction at this stage.',
		noneInForce: 'No active drought restriction zone reported by VigiEau here.',
		unavailableNote:
			'VigiEau did not answer, or has not published everything for this place. Water restrictions are possible.',
		stale: 'Older VigiEau data than usual: the service did not answer.',
		ambiguousNote:
			'Multiple or overlapping zones apply for: {types}. Restrictions depend on your exact water origin or sector: check your exact street address on VigiEau.',
		ambiguousCommune:
			'This commune spans several VigiEau zones for {types}: use coordinates or check your exact street address on VigiEau.',
		influencedResource: 'Regulated resource (upstream reservoir release)',
		decreePdf: 'Prefectural decree (PDF)',
		frameworkPdf: 'Framework decree (PDF)',
		municipalDecree: 'Municipal decree',
		validUntil: 'Valid until {date}',
		usages: 'Applicable measures ({n})',
		'who.individual': 'Individuals',
		'who.business': 'Businesses',
		'who.municipality': 'Municipalities',
		'who.farm': 'Farms',
		partialUnavailable: 'Unavailable for: {types}.',
		officialCheck: 'Check exact address-level rules on VigiEau (beta.gouv.fr)'
	}
} as const;

export type DroughtTextKey = keyof (typeof TEXT)['fr'];

export function droughtText(
	lang: Lang,
	key: DroughtTextKey,
	vars: Record<string, string | number> = {}
): string {
	let out: string = inLang(lang, TEXT)[key];
	for (const [k, v] of Object.entries(vars)) out = out.replaceAll(`{${k}}`, String(v));
	return out;
}

export function droughtLevelLabel(lang: Lang, level: DroughtLevel): string {
	return droughtText(lang, `level.${level}` as DroughtTextKey);
}

export function waterTypeLabel(lang: Lang, waterType: DroughtWaterType): string {
	return droughtText(lang, `waterShort.${waterType}` as DroughtTextKey);
}
