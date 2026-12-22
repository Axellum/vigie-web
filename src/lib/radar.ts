// The rain radar (vigie-api `GET /v1/radar/{area}`): Météo-France's over metropolitan France and three overseas areas (its ADR 0030
// and 0037), EUMETNET OPERA's over Europe and ECCC's over North America (its ADR 0068), drawn as map tiles in the same intensity
// classes. Measured rain, never a forecast and never a warning.
// The site shows the last half hour as a small card on the map: a button that plays the images, a slider, the legend.
import type { Box } from './geo';

/** The images kept for the animation: the last 35 minutes (8 images, 5 minutes apart). The API lists more. */
export const RADAR_FRAMES = 8;

/** The box of metropolitan France (the same as the "France" shortcut of the map): the radar says nothing elsewhere. */
export const RADAR_FRANCE: Box = [-5.5, 41.2, 9.8, 51.3];

/** The areas of the API's radar (`GET /v1/radar/{area}`), with the box of each mosaic's grid (the API's own boxes, its ADR 0037 and 0068). */
export type RadarArea = 'france' | 'antilles' | 'reunion' | 'new-caledonia' | 'europe' | 'north-america';
export const RADAR_AREAS: Record<RadarArea, Box> = {
	france: RADAR_FRANCE,
	antilles: [-66, 10.59, -57, 21],
	reunion: [51, -25.02, 62.02, -16],
	'new-caledonia': [159.7, -27.27, 171.58, -16.2],
	europe: [-39.54, 31.74, 57.82, 73.93],
	'north-america': [-170.33, 16.91, -49.99, 67.2]
};

/**
 * The finest tiles asked of a computed image, which the map enlarges when it is closer: a pixel of theirs is about that of the radar
 * (500 m over France and overseas, 2.4 km for North America's), so a closer tile holds next to nothing more, at four times the tiles a zoom.
 */
export const RADAR_COMPUTED_MAX_ZOOM: Record<RadarArea, number> = {
	france: 8,
	antilles: 8,
	reunion: 8,
	'new-caledonia': 8,
	europe: 8,
	'north-america': 7
};

/**
 * The areas tried for the centre of a view, in this order. Europe's is one mosaic that holds Météo-France's rain over France and OPERA's
 * around it (the API's ADR 0088), so it comes before France's: a view centred in France or in Italy shows the same picture. France's own
 * mosaic stays the way back when the API has no image of Europe's (`gone`).
 */
const AREA_ORDER: readonly RadarArea[] = [
	'europe',
	'france',
	'antilles',
	'reunion',
	'new-caledonia',
	'north-america'
];

/** The text of the credit of an area's radar on the map (`i18n.ts`). */
export function radarCreditKey(
	area: RadarArea | null
): 'radar.credit' | 'radar.creditEurope' | 'radar.creditNorthAmerica' {
	if (area === 'europe') return 'radar.creditEurope';
	if (area === 'north-america') return 'radar.creditNorthAmerica';
	return 'radar.credit';
}

/** The refresh of the list of images: an image comes every 5 minutes, so the list is not asked again before. */
export const RADAR_REFRESH_MS = 300_000;
/** The refresh of a list whose newest image is provisional (`Radar.provisional`): its complete image comes about 2 minutes later. */
export const RADAR_PROVISIONAL_REFRESH_MS = 45_000;
/**
 * An area the API has no image for (a gateway that stopped reading the files of its source) is left out of `radarAreaOf` for this long,
 * then asked again: a view centred on France then gets Europe's mosaic instead of nothing (one mosaic at a time, ADR 0068).
 */
export const RADAR_GONE_MS = 300_000;

export interface RadarClass {
	/** The class starts at this rain rate (mm/h). */
	minMmH: number;
	color: string;
	alpha: number;
}

/** How to ask for the images the API computes between two measured ones (`computed` of its list, its ADR 0111). */
export interface RadarComputed {
	stepS: number;
	maxGapS: number;
}

