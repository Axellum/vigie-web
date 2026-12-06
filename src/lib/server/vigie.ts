// The only place that talks to the Vigie API. Every call goes through the cache: the number of requests
// to the API depends on the number of distinct keys and on the TTLs, not on the number of visitors.
import {
	VIGIE_API_URL,
	VIGIE_AURORA_LOOKUPS_PER_DAY,
	VIGIE_ME_POINT_LOOKUPS_PER_DAY,
	VIGIE_POINT_LOOKUPS_PER_DAY,
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY,
	VIGIE_TOWN_LOOKUPS_PER_DAY,
	VIGIE_TV_POINT_LOOKUPS_PER_DAY,
	VIGIE_WARM_LOOKUPS_PER_DAY
} from '$app/env/private';
import { tileBox, type FireLevel } from '#lib/fires.js';
import { hasBox } from '#lib/geo.js';
import { snapToGrid } from '#lib/near.js';
import {
	cellKey,
	TOWN_DAYS,
	TOWN_HOURS,
	TOWNS_PER_REQUEST,
	townsFromApi,
	type TownHour,
	type TownsAnswer,
	type TownWeather
} from '#lib/townWeather.js';
import {
	eclipseFromApi,
	eclipseListFromApi,
	eclipseMapFromApi,
	type Eclipse,
	type EclipseList
} from '#lib/eclipse.js';
import { eventsFromApi, type WorldEvents } from '#lib/events.js';
import { auroraFromApi, ovalFromApi, type Aurora } from '#lib/sky.js';
import { droughtFromApi, type DroughtResponse } from '#lib/drought.js';
import { avalanchesFromApi, type AvalanchesResponse } from '#lib/avalanches.js';
import { catnatFromApi, type CatNatResponse } from '#lib/catnat.js';
import { climateFromApi, type ClimateResponse } from '#lib/climate.js';
import {
	radarFromApi,
	radarNowcastFromApi,
	type Radar,
	type RadarArea,
	type RadarNowcast
} from '#lib/radar.js';
import { rainFieldFromApi, type RainField, type RainLevelId } from '#lib/rainField.js';
import {
	RAIN_SOON_MAX,
	rainCell,
	rainSoonFromApi,
	type RainSoonAnswer,
	type RainSoonPlace
} from '#lib/rainSoon.js';
import {
	GUST_HAIL_SOON_MAX,
	gustCell,
	gustHailFromApi,
	type GustHailAnswer,
	type GustHailPlace
} from '#lib/gustHail.js';
import { quantizeElevation } from '#lib/route.js';
import { observedRainFromApi, offObservedRain, type ObservedRain } from '#lib/observedRain.js';
import { cloudFieldFromApi, offCloudField, type CloudField, type CloudLevelId } from '#lib/cloudField.js';
import { pollensFromApi, type PollensResponse } from '#lib/pollens.js';
import { BULLETIN_AT, sargassumFromApi, type SargassumResponse } from '#lib/sargassum.js';
import { spotStationFromApi, type SpotStationReading } from '#lib/stations.js';
import { activitiesFromApi, buoysFromApi, type ActivitiesForecast, type SurfBuoys } from '#lib/activities.js';
import { seaOverviewFromApi, type SeaOverview } from '#lib/sea/overview.js';
import { snowAnswerFromApi, type SnowAnswer } from '#lib/spotAlerts.js';
import { seaBuoysFromApi, type SeaBuoys } from '#lib/sea/buoys.js';
import { windStationsFromApi, type WindPoint } from '#lib/wind.js';
import { windFieldFromApi, type FieldLevelId, type WindField } from '#lib/windField.js';
import {
	collectNamedIds,
	isPlaceId,
	placeAnswerFromApi,
	placeListFromApi,
	placesQueryString,
	type PlacesQuery,
	type SeaPlaceAnswer,
	type SeaPlaceList
} from '#lib/sea/places.js';
import {
	surfForecastFromApi,
	surfOverviewFromApi,
	surfSpotsFromApi,
	type SurfForecast,
	type SurfOverview,
	type SurfSpots
} from '#lib/surf.js';
import {
	tideTileBox,
	tideTileFromApi,
	tidesFromApi,
	type TideCurve,
	type TideLevel,
	type TideTile
} from '#lib/tides.js';
import {
	countryFromApi,
	healthFromApi,
	overviewFromApi,
	type CountryDetail,
	type Health,
	type Overview
} from '#lib/travel.js';
import {
	firesFromApi,
	forecastFromApi,
	hazardsFromApi,
	pointFromApi,
	servedFromApi,
	uncoveredFromApi,
	warningsFromApi,
	type ParsedWarnings
} from '#lib/transform.js';
import type {
	FireTile,
	HazardForecast,
	HazardsData,
	PointWeather,
	Provider,
	ServedCountry,
	UncoveredCountry
} from '#lib/types.js';
import { BoundedBudgetMap, SlidingBudget } from './budget';
import { TtlCache, type Cached } from './cache';

/** Seconds each kind of answer is kept. The API caches its sources itself; this only spares it. */
// A point's weather: the API's forecast changes every 15 minutes at most.
// A forecast changes with a new advisory (every 3 to 6 hours for a storm) or a new tsunami message.
// The countries served change with the API's settings only.
// The API reads the fires at most every 60 minutes.
export const TTL_S = {
	hazards: 60,
	// The world in events reads every served country: kept 5 minutes, and served old while it is read again.
	events: 300,
	warnings: 120,
	providers: 60,
	point: 900,
	forecast: 300,
	served: 600,
	fires: 600,
	// The API keeps NOAA's aurora files 5 minutes (the Kp forecast 15); a place's estimate changes with them and the clouds.
	aurora: 300,
	auroraPlace: 900,
	// NASA's eclipses are bundled in the API: they change with a new version of it only. A place's eclipse changes only
	// when the clouds come in, 48 hours before.
	eclipses: 86_400,
	eclipsePlace: 3600,
	eclipseSoon: 900,
	// The tide is computed by the API (no provider): the curve of a point is kept 10 minutes, the coast 5 (its "now").
	tides: 600,
	tideCoast: 300,
	// The API reads each ministry and the ECDC at most once an hour.
	travel: 600,
	// The spots are bundled in the API (they change with a new version of it); a spot's forecast is kept 10 minutes by the API.
	surfSpots: 86_400,
	surf: 600,
	// Every spot at once: the API keeps the swell and the wind of the overview 3 hours, and works it out once an hour.
	surfOverview: 600,
	// The verdicts of a spot use the same swell and wind (no request of its own at the providers) and the warnings: kept 10 minutes.
	activities: 600,
	// The headline of the verdicts of every spot: the API works it out once an hour and per five minutes of warnings.
	seaOverview: 600,
	// The nearest buoy of every spot comes from a list bundled in the API: it changes with a new version of it only.
	surfBuoys: 86_400,
	// Coastal Météo-France 6-minute station observation with wind forecast comparison (API caches 6-min obs).
	surfStation: 360,
	// VigiEau French drought restrictions are snapped on the API grid and updated hourly.
	drought: 3600,
	// CAMS pollen forecasts are hourly; the API keeps them an hour.
	pollens: 3600,
	// Madininair publishes its sargassum bulletin once a day at noon in Martinique; the API keeps it 30 minutes.
	sargassum: 1800,
	// The CatNat decrees are a file bundled in the API (one vintage a year): the same answer all day.
	catnat: 86_400,
	// The climate sheets are bundled in the API (rebuilt about once a month): the same answer all day.
	climate: 86_400,
	// The avalanche services publish once or twice a day (SLF at 08:00 and 17:00 local time).
	avalanches: 1800,
	// The places of the coast are a file bundled in the API (built once, ADR 0021 of the API): no provider is asked, and the
	// answer is the same all day. The ids of the named places (the sitemap) are read through a few pages: kept longer.
	seaPlaces: 3600,
	// The offshore buoys of Météo-France send a record an hour; the API reads them every 30 minutes.
	seaBuoys: 600,
	seaPlaceIds: 21_600,
	// The radar sends an image every 5 minutes; the list is not asked again before. A tile of an image never changes.
	radar: 300,
	radarNowcast: 60,
	radarTile: 86_400,
	// A PIAF tile at the address of its run (`?run=`); a tile asked without it, or of another run, is kept `radarNowcast`.
	radarNowcastTile: 3600,
	// The stations' wind: a new 6-minute package; the whole list is read once for every visitor, and a view cut from it.
	stationWind: 180,
	// The forecast wind of the map: the API makes the images of a new hour at half past; an image never changes (its address
	// holds its hour and its run).
	windField: 300,
	windFieldImage: 86_400,
	// Global/Europe/France forecast rain overlays (Météo-France ARPEGE/AROME): refreshed hourly; PNGs are immutable by stamp.
	rainField: 300,
	rainFieldImage: 86_400,
	// Global observed satellite precipitation (NASA GIBS IMERG 30-min, ADR 0043): list cached 5 min, tiles immutable by stamp.
	observedRain: 300,
	observedRainTile: 86_400,
	// The rain soon of the alerts (`/v1/rain/soon`, which the API answers `no-store`): its only reader is the loop of the alerts
	// (rainAlerts.ts), every 5 minutes; kept a minute, so that two runs at the same moment share one request.
	rainSoon: 60,
	// The gusts and hail soon of the alerts (`/v1/gusts-hail/soon`, `no-store`): read by the loop of gustAlerts.ts only, the same way.
	gustHailSoon: 60,
	// The fresh snow of the ski areas (`/v1/ski/snowfall`, read again by the API every hour): its only reader is the loop of the
	// alerts on spots and ski areas (spotAlerts.ts), every 5 minutes.
	skiSnowfall: 900
} as const;