/** An image computed at `epoch` between the measured ones `start` and `end`: the rain of both moved along its motion, not a measure. */
export interface RadarBetween {
	epoch: number;
	start: number;
	end: number;
}

export interface Radar {
	/** The epoch seconds of the images kept, the oldest first (`RADAR_FRAMES` at most). */
	frames: number[];
	/**
	 * The address of an image's tiles where it is not its epoch, by epoch: `<epoch>-0` for a provisional image of Europe's mosaic
	 * (Météo-France's radars alone, OPERA's to come about 2 minutes later). An API that says nothing of it: every image at its epoch.
	 */
	stamps?: Record<string, string>;
	/** The newest image is provisional: the list is asked again within a minute, so that its complete image replaces it. */
	provisional?: boolean;
	/** Absent: this API computes no image between the measured ones. */
	computed?: RadarComputed;
	intervalMinutes: number;
	minZoom: number;
	maxZoom: number;
	bounds: Box;
	legend: RadarClass[];
	attribution: string | null;
}

/** One frame from Météo-France PIAF rain nowcast (`GET /v1/radar/france/nowcast`), +5 min after its run and on (+90 min at most on 28/11/2026). */
export interface RadarNowcastFrame {
	epoch: number;
	leadMinutes: number;
}

export interface RadarNowcast {
	runUtc: number | null;
	frames: RadarNowcastFrame[];
	intervalMinutes: number;
	minZoom: number;
	maxZoom: number;
	bounds: Box;
	legend: RadarClass[];
	attribution: string | null;
	note: string | null;
}

/** Unified frame in the radar timeline (either observed mosaic or PIAF +1 h forecast). */
export interface RadarTimelineFrame {
	epoch: number;
	/** `computed`: between two observed images, only while playing (never on the slider). */
	kind: 'observed' | 'nowcast' | 'computed';
	leadMinutes: number | null;
}

const obj = (v: unknown): Record<string, unknown> =>
	typeof v === 'object' && v !== null && !Array.isArray(v) ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);

function computedFrom(value: unknown): { computed?: RadarComputed } {
	const raw = obj(value);
	const stepS = num(raw.step_seconds);
	const maxGapS = num(raw.max_gap_seconds);
	if (stepS === null || maxGapS === null || !Number.isInteger(stepS) || stepS < 30 || maxGapS <= stepS)
		return {};
	return { computed: { stepS, maxGapS } };
}

/** The answer of the API for the site; null when there is no image to show (a gateway that is down, an unknown answer). */
export function radarFromApi(body: unknown): Radar | null {
	const raw = obj(body);
	if (raw.status !== 'ok' || !Array.isArray(raw.frames)) return null;
	const stampOf = new Map<number, string>();
	for (const f of raw.frames) {
		const item = obj(f);
		const epoch = num(item.epoch);
		if (epoch === null || !Number.isInteger(epoch) || epoch <= 0) continue;
		stampOf.set(epoch, radarStampFrom(epoch, item.stamp, item.complete));
	}
	const epochs = [...stampOf.keys()].sort((a, b) => a - b).slice(-RADAR_FRAMES);
	if (epochs.length === 0) return null;
	const stamps: Record<string, string> = {};
	for (const e of epochs) if (stampOf.get(e) !== String(e)) stamps[e] = stampOf.get(e)!;
	const legend: RadarClass[] = [];
	for (const c of Array.isArray(raw.legend) ? raw.legend : []) {
		const item = obj(c);
		const minMmH = num(item.min_mm_h);
		const alpha = num(item.alpha);
		if (minMmH === null || typeof item.color !== 'string' || !/^#[0-9a-fA-F]{6}$/.test(item.color)) continue;
		legend.push({ minMmH, color: item.color, alpha: alpha ?? 1 });
	}
	if (legend.length === 0) return null;
	const b = Array.isArray(raw.bounds) ? raw.bounds.map(num) : [];
	const bounds: Box =
		b.length === 4 && b.every((x) => x !== null) ? (b as Box) : [-9.97, 37.45, 17.57, 53.67];
	const last = epochs[epochs.length - 1];
	return {
		frames: epochs,
		...(Object.keys(stamps).length > 0 ? { stamps } : {}),
		...(stamps[last] ? { provisional: true } : {}),
		...computedFrom(raw.computed),
		intervalMinutes: num(raw.interval_minutes) ?? 5,
		minZoom: num(raw.min_zoom) ?? 3,
		maxZoom: num(raw.max_zoom) ?? 10,
		bounds,
		legend,
		attribution: typeof raw.attribution === 'string' ? raw.attribution : null
	};
}

/** The answer of `GET /v1/radar/france/nowcast`; null when unavailable, unconfigured, or empty. */
export function radarNowcastFromApi(body: unknown): RadarNowcast | null {
	const raw = obj(body);
	if (raw.status !== 'ok' || !Array.isArray(raw.frames)) return null;
	const frames: RadarNowcastFrame[] = [];
	for (const f of raw.frames) {
		const item = obj(f);
		const epoch = num(item.epoch);
		const leadMinutes = num(item.lead_minutes);
		if (epoch === null || leadMinutes === null || leadMinutes <= 0) continue;
		frames.push({ epoch, leadMinutes: Math.round(leadMinutes) });
	}
	frames.sort((a, b) => a.epoch - b.epoch);
	if (frames.length === 0) return null;
	const legend: RadarClass[] = [];
	for (const c of Array.isArray(raw.legend) ? raw.legend : []) {
		const item = obj(c);
		const minMmH = num(item.min_mm_h);
		const alpha = num(item.alpha);
		if (minMmH === null || typeof item.color !== 'string' || !/^#[0-9a-fA-F]{6}$/.test(item.color)) continue;
		legend.push({ minMmH, color: item.color, alpha: alpha ?? 1 });
	}
	const b = Array.isArray(raw.bounds) ? raw.bounds.map(num) : [];
	const bounds: Box = b.length === 4 && b.every((x) => x !== null) ? (b as Box) : [-6, 41, 10.5, 51.5];
	return {
		runUtc: num(raw.run_utc),
		frames,
		intervalMinutes: num(raw.interval_minutes) ?? 5,
		minZoom: num(raw.min_zoom) ?? 3,
		maxZoom: num(raw.max_zoom) ?? 10,
		bounds,
		legend,
		attribution: typeof raw.attribution === 'string' ? raw.attribution : null,
		note: typeof raw.note === 'string' ? raw.note : null
	};
}

/** A radar area of the API from the text of an address; null for an unknown one. */
export const radarAreaFrom = (value: string): RadarArea | null =>
	Object.hasOwn(RADAR_AREAS, value) ? (value as RadarArea) : null;

/**
 * The address of an image's tiles, as the API gives it (`stamp`): the epoch, or `<epoch>-0` while the image is provisional (`complete`
 * false). A stamp that does not name its epoch is not followed; an API without stamps gives the epoch.
 */
export function radarStampFrom(epoch: number, stamp: unknown, complete: unknown): string {
	// `complete: false` wins: a provisional image is never drawn at the address of its complete one.
	if (complete === false) return `${epoch}-0`;
	return typeof stamp === 'string' && stamp === `${epoch}-0` ? stamp : String(epoch);
}

/** The address of an image's tiles in a list of images: its stamp, or its epoch. */
export const radarStamp = (radar: Pick<Radar, 'stamps'> | null | undefined, epoch: number): string =>
	radar?.stamps?.[epoch] ?? String(epoch);

/** The images that can be computed between the measured ones of a list: between two complete images that follow each other. */
export function radarBetween(
	radar: Pick<Radar, 'frames' | 'stamps' | 'computed'> | null | undefined
): RadarBetween[] {
	if (!radar?.computed) return [];
	const { stepS, maxGapS } = radar.computed;
	const list: RadarBetween[] = [];
	for (let i = 1; i < radar.frames.length; i++) {
		const start = radar.frames[i - 1];
		const end = radar.frames[i];
		if (end - start > maxGapS || radar.stamps?.[start] || radar.stamps?.[end]) continue;
		for (let epoch = start + stepS; epoch < end; epoch += stepS) list.push({ epoch, start, end });
	}
	return list;
}

/** The address of the tiles of a computed image, on the site. */
export const radarComputedTiles = (area: RadarArea, { start, end, epoch }: RadarBetween): string =>
	`/data/radar/${area}/computed/${start}/${end}/${epoch}/{z}/{x}/{y}.png`;

/** The address of the tiles of one image, on the site (it relays the API's: `/data/radar/...`), at its stamp or its epoch. */
export const radarTiles = (area: RadarArea, stamp: number | string): string =>
	`/data/radar/${area}/${stamp}/{z}/{x}/{y}.png`;

/**
 * The address of the tiles of one PIAF nowcast image on the site, with the run that drew it: the next run (every 5 minutes)
 * draws the same time again, so the address changes with it and a tile can be kept by the browser (and the map) as it is.
 */
export const radarNowcastTiles = (epoch: number, run: number | null): string =>
	`/data/radar/france/nowcast/tiles/${epoch}/{z}/{x}/{y}.png${run === null ? '' : `?run=${run}`}`;

/** What the map draws of the radar (`MapView`'s `radar` prop). */
export interface RadarOnMap {
	frames: {
		epoch: number;
		tiles: string;
		kind?: 'observed' | 'nowcast' | 'computed';
		bounds?: Box;
		minZoom?: number;
		maxZoom?: number;
		/** The image of another mosaic than the card's, drawn whatever the instant the card has chosen: its own name and credit. */
		other?: { key: string; credit: string };
	}[];
	/** The epoch of the image shown. */
	active: number;
	/** The next frame expected in playback order while playing, mounted ahead so it is ready before switching. */
	next?: number | null;
	/** Whether playback is running (drives sliding-window loading and collapse on move/zoom when paused). */
	playing?: boolean;
	/** Every image is loaded, not only the one shown. */
	preload: boolean;
	minZoom: number;
	maxZoom: number;
	bounds: Box;
	attribution: string;
	/** Called by the map when all in-view tiles of an epoch's source have finished loading (including errored tiles). */
	onFrameReady?: (epoch: number) => void;
	/** Called instead for a computed image that misses a tile: it is not to be shown with a hole in it. */
	onFrameFailed?: (epoch: number) => void;
	/** Called when the server refuses a tile of a computed image, or does not answer, rather than saying that it has none (410). */
	onComputedRefused?: () => void;
}

/**
 * The area whose radar the card shows: close enough for the tiles (they start at `minZoom`), and the mosaic that holds the centre of
 * the view: Europe's (Météo-France's rain over France joined to OPERA's, the API's ADR 0088), an overseas grid, or North America's
 * (ECCC). One mosaic at a time, never two drawn on each other (ADR 0068), and the same picture of a place whatever the centre of the
 * view: the choice no longer swaps between France's mosaic and Europe's at 9.8° E. Null when the card is not shown. The areas of
 * `gone` (the API has no image of them now) are not tried: a view of France then gets France's own mosaic if Europe's is the one
 * missing, and the other way round.
 */
export function radarAreaOf(
	view: Box | null,
	zoom: number,
	minZoom: number,
	gone: readonly RadarArea[] = []
): RadarArea | null {
	if (view === null || zoom < minZoom) return null;
	const [west, south, east, north] = view;
	const lat = (south + north) / 2;
	// A view that crosses the antimeridian has its east above 180: bring the centre back into -180..180.
	let lon = (west + east) / 2;
	if (lon > 180) lon -= 360;
	for (const area of AREA_ORDER) {
		if (gone.includes(area)) continue;
		const [w, s, e, n] = RADAR_AREAS[area];
		if (lon >= w && lon <= e && lat >= s && lat <= n) return area;
	}
	return null;
}

/**
 * Whether the card has the PIAF forecast frames (+5 min to +1 h, France only, `GET /v1/radar/france/nowcast`) to add after the
 * observed ones: the mosaic is Europe's or France's and the centre of the view is in France, as when France's mosaic was the one chosen.
 */
export function radarNowcastWanted(view: Box | null, area: RadarArea | null): boolean {
	if (view === null || (area !== 'europe' && area !== 'france')) return false;
	const [west, south, east, north] = view;
	const lat = (south + north) / 2;
	let lon = (west + east) / 2;
	if (lon > 180) lon -= 360;
	const [w, s, e, n] = RADAR_FRANCE;
	return lon >= w && lon <= e && lat >= s && lat <= n;
}

/** The order the other mosaics of a wide view are tried in: the widest first, so that a view over the Atlantic gets Europe's and North America's. */
const WIDEST_FIRST: readonly RadarArea[] = [
	'north-america',
	'europe',
	'france',
	'antilles',
	'reunion',
	'new-caledonia'
];

/** Whether a view reaches a box, the view having its longitudes shifted by whole turns when the map is panned round the world. */
function reaches(view: Box, box: Box): boolean {
	const [west, south, east, north] = view;
	if (east - west >= 360) return north >= box[1] && south <= box[3];
	return [-360, 0, 360].some(
		(turn) => west + turn <= box[2] && east + turn >= box[0] && north >= box[1] && south <= box[3]
	);
}

/**
 * The mosaics a view reaches besides `primary` (the one the centre of the view is in, which the card shows): close enough for the
 * tiles, each drawn on its own part of the map and never on another's (the API's ADR 0068), so a mosaic that overlaps one already
 * kept is left out. A view over the Atlantic that holds both Europe and North America draws both, instead of the one the centre is
 * in. Empty when the view is too far out.
 */
export function radarOtherAreas(
	view: Box | null,
	zoom: number,
	minZoom: number,
	primary: RadarArea | null,
	gone: readonly RadarArea[] = []
): RadarArea[] {
	if (view === null || zoom < minZoom) return [];
	const kept: RadarArea[] = primary === null ? [] : [primary];
	const overlaps = (a: Box, b: Box) => a[0] <= b[2] && a[2] >= b[0] && a[1] <= b[3] && a[3] >= b[1];
	for (const area of WIDEST_FIRST) {
		const box = RADAR_AREAS[area];
		if (kept.includes(area) || gone.includes(area) || !reaches(view, box)) continue;
		if (kept.some((other) => overlaps(RADAR_AREAS[other], box))) continue;
		kept.push(area);
	}
	return primary === null ? kept : kept.slice(1);
}

/** A rain rate for a label: "0,1" in French, "0.1" in English; whole numbers without a decimal. */
export function rate(lang: 'fr' | 'en', mmH: number): string {
	return mmH.toLocaleString(lang === 'fr' ? 'fr-FR' : 'en-GB', { maximumFractionDigits: 1 });
}

/** Lead time in minutes ahead of the last observed image (`lastObs`); null when `lastObs` is absent or not earlier. */
export function radarLeadMinutes(epoch: number, lastObs: number | null): number | null {
	if (lastObs === null || epoch <= lastObs) return null;
	return Math.round((epoch - lastObs) / 60);
}

/** The time of an image in the reader's time zone ("10:35"), as the rest of the site shows times. */
export function radarTime(lang: 'fr' | 'en', epoch: number, timeZone?: string): string {
	return new Intl.DateTimeFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', {
		hour: '2-digit',
		minute: '2-digit',
		timeZone
	}).format(new Date(epoch * 1000));
}