const cache = new TtlCache();
// Points have their own cache, so that many places cannot push the shared answers out. So do the tiles of fires.
const pointCache = new TtlCache(Date.now, 15_000, 2000);
// The whole answers of `/v1/point` that the Home Assistant card draws (`getPointAnswer`): much larger than the site's reading,
// and asked only by the home face of the widget page, so fewer are kept.
const pointAnswerCache = new TtlCache(Date.now, 15_000, 200);
const fireCache = new TtlCache(Date.now, 15_000, 400);
const tideCache = new TtlCache(Date.now, 15_000, 2000);
// The images of the forecast wind: three a step, about 600 kB together (every hour to +48 h since ADR 0062 of the API); the steps
// of the hours visitors look at are kept, a few hours of the three grids.
const windFieldImages = new TtlCache(Date.now, 15_000, 48);
// Forecast rain overlays (9-23 kB each): every hour to +48 h and every quarter of an hour to +6 h (ADR 0062 of the API); keep
// up to 192 recent level/stamp images in memory (about 4 MB at most).
const rainFieldImages = new TtlCache(Date.now, 15_000, 192);
// The tiles of the map's rain layers (256x256 PNG; measured on 2026-11-25: radar 6 kB on average, 9 kB at most; PIAF the
// same; observed rain 4 kB). A tile of an image never changes, and every visitor on the same area asks for the same ones:
// one playing the radar over France asks for about 25 tiles a frame, that is 200 for its 8 frames and 450 for the 18 of
// PIAF. Kept: 4,000 radar tiles (about 24 MB), 2,000 of each other layer (12 and 8 MB). Until 2026-11-25: 400 and 256,
// and the PIAF tiles not kept at all.
const radarTiles = new TtlCache(Date.now, 15_000, 4000);
const observedRainTiles = new TtlCache(Date.now, 15_000, 2000);
// A PIAF tile drawn with the run of its address is kept; one drawn with the newest run instead is only shared by the
// visitors asking for it at the same moment.
const nowcastTiles = new TtlCache(Date.now, 15_000, 2000);
/**
 * An image the API answers 404 for is asked again after this delay, not after the day an image is kept: the API holds its
 * images in memory, so one it lists may be missing for a moment (the API was just restarted, or is still making it). Kept as
 * long as an image, that absence took the forecast wind and rain off the map until their addresses changed.
 */
const MISSING_IMAGE_TTL_MS = 20_000;
// The rain soon: one entry per batch of cells the alerts read (a few at most).
const rainSoonCache = new TtlCache(Date.now, 15_000, 20);
// The gusts and hail soon: the same, for the loop of the gusts and the hail.
const gustHailCache = new TtlCache(Date.now, 15_000, 20);
// Route weather points (+1h..+72h) and selective relief-corrected points.
const routePointCache = new TtlCache(Date.now, 15_000, 2000);
const routeElevationCache = new TtlCache(Date.now, 15_000, 1000);
const imageTtl = (seconds: number) => (image: Uint8Array | null) =>
	image ? seconds * 1000 : MISSING_IMAGE_TTL_MS;

export class ApiError extends Error {
	constructor(
		message: string,
		readonly status: number | null
	) {
		super(message);
	}
}

function apiUrl(path: string): string {
	const base = (VIGIE_API_URL || 'http://127.0.0.1:8080').replace(/\/$/, '');
	return base + path;
}

async function getJson(path: string, timeoutMs = 60_000): Promise<unknown> {
	let response: Response;
	try {
		response = await fetch(apiUrl(path), {
			headers: { accept: 'application/json' },
			signal: AbortSignal.timeout(timeoutMs)
		});
	} catch (error) {
		throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
	}
	if (!response.ok) throw new ApiError(`Vigie API answered ${response.status} for ${path}`, response.status);
	return response.json();
}

// A world view asks every source the API serves: the first one after a quiet spell can take a minute.
const EVENTS_TIMEOUT_MS = 90_000;

/** The world in events (compact: without the alerts themselves). */
export function getEvents(): Promise<Cached<WorldEvents>> {
	return cache.get('events', TTL_S.events * 1000, async () =>
		eventsFromApi(await getJson('/v1/events?compact=true', EVENTS_TIMEOUT_MS))
	);
}

/** The last world view at once, a new reading started behind it when it is old; null before the first one. The
 *  home page never waits for the API's world view. */
export function eventsNow(): Cached<WorldEvents> | null {
	const last = cache.peek<WorldEvents>('events');
	getEvents().catch(() => {});
	return last;
}

export function getHazards(): Promise<Cached<HazardsData>> {
	return cache.get('hazards', TTL_S.hazards * 1000, async () =>
		hazardsFromApi(await getJson('/v1/geojson/hazards'))
	);
}

/** The countries the API serves official warnings for. */
export async function getServed(): Promise<Cached<ServedCountry[]>> {
	const answer = await getCountries();
	return { ...answer, value: answer.value.served };
}

/** The countries the API reads no source for, and why (an API older than vigie-api 9da278c lists none). */
export async function getUncovered(): Promise<Cached<UncoveredCountry[]>> {
	const answer = await getCountries();
	return { ...answer, value: answer.value.uncovered };
}

// One request gives both lists: with ?uncovered=true the served countries keep their form, the others say why.
function getCountries(): Promise<Cached<{ served: ServedCountry[]; uncovered: UncoveredCountry[] }>> {
	return cache.get('served', TTL_S.served * 1000, async () => {
		const body = await getJson('/v1/vigilances/countries?uncovered=true', 15_000);
		return { served: servedFromApi(body), uncovered: uncoveredFromApi(body) };
	});
}

/** The codes of the served countries; an empty list when the API cannot tell (the map then loads none). */
export async function servedCodes(): Promise<string[]> {
	try {
		return (await getServed()).value.map((c) => c.country);
	} catch (e) {
		if (e instanceof ApiError) return [];
		throw e;
	}
}

/** Whether the API serves this country. When the API cannot tell, any country it has a border for may be,
 *  and its page says that the source does not answer. */
export async function isServed(cc: string): Promise<boolean> {
	if (!/^[A-Z]{2}$/.test(cc)) return false;
	try {
		return (await getServed()).value.some((c) => c.country === cc);
	} catch (e) {
		if (e instanceof ApiError) return hasBox(cc);
		throw e;
	}
}

/** Warnings of one served country; null for a country with no source. */
export async function getWarnings(country: string): Promise<Cached<ParsedWarnings> | null> {
	const cc = country.toUpperCase();

	if (!(await isServed(cc))) return null;

	return cache.get(`warnings:${cc}`, TTL_S.warnings * 1000, async () =>
		warningsFromApi(cc, await getJson(`/v1/vigilances.geojson?country=${cc}`))
	);
}

export function getProviders(): Promise<Cached<Provider[]>> {
	return cache.get('providers', TTL_S.providers * 1000, async () => {
		const body = await getJson('/v1/providers', 15_000);
		return (Array.isArray(body) ? body : []) as Provider[];
	});
}

/** The forecast of a hazard that has one; null when the API does not know the hazard (any more). */
export async function getForecast(id: string): Promise<Cached<HazardForecast> | null> {
	if (!/^[A-Za-z0-9_.:-]{1,80}$/.test(id)) return null;
	try {
		return await cache.get(`forecast:${id}`, TTL_S.forecast * 1000, async () =>
			forecastFromApi(id, await getJson(`/v1/geojson/hazards/${encodeURIComponent(id)}/forecast`, 30_000))
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** The tsunami messages in force (U.S. warning centres): their areas are codes or country names, never shapes. */
export function getTsunamiWarnings(): Promise<Cached<ParsedWarnings>> {
	return cache.get('warnings:tsunami', TTL_S.warnings * 1000, async () =>
		warningsFromApi('', await getJson('/v1/vigilances.geojson?source=tsunami'))
	);
}

/** The site's daily share of the weather requests (`VIGIE_POINT_LOOKUPS_PER_DAY`, 0 turns the weather off). */
let pointBudget: SlidingBudget | null = null;
function budget(): SlidingBudget {
	if (!pointBudget) {
		const value = Number(VIGIE_POINT_LOOKUPS_PER_DAY || 200);
		pointBudget = new SlidingBudget(Number.isFinite(value) && value >= 0 ? Math.floor(value) : 200);
	}
	return pointBudget;
}

/**
 * Signed-in accounts' daily share of point weather requests (`VIGIE_ME_POINT_LOOKUPS_PER_DAY`, 1,000 by default),
 * separate from anonymous `budget()` so saved places on `/me` (up to 96 grid refreshes/day each) do not drain `/near`.
 * One account cannot consume more than half of the pool (capped at 500/day by default) unless the pool is smaller.
 */
let mePointBudget: SlidingBudget | null = null;
const MAX_USER_POINT_BUDGETS = 2000;
const perUserPointBudgets = new BoundedBudgetMap(500, 86_400_000, Date.now, MAX_USER_POINT_BUDGETS);
function takeAccountPointBudget(accountId: string): boolean {
	if (!mePointBudget) {
		const raw = Number(VIGIE_ME_POINT_LOOKUPS_PER_DAY || 1000);
		const pool = Number.isFinite(raw) && raw >= 0 ? Math.floor(raw) : 1000;
		mePointBudget = new SlidingBudget(pool);
	}
	const raw = Number(VIGIE_ME_POINT_LOOKUPS_PER_DAY || 1000);
	const pool = Number.isFinite(raw) && raw >= 0 ? Math.floor(raw) : 1000;
	if (pool === 0) return false;
	const perAccount = Math.min(pool, Math.max(1, Math.min(500, pool)));
	const userBudget = perUserPointBudgets.get(accountId, perAccount);
	// Check pool capacity before reserving an individual slot? Order: individual limit + pool limit.
	if (userBudget.used() >= perAccount) return false;
	if (!mePointBudget.take()) return false;
	userBudget.take();
	return true;
}

/** The weather requests of the last 24 hours are used up: the page says so instead of asking. */
export class BudgetError extends Error {}

/**
 * Weather at the grid point nearest to a position. A request that is not in the cache counts against the
 * site's daily share (or the signed-in accounts' share when `accountId` is provided), whether or not the API
 * had the answer in its own cache: the count stays on the safe side. Reuses fresh marine/TV cache entries of
 * the same grid cell without spending another request.
 */
export function getPoint(
	lat: number,
	lon: number,
	marine: boolean,
	accountId?: string
): Promise<Cached<PointWeather>> {
	const cell = snapToGrid({ lat, lon });
	const tvFresh = pointCache.peek<PointWeather>(`tvpoint:${cell.lat},${cell.lon}`);
	if (tvFresh && !tvFresh.stale) return Promise.resolve(tvFresh);
	if (!marine) {
		const marineFresh = pointCache.peek<PointWeather>(`point:${cell.lat},${cell.lon}:marine`);
		if (marineFresh && !marineFresh.stale) return Promise.resolve(marineFresh);
	}
	// The whole answer of the same cell is on its way (the widget page asks for it and for the summary's weather at the same
	// time): wait for it, it holds this reading, instead of asking the API a second time.
	const answering = marine ? null : pointAnswerCache.pending(`answer:${cell.lat},${cell.lon}`);
	if (answering) {
		const again = () => getPoint(lat, lon, marine, accountId);
		return answering.then(again, again);
	}
	const key = `point:${cell.lat},${cell.lon}:${marine ? 'marine' : 'land'}`;
	return pointCache.get(key, TTL_S.point * 1000, async () => {
		takePointBudget(accountId);
		return pointFromApi(await getJson(`/v1/point?${pointQuery(cell, marine)}`, 30_000));
	});
}

/** A request of the weather of a point counts against the day's share; none left: `BudgetError`. */
function takePointBudget(accountId: string | undefined): void {
	const allowed = accountId ? takeAccountPointBudget(accountId) : budget().take();
	if (!allowed) throw new BudgetError('The weather requests of the day are used up');
}

/** The query of `/v1/point` for a cell of the grid, the same for the site's reading and for the whole answer. */
function pointQuery(cell: { lat: number; lon: number }, marine: boolean): URLSearchParams {
	return new URLSearchParams({
		lat: String(cell.lat),
		lon: String(cell.lon),
		marine: String(marine),
		device_type: 'web',
		compact: 'false',
		// The page finds the hazards itself; the API wants at least one.
		max_hazards: '1',
		radius_km: '1'
	});
}

/**
 * The whole answer of `/v1/point` (with the sea) at the grid point nearest to a position, as the API gives it: what the Home
 * Assistant card draws, on the home face of the widget page. Same request, budget and lifetime as `getPoint` with the sea; the
 * site's reading of the same answer is kept too, so that `getPoint` for the same cell (the widget's summary) does not ask the API
 * a second time.
 */
export function getPointAnswer(lat: number, lon: number, accountId?: string): Promise<Cached<unknown>> {
	const cell = snapToGrid({ lat, lon });
	return pointAnswerCache.get(`answer:${cell.lat},${cell.lon}`, TTL_S.point * 1000, async () => {
		takePointBudget(accountId);
		const body: unknown = await getJson(`/v1/point?${pointQuery(cell, true)}`, 30_000);
		pointCache.put(`point:${cell.lat},${cell.lon}:marine`, pointFromApi(body), TTL_S.point * 1000);
		return body;
	});
}

// --- the weather of the towns of the home map (`/data/towns.json`) ----------------------------------------------------------------

// A town's weather is kept as long as a point's: the same forecast, read the same way by the API (its `/v1/points`, ADR 0047).
// A map of France names about forty towns; 3,000 cells cover the towns of many views.
const townCache = new TtlCache(Date.now, 15_000, 3000);
/** A town the API could not read is asked again after a minute, not after the quarter of an hour of a weather. */
const TOWN_MISSING_TTL_MS = 60_000;

/**
 * The towns' daily share of the weather requests (`VIGIE_TOWN_LOOKUPS_PER_DAY`, 4,000 cells by default, 0 turns the pills off),
 * apart from the share of the places (`VIGIE_POINT_LOOKUPS_PER_DAY`): a visitor moving the map asks many towns, and the weather
 * of "near me" must not stop for it. Each cell asked of the API counts, whether or not the API had it in its own cache.
 */
let townBudget: SlidingBudget | null = null;
function townShare(): SlidingBudget {
	if (!townBudget) {
		const value = Number(VIGIE_TOWN_LOOKUPS_PER_DAY || 4000);
		townBudget = new SlidingBudget(Number.isFinite(value) && value >= 0 ? Math.floor(value) : 4000);
	}
	return townBudget;
}

async function readTowns(cells: { lat: number; lon: number }[]): Promise<(TownWeather | null)[]> {
	const query = new URLSearchParams(cells.map((c) => ['at', `${c.lat},${c.lon}`]));
	query.set('hours', String(TOWN_HOURS));
	query.set('days', String(TOWN_DAYS));
	const { places, attribution } = townsFromApi(await getJson(`/v1/points?${query}`, 40_000));
	if (attribution) townAttribution = attribution;
	if (places.length !== cells.length) throw new ApiError('Vigie API answered another number of places', null);
	return places;
}
let townAttribution: string | null = null;

/**
 * The weather of the cells of some towns (at most `TOWNS_PER_REQUEST`, already on the grid), in the order given. The cells not in
 * the cache are asked of the API in one request; two visitors asking the same cell at the same moment share it. A cell beyond the
 * day's share keeps its last weather if it has one, else none, and the answer says the share is used up.
 */
export async function getTowns(cells: { lat: number; lon: number }[]): Promise<TownsAnswer> {
	const asked: { lat: number; lon: number }[] = [];
	let paused = false;
	let batch: Promise<(TownWeather | null)[]> | null = null;
	const results = await Promise.allSettled(
		cells.map((cell) =>
			townCache.get<TownWeather | null>(
				`town:${cellKey(cell)}`,
				(value) => (value ? TTL_S.point * 1000 : TOWN_MISSING_TTL_MS),
				() => {
					if (!townShare().take()) {
						paused = true;
						return Promise.reject(new BudgetError('The towns of the day are used up'));
					}
					const index = asked.push(cell) - 1;
					// The loads of this call are all registered before the request goes: one request for all of them.
					batch ??= Promise.resolve().then(() => readTowns(asked));
					return batch.then((places) => places[index]);
				}
			)
		)
	);
	return {
		towns: cells.map((cell, i) => {
			const r = results[i];
			return { lat: cell.lat, lon: cell.lon, weather: r.status === 'fulfilled' ? r.value.value : null };
		}),
		attribution: townAttribution,
		paused
	};
}

/**
 * The rain of the next minutes at 1 to `RAIN_SOON_MAX` cells of the API's grid (0.01°), in their order: one request. Only the
 * alerts read it (rainAlerts.ts); a cell is asked once whatever the number of rules on it. A value served `stale` (the API did
 * not answer again) must not be used for an alert.
 */
export function getRainSoon(cells: { lat: number; lon: number }[]): Promise<Cached<RainSoonAnswer>> {
	if (!cells.length || cells.length > RAIN_SOON_MAX)
		return Promise.reject(new RangeError(`1 to ${RAIN_SOON_MAX} cells, not ${cells.length}`));
	const query = new URLSearchParams(cells.map((c) => ['at', `${c.lat},${c.lon}`]));
	return rainSoonCache.get(`rainSoon:${query}`, TTL_S.rainSoon * 1000, async () =>
		rainSoonFromApi(await getJson(`/v1/rain/soon?${query}`, 30_000), cells.length)
	);
}

/**
 * The gusts and the hail of the next hours (AROME-PI by 15 minutes) at 1 to `GUST_HAIL_SOON_MAX` cells of the API's forecast
 * grid (0.05°), in their order: one request (vigie-api `GET /v1/gusts-hail/soon`, ADR 0075 of the API). Only the alerts read it
 * (gustAlerts.ts). A value served `stale` (the API did not answer again) must not be used for an alert.
 */
export function getGustHailSoon(cells: { lat: number; lon: number }[]): Promise<Cached<GustHailAnswer>> {
	if (!cells.length || cells.length > GUST_HAIL_SOON_MAX)
		return Promise.reject(new RangeError(`1 to ${GUST_HAIL_SOON_MAX} cells, not ${cells.length}`));
	const query = new URLSearchParams(cells.map((c) => ['at', `${c.lat},${c.lon}`]));
	return gustHailCache.get(`gustHail:${query}`, TTL_S.gustHailSoon * 1000, async () =>
		gustHailFromApi(await getJson(`/v1/gusts-hail/soon?${query}`, 30_000), cells.length)
	);
}

/**
 * The fresh snow of the next 48 hours at the top of every ski area, in one request (vigie-api `GET /v1/ski/snowfall`, ADR 0074
 * of the API). Only the alerts read it (spotAlerts.ts). An area without a reading, or with an old one, must not be used for an
 * alert.
 */
export function getSkiSnowfall(): Promise<Cached<SnowAnswer>> {
	return cache.get('ski-snowfall', TTL_S.skiSnowfall * 1000, async () => {
		const answer = snowAnswerFromApi(await getJson('/v1/ski/snowfall', 30_000));
		if (!answer) throw new ApiError('Vigie API gave no snowfall for the ski areas', null);
		return answer;
	});
}

/**
 * One tile of active fires: the cells of a grid, or the detections themselves (the strongest first). The API
 * answers 404 when it has no fire data (no FIRMS key).
 */
export function getFires(level: FireLevel, x: number, y: number): Promise<Cached<FireTile>> {
	return fireCache.get(`fires:${level.id}:${x}_${y}`, TTL_S.fires * 1000, async () => {
		const bbox = tileBox(level, x, y).join(',');
		const path =
			level.cellDeg == null
				? `/v1/fires?bbox=${bbox}&limit=5000`
				: `/v1/fires/grid?bbox=${bbox}&cell_deg=${level.cellDeg}&limit=20000`;
		return firesFromApi(await getJson(path, 30_000), level.cellDeg == null ? 'dots' : 'cells');
	});
}

/** NOAA's aurora data as the API relays it, without a place (one answer for every visitor). */
export function getAurora(): Promise<Cached<Aurora>> {
	return cache.get('aurora', TTL_S.aurora * 1000, async () =>
		auroraFromApi(await getJson('/v1/sky/aurora', 30_000))
	);
}

/** NOAA's OVATION oval as map bands. */
export function getAuroraOval(): Promise<Cached<ReturnType<typeof ovalFromApi>>> {
	return cache.get('aurora:oval', TTL_S.aurora * 1000, async () =>
		ovalFromApi(await getJson('/v1/sky/aurora.geojson', 30_000))
	);
}

/**
 * The aurora estimate of the coming night at the grid point nearest to a position. It costs the API at most the daily
 * forecast request of that point (shared with the weather), so it counts against the same daily share.
 */
export function getAuroraPlace(lat: number, lon: number): Promise<Cached<Aurora>> {
	const cell = snapToGrid({ lat, lon });
	const tvFresh = pointCache.peek<Aurora>(`tvaurora:${cell.lat},${cell.lon}`);
	if (tvFresh && !tvFresh.stale) return Promise.resolve(tvFresh);
	return pointCache.get(`aurora:${cell.lat},${cell.lon}`, TTL_S.auroraPlace * 1000, async () => {
		if (!budget().take()) throw new BudgetError('The weather requests of the day are used up');
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return auroraFromApi(await getJson(`/v1/sky/aurora?${query}`, 30_000));
	});
}

/**
 * The alerts' daily share of the aurora estimates (`VIGIE_AURORA_LOOKUPS_PER_DAY`, 2,000 by default: 96 a day for each of
 * 20 cells), apart from the visitors' weather: a loop that reads its places every 15 minutes must neither use up the share of
 * the pages nor be stopped by it. 0 pauses the alerts on the aurora.
 */
let auroraAlertBudget: SlidingBudget | null = null;
function auroraAlertShare(): SlidingBudget {
	if (!auroraAlertBudget) {
		const value = Number(VIGIE_AURORA_LOOKUPS_PER_DAY || 2000);
		auroraAlertBudget = new SlidingBudget(Number.isFinite(value) && value >= 0 ? Math.floor(value) : 2000);
	}
	return auroraAlertBudget;
}

/**
 * The aurora estimate of the coming night at a place of an alert (auroraAlerts.ts): the same answer and cache as the pages'
 * `getAuroraPlace`, so that a cell asked by both costs one request, from the alerts' own share. A value served `stale` (the
 * API did not answer again) must not be used for an alert.
 */
export function getAuroraForAlert(lat: number, lon: number): Promise<Cached<Aurora>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(`aurora:${cell.lat},${cell.lon}`, TTL_S.auroraPlace * 1000, async () => {
		if (!auroraAlertShare().take())
			throw new BudgetError('The aurora readings of the alerts are used up for the day');
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return auroraFromApi(await getJson(`/v1/sky/aurora?${query}`, 30_000));
	});
}

/** NASA's solar eclipses of the next ten years, as the API gives them (one answer for every visitor). */
export function getEclipses(): Promise<Cached<EclipseList>> {
	return cache.get('eclipses', TTL_S.eclipses * 1000, async () =>
		eclipseListFromApi(await getJson('/v1/sky/eclipses', 30_000))
	);
}

/** The map of one eclipse (bands, path, central line), drawn by the API; the same for every visitor. */
export function getEclipseMap(date: string): Promise<Cached<ReturnType<typeof eclipseMapFromApi>>> {
	return cache.get(`eclipse:map:${date}`, TTL_S.eclipses * 1000, async () =>
		eclipseMapFromApi(await getJson(`/v1/sky/eclipses/${date}.geojson`, 60_000))
	);
}

/** Whether an eclipse is close enough for the API to ask the clouds (48 hours; a day of margin for the time). */
export function eclipseSoon(date: string, now = Date.now()): boolean {
	return Math.abs(Date.parse(`${date}T12:00:00Z`) - now) < 3 * 86_400_000;
}

/**
 * One eclipse seen from a position rounded to 0.01 degree (about a kilometre: the edge of the path is that sharp).
 * The API works it out without a request, except for the clouds in the 48 hours before: only then does it count
 * against the daily share of weather requests.
 */
export function getEclipsePlace(date: string, lat: number, lon: number): Promise<Cached<Eclipse>> {
	const at = { lat: Math.round(lat * 100) / 100, lon: Math.round(lon * 100) / 100 };
	const soon = eclipseSoon(date);
	return pointCache.get(
		`eclipse:${date}:${at.lat},${at.lon}`,
		(soon ? TTL_S.eclipseSoon : TTL_S.eclipsePlace) * 1000,
		async () => {
			if (soon && !budget().take()) throw new BudgetError('The weather requests of the day are used up');
			const query = new URLSearchParams({ lat: String(at.lat), lon: String(at.lon) });
			const eclipse = eclipseFromApi(await getJson(`/v1/sky/eclipses/${date}?${query}`, 30_000));
			if (!eclipse) throw new ApiError(`Vigie API gave no eclipse for ${date}`, null);
			return eclipse;
		}
	);
}

/**
 * The tide at a coastal point: two days from the current hour, every 15 minutes. Asked with `prediction=official` (vigie-api
 * ADR 0073): the official prediction of a national service where the API has one (Kartverket in Norway, north of 66 N too,
 * where the model has no cell; NOAA CO-OPS within 10 km of a harmonic station), the API's tide model elsewhere; the curve says
 * which. The position is rounded to 0.05 degree (the model's cells are 1/8 degree); null where neither has a tide (inland).
 */
export async function getTides(lat: number, lon: number): Promise<Cached<TideCurve> | null> {
	const rlat = Math.round(lat * 20) / 20;
	const rlon = Math.round(lon * 20) / 20;
	try {
		return await tideCache.get(`tides:${rlat},${rlon}`, TTL_S.tides * 1000, async () =>
			tidesFromApi(
				await getJson(
					`/v1/tides?lat=${rlat}&lon=${rlon}&days=2&interval_minutes=15&prediction=official`,
					15_000
				)
			)
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** One tile of the tide now along the coasts ($lib/tides). */
export function getTideTile(level: TideLevel, x: number, y: number): Promise<Cached<TideTile>> {
	return tideCache.get(`tidecoast:${level.id}:${x}_${y}`, TTL_S.tideCoast * 1000, async () => {
		const bbox = tideTileBox(level, x, y).join(',');
		return tideTileFromApi(await getJson(`/v1/tides/coast?bbox=${bbox}&limit=${level.limit}`, 15_000));
	});
}

/** The images of the rain radar of an area (`/v1/radar/{area}`), kept 5 minutes; null when the gateway has none. */
export async function getRadar(area: RadarArea = 'france'): Promise<Cached<Radar | null>> {
	return cache.get(`radar:${area}`, TTL_S.radar * 1000, async () =>
		radarFromApi(await getJson(`/v1/radar/${area}`, 15_000))
	);
}

/** One tile (PNG) of an image of the radar, relayed as the API sends it; null for an image the API does not list. */
export async function getRadarTile(
	area: RadarArea,
	epoch: number,
	z: number,
	x: number,
	y: number
): Promise<Uint8Array | null> {
	// The whole address is the key; a tile the API does not list (404) is asked again after a short delay, not kept a day.
	const cached = await radarTiles.get(
		`${area}:${epoch}:${z}:${x}:${y}`,
		imageTtl(TTL_S.radarTile),
		async () => {
			let response: Response;
			try {
				response = await fetch(apiUrl(`/v1/radar/${area}/tiles/${epoch}/${z}/${x}/${y}.png`), {
					headers: { accept: 'image/png' },
					signal: AbortSignal.timeout(15_000)
				});
			} catch (error) {
				throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
			}
			if (response.status === 404) return null;
			if (!response.ok)
				throw new ApiError(`Vigie API answered ${response.status} for a radar tile`, response.status);
			return new Uint8Array(await response.arrayBuffer());
		}
	);
	return cached.value;
}

/** PIAF +1h rain nowcast frames over metropolitan France (`/v1/radar/france/nowcast`); null when unavailable or absent. */
export function getRadarNowcast(): Promise<Cached<RadarNowcast | null>> {
	return cache.get('radar-nowcast:france', TTL_S.radarNowcast * 1000, async () => {
		try {
			return radarNowcastFromApi(await getJson('/v1/radar/france/nowcast', 15_000));
		} catch (e) {
			if (e instanceof ApiError && (e.status === 404 || e.status === 503)) return null;
			throw e;
		}
	});
}

/**
 * One Web Mercator PNG tile of the PIAF +1h rain nowcast, asked for the run `run`; null when unknown or unavailable.
 * `immutable`: the API drew it with that run (its own Cache-Control), so it may be kept; otherwise it is the newest run's.
 */
export async function getRadarNowcastTile(
	epoch: number,
	z: number,
	x: number,
	y: number,
	run: number | null
): Promise<{ tile: Uint8Array; immutable: boolean } | null> {
	const query = run === null ? '' : `?run=${run}`;
	const ttl = (got: { immutable: boolean } | null) =>
		got === null ? MISSING_IMAGE_TTL_MS : got.immutable ? TTL_S.radarNowcastTile * 1000 : 0;
	const cached = await nowcastTiles.get<{ tile: Uint8Array; immutable: boolean } | null>(
		`${epoch}:${z}:${x}:${y}:${run ?? ''}`,
		ttl,
		async () => {
			let response: Response;
			try {
				response = await fetch(apiUrl(`/v1/radar/france/nowcast/tiles/${epoch}/${z}/${x}/${y}.png${query}`), {
					headers: { accept: 'image/png' },
					signal: AbortSignal.timeout(15_000)
				});
			} catch (error) {
				throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
			}
			if (response.status === 404) return null;
			if (!response.ok)
				throw new ApiError(`Vigie API answered ${response.status} for a nowcast tile`, response.status);
			const immutable = /\bimmutable\b/.test(response.headers.get('cache-control') ?? '');
			return { tile: new Uint8Array(await response.arrayBuffer()), immutable };
		}
	);
	return cached.value;
}

/** Every ministry's level for each country (`/v1/travel`): one answer for every visitor. */
export function getTravel(): Promise<Cached<Overview>> {
	return cache.get('travel', TTL_S.travel * 1000, async () =>
		overviewFromApi(await getJson('/v1/travel', 30_000))
	);
}

/** One country's advices, texts, comparison, archive and health items; null for a code the API refuses. */
export async function getTravelCountry(country: string): Promise<Cached<CountryDetail | null> | null> {
	const cc = country.toUpperCase();
	if (!/^[A-Z]{2}$/.test(cc)) return null;
	try {
		return await cache.get(`travel:${cc}`, TTL_S.travel * 1000, async () =>
			countryFromApi(await getJson(`/v1/travel/${cc}`, 30_000))
		);
	} catch (e) {
		if (e instanceof ApiError && (e.status === 404 || e.status === 422)) return null;
		throw e;
	}
}

/** The ECDC's recent publications on communicable disease threats (`/v1/travel/health`). */
export function getTravelHealth(): Promise<Cached<Health>> {
	return cache.get('travel:health', TTL_S.travel * 1000, async () =>
		healthFromApi(await getJson('/v1/travel/health', 30_000))
	);
}

/** The surf spots of the API (OpenStreetMap), north to south. */
export function getSurfSpots(): Promise<Cached<SurfSpots>> {
	return cache.get('surf-spots', TTL_S.surfSpots * 1000, async () =>
		surfSpotsFromApi(await getJson('/v1/surf/spots', 15_000))
	);
}

/** Every spot in short, north to south: its current hour and its best slot of the next three days. */
export function getSurfOverview(): Promise<Cached<SurfOverview>> {
	return cache.get('surf-overview', TTL_S.surfOverview * 1000, async () => {
		const overview = surfOverviewFromApi(await getJson('/v1/surf/overview', 30_000));
		if (!overview) throw new ApiError('Vigie API gave no surf overview', null);
		return overview;
	});
}

/** The forecast of a spot for the next three days; null for a spot the API does not know. */
export async function getSurfForecast(id: string): Promise<Cached<SurfForecast> | null> {
	if (!/^[a-z0-9-]{1,80}$/.test(id)) return null;
	try {
		return await pointCache.get(`surf:${id}`, TTL_S.surf * 1000, async () => {
			const forecast = surfForecastFromApi(await getJson(`/v1/surf/spots/${id}?days=3`, 30_000));
			if (!forecast) throw new ApiError(`Vigie API gave no surf forecast for ${id}`, null);
			return forecast;
		});
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** The verdicts of a spot (surf, kite, boat, shore fishing) for the next three days; null for a spot the API does not know. */
export async function getActivities(id: string): Promise<Cached<ActivitiesForecast> | null> {
	if (!/^[a-z0-9-]{1,80}$/.test(id)) return null;
	try {
		return await pointCache.get(`activities:${id}`, TTL_S.activities * 1000, async () => {
			const verdicts = activitiesFromApi(await getJson(`/v1/activities/${id}?days=3`, 30_000));
			if (!verdicts) throw new ApiError(`Vigie API gave no verdicts for ${id}`, null);
			return verdicts;
		});
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

// A wind range of the kite other than the API's default is asked for by a visitor: a few of them at once are kept in their own
// small cache, and the API is asked at most RANGE_ASKS_PER_DAY times a day for one, so that a made-up address cannot make it
// work out the verdicts of 51 spots over and over. Past that, the page keeps the default range and says so.
const RANGE_ASKS_PER_DAY = 120;
const rangeCache = new TtlCache(Date.now, 15_000, 40);
let rangeBudget: SlidingBudget | null = null;

/**
 * The headline of the four activities of every spot (surf, kite, boat, shore fishing), for the default wind range of the kite
 * or, in whole knots, for the one asked for (`0 < min < max`, 60 at most: the caller has checked it).
 */
export function getActivitiesOverview(
	range: { min: number; max: number } | null = null
): Promise<Cached<SeaOverview>> {
	const read = async (query: string) => {
		const overview = seaOverviewFromApi(await getJson(`/v1/activities/overview${query}`, 30_000));
		if (!overview) throw new ApiError('Vigie API gave no verdicts for the spots', null);
		return overview;
	};
	if (!range) return cache.get('sea-overview', TTL_S.seaOverview * 1000, () => read(''));
	const min = Math.round(range.min);
	const max = Math.round(range.max);
	return rangeCache.get(`sea-overview:${min}-${max}`, TTL_S.seaOverview * 1000, async () => {
		rangeBudget ??= new SlidingBudget(RANGE_ASKS_PER_DAY);
		if (!rangeBudget.take()) throw new BudgetError('The wind ranges asked for today are used up');
		return read(`?wind_min_kn=${min}&wind_max_kn=${max}`);
	});
}

// The catalogue of the coast reads a file of the API, whatever is asked: its own small cache keeps a visitor's search words from
// pushing the shared answers out, and what it holds is bounded.
const placesCache = new TtlCache(Date.now, 15_000, 400);

/** The places of the coast that answer a question (kind, distance from a point, words), as the API gives them. */
export function getSeaPlaces(query: PlacesQuery): Promise<Cached<SeaPlaceList>> {
	const qs = placesQueryString(query);
	return placesCache.get(`sea-places:${qs}`, TTL_S.seaPlaces * 1000, async () => {
		const list = placeListFromApi(await getJson(`/v1/sea/places?${qs}`, 15_000));
		if (!list) throw new ApiError('Vigie API gave no list of places', null);
		return list;
	});
}

/** One place of the coast by its id; null for an id the API does not know (or one that cannot be an id). */
export async function getSeaPlace(id: string): Promise<Cached<SeaPlaceAnswer> | null> {
	if (!isPlaceId(id)) return null;
	try {
		return await placesCache.get(`sea-place:${id}`, TTL_S.seaPlaces * 1000, async () => {
			const answer = placeAnswerFromApi(await getJson(`/v1/sea/places/${encodeURIComponent(id)}`, 15_000));
			if (!answer) throw new ApiError(`Vigie API gave no place for ${id}`, null);
			return answer;
		});
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/**
 * The wind measured now by every Météo-France ground station (`/v1/stations/wind` over the whole world: a single answer for
 * every view, cut by `/data/wind.json`). Null when the API has no such route (an older API): the map then shows the buoys only.
 */
export function getStationWind(): Promise<
	Cached<{ points: WindPoint[]; stale: boolean; attribution: string | null } | null>
> {
	return cache.get('station-wind', TTL_S.stationWind * 1000, async () => {
		try {
			return windStationsFromApi(await getJson('/v1/stations/wind?bbox=-180,-90,180,90&limit=5000', 15_000));
		} catch (e) {
			if (e instanceof ApiError && e.status === 404) return null;
			throw e;
		}
	});
}

/**
 * The forecast wind of the map (`/v1/wind/field`): the grids of the hour, their images addressed on this site. An API without the
 * route (an older one) answers as one without a key: `off`.
 */
export function getWindField(): Promise<Cached<WindField | null>> {
	return cache.get('wind-field', TTL_S.windField * 1000, async () => {
		try {
			return windFieldFromApi(await getJson('/v1/wind/field', 15_000));
		} catch (e) {
			if (e instanceof ApiError && e.status === 404)
				return { status: 'off', valid: null, stale: false, levels: [], attribution: null };
			throw e;
		}
	});
}

/** One image of the forecast wind, relayed as the API sends it; null for one the API no longer keeps. */
export function getWindFieldImage(level: FieldLevelId, stamp: string): Promise<Cached<Uint8Array | null>> {
	return windFieldImages.get(`${level}:${stamp}`, imageTtl(TTL_S.windFieldImage), async () => {
		let response: Response;
		try {
			response = await fetch(apiUrl(`/v1/wind/field/${level}/${stamp}.png`), {
				headers: { accept: 'image/png' },
				signal: AbortSignal.timeout(15_000)
			});
		} catch (error) {
			throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
		}
		if (response.status === 404) return null;
		if (!response.ok)
			throw new ApiError(`Vigie API answered ${response.status} for an image of the wind`, response.status);
		return new Uint8Array(await response.arrayBuffer());
	});
}

/** Global/Europe/France forecast rain overlays (`/v1/rain/field`, ADR 0041); older APIs without the route return `off`. */
export function getRainField(): Promise<Cached<RainField | null>> {
	return cache.get('rain-field', TTL_S.rainField * 1000, async () => {
		try {
			return rainFieldFromApi(await getJson('/v1/rain/field', 15_000));
		} catch (e) {
			if (e instanceof ApiError && e.status === 404)
				return {
					status: 'off',
					baseUtc: null,
					stale: false,
					levels: [],
					legend: [],
					attribution: null,
					note: null
				};
			throw e;
		}
	});
}

/** One RGBA PNG overlay of the forecast rain field, cached by level and stamp; null when unknown. */
export function getRainFieldImage(level: RainLevelId, stamp: string): Promise<Cached<Uint8Array | null>> {
	return rainFieldImages.get(`${level}:${stamp}`, imageTtl(TTL_S.rainFieldImage), async () => {
		let response: Response;
		try {
			response = await fetch(apiUrl(`/v1/rain/field/${level}/${stamp}.png`), {
				headers: { accept: 'image/png' },
				signal: AbortSignal.timeout(15_000)
			});
		} catch (error) {
			throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
		}
		if (response.status === 404) return null;
		if (!response.ok)
			throw new ApiError(`Vigie API answered ${response.status} for a rain field image`, response.status);
		return new Uint8Array(await response.arrayBuffer());
	});
}

/** Global observed satellite precipitation metadata (`/v1/rain/observed`, ADR 0043); older APIs without the route return `off`. */
export function getObservedRain(): Promise<Cached<ObservedRain | null>> {
	return cache.get('observed-rain', TTL_S.observedRain * 1000, async () => {
		try {
			return observedRainFromApi(await getJson('/v1/rain/observed', 15_000));
		} catch (e) {
			if (e instanceof ApiError && e.status === 404) return offObservedRain();
			throw e;
		}
	});
}

/** One Web Mercator PNG tile of the global observed satellite precipitation layer, cached by stamp and z/x/y; null when unknown. */
export function getObservedRainTile(
	stamp: string,
	z: number,
	x: number,
	y: number
): Promise<Cached<Uint8Array | null>> {
	return observedRainTiles.get(`${stamp}:${z}:${x}:${y}`, imageTtl(TTL_S.observedRainTile), async () => {
		let response: Response;
		try {
			response = await fetch(apiUrl(`/v1/rain/observed/tiles/${stamp}/${z}/${x}/${y}.png`), {
				headers: { accept: 'image/png' },
				signal: AbortSignal.timeout(15_000)
			});
		} catch (error) {
			throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
		}
		if (response.status === 404) return null;
		if (!response.ok)
			throw new ApiError(`Vigie API answered ${response.status} for an observed rain tile`, response.status);
		return new Uint8Array(await response.arrayBuffer());
	});
}

// The forecast clouds of the map (`/v1/cloud/field`, AROME low, medium and high cover): the API makes the images of a new run
// once an hour; an image never changes (its address holds its hour and its run). An image of the whole of France (561 x 358, every
// second node of AROME) is about 4 times the test images of the west of France (55 kB, 2026-11-29): about 0.2 MB; the last 12
// are kept, about 2.5 MB.
export const CLOUD_TTL_S = { field: 300, image: 86_400 } as const;
const cloudFieldImages = new TtlCache(Date.now, 15_000, 12);

/** The forecast clouds (`/v1/cloud/field`); an API without the route answers `off`. */
export function getCloudField(): Promise<Cached<CloudField | null>> {
	return cache.get('cloud-field', CLOUD_TTL_S.field * 1000, async () => {
		try {
			return cloudFieldFromApi(await getJson('/v1/cloud/field', 15_000));
		} catch (e) {
			if (e instanceof ApiError && e.status === 404) return offCloudField();
			throw e;
		}
	});
}

/** One image of the forecast clouds, cached by level and stamp; null when unknown. */
export function getCloudFieldImage(level: CloudLevelId, stamp: string): Promise<Cached<Uint8Array | null>> {
	return cloudFieldImages.get(`${level}:${stamp}`, imageTtl(CLOUD_TTL_S.image), async () => {
		let response: Response;
		try {
			response = await fetch(apiUrl(`/v1/cloud/field/${level}/${stamp}.png`), {
				headers: { accept: 'image/png' },
				signal: AbortSignal.timeout(15_000)
			});
		} catch (error) {
			throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
		}
		if (response.status === 404) return null;
		if (!response.ok)
			throw new ApiError(`Vigie API answered ${response.status} for an image of the clouds`, response.status);
		return new Uint8Array(await response.arrayBuffer());
	});
}

/** The ids of the places that have a name (the sitemap): every kind, page by page, or an error if one page cannot be read. */
export function getNamedPlaceIds(): Promise<Cached<string[]>> {
	return cache.get('sea-place-ids', TTL_S.seaPlaceIds * 1000, () =>
		collectNamedIds(async (type, offset) => (await getSeaPlaces({ types: [type], limit: 500, offset })).value)
	);
}

/** The offshore buoys of Météo-France and their latest record, from north to south. */
export function getSeaBuoys(): Promise<Cached<SeaBuoys>> {
	return cache.get('sea-buoys', TTL_S.seaBuoys * 1000, async () => {
		const answer = seaBuoysFromApi(await getJson('/v1/sea/buoys', 15_000));
		if (!answer) throw new ApiError('Vigie API gave no list of buoys', null);
		return answer;
	});
}

/** The nearest wave buoy of every spot (CANDHIS / NDBC). */
export function getSurfBuoys(): Promise<Cached<SurfBuoys>> {
	return cache.get('surf-buoys', TTL_S.surfBuoys * 1000, async () =>
		buoysFromApi(await getJson('/v1/surf/buoys', 15_000))
	);
}

/** Latest 6-minute Météo-France coastal station reading for one surf spot, compared with the wind forecast. */
export async function getSpotStation(id: string): Promise<Cached<SpotStationReading | null> | null> {
	if (!/^[a-z0-9-]{1,80}$/.test(id)) return null;
	try {
		return await pointCache.get(`surf-station:${id}`, TTL_S.surfStation * 1000, async () =>
			spotStationFromApi(await getJson(`/v1/surf/spots/${id}/station?compare=true`, 12_000))
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** Detailed VigiEau drought restriction zones, decrees and usages around one snapped position (FR/DROM only). */
export async function getDrought(lat: number, lon: number): Promise<Cached<DroughtResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(`drought:${cell.lat},${cell.lon}`, TTL_S.drought * 1000, async () => {
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return droughtFromApi(await getJson(`/v1/drought?${query}`, 15_000));
	});
}

/** CAMS pollen concentrations and 4-day peaks around one snapped position (Europe only). */
export function getPollens(lat: number, lon: number): Promise<Cached<PollensResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(`pollens:${cell.lat},${cell.lon}`, TTL_S.pollens * 1000, async () => {
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return pollensFromApi(await getJson(`/v1/pollens?${query}`, 15_000));
	});
}

/**
 * Madininair's bulletin of the gases of the stranded sargassum in Martinique. The same for the whole island: asked at one position
 * (Fort-de-France) for every visitor, the distances to a place are worked out in the browser ($lib/sargassum).
 */
export function getSargassum(): Promise<Cached<SargassumResponse | null>> {
	return pointCache.get('sargassum', TTL_S.sargassum * 1000, async () => {
		const query = new URLSearchParams({ lat: String(BULLETIN_AT.lat), lon: String(BULLETIN_AT.lon) });
		return sargassumFromApi(await getJson(`/v1/sargassum/gases?${query}`, 15_000));
	});
}

/** The natural disasters recognised in the commune nearest one snapped position (France only). */
export function getCatNat(lat: number, lon: number): Promise<Cached<CatNatResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(`catnat:${cell.lat},${cell.lon}`, TTL_S.catnat * 1000, async () => {
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return catnatFromApi(await getJson(`/v1/history/catnat?${query}`, 15_000));
	});
}

/** The normals and records of the month at the Météo-France station nearest one snapped position (France and overseas). */
export function getClimate(lat: number, lon: number, month: number): Promise<Cached<ClimateResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(`climate:${cell.lat},${cell.lon}:${month}`, TTL_S.climate * 1000, async () => {
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon), month: String(month) });
		return climateFromApi(await getJson(`/v1/climate/normals?${query}`, 15_000));
	});
}

/** The official avalanche bulletin of one snapped position (SLF and Avalanche.report areas only). */
export function getAvalanches(lat: number, lon: number): Promise<Cached<AvalanchesResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(`avalanches:${cell.lat},${cell.lon}`, TTL_S.avalanches * 1000, async () => {
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return avalanchesFromApi(await getJson(`/v1/avalanches?${query}`, 15_000));
	});
}

/**
 * The weather of a spot for a television screen (`/tv`). Screens have a share of their own (`VIGIE_TV_POINT_LOOKUPS_PER_DAY`, 5,000
 * by default: 96 a day for each of the 51 spots, 4,896), so that a screen left on for days cannot use up the weather of the rest of
 * the site. An answer is kept 15 minutes, as long as the API keeps the current conditions and the rain of the hour, which is worth
 * nothing older: one spot costs at most 96 requests a day however many screens show it, and the API does not ask its source more
 * often than it already did, except for the sea: its conditions (the temperature of the water) are kept an hour by the API, one
 * more request of weight 1.0 a cell an hour at most, 24 a day.
 */
const TV_POINT_TTL_S = 900;
let tvPointBudget: SlidingBudget | null = null;
function tvBudget(): SlidingBudget {
	if (!tvPointBudget) {
		const value = Number(VIGIE_TV_POINT_LOOKUPS_PER_DAY || 5000);
		tvPointBudget = new SlidingBudget(Number.isFinite(value) && value >= 0 ? Math.floor(value) : 5000);
	}
	return tvPointBudget;
}

export function getTvPoint(lat: number, lon: number): Promise<Cached<PointWeather>> {
	const cell = snapToGrid({ lat, lon });
	const marineFresh = pointCache.peek<PointWeather>(`point:${cell.lat},${cell.lon}:marine`);
	if (marineFresh && !marineFresh.stale) return Promise.resolve(marineFresh);
	return pointCache.get(`tvpoint:${cell.lat},${cell.lon}`, TV_POINT_TTL_S * 1000, async () => {
		if (!tvBudget().take())
			throw new BudgetError('The weather requests of the television screens of the day are used up');
		const query = new URLSearchParams({
			lat: String(cell.lat),
			lon: String(cell.lon),
			// With the sea: the temperature of the water is in the same answer, which the API keeps an hour.
			marine: 'true',
			device_type: 'web',
			compact: 'false',
			max_hazards: '1',
			radius_km: '1'
		});
		return pointFromApi(await getJson(`/v1/point?${query}`, 30_000));
	});
}

/**
 * The warming of the places the server knows (`warm.ts`) has a budget of its own, `VIGIE_WARM_LOOKUPS_PER_DAY` (2,200 by default:
 * about 96 a day for each of 20 cells, one every 15 minutes), so that it never takes a lookup from a visitor's `/near` or `/me`,
 * and a visitor never takes one from it.
 */
export const WARM_LOOKUPS_DEFAULT = 2200;
let warmBudgetCount: SlidingBudget | null = null;
function warmBudget(): SlidingBudget {
	if (!warmBudgetCount) {
		const value = Number(VIGIE_WARM_LOOKUPS_PER_DAY || WARM_LOOKUPS_DEFAULT);
		warmBudgetCount = new SlidingBudget(
			Number.isFinite(value) && value >= 0 ? Math.floor(value) : WARM_LOOKUPS_DEFAULT
		);
	}
	return warmBudgetCount;
}

/** What `warmPoint` did: asked the API, found the cell fresh enough, or was stopped by its budget. */
export type WarmResult = 'fetched' | 'fresh' | 'budget';

/**
 * Ask the API for the weather of a grid cell ahead of the expiry of what the site holds, so that the next visitor (the site, or the
 * Android app, which reads the API's own cache of the same cell) finds it warm. Same request as `getPoint` (land, not marine): the
 * answer goes into the same cache entry. Nothing is asked while the entry is younger than `maxAgeMs`. A failure of the API goes up.
 */
export async function warmPoint(lat: number, lon: number, maxAgeMs: number): Promise<WarmResult> {
	const cell = snapToGrid({ lat, lon });
	const key = `point:${cell.lat},${cell.lon}:land`;
	const held = pointCache.peek<PointWeather>(key);
	if (held && !held.stale && Date.now() - held.fetchedAt < maxAgeMs) return 'fresh';
	if (!warmBudget().take()) return 'budget';
	const query = new URLSearchParams({
		lat: String(cell.lat),
		lon: String(cell.lon),
		marine: 'false',
		device_type: 'web',
		compact: 'false',
		max_hazards: '1',
		radius_km: '1'
	});
	pointCache.put(key, pointFromApi(await getJson(`/v1/point?${query}`, 30_000)), TTL_S.point * 1000);
	return 'fetched';
}

/**
 * Aurora estimate of a place for a television screen (`/tv/p/<secret>`), sharing the TV budget (`VIGIE_TV_POINT_LOOKUPS_PER_DAY`)
 * and kept an hour per 0.05° cell, so a screen left on all night cannot use up `/near` or `/sky` weather lookups.
 */
export function getTvAurora(lat: number, lon: number): Promise<Cached<Aurora>> {
	const cell = snapToGrid({ lat, lon });
	const placeFresh = pointCache.peek<Aurora>(`aurora:${cell.lat},${cell.lon}`);
	if (placeFresh && !placeFresh.stale) return Promise.resolve(placeFresh);
	return pointCache.get(`tvaurora:${cell.lat},${cell.lon}`, TTL_S.auroraPlace * 1000, async () => {
		if (!tvBudget().take())
			throw new BudgetError('The weather requests of the television screens of the day are used up');
		const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
		return auroraFromApi(await getJson(`/v1/sky/aurora?${query}`, 30_000));
	});
}

/** Cache-Control for an answer built from data kept `ttl` seconds: browsers keep it half as long. */
export function cacheHeaders(ttl: number): Record<string, string> {
	return {
		'cache-control': `public, max-age=${Math.round(ttl / 2)}, s-maxage=${ttl}, stale-while-revalidate=${ttl * 2}`
	};
}

// --- Route weather (interactive `/api/route/weather` + background alert fallback) -----------------------------------------------

const ROUTE_WEATHER_LOOKUPS_DEFAULT = 10_000;
let routeWeatherBudgetPool: SlidingBudget | null = null;
let routeAttribution: string | null = null;

/** Daily cell lookup budget for interactive route weather (`VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY`, default 10,000). */
export function routeWeatherBudget(): SlidingBudget {
	if (!routeWeatherBudgetPool) {
		const value = Number(VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY || ROUTE_WEATHER_LOOKUPS_DEFAULT);
		routeWeatherBudgetPool = new SlidingBudget(
			Number.isFinite(value) && value >= 0 ? Math.floor(value) : ROUTE_WEATHER_LOOKUPS_DEFAULT
		);
	}
	return routeWeatherBudgetPool;
}

const ROUTE_HOUR_KEYS = [
	't',
	'tempC',
	'feelsLikeC',
	'precipMm',
	'precipProbPct',
	'windKmh',
	'windGustKmh',
	'windDeg',
	'cloudCoverPct',
	'weatherCode',
	'isDay'
] as const satisfies readonly (keyof TownHour)[];

function routePointsFromApi(
	body: unknown,
	hours: number,
	days: number
): { places: (TownWeather | null)[]; attribution: string | null } {
	const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : {};
	const places = (Array.isArray(b.places) ? b.places : []).map((raw): TownWeather | null => {
		const p = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : {};
		const w = pointFromApi({ ...p, coordinates: { lat: p.lat, lon: p.lon } });
		if (!Number.isFinite(w.lat) || !Number.isFinite(w.lon)) return null;
		if (!w.current && !(w.hourly && w.hourly.length)) return null;
		return {
			lat: w.lat,
			lon: w.lon,
			utcOffsetS: w.utcOffsetS,
			provider: w.provider,
			current: w.current,
			rain: w.rain,
			daily: w.daily.slice(0, days),
			hourly: (w.hourly ?? []).slice(0, hours).map((h) => {
				const out = {} as Record<string, unknown>;
				for (const k of ROUTE_HOUR_KEYS) out[k] = h[k];
				return out as unknown as TownHour;
			})
		};
	});
	return { places, attribution: typeof b.attribution === 'string' ? b.attribution : null };
}

function townCacheCoversRoute(town: TownWeather, hours: number, maxTimestampUtc?: number): boolean {
	if (hours <= TOWN_HOURS) return true;
	if (maxTimestampUtc === undefined || !town.hourly.length) return false;
	const lastT = town.hourly[town.hourly.length - 1].t;
	return lastT + 3600 > maxTimestampUtc;
}

/**
 * Fetches `/v1/points` for deduplicated `0.05°` route cells in sequential batches of `<= 40` cells.
 * Only reuses a fresh `townCache` entry when `hours <= TOWN_HOURS` (`40`) or all route passage timestamps
 * are covered by `town.hourly`; otherwise caches under `routePoints:<cell>:<hours>` so `+41h..+72h` routes
 * are never truncated.
 */
export async function getRoutePoints(
	cells: { lat: number; lon: number }[],
	hours = 48,
	days = 3,
	maxTimestampUtc?: number
): Promise<{
	points: Map<string, TownWeather | null>;
	attribution: string | null;
	paused: boolean;
	failed: boolean;
}> {
	const clampedHours = Math.min(72, Math.max(1, Math.ceil(hours)));
	const clampedDays = Math.min(4, Math.max(1, Math.ceil(days)));
	const unique = new Map<string, { lat: number; lon: number }>();
	for (const c of cells) {
		const snapped = snapToGrid(c);
		unique.set(cellKey(snapped), snapped);
	}
	const result = new Map<string, TownWeather | null>();
	if (unique.size === 0) {
		return { points: result, attribution: routeAttribution, paused: false, failed: false };
	}

	const toFetch: { key: string; cell: { lat: number; lon: number } }[] = [];
	for (const [key, cell] of unique) {
		const town = townCache.peek<TownWeather | null>(`town:${key}`);
		if (
			town &&
			!town.stale &&
			town.value &&
			townCacheCoversRoute(town.value, clampedHours, maxTimestampUtc)
		) {
			result.set(key, town.value);
		} else {
			toFetch.push({ key, cell });
		}
	}

	let paused = false;
	let failed = false;
	if (toFetch.length > 0) {
		const asked: { key: string; cell: { lat: number; lon: number } }[] = [];
		let batchPromise: Promise<Map<string, TownWeather | null>> | null = null;
		const runBatches = async (): Promise<Map<string, TownWeather | null>> => {
			const loaded = new Map<string, TownWeather | null>();
			for (let i = 0; i < asked.length; i += TOWNS_PER_REQUEST) {
				const chunk = asked.slice(i, i + TOWNS_PER_REQUEST);
				const query = new URLSearchParams(chunk.map((item) => ['at', `${item.cell.lat},${item.cell.lon}`]));
				query.set('hours', String(clampedHours));
				query.set('days', String(clampedDays));
				const { places, attribution } = routePointsFromApi(
					await getJson(`/v1/points?${query}`, 40_000),
					clampedHours,
					clampedDays
				);
				if (attribution) routeAttribution = attribution;
				if (places.length !== chunk.length) {
					throw new ApiError('Vigie API answered another number of places', null);
				}
				chunk.forEach((item, idx) => loaded.set(item.key, places[idx]));
			}
			return loaded;
		};

		const settled = await Promise.allSettled(
			toFetch.map(({ key, cell }) =>
				routePointCache.get<TownWeather | null>(
					`routePoints:${key}:${clampedHours}`,
					(value) => (value ? TTL_S.point * 1000 : TOWN_MISSING_TTL_MS),
					() => {
						if (!routeWeatherBudget().take()) {
							paused = true;
							return Promise.reject(new BudgetError('Route weather lookups of the day are used up'));
						}
						asked.push({ key, cell });
						batchPromise ??= Promise.resolve().then(runBatches);
						return batchPromise.then((map) => map.get(key) ?? null);
					}
				)
			)
		);

		toFetch.forEach(({ key }, i) => {
			const r = settled[i];
			if (r.status === 'fulfilled') {
				result.set(key, r.value.value);
			} else {
				if (!(r.reason instanceof BudgetError)) failed = true;
				result.set(key, null);
			}
		});
	}

	return { points: result, attribution: routeAttribution, paused, failed };
}

/**
 * Selective relief point weather (`GET /v1/point?elevation=<m>`), quantized to `50 m` and cached by `(cell, ele)`.
 */
export function getRouteElevationPoint(
	lat: number,
	lon: number,
	elevationM: number
): Promise<Cached<PointWeather>> {
	const cell = snapToGrid({ lat, lon });
	const ele = quantizeElevation(elevationM);
	return routeElevationCache.get(`routeEle:${cell.lat},${cell.lon}:${ele}`, TTL_S.point * 1000, async () => {
		if (!routeWeatherBudget().take()) {
			throw new BudgetError('Route weather lookups of the day are used up');
		}
		const query = pointQuery(cell, false);
		query.set('elevation', String(ele));
		return pointFromApi(await getJson(`/v1/point?${query}`, 30_000));
	});
}

/**
 * Deduplicated `/v1/rain/soon` lookup for `0.01°` route cells (batched up to `RAIN_SOON_MAX = 100`).
 */
export async function getRouteRainSoon(cells: { lat: number; lon: number }[]): Promise<{
	places: Map<string, RainSoonPlace>;
	attribution: string | null;
	generatedUtc: number | null;
}> {
	const unique = new Map<string, { lat: number; lon: number }>();
	for (const c of cells) {
		const cell = rainCell(c.lat, c.lon);
		unique.set(`${cell.lat},${cell.lon}`, cell);
	}
	const places = new Map<string, RainSoonPlace>();
	let attribution: string | null = null;
	let generatedUtc: number | null = null;
	const list = [...unique.values()];
	for (let i = 0; i < list.length; i += RAIN_SOON_MAX) {
		const batch = list.slice(i, i + RAIN_SOON_MAX);
		const ans = await getRainSoon(batch);
		if (ans.value.attribution) attribution = ans.value.attribution;
		generatedUtc = ans.value.generatedUtc;
		batch.forEach((cell, idx) => {
			places.set(`${cell.lat},${cell.lon}`, ans.value.places[idx]);
		});
	}
	return { places, attribution, generatedUtc };
}

/**
 * Deduplicated `/v1/gusts-hail/soon` lookup for `0.05°` route cells (batched up to `GUST_HAIL_SOON_MAX = 100`).
 */
export async function getRouteGustHailSoon(cells: { lat: number; lon: number }[]): Promise<{
	places: Map<string, GustHailPlace>;
	attribution: string | null;
	generatedUtc: number | null;
	hailSmallKgM2: number | null;
}> {
	const unique = new Map<string, { lat: number; lon: number }>();
	for (const c of cells) {
		const cell = gustCell(c.lat, c.lon);
		unique.set(`${cell.lat},${cell.lon}`, cell);
	}
	const places = new Map<string, GustHailPlace>();
	let attribution: string | null = null;
	let generatedUtc: number | null = null;
	let hailSmallKgM2: number | null = null;
	const list = [...unique.values()];
	for (let i = 0; i < list.length; i += GUST_HAIL_SOON_MAX) {
		const batch = list.slice(i, i + GUST_HAIL_SOON_MAX);
		const ans = await getGustHailSoon(batch);
		if (ans.value.attribution) attribution = ans.value.attribution;
		generatedUtc = ans.value.generatedUtc;
		hailSmallKgM2 = ans.value.hailSmallKgM2;
		batch.forEach((cell, idx) => {
			places.set(`${cell.lat},${cell.lon}`, ans.value.places[idx]);
		});
	}
	return { places, attribution, generatedUtc, hailSmallKgM2 };
}

/**
 * Direct `/v1/points` batch fetch for background route alerts (`runRouteAlerts` sequential fallback).
 * Does not deduct from interactive `routeWeatherBudget`.
 */
export async function fetchAlertPointsBatch(
	cells: { lat: number; lon: number }[],
	hours = 48
): Promise<{ places: Map<string, TownWeather | null>; attribution: string | null }> {
	if (!cells.length || cells.length > TOWNS_PER_REQUEST) {
		throw new RangeError(`1 to ${TOWNS_PER_REQUEST} cells, not ${cells.length}`);
	}
	const clampedHours = Math.min(72, Math.max(1, Math.ceil(hours)));
	const clampedDays = Math.min(4, Math.max(1, Math.ceil(clampedHours / 24)));
	const snapped = cells.map((c) => snapToGrid(c));
	const query = new URLSearchParams(snapped.map((c) => ['at', `${c.lat},${c.lon}`]));
	query.set('hours', String(clampedHours));
	query.set('days', String(clampedDays));
	const { places, attribution } = routePointsFromApi(
		await getJson(`/v1/points?${query}`, 40_000),
		clampedHours,
		clampedDays
	);
	if (places.length !== snapped.length) {
		throw new ApiError('Vigie API answered another number of places', null);
	}
	const map = new Map<string, TownWeather | null>();
	snapped.forEach((c, idx) => map.set(cellKey(c), places[idx]));
	return { places: map, attribution };
}
