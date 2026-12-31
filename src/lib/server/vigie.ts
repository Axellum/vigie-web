// The only place that talks to the Vigie API. Every call goes through the cache: the number of requests
// to the API depends on the number of distinct keys and on the TTLs, not on the number of visitors.
import {
	snowLevelsFromApi,
	snowMeasuresFromApi,
	type SnowLevel,
	type SnowMeasures
} from '#lib/snowMeasures.js';
import {
	VIGIE_API_URL,
	VIGIE_AURORA_LOOKUPS_PER_DAY,
	VIGIE_ME_POINT_LOOKUPS_PER_DAY,
	VIGIE_POINT_FINE_FORECAST,
	VIGIE_POINT_LOOKUPS_PER_DAY,
	VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY,
	VIGIE_TOWN_LOOKUPS_PER_DAY,
	VIGIE_TV_POINT_LOOKUPS_PER_DAY,
	VIGIE_WARM_LOOKUPS_PER_DAY
} from '$app/env/private';
import { tileBox, type FireLevel } from '#lib/fires.js';
import { hasBox } from '#lib/geo.js';
import type { MountainEnds } from '#lib/mountainEnds.js';
import { sceneOf } from '#lib/scene/scenes.js';
import { geometryHolds, RAIN_GRID_DEG, snapToGrid, WEATHER_GRID_DEG, type Borders } from '#lib/near.js';
import {
	cellKey,
	joinCredits,
	TOWN_DAYS,
	TOWN_HOURS,
	TOWNS_PER_REQUEST,
	townsFromApi,
	type TownHour,
	type TownsAnswer,
	type TownWeather
} from '#lib/townWeather.js';
import { beachTidesFromApi, type BeachTidesAnswer } from '#lib/placeMarks.js';
import { lacksWind, spotsWithTownWind } from '#lib/sea/spotWind.js';
import { TOWNS_NOW_MAX_AGE_S, townsNowFresh, townsNowFromApi, type TownsNowAnswer } from '#lib/townsNow.js';
import {
	skiAreaSizes,
	townPlacesFromApi,
	type SkiAreaSize,
	type TownPlaceKind,
	type TownPlacesAnswer
} from '#lib/townPlaces.js';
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
import { avalanchesFromApi, bulletinEnd, type AvalanchesResponse } from '#lib/avalanches.js';
import { catnatFromApi, type CatNatResponse } from '#lib/catnat.js';
import { climateRecentFromApi, RAIN_DAYS, RAIN_MAX_KM, type ClimateRecent } from '#lib/analysis.js';
import { climateElevation, climateFromApi, type ClimateResponse } from '#lib/climate.js';
import {
	radarFromApi,
	radarNowcastFromApi,
	type Radar,
	type RadarArea,
	type RadarBetween,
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
	markHailUnread,
	UNKNOWN_GUST_HAIL,
	type GustHailAnswer,
	type GustHailPlace
} from '#lib/gustHail.js';
import { quantizeElevation } from '#lib/route.js';
import { observedRainFromApi, offObservedRain, type ObservedRain } from '#lib/observedRain.js';
import { cloudFieldFromApi, offCloudField, type CloudField, type CloudLevelId } from '#lib/cloudField.js';
import { pollensFromApi, type PollensResponse } from '#lib/pollens.js';
import { lightningFromApi } from '#lib/lightning.js';
import { BULLETIN_AT, sargassumFromApi, type SargassumResponse } from '#lib/sargassum.js';
import { spotStationFromApi, type SpotStationReading } from '#lib/stations.js';
import { activitiesFromApi, buoysFromApi, type ActivitiesForecast, type SurfBuoys } from '#lib/activities.js';
import { seaOverviewFromApi, type SeaOverview } from '#lib/sea/overview.js';
import { snowAnswerFromApi, type SnowAnswer } from '#lib/spotAlerts.js';
import { seaBuoysFromApi, type SeaBuoys } from '#lib/sea/buoys.js';
import { windStationsFromApi, type WindPoint } from '#lib/wind.js';
import { windFieldFromApi, type FieldLevelId, type WindField } from '#lib/windField.js';
import { tideFieldFromApi, type TideFieldMeta } from '#lib/tideField.js';
import { COEFFICIENT_PORT, TIDE_PORTS, weatherGapFromApi, type TidePortsData } from '#lib/tidePorts.js';
import { pageStaleMs } from '#lib/staleCopy.js';
import {
	communeAnswerFromApi,
	communeCode,
	communeListFromApi,
	MIN_BEACHES,
	siteSeaFromApi,
	type Commune,
	type CommuneAnswer,
	type SiteSea
} from '#lib/sea/communes.js';
import { shoresFromApi, type SeaShores } from '#lib/sea/shores.js';
import {
	collectBathing,
	isPlaceId,
	MAX_PAGE,
	placeAnswerFromApi,
	placeListFromApi,
	placesQueryString,
	searchPlaceIds,
	type PlacesQuery,
	type SeaPlace,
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
	showsFrenchCoefficient,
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
	isValidSkiAreaId,
	skiPistesAreaFromApi,
	skiPistesIndexFromApi,
	type SkiPisteIndexData,
	type SkiPistesAreaData
} from '#lib/skiPistes.js';
import { hikingEnabled } from './hiking.js';
import {
	hikingSheltersFromApi,
	unavailableHikingShelters,
	type HikingSheltersData
} from '#lib/hikingShelters.js';
import {
	beachesMapFromApi,
	firesFromApi,
	forecastFromApi,
	hazardsFromApi,
	mountainEndsFromApi,
	pointFromApi,
	servedFromApi,
	skiSummaryFromApi,
	uncoveredFromApi,
	warningsFromApi,
	type ParsedWarnings
} from '#lib/transform.js';
import type {
	BeachMapData,
	FireTile,
	HazardForecast,
	HazardsData,
	PointWeather,
	Provider,
	ServedCountry,
	SkiAreaSummary,
	SkiSnowSummaryData,
	UncoveredCountry
} from '#lib/types.js';
import { BoundedBudgetMap, SlidingBudget } from './budget';
import { VisitorBudget } from './visitorBudget';
import { TtlCache, type Cached, type ReadOptions } from './cache';
import { mapLimit } from './mapLimit';
import { within } from './within';
import {
	recordBudgetExhausted,
	recordUpstreamRequest,
	registerBudgetProvider,
	type BudgetName
} from './metrics';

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
	// A place the visitor keeps, read at its node of the rain grid (0.01°): the API reads PIAF every 5 minutes and keeps it 300 s,
	// so the site keeps it 4 minutes and the browser one more (`FINE_POINT_HEADERS`): the rain of the hour is never more than
	// 5 minutes older on the site than in the API.
	pointFine: 240,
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
	// VigiEau French drought restrictions are snapped on the API grid and updated hourly: the API keeps an answer an hour.
	drought: 3600,
	// An answer that says `unavailable` (VigiEau cannot say) is a hole of the source, not its daily data: the API keeps it five
	// minutes (`UNAVAILABLE_TTL_SECONDS` of vigie-api) and asks again; the site keeps it as long, not an hour.
	droughtUnavailable: 300,
	// CAMS pollen forecasts are hourly; the API keeps them an hour.
	pollens: 3600,
	// Madininair publishes its sargassum bulletin once a day at noon in Martinique; the API keeps it 30 minutes.
	sargassum: 1800,
	// The API makes its answer again every 30 s at most; a visitor sees the ages counted from it.
	lightning: 30,
	// The CatNat decrees are a file bundled in the API (one vintage a year): the same answer all day.
	catnat: 86_400,
	// The climate sheets are bundled in the API (rebuilt about once a month): the same answer all day.
	climate: 86_400,
	// The days a station measured: a new one once a day, at midday; the API keeps them an hour.
	climateRecent: 3600,
	// The avalanche services publish once or twice a day (SLF at 08:00 and 17:00 local time).
	avalanches: 1800,
	// The places of the coast are a file bundled in the API (built once, ADR 0021 of the API): no provider is asked, and the
	// answer is the same all day. The pages offered to search engines (one per commune) are picked from a few pages: kept longer.
	seaPlaces: 3600,
	// The offshore buoys of Météo-France send a record an hour; the API reads them every 30 minutes.
	seaBuoys: 600,
	seaSearchPlaces: 21_600,
	// The radar sends an image every 5 minutes; the list is not asked again before. A tile of an image never changes.
	radar: 300,
	// A list whose newest image is provisional (Europe's mosaic before OPERA's radars, about 2 minutes): asked again sooner.
	radarProvisional: 30,
	// A tile the API sends without `immutable` (an image still provisional at the address of its epoch): a minute for browsers,
	// shared 20 seconds by the visitors asking for it (an app that does not read the stamps asks it at its epoch).
	radarTileShort: 60,
	radarTileShared: 20,
	// The weather of the towns the API keeps ready (read twice an hour, at 7 and 47 past, ADR 0089 of vigie-api; served with
	// `max-age=300`) is asked again after a minute, once for every visitor, so that a new read shows within a minute of the API having
	// it; an answer the site cannot use (the API has no fresh one, or not yet the rain of 3 hours) is asked again after a minute too.
	townsNow: 60,
	townsNowUnusable: 60,
	// The beaches and ski areas of the same list (`/data/town-places.json`): the list changes only when the API's is rebuilt, so an
	// hour; an answer that cannot be used (an API older than its `kind` column) is asked again after five minutes.
	townPlaces: 3600,
	// The API works the tides of the beaches out once every six hours; one it cannot give yet is asked again after five minutes.
	beachTides: 900,
	beachTidesUnusable: 300,
	townPlacesUnusable: 300,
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
	// Open-ocean EOT20 tide field (ADR 0104): astronomical arguments refresh hourly; versioned binary slices are immutable.
	tideField: 3600,
	tideFieldGrid: 86_400,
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
	skiSnowfall: 900,
	// Precomputed snow summary for every ski area (`/v1/ski/snow-summary`): refreshed every 15 minutes.
	skiSnowSummary: 900,
	// Static pilot downhill ski pistes (`/v1/ski/pistes` and `/v1/ski/pistes/{id}`): bundled in the API, kept 6 hours.
	skiPistesIndex: 21_600,
	skiPistesArea: 21_600,
	// Compact beaches catalog (`/v1/beaches/map`): bundled in the API, kept 12 hours.
	beachesMap: 43_200,
	// Compact mountain refuges & shelters catalog (`/v1/hiking/shelters/map`): bundled in the API, kept 12 hours.
	hikingSheltersMap: 43_200
} as const;

const cache = new TtlCache(Date.now, 15_000, 200, 'main');
// Points have their own cache, so that many places cannot push the shared answers out. So do the tiles of fires.
const pointCache = new TtlCache(Date.now, 15_000, 2000, 'point');
// The kept places' nodes of about 1 km, apart: many more nodes than cells, they never push the shared 5 km cells out.
const pointFineCache = new TtlCache(Date.now, 15_000, 1000, 'pointfine');
// The whole answers of `/v1/point` that the Home Assistant card draws (`getPointAnswer`): much larger than the site's reading,
// and asked only where the card is drawn (the widget page, the card of a town, the home page in one of its styles), so fewer are kept.
const pointAnswerCache = new TtlCache(Date.now, 15_000, 200, 'point_answer');
const fireCache = new TtlCache(Date.now, 15_000, 400, 'fire');
const tideCache = new TtlCache(Date.now, 15_000, 2000, 'tide');
// The images of the forecast wind: three a step, about 600 kB together (every hour to +48 h since ADR 0062 of the API); the steps
// of the hours visitors look at are kept, a few hours of the three grids.
const windFieldImages = new TtlCache(Date.now, 15_000, 48, 'wind_field_images');
const tideFieldGrids = new TtlCache(Date.now, 15_000, 32, 'tide_field_grids');
// Forecast rain overlays (9-23 kB each): every hour to +48 h and every quarter of an hour to +6 h (ADR 0062 of the API); keep
// up to 192 recent level/stamp images in memory (about 4 MB at most).
const rainFieldImages = new TtlCache(Date.now, 15_000, 192, 'rain_field_images');
// The tiles of the map's rain layers (256x256 PNG; measured on 2026-11-25: radar 6 kB on average, 9 kB at most; PIAF the
// same; observed rain 4 kB). A tile of an image never changes, and every visitor on the same area asks for the same ones:
// one playing the radar over France asks for about 25 tiles a frame, that is 200 for its 8 frames and 450 for the 18 of
// PIAF. Kept: 4,000 radar tiles (about 24 MB), 2,000 of each other layer (12 and 8 MB). Until 2026-11-25: 400 and 256,
// and the PIAF tiles not kept at all.
const radarTiles = new TtlCache(Date.now, 15_000, 4000, 'radar_tiles');
/** The images computed between two radar images, apart: one loop has about 700 tiles of them, which would push out the measured ones. */
const computedTiles = new TtlCache(Date.now, 15_000, 3000, 'radar_computed_tiles');
const observedRainTiles = new TtlCache(Date.now, 15_000, 2000, 'observed_rain_tiles');
// A PIAF tile drawn with the run of its address is kept; one drawn with the newest run instead is only shared by the
// visitors asking for it at the same moment.
const nowcastTiles = new TtlCache(Date.now, 15_000, 2000, 'nowcast_tiles');
/**
 * An image the API answers 404 for is asked again after this delay, not after the day an image is kept: the API holds its
 * images in memory, so one it lists may be missing for a moment (the API was just restarted, or is still making it). Kept as
 * long as an image, that absence took the forecast wind and rain off the map until their addresses changed.
 */
const MISSING_IMAGE_TTL_MS = 20_000;
// The rain soon: one entry per batch of cells the alerts read (a few at most).
const rainSoonCache = new TtlCache(Date.now, 15_000, 20, 'rain_soon');
// The gusts and hail soon: the same, for the loop of the gusts and the hail.
const gustHailCache = new TtlCache(Date.now, 15_000, 20, 'gust_hail');
// Route weather points (+1h..+72h) and selective relief-corrected points.
const routePointCache = new TtlCache(Date.now, 15_000, 2000, 'route_point');
const routeElevationCache = new TtlCache(Date.now, 15_000, 1000, 'route_elevation');
// The top and the foot of the areas whose mountain is drawn (`src/lib/scene/scenes.ts`): room for all of them, or each
// would push another out and be asked for at every visit. A failure is kept as long as
// an answer, so that the number of requests has the same bound whatever the API answers.
const MOUNTAIN_ENDS_TTL_S = 20 * 60;
const mountainEndsCache = new TtlCache(Date.now, MOUNTAIN_ENDS_TTL_S * 1000, 64, 'mountain_ends');
// The same for the other areas of France, which "Shall I go or not?" answers for: each reading is of their share (`goShare`).
const goEndsCache = new TtlCache(Date.now, 60_000, 100, 'go_ends');
// Pilot downhill ski piste catalogues (static files bundled in the API; capped to 32 entries).
const skiPistesCache = new TtlCache(Date.now, 15_000, 32, 'ski_pistes');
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

// The bound of the copies a page shows (`src/lib/staleCopy.ts`, shared with the browser).
export { PAGE_STALE_MIN_MS, PAGE_STALE_TTLS, pageStaleMs } from '#lib/staleCopy.js';
/**
 * How long a visitor waits for the API when the site has no copy to show at once (a page rendered on the server, a `/data/*`
 * answer): past it the page says the API does not answer, and the reading goes on behind with its own delay (`getJson`, 60 s
 * by default), so that it serves the next visitor.
 */
const PAGE_WAIT_MS = 15_000;
const PAGE_WAIT: ReadOptions = {
	waitMs: PAGE_WAIT_MS,
	late: () => new ApiError('Vigie API too slow to answer', null),
	maxStaleMs: pageStaleMs
};
/**
 * What a page or a `/data/*` answer reads: a copy just past its TTL at once, read again behind it, and `PAGE_WAIT_MS` at most
 * without a copy (`ReadOptions`). Not for the alerts nor the loops that ask `maxAgeMs`, which must not use a copy past its TTL:
 * the rain, the gusts and hail, the fresh snow, the aurora of an alert and the verdicts of the spots (read by spotAlerts.ts)
 * wait for a new reading as before, and so does the snapshot of the towns, whose rows are checked against the clock.
 */
const PAGE: ReadOptions = { staleWhileRefresh: true, ...PAGE_WAIT };
/**
 * A share of the day used up is about who asks (an account, a network address, the alerts), never about the key. It is said at
 * once: callers who ask together wait for the refusals of the others, rather than ask the API one by one.
 */
const OWN_SHARE = { keepError: (error: unknown) => !(error instanceof BudgetError), refusedWaits: 10 };
/** The world in events may take a minute to read after a quiet spell (`EVENTS_TIMEOUT_MS`): its copy at once, no shorter wait. */
const EVENTS_READ: ReadOptions = { staleWhileRefresh: true, maxStaleMs: pageStaleMs };

function apiUrl(path: string): string {
	const base = (VIGIE_API_URL || 'http://127.0.0.1:8080').replace(/\/$/, '');
	return base + path;
}

function vigieOperation(path: string): string {
	const pathname = path.split('?')[0];
	if (pathname === '/v1/events') return 'events';
	if (pathname === '/v1/geojson/hazards') return 'hazards';
	if (/^\/v1\/geojson\/hazards\/[^/]+\/forecast$/.test(pathname)) return 'hazard_forecast';
	if (pathname === '/v1/vigilances/countries') return 'vigilances_countries';
	if (pathname === '/v1/vigilances.geojson') return 'vigilances';
	if (pathname === '/v1/providers') return 'providers';
	if (pathname === '/v1/point') return 'point';
	if (pathname === '/v1/points') return 'points';
	if (pathname === '/v1/towns/weather') return 'towns_weather';
	if (pathname === '/v1/rain/soon') return 'rain_soon';
	if (pathname === '/v1/gusts-hail/soon') return 'gusts_hail_soon';
	if (pathname === '/v1/beaches') return 'beaches';
	if (pathname === '/v1/beaches/map') return 'beaches_map';
	if (pathname === '/v1/beaches/tides') return 'beaches_tides';
	if (pathname === '/v1/hiking/shelters/map') return 'hiking_shelters_map';
	if (pathname === '/v1/ski/snowfall') return 'ski_snowfall';
	if (pathname === '/v1/ski/snow-summary') return 'ski_snow_summary';
	if (pathname === '/v1/ski/pistes') return 'ski_pistes_index';
	if (/^\/v1\/ski\/pistes\/[^/]+$/.test(pathname)) return 'ski_pistes_area';
	if (pathname === '/v1/fires' || pathname === '/v1/fires/grid') return 'fires';
	if (pathname === '/v1/sky/aurora' || pathname === '/v1/sky/aurora.geojson') return 'aurora';
	if (pathname.startsWith('/v1/sky/eclipses')) return 'eclipses';
	if (pathname === '/v1/tides/field/grid') return 'tides_field_grid';
	if (pathname === '/v1/tides/field') return 'tides_field';
	if (pathname === '/v1/tides/coast') return 'tides_coast';
	if (pathname === '/v1/tides') return 'tides';
	if (pathname.startsWith('/v1/radar/france/nowcast/tiles/')) return 'radar_nowcast_tile';
	if (pathname === '/v1/radar/france/nowcast') return 'radar_nowcast';
	if (/^\/v1\/radar\/[^/]+\/tiles\//.test(pathname)) return 'radar_tile';
	if (/^\/v1\/radar\/[^/]+\/computed\//.test(pathname)) return 'radar_computed_tile';
	if (pathname.startsWith('/v1/radar/')) return 'radar';
	if (pathname === '/v1/travel/health') return 'travel_health';
	if (pathname.startsWith('/v1/travel')) return 'travel';
	if (/^\/v1\/surf\/spots\/[^/]+\/station$/.test(pathname)) return 'surf_station';
	if (pathname === '/v1/surf/overview') return 'surf_overview';
	if (pathname === '/v1/surf/buoys') return 'surf_buoys';
	if (pathname.startsWith('/v1/surf/spots')) return 'surf_spots';
	if (pathname === '/v1/activities/overview') return 'activities_overview';
	if (pathname.startsWith('/v1/activities/')) return 'activities';
	if (pathname.startsWith('/v1/sea/places')) return 'sea_places';
	if (pathname === '/v1/sea/buoys') return 'sea_buoys';
	if (pathname === '/v1/stations/wind') return 'stations_wind';
	if (pathname.startsWith('/v1/wind/field/')) return 'wind_field_image';
	if (pathname === '/v1/wind/field') return 'wind_field';
	if (pathname.startsWith('/v1/rain/field/')) return 'rain_field_image';
	if (pathname === '/v1/rain/field') return 'rain_field';
	if (pathname.startsWith('/v1/rain/observed/tiles/')) return 'observed_rain_tile';
	if (pathname === '/v1/rain/observed') return 'observed_rain';
	if (pathname.startsWith('/v1/cloud/field/')) return 'cloud_field_image';
	if (pathname === '/v1/cloud/field') return 'cloud_field';
	if (pathname === '/v1/drought') return 'drought';
	if (pathname === '/v1/pollens') return 'pollens';
	if (pathname === '/v1/sargassum/gases') return 'sargassum';
	if (pathname === '/v1/lightning/recent') return 'lightning';
	if (pathname === '/v1/history/catnat') return 'catnat';
	if (pathname === '/v1/climate/normals') return 'climate';
	if (pathname === '/v1/climate/recent') return 'climate_recent';
	if (pathname === '/v1/avalanches') return 'avalanches';
	return 'other';
}

function classifyUpstreamError(error: unknown): 'timeout' | 'error' {
	const name = error instanceof Error ? error.name : '';
	return name === 'TimeoutError' || name === 'AbortError' ? 'timeout' : 'error';
}

async function getJson(path: string, timeoutMs = 60_000): Promise<unknown> {
	const op = vigieOperation(path);
	const started = performance.now();
	let response: Response;
	try {
		response = await fetch(apiUrl(path), {
			headers: { accept: 'application/json' },
			signal: AbortSignal.timeout(timeoutMs)
		});
	} catch (error) {
		recordUpstreamRequest(
			'vigie_api',
			op,
			classifyUpstreamError(error),
			(performance.now() - started) / 1000
		);
		throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
	}
	// The operation, never the path: its query holds positions (the cells of the alerts), and the message goes to the logs and,
	// through `error(502, e.message)`, to the browser.
	if (!response.ok) {
		recordUpstreamRequest('vigie_api', op, 'error', (performance.now() - started) / 1000);
		throw new ApiError(`Vigie API answered ${response.status} for ${op}`, response.status);
	}
	try {
		const data = await response.json();
		recordUpstreamRequest('vigie_api', op, 'ok', (performance.now() - started) / 1000);
		return data;
	} catch (error) {
		// A body cut in the middle (the API restarting) or one that is not JSON: the API did not answer, as for a refused
		// request, so that the callers fall back on their copy or on nothing instead of failing the page.
		const kind = classifyUpstreamError(error);
		recordUpstreamRequest('vigie_api', op, kind, (performance.now() - started) / 1000);
		throw new ApiError(
			kind === 'timeout'
				? `Vigie API too slow to answer ${op}`
				: `Vigie API answered an unreadable body for ${op}`,
			null
		);
	}
}

async function fetchPngResponse(
	path: string,
	op: string,
	errorLabel: string,
	timeoutMs = 15_000
): Promise<Response | null> {
	const started = performance.now();
	let response: Response;
	try {
		response = await fetch(apiUrl(path), {
			headers: { accept: 'image/png' },
			signal: AbortSignal.timeout(timeoutMs)
		});
	} catch (error) {
		recordUpstreamRequest(
			'vigie_api',
			op,
			classifyUpstreamError(error),
			(performance.now() - started) / 1000
		);
		throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
	}
	if (response.status === 404) {
		recordUpstreamRequest('vigie_api', op, 'ok', (performance.now() - started) / 1000);
		return null;
	}
	if (!response.ok) {
		recordUpstreamRequest('vigie_api', op, 'error', (performance.now() - started) / 1000);
		throw new ApiError(`Vigie API answered ${response.status} for ${errorLabel}`, response.status);
	}
	recordUpstreamRequest('vigie_api', op, 'ok', (performance.now() - started) / 1000);
	return response;
}

// A world view asks every source the API serves: the first one after a quiet spell can take a minute.
const EVENTS_TIMEOUT_MS = 90_000;

/** The world in events (compact: without the alerts themselves). */
export function getEvents(): Promise<Cached<WorldEvents>> {
	return cache.get(
		'events',
		TTL_S.events * 1000,
		async () => eventsFromApi(await getJson('/v1/events?compact=true', EVENTS_TIMEOUT_MS)),
		EVENTS_READ
	);
}

/** The last world view at once, a new reading started behind it when it is old; null before the first one, and for a copy
 *  past the bound of the pages (`pageStaleMs`, from its last good reading), as `getEvents` refuses it: the page then asks for
 *  the world itself. The home page never waits for the API's world view. */
export function eventsNow(): Cached<WorldEvents> | null {
	const last = cache.peek<WorldEvents>('events');
	getEvents().catch(() => {});
	if (last?.stale && Date.now() - last.fetchedAt > pageStaleMs(TTL_S.events * 1000)) return null;
	return last;
}

/** The hazards of the world. `maxAgeMs`: read again when the site's copy is older (the notification loop, `TtlCache.get`). */
export function getHazards(opts?: { maxAgeMs?: number }): Promise<Cached<HazardsData>> {
	return cache.get(
		'hazards',
		TTL_S.hazards * 1000,
		async () => hazardsFromApi(await getJson('/v1/geojson/hazards')),
		opts ?? PAGE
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
	return cache.get(
		'served',
		TTL_S.served * 1000,
		async () => {
			const body = await getJson('/v1/vigilances/countries?uncovered=true', 15_000);
			return { served: servedFromApi(body), uncovered: uncoveredFromApi(body) };
		},
		PAGE
	);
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

/**
 * Warnings of one served country; null for a country with no source. `maxAgeMs`: read again when the site's copy is older
 * (the notification loop, `TtlCache.get`).
 */
export async function getWarnings(
	country: string,
	opts?: { maxAgeMs?: number }
): Promise<Cached<ParsedWarnings> | null> {
	const cc = country.toUpperCase();

	if (!(await isServed(cc))) return null;

	return cache.get(
		`warnings:${cc}`,
		TTL_S.warnings * 1000,
		async () => warningsFromApi(cc, await getJson(`/v1/vigilances.geojson?country=${cc}`)),
		opts ?? PAGE
	);
}

export function getProviders(): Promise<Cached<Provider[]>> {
	return cache.get(
		'providers',
		TTL_S.providers * 1000,
		async () => {
			const body = await getJson('/v1/providers', 15_000);
			return (Array.isArray(body) ? body : []) as Provider[];
		},
		PAGE
	);
}

/** The forecast of a hazard that has one; null when the API does not know the hazard (any more). */
export async function getForecast(id: string): Promise<Cached<HazardForecast> | null> {
	if (!/^[A-Za-z0-9_.:-]{1,80}$/.test(id)) return null;
	try {
		return await cache.get(
			`forecast:${id}`,
			TTL_S.forecast * 1000,
			async () =>
				forecastFromApi(id, await getJson(`/v1/geojson/hazards/${encodeURIComponent(id)}/forecast`, 30_000)),
			PAGE
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** The tsunami messages in force (U.S. warning centres): their areas are codes or country names, never shapes. */
export function getTsunamiWarnings(): Promise<Cached<ParsedWarnings>> {
	return cache.get(
		'warnings:tsunami',
		TTL_S.warnings * 1000,
		async () => warningsFromApi('', await getJson('/v1/vigilances.geojson?source=tsunami')),
		PAGE
	);
}

/**
 * The site's daily share of the weather requests (`VIGIE_POINT_LOOKUPS_PER_DAY`, 0 turns the weather off). As in every share of
 * the visitors without an account, its last quarter is for the network addresses that took little of it (`VisitorBudget`).
 */
let pointBudget: VisitorBudget | null = null;
let pointBudgetLimit = 200;
function budget(): VisitorBudget {
	if (!pointBudget) {
		const value = Number(VIGIE_POINT_LOOKUPS_PER_DAY || 200);
		pointBudgetLimit = Number.isFinite(value) && value >= 0 ? Math.floor(value) : 200;
		pointBudget = new VisitorBudget(pointBudgetLimit);
	}
	return pointBudget;
}

/**
 * The kept places' share of the day for visitors without an account (as large as `VIGIE_POINT_LOOKUPS_PER_DAY`, apart from it):
 * a kept place is read again every 5 minutes while its page is open, and must never stop the weather of the other places. Beyond
 * it a kept place is read at its 5 km cell (`getPointFine`).
 */
let fineBudget: VisitorBudget | null = null;
function fineShare(): VisitorBudget {
	if (!fineBudget) {
		budget();
		fineBudget = new VisitorBudget(pointBudgetLimit);
	}
	return fineBudget;
}

/**
 * The drawings' share of the day: every page of a bathing site asks for the weather of its drawing, and there are thousands of them
 * (a robot that runs the pages reads one after the other). Apart from the others, so that they never stop the weather of the home
 * page; used up, the drawing alone goes without its sky. Five times the share of the places, so that `0` turns both off.
 */
const SCENE_SHARES = 5;
let sceneBudget: VisitorBudget | null = null;
function sceneShare(): VisitorBudget {
	if (!sceneBudget) {
		budget();
		sceneBudget = new VisitorBudget(SCENE_SHARES * pointBudgetLimit);
	}
	return sceneBudget;
}

/**
 * The share of the day of the ski areas "Shall I go or not?" answers for, as large as the drawings' and apart from it: an area is read
 * three times an hour while a page stays open on it, and must never stop the weather of the places. Used up, the answer is that the
 * weather was not read.
 */
let goBudget: VisitorBudget | null = null;
function goShare(): VisitorBudget {
	if (!goBudget) {
		budget();
		goBudget = new VisitorBudget(SCENE_SHARES * pointBudgetLimit);
	}
	return goBudget;
}

/**
 * Signed-in accounts' daily share of point weather requests (`VIGIE_ME_POINT_LOOKUPS_PER_DAY`, 1,000 by default),
 * separate from anonymous `budget()` so saved places on `/me` (up to 96 grid refreshes/day each) do not drain `/near`.
 * One account cannot consume more than half of the pool (capped at 500/day by default) unless the pool is smaller.
 */
let mePointBudget: SlidingBudget | null = null;
let mePointBudgetLimit = 1000;
function meBudget(): SlidingBudget {
	if (!mePointBudget) {
		const raw = Number(VIGIE_ME_POINT_LOOKUPS_PER_DAY || 1000);
		mePointBudgetLimit = Number.isFinite(raw) && raw >= 0 ? Math.floor(raw) : 1000;
		mePointBudget = new SlidingBudget(mePointBudgetLimit);
	}
	return mePointBudget;
}
const MAX_USER_POINT_BUDGETS = 2000;
const perUserPointBudgets = new BoundedBudgetMap(500, 86_400_000, Date.now, MAX_USER_POINT_BUDGETS);
function takeAccountPointBudget(accountId: string): boolean {
	const pool = meBudget();
	if (mePointBudgetLimit === 0) return false;
	const perAccount = Math.min(mePointBudgetLimit, Math.max(1, Math.min(500, mePointBudgetLimit)));
	const userBudget = perUserPointBudgets.get(accountId, perAccount);
	// Check pool capacity before reserving an individual slot? Order: individual limit + pool limit.
	if (userBudget.used() >= perAccount) return false;
	if (!pool.take()) return false;
	userBudget.take();
	return true;
}

/** The weather requests of the last 24 hours are used up, for everybody or for who asks: the page says so instead of asking. */
export class BudgetError extends Error {}

/** Counts one request to the API against a share of the visitors, for the network address `asker`; none left: `BudgetError`. */
function takeVisitorShare(
	share: VisitorBudget,
	name: BudgetName | null,
	operation: string,
	asker?: string
): void {
	const got = share.take(asker);
	if (got === 'taken') return;
	if (got === 'spent' && name) recordBudgetExhausted(name);
	recordUpstreamRequest('vigie_api', operation, 'budget');
	throw new BudgetError(
		got === 'spent'
			? 'The weather requests of the day are used up'
			: 'The weather requests left of the day are for the network addresses that made few'
	);
}

function quantizePointElevation(elevation: number | undefined): number | null {
	if (elevation === undefined || elevation === null || !Number.isFinite(elevation)) return null;
	const clamped = Math.max(0, Math.min(4800, elevation));
	return Math.round(clamped / 50) * 50 + 0;
}

/**
 * Weather at the grid point nearest to a position. A request that is not in the cache counts against the
 * site's daily share (or the signed-in accounts' share when `accountId` is provided), whether or not the API
 * had the answer in its own cache: the count stays on the safe side. Reuses fresh marine/TV cache entries of
 * the same grid cell without spending another request when no custom elevation is asked. `asker`: the network address of the
 * visitor, for the site's share. `scene`: for a drawing, which has a share of its own, whoever asks (`sceneShare`).
 */
export function getPoint(
	lat: number,
	lon: number,
	marine: boolean,
	accountId?: string,
	elevation?: number,
	asker?: string,
	scene = false
): Promise<Cached<PointWeather>> {
	const cell = snapToGrid({ lat, lon });
	const ele = quantizePointElevation(elevation);
	if (ele === null) {
		const tvFresh = pointCache.peek<PointWeather>(`tvpoint:${cell.lat},${cell.lon}`);
		if (tvFresh && !tvFresh.stale) return Promise.resolve(tvFresh);
		if (!marine) {
			const marineFresh = pointCache.peek<PointWeather>(`point:${cell.lat},${cell.lon}:marine:ground`);
			if (marineFresh && !marineFresh.stale) return Promise.resolve(marineFresh);
		}
		// The whole answer of the same cell is on its way (the widget page asks for it and for the summary's weather at the same
		// time): wait for it, it holds this reading, instead of asking the API a second time.
		const answering = marine ? null : pointAnswerCache.pending(`answer:${cell.lat},${cell.lon}`);
		if (answering) {
			const again = () => getPoint(lat, lon, marine, accountId, elevation, asker, scene);
			return answering.then(again, again);
		}
	}
	const key = `point:${cell.lat},${cell.lon}:${marine ? 'marine' : 'land'}:${ele ?? 'ground'}`;
	return pointCache.getForCaller(
		key,
		TTL_S.point * 1000,
		async () => {
			if (scene) takeVisitorShare(sceneShare(), 'scene', 'point', asker);
			else takePointBudget(accountId, 'point', asker);
			return pointFromApi(await getJson(`/v1/point?${pointQuery(cell, marine, ele)}`, 30_000));
		},
		{ ...PAGE, ...OWN_SHARE }
	);
}

/** A request of the weather of a point counts against the day's share; none left: `BudgetError`. */
function takePointBudget(accountId: string | undefined, operation = 'point', asker?: string): void {
	if (!accountId) return takeVisitorShare(budget(), 'point', operation, asker);
	if (!takeAccountPointBudget(accountId)) {
		recordBudgetExhausted('me_point');
		recordUpstreamRequest('vigie_api', operation, 'budget');
		throw new BudgetError('The weather requests of the day are used up');
	}
}

/**
 * The position sent to the API is the node of a cell of the weather grid, and the API is told so (`cell`, ADR 0092 of vigie-api):
 * it then answers the drought of the French part of a cell whose node is outside France, and the avalanche bulletin of every region
 * the cell touches, among which the page keeps the place's own ($lib/avalancheRegions).
 */
const cellQuery = { cell: String(WEATHER_GRID_DEG) };

/** The query of `/v1/point` for a cell of the grid, the same for the site's reading and for the whole answer. */
function pointQuery(
	cell: { lat: number; lon: number },
	marine: boolean,
	ele: number | null = null,
	cellDeg = WEATHER_GRID_DEG
): URLSearchParams {
	const query = new URLSearchParams({
		lat: String(cell.lat),
		lon: String(cell.lon),
		marine: String(marine),
		device_type: 'web',
		compact: 'false',
		// The page finds the hazards itself; the API wants at least one.
		max_hazards: '1',
		radius_km: '1',
		cell: String(cellDeg)
	});
	if (ele !== null) query.set('elevation', String(ele));
	return query;
}

/**
 * The land of metropolitan France and Corsica in the site's borders (IGN on land), and the countries its simplified outline holds
 * (Monaco, Andorra's edge), read when first needed.
 */
let franceLand: { fr: Borders['FR']; inside: Borders['FR'][] } | null = null;

/**
 * Whether a kept place's node asks the API its forecast at 0.01° too (`forecast_grid=0.01`, ADR 0098 of vigie-api): only once the
 * setting `VIGIE_POINT_FINE_FORECAST` is `1` (an API that has it), and only on the land of metropolitan France and Corsica by the
 * site's own borders, which the API asks its clients to check (its own border is coarser, and it refuses `0.01` elsewhere).
 */
export async function fineForecastAt(node: { lat: number; lon: number }): Promise<boolean> {
	if (VIGIE_POINT_FINE_FORECAST !== '1') return false;
	if (node.lat < 41 || node.lat > 51.5 || node.lon < -5.5 || node.lon > 10) return false;
	if (!franceLand) {
		const borders = (await import('#lib/data/borders.json')).default as unknown as Borders;
		franceLand = { fr: borders.FR ?? [], inside: ['MC', 'AD'].map((cc) => borders[cc] ?? []) };
	}
	const holds = (shape: Borders['FR']) => geometryHolds({ type: 'MultiPolygon', coordinates: shape }, node);
	return holds(franceLand.fr) && !franceLand.inside.some(holds);
}

/**
 * The nodes the API would not take at 0.01° (a 422 or a failure of that reading), left alone 6 hours: one request each, not two,
 * every 4 minutes. Bounded: the oldest refusal goes first.
 */
const fineForecastRefused = new Map<string, number>();
const FINE_FORECAST_REFUSED_MS = 6 * 3600_000;

/**
 * Whether the API says it read the forecast at the 0.01° node (`forecast_grid_deg: 0.01` in its answer). An answer without it
 * (an API that ignored the parameter, or fell back to its 0.05° cell) is not said to be the point's.
 */
export const fineForecastServed = (body: unknown): boolean =>
	typeof body === 'object' &&
	body !== null &&
	Math.abs(Number((body as Record<string, unknown>).forecast_grid_deg) - 0.01) < 1e-9;

/** A kept place's reading: its weather, and whether the API gave its forecast at the node too (not only its rain). */
interface FineRead {
	weather: PointWeather;
	forecast: boolean;
}

/** Asks the API for a kept place's node, against its share: the answer, and whether its forecast is the node's too. */
async function readFineNode(
	node: { lat: number; lon: number },
	marine: boolean,
	accountId?: string,
	asker?: string
): Promise<{ body: unknown; forecast: boolean }> {
	if (accountId) takePointBudget(accountId, 'point_fine');
	else takeVisitorShare(fineShare(), null, 'point_fine', asker);
	const query = pointQuery(node, marine, null, RAIN_GRID_DEG);
	const nodeKey = `${node.lat},${node.lon}`;
	const refusedAt = fineForecastRefused.get(nodeKey);
	if (refusedAt !== undefined && Date.now() - refusedAt > FINE_FORECAST_REFUSED_MS)
		fineForecastRefused.delete(nodeKey);
	if (!fineForecastRefused.has(nodeKey) && (await fineForecastAt(node))) {
		try {
			const body = await getJson(`/v1/point?${query}&forecast_grid=0.01`, 30_000);
			return { body, forecast: fineForecastServed(body) };
		} catch (e) {
			// A 422 (outside the API's France) or a failure of the 0.01° reading: asked as before, and not again for a while.
			if (!(e instanceof ApiError)) throw e;
			if (fineForecastRefused.size >= 1000)
				fineForecastRefused.delete(fineForecastRefused.keys().next().value!);
			fineForecastRefused.set(nodeKey, Date.now());
		}
	}
	return { body: await getJson(`/v1/point?${query}`, 30_000), forecast: false };
}

/**
 * The weather of a place the visitor keeps (followed in this browser, or a place or the home of an account), at the node of the
 * API's grid of the rain of the next hour (`RAIN_GRID_DEG`, 0.01°, about 1 km) rather than of the forecast's (0.05°): the rain of
 * the hour is the point's own, in steps of 5 minutes where Météo-France's PIAF covers it. Only the node is sent, and the API is
 * told its cell (ADR 0092 of vigie-api). The API still gives the rest of the forecast (temperature, wind, days) for its 0.05° cell, unless `fineForecastAt`.
 * Kept `TTL_S.pointFine` per node in a cache of their own. An account's reading counts against its share, as `getPoint`; a
 * visitor's against the kept places' own (`fineShare`). Beyond its share, the place is read at its 5 km cell as any other
 * (`fine` false); an old copy of the node stands in only when the cell cannot be read either, or has an older copy.
 */
export async function getPointFine(
	lat: number,
	lon: number,
	marine: boolean,
	accountId?: string,
	asker?: string
): Promise<Cached<PointWeather> & { fine: boolean; fineForecast: boolean }> {
	const node = snapToGrid({ lat, lon }, RAIN_GRID_DEG);
	// The whole answer of the same node is on its way (the home page asks for both when it draws the card's strips): as `getPoint`,
	// wait for it, it holds this reading.
	const answering = pointAnswerCache.pending(`answerfine:${node.lat},${node.lon}`);
	if (answering) {
		const again = () => getPointFine(lat, lon, marine, accountId, asker);
		return answering.then(again, again);
	}
	const key = `pointfine:${node.lat},${node.lon}:${marine ? 'marine' : 'land'}`;
	// The page reads a kept place again every 5 minutes, its strips after it: where they are drawn, the whole answer is what is asked
	// again, once for the two. Were it not to come, the reading below asks for itself.
	if (
		pointAnswerCache.peek(`answerfine:${node.lat},${node.lon}`)?.stale &&
		(pointFineCache.peek(key)?.stale ?? true)
	)
		await getPointAnswerFine(lat, lon, accountId, asker).catch(() => {});
	const atNode = (read: Cached<FineRead>) => ({
		...read,
		value: read.value.weather,
		fine: true,
		fineForecast: read.value.forecast
	});
	let copy: Cached<FineRead> | null = null;
	try {
		const read = await pointFineCache.getForCaller<FineRead>(
			key,
			TTL_S.pointFine * 1000,
			async () => {
				const { body, forecast } = await readFineNode(node, marine, accountId, asker);
				return { weather: pointFromApi(body), forecast };
			},
			{ ...PAGE_WAIT, ...OWN_SHARE }
		);
		if (!read.refused) return atNode(read);
		copy = read;
	} catch (e) {
		if (!(e instanceof BudgetError)) throw e;
	}
	try {
		const cell = await getPoint(lat, lon, marine, accountId, undefined, asker);
		if (copy && cell.stale && cell.fetchedAt < copy.fetchedAt) return atNode(copy);
		return { ...cell, fine: false, fineForecast: false };
	} catch (e) {
		if (copy) return atNode(copy);
		throw e;
	}
}

/**
 * The headers of a kept place's weather: one minute in the browser and in no shared cache, so that the site adds at most
 * `TTL_S.pointFine` + 60 s (5 minutes) to the age of its rain.
 */
export const FINE_POINT_HEADERS = { 'cache-control': 'private, max-age=60' } as const;

/**
 * The whole answer of `/v1/point` (with the sea) at the grid point nearest to a position, as the API gives it: what the Home
 * Assistant card draws, on the home face of the widget page. Same request, budget and lifetime as `getPoint` with the sea; the
 * site's reading of the same answer is kept too, so that `getPoint` for the same cell (the widget's summary) does not ask the API
 * a second time.
 */
export function getPointAnswer(
	lat: number,
	lon: number,
	accountId?: string,
	asker?: string
): Promise<Cached<unknown>> {
	const cell = snapToGrid({ lat, lon });
	return pointAnswerCache.getForCaller<unknown>(
		`answer:${cell.lat},${cell.lon}`,
		TTL_S.point * 1000,
		async () => {
			takePointBudget(accountId, 'point', asker);
			const body: unknown = await getJson(`/v1/point?${pointQuery(cell, true)}`, 30_000);
			pointCache.put(`point:${cell.lat},${cell.lon}:marine:ground`, pointFromApi(body), TTL_S.point * 1000);
			return body;
		},
		{ ...PAGE, ...OWN_SHARE }
	);
}

/**
 * The whole answer for a place the visitor keeps, at its node of about 1 km as `getPointFine` reads it: what the card's strips draw on
 * the home page, so that they say the same figures as the blocks above them. Same share, lifetime and way back to the 5 km cell; the
 * site's reading of the same answer is kept too, for `getPointFine`.
 */
export async function getPointAnswerFine(
	lat: number,
	lon: number,
	accountId?: string,
	asker?: string
): Promise<Cached<unknown> & { fine: boolean }> {
	const node = snapToGrid({ lat, lon }, RAIN_GRID_DEG);
	let copy: Cached<unknown> | null = null;
	try {
		const read = await pointAnswerCache.getForCaller<unknown>(
			`answerfine:${node.lat},${node.lon}`,
			TTL_S.pointFine * 1000,
			async () => {
				const { body, forecast } = await readFineNode(node, true, accountId, asker);
				const reading: FineRead = { weather: pointFromApi(body), forecast };
				for (const kind of ['marine', 'land'])
					pointFineCache.put(`pointfine:${node.lat},${node.lon}:${kind}`, reading, TTL_S.pointFine * 1000);
				return body;
			},
			{ ...PAGE_WAIT, ...OWN_SHARE }
		);
		if (!read.refused) return { ...read, fine: true };
		copy = read;
	} catch (e) {
		if (!(e instanceof BudgetError)) throw e;
	}
	try {
		const cell = await getPointAnswer(lat, lon, accountId, asker);
		if (copy && cell.stale && cell.fetchedAt < copy.fetchedAt) return { ...copy, fine: true };
		return { ...cell, fine: false };
	} catch (e) {
		if (copy) return { ...copy, fine: true };
		throw e;
	}
}

// --- the weather of the towns of the home map (`/data/towns.json`) ----------------------------------------------------------------

// A town's weather is kept as long as a point's: the same forecast, read the same way by the API (its `/v1/points`, ADR 0047).
// A map of France names about forty towns; 3,000 cells cover the towns of many views.
const townCache = new TtlCache(Date.now, 15_000, 3000, 'town');
/** A town the API could not read is asked again after a minute, not after the quarter of an hour of a weather. */
const TOWN_MISSING_TTL_MS = 60_000;

/**
 * The towns' daily share of the weather requests (`VIGIE_TOWN_LOOKUPS_PER_DAY`, 4,000 cells by default, 0 turns the pills off),
 * apart from the share of the places (`VIGIE_POINT_LOOKUPS_PER_DAY`): a visitor moving the map asks many towns, and the weather
 * of "near me" must not stop for it. Each cell asked of the API counts, whether or not the API had it in its own cache.
 */
let townBudget: VisitorBudget | null = null;
let townBudgetLimit = 4000;
function townShare(): VisitorBudget {
	if (!townBudget) {
		const value = Number(VIGIE_TOWN_LOOKUPS_PER_DAY || 4000);
		townBudgetLimit = Number.isFinite(value) && value >= 0 ? Math.floor(value) : 4000;
		townBudget = new VisitorBudget(townBudgetLimit);
	}
	return townBudget;
}

/**
 * What the site keeps of a town's cell: its weather and the credit of the answer of the API it came from. The credit goes with the
 * cell, not with the last answer read: a cell kept in the cache, read from another source than the cells read after it, keeps its own.
 */
interface TownRead {
	weather: TownWeather | null;
	credit: string | null;
}

async function readTowns(cells: { lat: number; lon: number }[]): Promise<TownRead[]> {
	const query = new URLSearchParams(cells.map((c) => ['at', `${c.lat},${c.lon}`]));
	query.set('hours', String(TOWN_HOURS));
	query.set('days', String(TOWN_DAYS));
	query.set('medium_range', 'true');
	const { places, attribution } = townsFromApi(await getJson(`/v1/points?${query}`, 40_000), hikingEnabled());
	if (places.length !== cells.length) throw new ApiError('Vigie API answered another number of places', null);
	return places.map((weather) => ({ weather, credit: attribution }));
}

/** Asks together, in one reading, for the cells asked for in the same turn; one asked for later opens another reading. */
function readTogether<C, R>(read: (cells: C[]) => Promise<R[]>): (cell: C) => Promise<R> {
	let open: { cells: C[]; places: Promise<R[]> } | null = null;
	return (cell) => {
		if (!open) {
			const cells: C[] = [];
			const places = Promise.resolve().then(() => {
				open = null;
				return read(cells);
			});
			open = { cells, places };
		}
		const index = open.cells.push(cell) - 1;
		return open.places.then((places) => places[index]);
	};
}

/**
 * The weather of the cells of some towns (at most `TOWNS_PER_REQUEST`, already on the grid), in the order given. The cells not in
 * the cache are asked of the API in one request; two visitors asking the same cell at the same moment share it. A cell beyond the
 * day's share, or beyond what is left of it for the network address `asker`, keeps its last weather if it has one, else none,
 * and the answer says the share is used up.
 */
export async function getTowns(cells: { lat: number; lon: number }[], asker?: string): Promise<TownsAnswer> {
	let paused = false;
	const readTown = readTogether(readTowns);
	const results = await Promise.allSettled(
		cells.map((cell) =>
			townCache.getForCaller<TownRead>(
				`town:${cellKey(cell)}`,
				(value) => (value.weather ? TTL_S.point * 1000 : TOWN_MISSING_TTL_MS),
				() => {
					try {
						takeVisitorShare(townShare(), 'town', 'points', asker);
					} catch (e) {
						paused = true;
						throw e;
					}
					return readTown(cell);
				},
				// A town the API could not read is asked again before it is shown, as its short TTL says.
				{ ...PAGE, ...OWN_SHARE, staleWhileRefresh: (value) => value.weather !== null }
			)
		)
	);
	const towns = cells.map((cell, i) => {
		const r = results[i];
		const read = r.status === 'fulfilled' ? r.value.value : null;
		const weather = read?.weather ?? null;
		return { lat: cell.lat, lon: cell.lon, weather, credit: weather ? read!.credit : null };
	});
	// A town shown from a copy the API could not read again: the answer says so, and is kept 30 s (`cacheHeaders`).
	const stale = results.some(
		(r) => r.status === 'fulfilled' && r.value.stale && r.value.value.weather !== null
	);
	return { towns, attribution: joinCredits(towns.map((t) => t.credit)), paused, stale };
}

// The snapshot of the towns (`/data/towns-now.json`): the answer of `GET /v1/towns/weather`, ready in the API for every visitor, shortened.
// One entry, so a few at most. No budget of the day: the API reads it twice an hour whoever asks, and the site asks it once a minute at most.
const townsNowCache = new TtlCache(Date.now, 15_000, 4, 'towns_now');

/**
 * The weather "now" of the towns of the API's list, in one request to the API at most every minute whatever the number of
 * visitors. Never old data: an answer served after a failed refresh (stale) older than the API's own limit is not used, the rows
 * of an answer are checked against the clock each time it is served (a row read longer ago than `TOWNS_NOW_MAX_AGE_S` is left
 * out, and an answer left with none is "not usable"), and an API that cannot be read gives "not usable" too; the page then reads
 * the cells of the towns as before.
 */
export async function getTownsNow(): Promise<{ answer: TownsNowAnswer; stale: boolean }> {
	try {
		const cached = await townsNowCache.get<TownsNowAnswer>(
			'towns-now',
			(v) => (v.usable ? TTL_S.townsNow : TTL_S.townsNowUnusable) * 1000,
			async () => townsNowFromApi(await getJson('/v1/towns/weather', 30_000), Date.now() / 1000)
		);
		if (cached.stale && Date.now() - cached.fetchedAt > TOWNS_NOW_MAX_AGE_S * 1000)
			return { answer: { usable: false, reason: 'stale' }, stale: true };
		return { answer: townsNowFresh(cached.value, Date.now() / 1000), stale: cached.stale };
	} catch (e) {
		if (e instanceof ApiError) return { answer: { usable: false, reason: 'unreadable' }, stale: true };
		throw e;
	}
}

// The beaches and ski areas of the list of the towns (`/data/town-places.json`), one entry for both kinds.
const townPlacesCache = new TtlCache(Date.now, 15_000, 2, 'town_places');

/**
 * The beaches or the ski areas of France of the API's list of the towns (`kind`, `place_id`, ADR 0095 of vigie-api), shortened:
 * one request to the API an hour at most whatever the number of visitors, both kinds from it. The size of each ski area (its
 * lifts, its drop) comes from the catalogue the site already keeps for `/data/ski.json`; without it the ski areas are served
 * without a size, and asked again 5 minutes later. An API that cannot be read, or that does not give the kinds, gives "not
 * usable", and the map draws the towns alone.
 */
export async function getTownPlaces(
	kind: TownPlaceKind
): Promise<{ answer: TownPlacesAnswer; stale: boolean }> {
	try {
		const cached = await townPlacesCache.get<Record<TownPlaceKind, TownPlacesAnswer> & { sized: boolean }>(
			'town-places',
			(v) =>
				(v.beach.usable && v.ski_area.usable && v.sized ? TTL_S.townPlaces : TTL_S.townPlacesUnusable) * 1000,
			async () => {
				const body = await getJson('/v1/towns/weather', 30_000);
				let sizes: Map<string, SkiAreaSize> | null = null;
				try {
					const { value } = await readSkiSnowSummary();
					if (value.status === 'ok' && value.areas.length) sizes = skiAreaSizes(value.areas);
				} catch {
					// The ski areas are served without a size: the map then ranks them by name.
				}
				return {
					beach: townPlacesFromApi(body, 'beach'),
					ski_area: townPlacesFromApi(body, 'ski_area', sizes ?? undefined),
					sized: sizes !== null
				};
			},
			{ ...PAGE, staleWhileRefresh: (v) => v.beach.usable && v.ski_area.usable && v.sized }
		);
		return { answer: cached.value[kind], stale: cached.stale };
	} catch (e) {
		if (e instanceof ApiError) return { answer: { usable: false, kind }, stale: true };
		throw e;
	}
}

// The tides of the beaches (`/data/beach-tides.json`): one entry.
const beachTidesCache = new TtlCache(Date.now, 15_000, 1, 'beach_tides');

/** The high and low waters of every beach of France by the sea: one request to the API whatever the number of visitors. */
export async function getBeachTides(): Promise<{ answer: BeachTidesAnswer; stale: boolean }> {
	try {
		const cached = await beachTidesCache.get<BeachTidesAnswer>(
			'beach-tides',
			(v) => (v.usable ? TTL_S.beachTides : TTL_S.beachTidesUnusable) * 1000,
			async () => beachTidesFromApi(await getJson('/v1/beaches/tides', 30_000)),
			{ ...PAGE, staleWhileRefresh: (v) => v.usable }
		);
		return { answer: cached.value, stale: cached.stale };
	} catch (e) {
		if (e instanceof ApiError) return { answer: { usable: false }, stale: true };
		throw e;
	}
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

/** The readings of the posts near a ski area (`GET /v1/snow/depth`), asked only while the snow model has stopped; kept an hour. */
export function getSnowMeasures(
	lat: number,
	lon: number,
	footM: number,
	topM: number
): Promise<Cached<SnowMeasures>> {
	const query = `lat=${lat.toFixed(4)}&lon=${lon.toFixed(4)}&base_m=${footM}&top_m=${topM}`;
	return cache.get(`snow-measures:${query}`, 3_600_000, async () =>
		snowMeasuresFromApi(await getJson(`/v1/snow/depth?${query}`, 30_000))
	);
}

/**
 * The levels of the snow model from an altitude to another at a place (the same call), for a drawing that shows the mountain under
 * its ski area; kept an hour. `modelDate`: the day of the model the page goes by, so that a new day is not told with the levels of
 * the day before. An answer without any level is an error, asked again and not kept.
 */
export function getSnowLevels(
	lat: number,
	lon: number,
	fromM: number,
	toM: number,
	modelDate: string | null
): Promise<Cached<SnowLevel[]>> {
	const query = `lat=${lat.toFixed(4)}&lon=${lon.toFixed(4)}&base_m=${fromM}&top_m=${toM}`;
	return cache.get(`snow-levels:${modelDate}:${query}`, 3_600_000, async () => {
		const levels = snowLevelsFromApi(await getJson(`/v1/snow/depth?${query}`, 30_000));
		if (!levels.length) throw new ApiError('Vigie API gave no level of the snow model', null);
		return levels;
	});
}

const unavailableBeachesMap = (): BeachMapData => ({
	status: 'unavailable',
	generatedUtc: null,
	osmDataUtc: null,
	ignReadUtc: null,
	count: 0,
	beaches: [],
	attribution: null,
	note: null
});

/**
 * Compact catalog of all beaches (`/v1/beaches/map`), cached 12 hours on the server.
 * Falls back cleanly to `status: 'unavailable'` when an older API returns 404 or fails with no prior cache.
 */
export function readBeachesMap(): Promise<Cached<BeachMapData>> {
	return cache.get(
		'beaches-map',
		(data) => (data.status === 'ok' ? TTL_S.beachesMap * 1000 : 60_000),
		async () => {
			try {
				return beachesMapFromApi(await getJson('/v1/beaches/map', 30_000));
			} catch (e) {
				if (e instanceof ApiError) {
					if (e.status === 404 || !cache.peek('beaches-map')) return unavailableBeachesMap();
				}
				throw e;
			}
		},
		// "unavailable" is kept a minute only: read again before it is shown, never served at once.
		{ ...PAGE, staleWhileRefresh: (data) => data.status === 'ok' }
	);
}

/** Offline French mountain refuges and shelters map catalogue (`/v1/hiking/shelters/map`, ADR 0110). */
export function readHikingSheltersMap(): Promise<Cached<HikingSheltersData>> {
	return cache.get(
		'hiking-shelters-map',
		(data) => (data.status === 'ok' ? TTL_S.hikingSheltersMap * 1000 : 60_000),
		async () => {
			try {
				return hikingSheltersFromApi(await getJson('/v1/hiking/shelters/map', 30_000));
			} catch (e) {
				if (e instanceof ApiError) {
					if (e.status === 404 || !cache.peek('hiking-shelters-map')) return unavailableHikingShelters();
				}
				throw e;
			}
		},
		{ ...PAGE, staleWhileRefresh: (data) => data.status === 'ok' }
	);
}

const unavailableSkiPistesIndex = (): SkiPisteIndexData => ({
	status: 'unavailable',
	osmDataUtc: null,
	ignReadUtc: null,
	demSource: null,
	count: 0,
	totalGzipBytes: null,
	areas: [],
	derived: [],
	licence: null,
	attribution: null,
	note: null
});

/** Pilot downhill ski piste index (`/v1/ski/pistes`), cached 6 hours; falls back to `unavailable` on 404/error. */
export function readSkiPistesIndex(): Promise<Cached<SkiPisteIndexData>> {
	return skiPistesCache.get(
		'index',
		(data) => (data.status === 'ok' ? TTL_S.skiPistesIndex * 1000 : 60_000),
		async () => {
			try {
				return skiPistesIndexFromApi(await getJson('/v1/ski/pistes', 30_000));
			} catch (e) {
				if (e instanceof ApiError && (e.status === 404 || !skiPistesCache.peek('index'))) {
					return unavailableSkiPistesIndex();
				}
				throw e;
			}
		}
	);
}

/** Downhill ski pistes for one pilot area (`/v1/ski/pistes/{area_id}`), cached 6 hours; returns null on 404. */
export function readSkiPistesArea(areaId: string): Promise<Cached<SkiPistesAreaData | null>> {
	if (!isValidSkiAreaId(areaId)) {
		return Promise.reject(new RangeError('Invalid ski area id'));
	}
	const key = `area:${areaId}`;
	return skiPistesCache.get(
		key,
		(data) => (data && data.status !== 'unavailable' ? TTL_S.skiPistesArea * 1000 : 60_000),
		async () => {
			try {
				return skiPistesAreaFromApi(await getJson(`/v1/ski/pistes/${encodeURIComponent(areaId)}`, 30_000));
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return null;
				throw e;
			}
		}
	);
}

const unavailableSkiSummary = (): SkiSnowSummaryData => ({
	status: 'unavailable',
	generatedUtc: null,
	generatedAt: null,
	modelDate: null,
	osmDataUtc: null,
	ignReadUtc: null,
	count: 0,
	areas: [],
	derived: [],
	attribution: null,
	note: null
});

/**
 * The weather at the top and at the foot of a ski area whose mountain is drawn, in one request to `/v1/points`, as the Android app
 * asks it; null for the other areas, and for one without altitudes. It is of no visitor's share: one request in flight for an area,
 * its answer or its failure kept 20 minutes for every visitor, so three requests an hour at most for each drawn area. Asked by
 * the browser once the page is there, and not by the page: a robot walking the areas costs nothing.
 */
export function getMountainEnds(area: EndsArea): Promise<Cached<MountainEnds>> | null {
	if (!sceneOf(area.id)) return null;
	const read = endsReader(area);
	return read && mountainEndsCache.get(area.id, MOUNTAIN_ENDS_TTL_S * 1000, read, PAGE);
}

type EndsArea = Pick<SkiAreaSummary, 'id' | 'lat' | 'lon' | 'footM' | 'topM'>;

/** The one request of the two ends of an area; null for one without altitudes. */
function endsReader({ lat, lon, footM, topM }: EndsArea): (() => Promise<MountainEnds>) | null {
	if (footM === null || topM === null || topM <= footM) return null;
	const at = `${lat.toFixed(4)},${lon.toFixed(4)}`;
	return async () => {
		const body = await getJson(`/v1/points?at=${at},${topM}&at=${at},${footM}&hours=72&days=1`, 30_000);
		const ends = mountainEndsFromApi(body, { footM, topM });
		if (!ends) throw new ApiError('Vigie API gave no weather at the top and the foot of the area', null);
		return ends;
	};
}

/**
 * The same weather for any area, for "Shall I go or not?": that of a drawn mountain is the one of its page (`getMountainEnds`); each
 * reading of another counts against a share of the day of its own (`goShare`), for the network address `asker` (none left: `BudgetError`).
 */
export function getGoEnds(area: EndsArea, asker?: string): Promise<Cached<MountainEnds>> | null {
	const drawn = getMountainEnds(area);
	if (drawn) return drawn;
	const read = endsReader(area);
	if (!read) return null;
	return goEndsCache.getForCaller(
		area.id,
		MOUNTAIN_ENDS_TTL_S * 1000,
		() => {
			takeVisitorShare(goShare(), null, 'go_ends', asker);
			return read();
		},
		{ ...PAGE, ...OWN_SHARE }
	);
}

/**
 * Precomputed snow model summary for all ski areas (`/v1/ski/snow-summary`), cached 15 minutes.
 * Optionally merges `/v1/ski/snowfall` when `snowfall_24h_cm`/`48h_cm` are not yet attached, and falls back
 * cleanly to `status: 'unavailable'` on 404 or failure when uncached.
 */
export function readSkiSnowSummary(): Promise<Cached<SkiSnowSummaryData>> {
	return cache.get(
		'ski-snow-summary',
		(data) => (data.status === 'ok' ? TTL_S.skiSnowSummary * 1000 : 60_000),
		async () => {
			let summary: SkiSnowSummaryData;
			try {
				summary = skiSummaryFromApi(await getJson('/v1/ski/snow-summary', 30_000));
			} catch (e) {
				if (e instanceof ApiError) {
					if (e.status === 404 || !cache.peek('ski-snow-summary')) return unavailableSkiSummary();
				}
				throw e;
			}
			if (
				summary.status === 'ok' &&
				summary.areas.length > 0 &&
				!summary.areas.some((a) => a.snowfall24hCm !== null || a.snowfall48hCm !== null)
			) {
				try {
					const rawSnow = await getJson('/v1/ski/snowfall', 15_000);
					if (
						rawSnow &&
						typeof rawSnow === 'object' &&
						Array.isArray((rawSnow as Record<string, unknown>).areas)
					) {
						const byId = new Map<string, { s24: number | null; s48: number | null }>();
						for (const item of (rawSnow as Record<string, unknown>).areas as unknown[]) {
							if (!item || typeof item !== 'object') continue;
							const a = item as Record<string, unknown>;
							const id = typeof a.id === 'string' && a.id.trim() ? a.id : null;
							if (!id) continue;
							const s24 =
								typeof a.snowfall_24h_cm === 'number' &&
								Number.isFinite(a.snowfall_24h_cm) &&
								a.snowfall_24h_cm >= 0
									? a.snowfall_24h_cm
									: null;
							const s48 =
								typeof a.snowfall_48h_cm === 'number' &&
								Number.isFinite(a.snowfall_48h_cm) &&
								a.snowfall_48h_cm >= 0
									? a.snowfall_48h_cm
									: null;
							byId.set(id, { s24, s48 });
						}
						if (byId.size > 0) {
							summary = {
								...summary,
								areas: summary.areas.map((area) => {
									const sf = byId.get(area.id);
									if (!sf) return area;
									return {
										...area,
										snowfall24hCm: area.snowfall24hCm ?? sf.s24,
										snowfall48hCm: area.snowfall48hCm ?? sf.s48
									};
								})
							};
						}
					}
				} catch {
					// Snowfall enrichment is optional; keep the snow-summary payload intact when snowfall fails.
				}
			}
			return summary;
		},
		// "unavailable" is kept a minute only: read again before it is shown, never served at once.
		{ ...PAGE, staleWhileRefresh: (data) => data.status === 'ok' }
	);
}

/**
 * One tile of active fires: the cells of a grid, or the detections themselves (the strongest first). The API
 * answers 404 when it has no fire data (no FIRMS key).
 */
export function getFires(level: FireLevel, x: number, y: number): Promise<Cached<FireTile>> {
	return fireCache.get(
		`fires:${level.id}:${x}_${y}`,
		TTL_S.fires * 1000,
		async () => {
			const bbox = tileBox(level, x, y).join(',');
			const path =
				level.cellDeg == null
					? `/v1/fires?bbox=${bbox}&limit=5000`
					: `/v1/fires/grid?bbox=${bbox}&cell_deg=${level.cellDeg}&limit=20000`;
			return firesFromApi(await getJson(path, 30_000), level.cellDeg == null ? 'dots' : 'cells');
		},
		PAGE
	);
}

/** NOAA's aurora data as the API relays it, without a place (one answer for every visitor). */
export function getAurora(): Promise<Cached<Aurora>> {
	return cache.get(
		'aurora',
		TTL_S.aurora * 1000,
		async () => auroraFromApi(await getJson('/v1/sky/aurora', 30_000)),
		PAGE
	);
}

/** NOAA's OVATION oval as map bands. */
export function getAuroraOval(): Promise<Cached<ReturnType<typeof ovalFromApi>>> {
	return cache.get(
		'aurora:oval',
		TTL_S.aurora * 1000,
		async () => ovalFromApi(await getJson('/v1/sky/aurora.geojson', 30_000)),
		PAGE
	);
}

/**
 * The aurora estimate of the coming night at the grid point nearest to a position. It costs the API at most the daily
 * forecast request of that point (shared with the weather), so it counts against the same daily share.
 */
export function getAuroraPlace(lat: number, lon: number, asker?: string): Promise<Cached<Aurora>> {
	const cell = snapToGrid({ lat, lon });
	const tvFresh = pointCache.peek<Aurora>(`tvaurora:${cell.lat},${cell.lon}`);
	if (tvFresh && !tvFresh.stale) return Promise.resolve(tvFresh);
	return pointCache.getForCaller(
		`aurora:${cell.lat},${cell.lon}`,
		TTL_S.auroraPlace * 1000,
		async () => {
			takePointBudget(undefined, 'aurora', asker);
			const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
			return auroraFromApi(await getJson(`/v1/sky/aurora?${query}`, 30_000));
		},
		{ ...PAGE, ...OWN_SHARE }
	);
}

/**
 * The alerts' daily share of the aurora estimates (`VIGIE_AURORA_LOOKUPS_PER_DAY`, 2,000 by default: 96 a day for each of
 * 20 cells), apart from the visitors' weather: a loop that reads its places every 15 minutes must neither use up the share of
 * the pages nor be stopped by it. 0 pauses the alerts on the aurora.
 */
let auroraAlertBudget: SlidingBudget | null = null;
let auroraAlertBudgetLimit = 2000;
function auroraAlertShare(): SlidingBudget {
	if (!auroraAlertBudget) {
		const value = Number(VIGIE_AURORA_LOOKUPS_PER_DAY || 2000);
		auroraAlertBudgetLimit = Number.isFinite(value) && value >= 0 ? Math.floor(value) : 2000;
		auroraAlertBudget = new SlidingBudget(auroraAlertBudgetLimit);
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
	return pointCache.getForCaller(
		`aurora:${cell.lat},${cell.lon}`,
		TTL_S.auroraPlace * 1000,
		async () => {
			if (!auroraAlertShare().take()) {
				recordBudgetExhausted('aurora_alert');
				recordUpstreamRequest('vigie_api', 'aurora', 'budget');
				throw new BudgetError('The aurora readings of the alerts are used up for the day');
			}
			const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
			return auroraFromApi(await getJson(`/v1/sky/aurora?${query}`, 30_000));
		},
		OWN_SHARE
	);
}

/** NASA's solar eclipses of the next ten years, as the API gives them (one answer for every visitor). */
export function getEclipses(): Promise<Cached<EclipseList>> {
	return cache.get(
		'eclipses',
		TTL_S.eclipses * 1000,
		async () => eclipseListFromApi(await getJson('/v1/sky/eclipses', 30_000)),
		PAGE
	);
}

/** The map of one eclipse (bands, path, central line), drawn by the API; the same for every visitor. */
export function getEclipseMap(date: string): Promise<Cached<ReturnType<typeof eclipseMapFromApi>>> {
	return cache.get(
		`eclipse:map:${date}`,
		TTL_S.eclipses * 1000,
		async () => eclipseMapFromApi(await getJson(`/v1/sky/eclipses/${date}.geojson`, 60_000)),
		PAGE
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
export function getEclipsePlace(
	date: string,
	lat: number,
	lon: number,
	asker?: string
): Promise<Cached<Eclipse>> {
	const at = { lat: Math.round(lat * 100) / 100, lon: Math.round(lon * 100) / 100 };
	const soon = eclipseSoon(date);
	return pointCache.getForCaller(
		`eclipse:${date}:${at.lat},${at.lon}`,
		(soon ? TTL_S.eclipseSoon : TTL_S.eclipsePlace) * 1000,
		async () => {
			if (soon) takePointBudget(undefined, 'eclipses', asker);
			const query = new URLSearchParams({ lat: String(at.lat), lon: String(at.lon) });
			const eclipse = eclipseFromApi(await getJson(`/v1/sky/eclipses/${date}?${query}`, 30_000));
			if (!eclipse) throw new ApiError(`Vigie API gave no eclipse for ${date}`, null);
			return eclipse;
		},
		{ ...PAGE, ...OWN_SHARE }
	);
}

/**
 * The tide at a coastal point, every 15 minutes: two days from the current hour, or the `window` asked for (`from` in epoch seconds). Asked with `prediction=official` (vigie-api
 * ADR 0073): the official prediction of a national service where the API has one (Kartverket in Norway, north of 66 N too,
 * where the model has no cell; NOAA CO-OPS within 10 km of a harmonic station), the API's tide model elsewhere; the curve says
 * which. The position is rounded to 0.05 degree, which is as much of a visitor's place as the tide needs; null where neither has a
 * tide (inland). A place of a public list is read by `getPlaceTides`.
 */
export function getTides(lat: number, lon: number): Promise<Cached<TideCurve> | null> {
	return tidesAt(Math.round(lat * 20) / 20, Math.round(lon * 20) / 20);
}

/**
 * The tide of a place of a public list (a surf spot, a beach), asked at the place itself, as the API works out the tide of its
 * activities. Rounded to 0.05 degree, the beach of La Gravière had the tide of the harbour of Bayonne, whose gauge the API takes up
 * to 15 km away: the node asked was 14.6 km from it, the beach is 17 (2026-12-27, two low waters on one page).
 */
export function getPlaceTides(
	place: { lat: number; lon: number },
	window?: { from: number; days: number }
): Promise<Cached<TideCurve> | null> {
	return tidesAt(Math.round(place.lat * 1e4) / 1e4, Math.round(place.lon * 1e4) / 1e4, window);
}

async function tidesAt(
	rlat: number,
	rlon: number,
	window?: { from: number; days: number }
): Promise<Cached<TideCurve> | null> {
	const start = window ? `&start=${new Date(window.from * 1000).toISOString()}` : '';
	try {
		return await tideCache.get(
			`tides:${rlat},${rlon}${window ? `,${window.from},${window.days}` : ''}`,
			TTL_S.tides * 1000,
			async () =>
				tidesFromApi(
					await getJson(
						`/v1/tides?lat=${rlat}&lon=${rlon}&days=${window?.days ?? 2}&interval_minutes=15&prediction=official${start}`,
						15_000
					)
				),
			PAGE
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** How long before now the coefficients are read: the tide that falls comes from a high water of Brest up to fifteen hours and a half
 *  ago, before a low water at Dunkerque. */
const COEFFICIENTS_BACK_S = 18 * 3600;
const COEFFICIENTS_AHEAD_S = 2 * 86_400;

/**
 * The French coefficients the API estimates, from the tide that falls now to two days ahead: worked out at Brest, one reading for the
 * whole coast. The API gives the coefficients of the window asked alone: a tide asked from now has not that of the water that falls.
 */
export function getTideCoefficients(): Promise<Cached<TideCurve['coefficients']>> {
	return tideCache.get(
		'tide-coefficients',
		TTL_S.tides * 1000,
		async () => {
			const start = Math.floor(Date.now() / 3_600_000) * 3600 - COEFFICIENTS_BACK_S;
			const query = new URLSearchParams({
				lat: String(COEFFICIENT_PORT.lat),
				lon: String(COEFFICIENT_PORT.lon),
				start: new Date(start * 1000).toISOString().slice(0, 19) + 'Z',
				days: String((COEFFICIENTS_BACK_S + COEFFICIENTS_AHEAD_S) / 86_400),
				interval_minutes: '60'
			});
			return tidesFromApi(await getJson(`/v1/tides?${query}`, 15_000)).coefficients;
		},
		PAGE
	);
}

/**
 * The tide of a place as a screen says it: with the coefficients of `getTideCoefficients` beside those of its own window, which
 * starts at the hour it is. Its own are alone when the others do not come: the one of the water that falls is then not known. The
 * same high water of Brest may be there twice, so the list is not to be shown as it is: `coefficientOf` reads it.
 */
export async function withTideCoefficients(
	tide: Promise<Cached<TideCurve> | null>,
	at: { lat: number; lon: number }
): Promise<Cached<TideCurve> | null> {
	const [curve, list] = await Promise.all([
		tide,
		showsFrenchCoefficient(at.lat, at.lon)
			? getTideCoefficients().catch((e: unknown) => {
					if (e instanceof ApiError) return null;
					throw e;
				})
			: null
	]);
	if (!curve || !list) return curve;
	return {
		...curve,
		value: { ...curve.value, coefficients: [...curve.value.coefficients, ...list.value] },
		stale: curve.stale || list.stale
	};
}

/** Three points at a time: the API works each one out, and nobody waits for the last. */
const TIDE_PORTS_AT_ONCE = 3;
const TIDE_PORTS_DAYS = 7;
/** An answer with a port or a coefficient missing is asked again this much later. */
export const TIDE_PORTS_RETRY_S = 60;
/** The last answer, for what the next one misses: the hours of a computed tide do not change. */
let tidePortsBefore: TidePortsData | null = null;

/**
 * The high and low waters of the ports of the map of the tides ($lib/tidePorts), what the gauges near them measure on top of the
 * computed tide, and two weeks of the coefficients the API estimates at Brest: about twenty-five requests to the API every ten
 * minutes at most, whatever the number of visitors, and none while nobody looks at the tides of France. A port the API did not
 * answer for keeps the hours read before, or is left out, and the whole is asked again a minute later, as long as one is missing
 * and somebody looks; a gauge it did not answer for is left out; without any port it is an error.
 */
export function getTidePorts(): Promise<Cached<TidePortsData>> {
	let whole = false;
	return tideCache.get(
		'tide-ports',
		() => (whole ? TTL_S.tides : TIDE_PORTS_RETRY_S) * 1000,
		async () => {
			const hour = Math.floor(Date.now() / 3_600_000) * 3600;
			const iso = (t: number) => new Date(t * 1000).toISOString().slice(0, 19) + 'Z';
			const ask = (port: { lat: number; lon: number }, more: Record<string, string>) =>
				getJson(
					`/v1/tides?${new URLSearchParams({ lat: String(port.lat), lon: String(port.lon), interval_minutes: '60', ...more })}`,
					15_000
				);
			// From a tide before now, so that the tide under way has both its ends.
			const start = hour - 13 * 3600;
			const days = String(TIDE_PORTS_DAYS);
			const read = await mapLimit([...TIDE_PORTS], TIDE_PORTS_AT_ONCE, async (port) => {
				const [curve, corrected] = await Promise.allSettled([
					ask(port, { days, start: iso(start), prediction: 'official' }).then(tidesFromApi),
					ask(port, { days: '1', correct: 'true' }).then(weatherGapFromApi)
				]);
				return {
					port,
					curve: curve.status === 'fulfilled' ? curve.value : null,
					error: curve.status === 'rejected' ? (curve.reason as unknown) : null,
					gap: corrected.status === 'fulfilled' ? corrected.value : null
				};
			});
			const known = read.filter((r) => r.curve);
			if (!known.length) throw read[0].error;
			// Brest from the day before, whatever the reader's midnight, and for the two weeks of the coefficients.
			const brest = await mapLimit([0, 7, 14], TIDE_PORTS_AT_ONCE, (day) =>
				ask(COEFFICIENT_PORT, {
					days: day === 14 ? '2' : days,
					start: iso(hour - 25 * 3600 + day * 86_400),
					prediction: 'official'
				})
					.then(tidesFromApi)
					.catch(() => null)
			);
			whole = known.length === TIDE_PORTS.length && brest.every(Boolean);
			const before = whole ? null : tidePortsBefore;
			const coefficients = brest
				.flatMap((curve) => curve?.coefficients ?? [])
				.concat(before?.coefficients.filter((c) => c.t >= hour - 25 * 3600) ?? [])
				.filter((c, i, all) => all.findIndex((o) => Math.abs(o.t - c.t) < 3600) === i)
				.sort((a, b) => a.t - b.t);
			// One gauge serves several ports: it is said once, under its own name.
			const gaps = read.flatMap((r) => (r.gap ? [r.gap] : []));
			const once = gaps.filter((g, i) => gaps.findIndex((o) => o.station === g.station) === i);
			const credits = [...known.map((r) => r.curve!.attribution), ...once.map((g) => g.attribution)];
			const ports = read.flatMap((r) => {
				if (r.curve) return [{ id: r.port.id, extremes: r.curve.extremes }];
				const kept = before?.ports.find((p) => p.id === r.port.id);
				return kept ? [kept] : [];
			});
			tidePortsBefore = {
				ports,
				gaps: once.map(({ station, cm, measured }) => ({ station, cm, measured })),
				coefficients,
				attributions: [
					...new Set([...credits.filter((c): c is string => c !== null), ...(before?.attributions ?? [])])
				]
			};
			return tidePortsBefore;
		},
		PAGE
	);
}

/** One tile of the tide now along the coasts ($lib/tides). */
export function getTideTile(level: TideLevel, x: number, y: number): Promise<Cached<TideTile>> {
	return tideCache.get(
		`tidecoast:${level.id}:${x}_${y}`,
		TTL_S.tideCoast * 1000,
		async () => {
			const bbox = tideTileBox(level, x, y).join(',');
			return tideTileFromApi(await getJson(`/v1/tides/coast?bbox=${bbox}&limit=${level.limit}`, 15_000));
		},
		PAGE
	);
}

/** Metadata and astronomical arguments for the open-ocean EOT20 tide field (`/v1/tides/field`, ADR 0104); null on older APIs. */
export function getTideField(): Promise<Cached<TideFieldMeta | null>> {
	return cache.get(
		'tide-field',
		TTL_S.tideField * 1000,
		async () => {
			try {
				return tideFieldFromApi(await getJson('/v1/tides/field', 15_000));
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return null;
				throw e;
			}
		},
		PAGE
	);
}

/** One binary `vtid-1` open-ocean tide grid slice (`/v1/tides/field/grid`, ADR 0104). */
export function getTideFieldGrid(bbox: string, version: string): Promise<Cached<Uint8Array | null>> {
	return tideFieldGrids.get(`${version}:${bbox}`, imageTtl(TTL_S.tideFieldGrid), async () => {
		const path = `/v1/tides/field/grid?${new URLSearchParams({ bbox, v: version })}`;
		const started = performance.now();
		let response: Response;
		try {
			response = await fetch(apiUrl(path), {
				headers: { accept: 'application/octet-stream' },
				signal: AbortSignal.timeout(15_000)
			});
		} catch (error) {
			recordUpstreamRequest(
				'vigie_api',
				'tides_field_grid',
				classifyUpstreamError(error),
				(performance.now() - started) / 1000
			);
			throw new ApiError(`Vigie API unreachable (${(error as Error).name})`, null);
		}
		if (response.status === 404) {
			recordUpstreamRequest('vigie_api', 'tides_field_grid', 'ok', (performance.now() - started) / 1000);
			return null;
		}
		if (!response.ok) {
			recordUpstreamRequest('vigie_api', 'tides_field_grid', 'error', (performance.now() - started) / 1000);
			throw new ApiError(`Vigie API answered ${response.status} for the tide grid`, response.status);
		}
		recordUpstreamRequest('vigie_api', 'tides_field_grid', 'ok', (performance.now() - started) / 1000);
		return new Uint8Array(await response.arrayBuffer());
	});
}

/** The time a list of radar images is kept: 5 minutes, or 30 seconds while its newest image is provisional. */
export const radarListTtl = (radar: Radar | null): number =>
	radar?.provisional ? TTL_S.radarProvisional : TTL_S.radar;

/**
 * The cache headers of a list of radar images: the usual ones, or, while its newest image is provisional, a short life with no
 * `stale-while-revalidate`, so that a browser (or the service worker) asking again within the minute gets the complete image.
 */
export const radarListHeaders = (radar: Radar | null, stale = false): Record<string, string> =>
	radar?.provisional
		? { 'cache-control': `public, max-age=15, s-maxage=${TTL_S.radarProvisional}` }
		: cacheHeaders(TTL_S.radar, stale);

/** The images of the rain radar of an area (`/v1/radar/{area}`), kept 5 minutes; null when the gateway has none. */
export async function getRadar(area: RadarArea = 'france'): Promise<Cached<Radar | null>> {
	return cache.get(
		`radar:${area}`,
		(radar: Radar | null) => radarListTtl(radar) * 1000,
		async () => radarFromApi(await getJson(`/v1/radar/${area}`, 15_000)),
		// A list whose newest image is provisional is read again before it is shown, so that the complete image comes within the
		// minute (`radarListHeaders`).
		{ ...PAGE, staleWhileRefresh: (radar) => !radar?.provisional }
	);
}

/** A tile of the radar and how long it may be kept: `immutable` as the API says it (a provisional image at its epoch is not). */
export interface RadarTile {
	tile: Uint8Array;
	immutable: boolean;
	maxAge: number;
}

/**
 * What the API's answer says of a radar tile's life: `immutable` and its `max-age` (a day at most), or not immutable when it
 * says `X-Radar-Complete: 0` without the provisional address, or a `Cache-Control` without `immutable`. An answer with no
 * `Cache-Control` (an API before the stamps) is a tile of an image, as it always was: a day.
 */
export function radarTileLife(
	headers: Pick<Headers, 'get'>,
	pinned: boolean
): { immutable: boolean; maxAge: number } {
	const control = headers.get('cache-control');
	const age = Number(/\bmax-age=(\d+)/.exec(control ?? '')?.[1] ?? NaN);
	const maxAge = Number.isFinite(age) && age > 0 ? Math.min(age, TTL_S.radarTile) : TTL_S.radarTile;
	const provisional = headers.get('x-radar-complete') === '0' && !pinned;
	const immutable = !provisional && (control === null || /\bimmutable\b/i.test(control));
	return immutable ? { immutable, maxAge } : { immutable, maxAge: Math.min(maxAge, TTL_S.radarTileShort) };
}

/**
 * One tile (PNG) of an image of the radar, relayed as the API sends it, at the image's stamp (`<epoch>` or `<epoch>-0`); null for
 * an image the API does not list. A tile the API does not say immutable is not kept: only the visitors asking at once share it.
 */
export async function getRadarTile(
	area: RadarArea,
	stamp: number | string,
	z: number,
	x: number,
	y: number
): Promise<RadarTile | null> {
	const pinned = String(stamp).endsWith('-0');
	const ttl = (got: RadarTile | null) =>
		got === null
			? MISSING_IMAGE_TTL_MS
			: (got.immutable ? got.maxAge : Math.min(got.maxAge, TTL_S.radarTileShared)) * 1000;
	// The whole address is the key; a tile the API does not list (404) is asked again after a short delay, not kept a day.
	const cached = await radarTiles.get<RadarTile | null>(`${area}:${stamp}:${z}:${x}:${y}`, ttl, async () => {
		const response = await fetchPngResponse(
			`/v1/radar/${area}/tiles/${stamp}/${z}/${x}/${y}.png`,
			'radar_tile',
			'a radar tile'
		);
		if (!response) return null;
		return { tile: new Uint8Array(await response.arrayBuffer()), ...radarTileLife(response.headers, pinned) };
	});
	return cached.value;
}

/** One tile (PNG) of an image computed between two measured ones, relayed as the API sends it; null when it has none. */
export async function getRadarComputedTile(
	area: RadarArea,
	{ start, end, epoch }: RadarBetween,
	z: number,
	x: number,
	y: number
): Promise<Uint8Array | null> {
	const ttl = (got: Uint8Array | null) => (got === null ? MISSING_IMAGE_TTL_MS : TTL_S.radarTile * 1000);
	const path = `/v1/radar/${area}/computed/${start}/${end}/${epoch}/${z}/${x}/${y}.png`;
	const cached = await computedTiles.get<Uint8Array | null>(path, ttl, async () => {
		const response = await fetchPngResponse(path, 'radar_computed_tile', 'a computed radar tile');
		return response ? new Uint8Array(await response.arrayBuffer()) : null;
	});
	return cached.value;
}

/** PIAF +1h rain nowcast frames over metropolitan France (`/v1/radar/france/nowcast`); null when unavailable or absent. */
export function getRadarNowcast(): Promise<Cached<RadarNowcast | null>> {
	return cache.get(
		'radar-nowcast:france',
		TTL_S.radarNowcast * 1000,
		async () => {
			try {
				return radarNowcastFromApi(await getJson('/v1/radar/france/nowcast', 15_000));
			} catch (e) {
				if (e instanceof ApiError && (e.status === 404 || e.status === 503)) return null;
				throw e;
			}
		},
		PAGE
	);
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
			const response = await fetchPngResponse(
				`/v1/radar/france/nowcast/tiles/${epoch}/${z}/${x}/${y}.png${query}`,
				'radar_nowcast_tile',
				'a nowcast tile'
			);
			if (!response) return null;
			const immutable = /\bimmutable\b/.test(response.headers.get('cache-control') ?? '');
			return { tile: new Uint8Array(await response.arrayBuffer()), immutable };
		}
	);
	return cached.value;
}

/** Every ministry's level for each country (`/v1/travel`): one answer for every visitor. */
export function getTravel(): Promise<Cached<Overview>> {
	return cache.get(
		'travel',
		TTL_S.travel * 1000,
		async () => overviewFromApi(await getJson('/v1/travel', 30_000)),
		PAGE
	);
}

/** One country's advices, texts, comparison, archive and health items; null for a code the API refuses. */
export async function getTravelCountry(country: string): Promise<Cached<CountryDetail | null> | null> {
	const cc = country.toUpperCase();
	if (!/^[A-Z]{2}$/.test(cc)) return null;
	try {
		return await cache.get(
			`travel:${cc}`,
			TTL_S.travel * 1000,
			async () => countryFromApi(await getJson(`/v1/travel/${cc}`, 30_000)),
			PAGE
		);
	} catch (e) {
		if (e instanceof ApiError && (e.status === 404 || e.status === 422)) return null;
		throw e;
	}
}

/** The ECDC's recent publications on communicable disease threats (`/v1/travel/health`). */
export function getTravelHealth(): Promise<Cached<Health>> {
	return cache.get(
		'travel:health',
		TTL_S.travel * 1000,
		async () => healthFromApi(await getJson('/v1/travel/health', 30_000)),
		PAGE
	);
}

/** The surf spots of the API (OpenStreetMap), north to south. */
export function getSurfSpots(): Promise<Cached<SurfSpots>> {
	return cache.get(
		'surf-spots',
		TTL_S.surfSpots * 1000,
		async () => surfSpotsFromApi(await getJson('/v1/surf/spots', 15_000)),
		PAGE
	);
}

/** The longest the list of the spots waits for the weather of the towns, which only fills the wind the sea did not give. */
const SPOTS_WIND_WAIT_MS = 1500;
/** How long a browser or a proxy keeps a list whose wind is awaited (`getSurfOverview`), as long as the site keeps the towns. */
export const SPOTS_WIND_AWAITED_S = 60;

/**
 * Every spot in short, north to south: its current hour and its best slot of the next three days. Where the sea gives no wind or
 * no gusts, those of the weather of the spot's cell at the same hour (`spotWind.ts`), from the snapshot of the towns: it holds
 * nearly every beach, and the site keeps it for the map, so a whole list costs one shared reading and no point of any share. A spot
 * it does not hold keeps what the sea gave. `windAwaited`: that weather was late or not there, so the answer is not to be kept
 * longer than `SPOTS_WIND_AWAITED_S` by a browser or a proxy.
 */
export async function getSurfOverview(): Promise<Cached<SurfOverview> & { windAwaited?: true }> {
	const read = await readSurfOverview();
	const { spots, attribution } = read.value;
	if (!lacksWind(spots.flatMap((s) => s.now ?? []))) return read;
	const towns = (await within(getTownsNow(), SPOTS_WIND_WAIT_MS))?.answer;
	if (!towns?.usable) return { ...read, windAwaited: true };
	const { spots: said, borrowed } = spotsWithTownWind(spots, towns);
	if (!borrowed) return read;
	return {
		...read,
		value: { ...read.value, spots: said, attribution: joinCredits([attribution, towns.attribution]) }
	};
}

function readSurfOverview(): Promise<Cached<SurfOverview>> {
	return cache.get(
		'surf-overview',
		TTL_S.surfOverview * 1000,
		async () => {
			const overview = surfOverviewFromApi(await getJson('/v1/surf/overview', 30_000));
			if (!overview) throw new ApiError('Vigie API gave no surf overview', null);
			return overview;
		},
		PAGE
	);
}

/** The forecast of a spot for the next three days; null for a spot the API does not know. */
export async function getSurfForecast(id: string): Promise<Cached<SurfForecast> | null> {
	if (!/^[a-z0-9-]{1,80}$/.test(id)) return null;
	try {
		return await pointCache.get(
			`surf:${id}`,
			TTL_S.surf * 1000,
			async () => {
				const forecast = surfForecastFromApi(await getJson(`/v1/surf/spots/${id}?days=3`, 30_000));
				if (!forecast) throw new ApiError(`Vigie API gave no surf forecast for ${id}`, null);
				return forecast;
			},
			PAGE
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** The verdicts of a spot (surf, kite, boat, shore fishing) for the next three days; null for a spot the API does not know. */
export async function getActivities(id: string): Promise<Cached<ActivitiesForecast> | null> {
	if (!/^[a-z0-9-]{1,80}$/.test(id)) return null;
	try {
		return await pointCache.get(
			`activities:${id}`,
			TTL_S.activities * 1000,
			async () => {
				const verdicts = activitiesFromApi(await getJson(`/v1/activities/${id}?days=3`, 30_000));
				if (!verdicts) throw new ApiError(`Vigie API gave no verdicts for ${id}`, null);
				return verdicts;
			},
			PAGE
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

// A wind range of the kite other than the API's default is asked for by a visitor: a few of them at once are kept in their own
// small cache, and the API is asked at most RANGE_ASKS_PER_DAY times a day for one, so that a made-up address cannot make it
// work out the verdicts of 51 spots over and over. Past that, the page keeps the default range and says so.
const RANGE_ASKS_PER_DAY = 120;
const rangeCache = new TtlCache(Date.now, 15_000, 40, 'range');
let rangeBudget: VisitorBudget | null = null;
function rangeShare(): VisitorBudget {
	rangeBudget ??= new VisitorBudget(RANGE_ASKS_PER_DAY);
	return rangeBudget;
}

/**
 * The headline of the four activities of every spot (surf, kite, boat, shore fishing), for the default wind range of the kite
 * or, in whole knots, for the one asked for (`0 < min < max`, 60 at most: the caller has checked it).
 */
export async function getActivitiesOverview(
	range: { min: number; max: number } | null = null,
	asker?: string
): Promise<Cached<SeaOverview>> {
	const read = async (query: string) => {
		const overview = seaOverviewFromApi(await getJson(`/v1/activities/overview${query}`, 30_000));
		if (!overview) throw new ApiError('Vigie API gave no verdicts for the spots', null);
		return overview;
	};
	if (!range) return cache.get('sea-overview', TTL_S.seaOverview * 1000, () => read(''));
	const min = Math.round(range.min);
	const max = Math.round(range.max);
	const got = await rangeCache.getForCaller(
		`sea-overview:${min}-${max}`,
		TTL_S.seaOverview * 1000,
		async () => {
			takeVisitorShare(rangeShare(), 'range', 'activities_overview', asker);
			return read(`?wind_min_kn=${min}&wind_max_kn=${max}`);
		},
		OWN_SHARE
	);
	// The default range, which the page shows and says instead, tells more than verdicts too old.
	if (got.refused && Date.now() - got.fetchedAt > pageStaleMs(TTL_S.seaOverview * 1000))
		throw new BudgetError('The wind ranges of the day are used up, and the copy of this one is too old');
	return got;
}

// The catalogue of the coast reads a file of the API, whatever is asked: its own small cache keeps a visitor's search words from
// pushing the shared answers out, and what it holds is bounded.
const placesCache = new TtlCache(Date.now, 15_000, 400, 'places');

/** The places of the coast that answer a question (kind, distance from a point, words), as the API gives them. */
export function getSeaPlaces(query: PlacesQuery): Promise<Cached<SeaPlaceList>> {
	const qs = placesQueryString(query);
	return placesCache.get(
		`sea-places:${qs}`,
		TTL_S.seaPlaces * 1000,
		async () => {
			const list = placeListFromApi(await getJson(`/v1/sea/places?${qs}`, 15_000));
			if (!list) throw new ApiError('Vigie API gave no list of places', null);
			return list;
		},
		PAGE
	);
}

/** One place of the coast by its id; null for an id the API does not know (or one that cannot be an id). */
export async function getSeaPlace(id: string): Promise<Cached<SeaPlaceAnswer> | null> {
	if (!isPlaceId(id)) return null;
	try {
		return await placesCache.get(
			`sea-place:${id}`,
			TTL_S.seaPlaces * 1000,
			async () => {
				const answer = placeAnswerFromApi(await getJson(`/v1/sea/places/${encodeURIComponent(id)}`, 15_000));
				if (!answer) throw new ApiError(`Vigie API gave no place for ${id}`, null);
				return answer;
			},
			PAGE
		);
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
	return cache.get(
		'station-wind',
		TTL_S.stationWind * 1000,
		async () => {
			try {
				return windStationsFromApi(
					await getJson('/v1/stations/wind?bbox=-180,-90,180,90&limit=5000', 15_000)
				);
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return null;
				throw e;
			}
		},
		PAGE
	);
}

/**
 * The forecast wind of the map (`/v1/wind/field`): the grids of the hour, their images addressed on this site. An API without the
 * route (an older one) answers as one without a key: `off`.
 */
export function getWindField(): Promise<Cached<WindField | null>> {
	return cache.get(
		'wind-field',
		TTL_S.windField * 1000,
		async () => {
			try {
				return windFieldFromApi(await getJson('/v1/wind/field', 15_000));
			} catch (e) {
				if (e instanceof ApiError && e.status === 404)
					return { status: 'off', valid: null, stale: false, levels: [], attribution: null };
				throw e;
			}
		},
		PAGE
	);
}

/** One image of the forecast wind, relayed as the API sends it; null for one the API no longer keeps. */
export function getWindFieldImage(level: FieldLevelId, stamp: string): Promise<Cached<Uint8Array | null>> {
	return windFieldImages.get(`${level}:${stamp}`, imageTtl(TTL_S.windFieldImage), async () => {
		const response = await fetchPngResponse(
			`/v1/wind/field/${level}/${stamp}.png`,
			'wind_field_image',
			'an image of the wind'
		);
		return response ? new Uint8Array(await response.arrayBuffer()) : null;
	});
}

/** Global/Europe/France forecast rain overlays (`/v1/rain/field`, ADR 0041); older APIs without the route return `off`. */
export function getRainField(): Promise<Cached<RainField | null>> {
	return cache.get(
		'rain-field',
		(v: RainField | null) => forecastListTtlMs(v?.complete, TTL_S.rainField),
		async () => {
			try {
				return rainFieldFromApi(await getJson('/v1/rain/field', 15_000));
			} catch (e) {
				if (e instanceof ApiError && e.status === 404)
					return {
						status: 'off',
						baseUtc: null,
						stale: false,
						complete: true,
						levels: [],
						legend: [],
						attribution: null,
						note: null
					};
				throw e;
			}
		},
		// A list the API is still making (`complete` false, kept 30 s) is read again before it is shown, never served at once.
		{ ...PAGE, staleWhileRefresh: (v) => v?.complete !== false }
	);
}

/** One RGBA PNG overlay of the forecast rain field, cached by level and stamp; null when unknown. */
export function getRainFieldImage(level: RainLevelId, stamp: string): Promise<Cached<Uint8Array | null>> {
	return rainFieldImages.get(`${level}:${stamp}`, imageTtl(TTL_S.rainFieldImage), async () => {
		const response = await fetchPngResponse(
			`/v1/rain/field/${level}/${stamp}.png`,
			'rain_field_image',
			'a rain field image'
		);
		return response ? new Uint8Array(await response.arrayBuffer()) : null;
	});
}

/** Global observed satellite precipitation metadata (`/v1/rain/observed`, ADR 0043); older APIs without the route return `off`. */
export function getObservedRain(): Promise<Cached<ObservedRain | null>> {
	return cache.get(
		'observed-rain',
		TTL_S.observedRain * 1000,
		async () => {
			try {
				return observedRainFromApi(await getJson('/v1/rain/observed', 15_000));
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return offObservedRain();
				throw e;
			}
		},
		PAGE
	);
}

/** One Web Mercator PNG tile of the global observed satellite precipitation layer, cached by stamp and z/x/y; null when unknown. */
export function getObservedRainTile(
	stamp: string,
	z: number,
	x: number,
	y: number
): Promise<Cached<Uint8Array | null>> {
	return observedRainTiles.get(`${stamp}:${z}:${x}:${y}`, imageTtl(TTL_S.observedRainTile), async () => {
		const response = await fetchPngResponse(
			`/v1/rain/observed/tiles/${stamp}/${z}/${x}/${y}.png`,
			'observed_rain_tile',
			'an observed rain tile'
		);
		return response ? new Uint8Array(await response.arrayBuffer()) : null;
	});
}

// The forecast clouds of the map (`/v1/cloud/field`, AROME low, medium and high cover): the API makes the images of a new run
// once an hour; an image never changes (its address holds its hour and its run). An image of the whole of France (561 x 358, every
// second node of AROME) is about 4 times the test images of the west of France (55 kB, 2026-11-29): about 0.2 MB; the last 12
// are kept, about 2.5 MB.
export const CLOUD_TTL_S = { field: 300, image: 86_400 } as const;

/**
 * How long the list of a forecast map (rain, clouds) is kept: the API says `complete` false while it still makes the frames (a first
 * read after a quiet while, a new run), and the list is then kept this long only, so that the visitors get the rest within the minute.
 */
export const INCOMPLETE_FIELD_TTL_S = 30;
const forecastListTtlMs = (complete: boolean | undefined, ttlS: number) =>
	(complete === false ? INCOMPLETE_FIELD_TTL_S : ttlS) * 1000;
const cloudFieldImages = new TtlCache(Date.now, 15_000, 12, 'cloud_field_images');

/** The forecast clouds (`/v1/cloud/field`); an API without the route answers `off`. */
export function getCloudField(): Promise<Cached<CloudField | null>> {
	return cache.get(
		'cloud-field',
		(v: CloudField | null) => forecastListTtlMs(v?.complete, CLOUD_TTL_S.field),
		async () => {
			try {
				return cloudFieldFromApi(await getJson('/v1/cloud/field', 15_000));
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return offCloudField();
				throw e;
			}
		},
		// A list the API is still making (`complete` false, kept 30 s) is read again before it is shown, never served at once.
		{ ...PAGE, staleWhileRefresh: (v) => v?.complete !== false }
	);
}

/** One image of the forecast clouds, cached by level and stamp; null when unknown. */
export function getCloudFieldImage(level: CloudLevelId, stamp: string): Promise<Cached<Uint8Array | null>> {
	return cloudFieldImages.get(`${level}:${stamp}`, imageTtl(CLOUD_TTL_S.image), async () => {
		const response = await fetchPngResponse(
			`/v1/cloud/field/${level}/${stamp}.png`,
			'cloud_field_image',
			'an image of the clouds'
		);
		return response ? new Uint8Array(await response.arrayBuffer()) : null;
	});
}

/**
 * The communes that have a page of their own (`MIN_BEACHES` bathing sites): one request to the API. None when the API is older than its
 * `/v1/sea/communes`: the pages of the places then stand for every commune, as before.
 */
export function getSeaCommunes(): Promise<Cached<Commune[]>> {
	return cache.get(
		'sea-communes',
		TTL_S.seaPlaces * 1000,
		async () => {
			let body: unknown;
			try {
				body = await getJson(`/v1/sea/communes?min_bathing=${MIN_BEACHES}`, 15_000);
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return [];
				throw e;
			}
			const communes = communeListFromApi(body);
			if (!communes) throw new ApiError('Vigie API gave no whole list of the communes', null);
			return communes;
		},
		PAGE
	);
}

/**
 * Whether a bathing site faces the open sea: one request to the API's own catalogue of beaches, kept as long as the places. Not judged
 * when the API is older than its `/v1/beaches`.
 */
export function getSiteSea(place: { id: string; lat: number; lon: number }): Promise<Cached<SiteSea>> {
	return placesCache.get(
		`site-sea:${place.id}`,
		TTL_S.seaPlaces * 1000,
		async () => {
			const near = `near_lat=${place.lat}&near_lon=${place.lon}&radius_km=200&limit=20`;
			try {
				return siteSeaFromApi(await getJson(`/v1/beaches?${near}`, 15_000), place);
			} catch (e) {
				if (e instanceof ApiError && e.status === 404) return { judged: false, exposure: null };
				throw e;
			}
		},
		PAGE
	);
}

/** One commune of the coast with its beaches and its ports, by the INSEE code its address ends with; null for one that has no page. */
export async function getSeaCommune(id: string): Promise<Cached<CommuneAnswer> | null> {
	const code = communeCode(id);
	if (!code) return null;
	try {
		const read = await placesCache.get(
			`sea-commune:${code}`,
			TTL_S.seaPlaces * 1000,
			async () => {
				const answer = communeAnswerFromApi(await getJson(`/v1/sea/communes/${code}`, 15_000));
				if (!answer) throw new ApiError(`Vigie API gave no commune for ${code}`, null);
				return answer;
			},
			PAGE
		);
		return read.value.commune.bathing >= MIN_BEACHES ? read : null;
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** Every bathing site of the catalogue: every page of it is read, or it is an error. */
function getBathingSites(): Promise<Cached<SeaPlace[]>> {
	return cache.get(
		'sea-search-places',
		TTL_S.seaSearchPlaces * 1000,
		async () => {
			const sites = await collectBathing(
				async (offset) => (await getSeaPlaces({ types: ['bathing'], limit: MAX_PAGE, offset })).value
			);
			if (!sites?.length) throw new ApiError('Vigie API gave no whole list of the bathing sites', null);
			return sites;
		},
		PAGE
	);
}

/**
 * Every beach and bathing site of France, those of the open sea apart (`shoresFromApi`): asked of the API once
 * whatever the number of visitors (the sites in several pages). Which of them are on a lake or a river, the catalogue of the map says;
 * without it the list is served all the same, and read again a minute later.
 */
export function getSeaShores(): Promise<Cached<SeaShores>> {
	return cache.get(
		'sea-shores',
		(shores) => (shores.inland === undefined ? 60_000 : TTL_S.seaPlaces * 1000),
		async () => {
			const [tides, sites, map] = await Promise.all([
				getJson('/v1/beaches/tides', 30_000),
				getBathingSites(),
				readBeachesMap().catch(() => null)
			]);
			const { status, beaches = [] } = map?.value ?? {};
			const inland = beaches.filter((b) => b.water === 'inland').map((b) => b.id);
			const shores = shoresFromApi(tides, sites.value, status === 'ok' ? new Set(inland) : undefined);
			if (!shores) throw new ApiError('Vigie API gave no list of the beaches', null);
			return shores;
		},
		PAGE
	);
}

let searchPages: { sites: SeaPlace[]; communes: Commune[]; ids: string[] } | null = null;

/**
 * The ids of the pages of places offered to search engines, one per commune that has no page of its own (`searchPlaceIds`). Chosen from
 * the communes as they are read now, not as they were when the sites were read: the two lists are not kept as long, and a commune
 * must have one page in the sitemap, neither two nor none.
 */
export async function getSearchPlaceIds(): Promise<Cached<string[]>> {
	const [communes, sites] = await Promise.all([getSeaCommunes(), getBathingSites()]);
	if (searchPages?.sites !== sites.value || searchPages.communes !== communes.value)
		searchPages = {
			sites: sites.value,
			communes: communes.value,
			ids: searchPlaceIds(sites.value, new Set(communes.value.map((c) => c.code)))
		};
	return {
		value: searchPages.ids,
		stale: sites.stale || communes.stale,
		fetchedAt: Math.min(sites.fetchedAt, communes.fetchedAt)
	};
}

/** The offshore buoys of Météo-France and their latest record, from north to south. */
export function getSeaBuoys(): Promise<Cached<SeaBuoys>> {
	return cache.get(
		'sea-buoys',
		TTL_S.seaBuoys * 1000,
		async () => {
			const answer = seaBuoysFromApi(await getJson('/v1/sea/buoys', 15_000));
			if (!answer) throw new ApiError('Vigie API gave no list of buoys', null);
			return answer;
		},
		PAGE
	);
}

/** The nearest wave buoy of every spot (CANDHIS / NDBC). */
export function getSurfBuoys(): Promise<Cached<SurfBuoys>> {
	return cache.get(
		'surf-buoys',
		TTL_S.surfBuoys * 1000,
		async () => buoysFromApi(await getJson('/v1/surf/buoys', 15_000)),
		PAGE
	);
}

/** Latest 6-minute Météo-France coastal station reading for one surf spot, compared with the wind forecast. */
export async function getSpotStation(id: string): Promise<Cached<SpotStationReading | null> | null> {
	if (!/^[a-z0-9-]{1,80}$/.test(id)) return null;
	try {
		return await pointCache.get(
			`surf-station:${id}`,
			TTL_S.surfStation * 1000,
			async () => spotStationFromApi(await getJson(`/v1/surf/spots/${id}/station?compare=true`, 12_000)),
			PAGE
		);
	} catch (e) {
		if (e instanceof ApiError && e.status === 404) return null;
		throw e;
	}
}

/** How long an answer of the drought is kept (seconds): five minutes when VigiEau could not say, an hour otherwise, as the API does. */
export const droughtTtlS = (value: DroughtResponse | null): number =>
	value?.status === 'unavailable' ? TTL_S.droughtUnavailable : TTL_S.drought;

/** Detailed VigiEau drought restriction zones, decrees and usages around one snapped position (FR/DROM only). */
export async function getDrought(lat: number, lon: number): Promise<Cached<DroughtResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(
		`drought:${cell.lat},${cell.lon}`,
		(v) => droughtTtlS(v) * 1000,
		async () => {
			const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon), ...cellQuery });
			return droughtFromApi(await getJson(`/v1/drought?${query}`, 15_000));
		},
		// An "unavailable" answer is read again before it is shown, as the API does after five minutes.
		{ ...PAGE, staleWhileRefresh: (v) => droughtTtlS(v) === TTL_S.drought }
	);
}

/** CAMS pollen concentrations and 4-day peaks around one snapped position (Europe only). */
export function getPollens(lat: number, lon: number): Promise<Cached<PollensResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(
		`pollens:${cell.lat},${cell.lon}`,
		TTL_S.pollens * 1000,
		async () => {
			const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
			return pollensFromApi(await getJson(`/v1/pollens?${query}`, 15_000));
		},
		PAGE
	);
}

/**
 * Madininair's bulletin of the gases of the stranded sargassum in Martinique. The same for the whole island: asked at one position
 * (Fort-de-France) for every visitor, the distances to a place are worked out in the browser ($lib/sargassum).
 */
export function getSargassum(): Promise<Cached<SargassumResponse | null>> {
	return pointCache.get(
		'sargassum',
		TTL_S.sargassum * 1000,
		async () => {
			const query = new URLSearchParams({ lat: String(BULLETIN_AT.lat), lon: String(BULLETIN_AT.lon) });
			return sargassumFromApi(await getJson(`/v1/sargassum/gases?${query}`, 15_000));
		},
		PAGE
	);
}

/**
 * The lightning of the last hour (ADR 0137 of vigie-api), one answer for everybody. No copy past its time is given while it is read
 * again: the first visitor after a quiet hour would be told that nothing is known.
 */
export function getLightning(): Promise<Cached<ReturnType<typeof lightningFromApi>>> {
	return pointCache.get(
		'lightning',
		TTL_S.lightning * 1000,
		async () => lightningFromApi(await getJson('/v1/lightning/recent', 15_000)),
		PAGE_WAIT
	);
}

/** The natural disasters recognised in the communes a place of the cell can be in (France only); the browser picks its own. */
export function getCatNat(lat: number, lon: number): Promise<Cached<CatNatResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(
		`catnat:${cell.lat},${cell.lon}`,
		TTL_S.catnat * 1000,
		async () => {
			// Eight decrees a commune: what the card lists; the counts are those of all.
			const query = new URLSearchParams({
				lat: String(cell.lat),
				lon: String(cell.lon),
				...cellQuery,
				limit: '8'
			});
			return catnatFromApi(await getJson(`/v1/history/catnat?${query}`, 15_000));
		},
		PAGE
	);
}

/**
 * The normals and records of the month at the Météo-France station nearest one snapped position (France and overseas), near
 * `elevation` first when it is given.
 */
export function getClimate(
	lat: number,
	lon: number,
	month: number,
	elevation: number | null = null
): Promise<Cached<ClimateResponse | null>> {
	const metres = climateElevation(elevation);
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(
		`climate:${cell.lat},${cell.lon}:${month}:${metres ?? ''}`,
		TTL_S.climate * 1000,
		async () => {
			const query = new URLSearchParams({
				lat: String(cell.lat),
				lon: String(cell.lon),
				month: String(month)
			});
			if (metres != null) query.set('elevation', String(metres));
			return climateFromApi(await getJson(`/v1/climate/normals?${query}`, 15_000));
		},
		PAGE
	);
}

/** The last days a Météo-France station near one snapped position measured (France and overseas). */
export function getClimateRecent(lat: number, lon: number): Promise<Cached<ClimateRecent>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(
		`climate-recent:${cell.lat},${cell.lon}`,
		TTL_S.climateRecent * 1000,
		async () => {
			const query = new URLSearchParams({
				lat: String(cell.lat),
				lon: String(cell.lon),
				days: String(RAIN_DAYS),
				max_distance_km: String(RAIN_MAX_KM)
			});
			// A source the API could not read is an error, asked again soon: not an answer to keep an hour.
			const value = climateRecentFromApi(await getJson(`/v1/climate/recent?${query}`, 15_000));
			if (!value) throw new ApiError('the recent days could not be read', null);
			return value;
		},
		PAGE
	);
}

/** The seconds before the first of the bulletins of an answer ends (none: no limit): past it no copy passes for fresh, the API has the next one. */
export function avalanchesLeftS(answer: AvalanchesResponse | null): number {
	const ends = [answer, ...(answer?.cellRegions ?? [])].flatMap((a) => a?.bulletins.map(bulletinEnd) ?? []);
	return Math.max(
		0,
		Math.min(...ends.flatMap((end) => (end == null ? [] : [Math.floor(end - Date.now() / 1000)])))
	);
}

/** The Cache-Control of the bulletins: their own times, none of them past the end of one. */
export function avalanchesHeaders(answer: AvalanchesResponse): Record<string, string> {
	if (answer.stale) return cacheHeaders(TTL_S.avalanches, true);
	const left = avalanchesLeftS(answer);
	const age = Math.min(TTL_S.avalanches / 2, left);
	return {
		'cache-control': `public, max-age=${age}, s-maxage=${Math.min(TTL_S.avalanches, left)}, stale-while-revalidate=${Math.min(TTL_S.avalanches * 2, left - age)}`
	};
}

/** The official avalanche bulletin of one snapped position (SLF and Avalanche.report areas only). */
export function getAvalanches(lat: number, lon: number): Promise<Cached<AvalanchesResponse | null>> {
	const cell = snapToGrid({ lat, lon });
	return pointCache.get(
		`avalanches:${cell.lat},${cell.lon}`,
		(answer: AvalanchesResponse | null) =>
			Math.max(60_000, Math.min(TTL_S.avalanches, avalanchesLeftS(answer)) * 1000),
		async () => {
			const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon), ...cellQuery });
			return avalanchesFromApi(await getJson(`/v1/avalanches?${query}`, 15_000));
		},
		PAGE
	);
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
let tvPointBudgetLimit = 5000;
function tvBudget(): SlidingBudget {
	if (!tvPointBudget) {
		const value = Number(VIGIE_TV_POINT_LOOKUPS_PER_DAY || 5000);
		tvPointBudgetLimit = Number.isFinite(value) && value >= 0 ? Math.floor(value) : 5000;
		tvPointBudget = new SlidingBudget(tvPointBudgetLimit);
	}
	return tvPointBudget;
}

export function getTvPoint(lat: number, lon: number): Promise<Cached<PointWeather>> {
	const cell = snapToGrid({ lat, lon });
	const marineFresh = pointCache.peek<PointWeather>(`point:${cell.lat},${cell.lon}:marine:ground`);
	if (marineFresh && !marineFresh.stale) return Promise.resolve(marineFresh);
	return pointCache.get(
		`tvpoint:${cell.lat},${cell.lon}`,
		TV_POINT_TTL_S * 1000,
		async () => {
			if (!tvBudget().take()) {
				recordBudgetExhausted('tv_point');
				recordUpstreamRequest('vigie_api', 'point', 'budget');
				throw new BudgetError('The weather requests of the television screens of the day are used up');
			}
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
		},
		PAGE
	);
}

/**
 * The warming of the places the server knows (`warm.ts`) has a budget of its own, `VIGIE_WARM_LOOKUPS_PER_DAY` (2,200 by default:
 * about 96 a day for each of 20 cells, one every 15 minutes), so that it never takes a lookup from a visitor's `/near` or `/me`,
 * and a visitor never takes one from it.
 */
export const WARM_LOOKUPS_DEFAULT = 2200;
let warmBudgetCount: SlidingBudget | null = null;
let warmBudgetLimit = WARM_LOOKUPS_DEFAULT;
function warmBudget(): SlidingBudget {
	if (!warmBudgetCount) {
		const value = Number(VIGIE_WARM_LOOKUPS_PER_DAY || WARM_LOOKUPS_DEFAULT);
		warmBudgetLimit = Number.isFinite(value) && value >= 0 ? Math.floor(value) : WARM_LOOKUPS_DEFAULT;
		warmBudgetCount = new SlidingBudget(warmBudgetLimit);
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
	const key = `point:${cell.lat},${cell.lon}:land:ground`;
	const held = pointCache.peek<PointWeather>(key);
	if (held && !held.stale && Date.now() - held.fetchedAt < maxAgeMs) return 'fresh';
	if (!warmBudget().take()) {
		recordBudgetExhausted('warm');
		recordUpstreamRequest('vigie_api', 'point', 'budget');
		return 'budget';
	}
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
	return pointCache.get(
		`tvaurora:${cell.lat},${cell.lon}`,
		TTL_S.auroraPlace * 1000,
		async () => {
			if (!tvBudget().take()) {
				recordBudgetExhausted('tv_point');
				recordUpstreamRequest('vigie_api', 'aurora', 'budget');
				throw new BudgetError('The weather requests of the television screens of the day are used up');
			}
			const query = new URLSearchParams({ lat: String(cell.lat), lon: String(cell.lon) });
			return auroraFromApi(await getJson(`/v1/sky/aurora?${query}`, 30_000));
		},
		PAGE
	);
}

/**
 * What a browser or a proxy may keep an answer built without the API, or from a copy the API could not read again (`stale`):
 * 30 s, so that the page or the data come back soon after the API does, and a proxy does not keep the gap for its usual time.
 */
export const SHORT_CACHE_CONTROL = 'public, max-age=30, s-maxage=30';

/**
 * Cache-Control for an answer built from data kept `ttl` seconds: browsers keep it half as long. An answer from a copy the API
 * could not read again (`stale`) is kept 30 s, with no `stale-while-revalidate`: a proxy must not keep it for the TTL, nor serve
 * it long after, while the API is down. One given because the reading was refused to who asks (`Cached.refused`) is for them only.
 */
export function cacheHeaders(ttl: number, stale = false, refused = false): Record<string, string> {
	if (refused) return { 'cache-control': 'no-store' };
	if (stale) return { 'cache-control': SHORT_CACHE_CONTROL };
	return {
		'cache-control': `public, max-age=${Math.round(ttl / 2)}, s-maxage=${ttl}, stale-while-revalidate=${ttl * 2}`
	};
}

// --- Route weather (interactive `/api/route/weather` + background alert fallback) -----------------------------------------------

const ROUTE_WEATHER_LOOKUPS_DEFAULT = 10_000;
let routeWeatherBudgetPool: VisitorBudget | null = null;
let routeWeatherBudgetLimit = ROUTE_WEATHER_LOOKUPS_DEFAULT;
let routeAttribution: string | null = null;

/** Daily cell lookup budget for interactive route weather (`VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY`, default 10,000). */
export function routeWeatherBudget(): VisitorBudget {
	if (!routeWeatherBudgetPool) {
		const value = Number(VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY || ROUTE_WEATHER_LOOKUPS_DEFAULT);
		routeWeatherBudgetLimit =
			Number.isFinite(value) && value >= 0 ? Math.floor(value) : ROUTE_WEATHER_LOOKUPS_DEFAULT;
		routeWeatherBudgetPool = new VisitorBudget(routeWeatherBudgetLimit);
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
	if (town.hourly.length < hours) return false;
	if (maxTimestampUtc === undefined) return true;
	if (!town.hourly.length) return false;
	const lastT = town.hourly[town.hourly.length - 1].t;
	return lastT + 3600 > maxTimestampUtc;
}

/**
 * Fetches `/v1/points` for deduplicated `0.05°` route cells in sequential batches of `<= 40` cells.
 * Only reuses a fresh `townCache` entry when `town.hourly` covers `hours` and all route passage timestamps;
 * otherwise caches under `routePoints:<cell>:<hours>` so long routes are never served truncated data.
 */
export async function getRoutePoints(
	cells: { lat: number; lon: number }[],
	hours = 48,
	days = 3,
	maxTimestampUtc?: number,
	asker?: string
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
		const held = townCache.peek<TownRead>(`town:${key}`);
		const town = held && !held.stale ? held.value.weather : null;
		if (town && townCacheCoversRoute(town, clampedHours, maxTimestampUtc)) {
			result.set(key, town);
		} else {
			toFetch.push({ key, cell });
		}
	}

	let paused = false;
	let failed = false;
	if (toFetch.length > 0) {
		const readPlace = readTogether(async (asked: { lat: number; lon: number }[]) => {
			const loaded: (TownWeather | null)[] = [];
			for (let i = 0; i < asked.length; i += TOWNS_PER_REQUEST) {
				const chunk = asked.slice(i, i + TOWNS_PER_REQUEST);
				const query = new URLSearchParams(chunk.map((cell) => ['at', `${cell.lat},${cell.lon}`]));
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
				loaded.push(...places);
			}
			return loaded;
		});

		const settled = await Promise.allSettled(
			toFetch.map(({ key, cell }) =>
				routePointCache.getForCaller<TownWeather | null>(
					`routePoints:${key}:${clampedHours}`,
					(value) => (value ? TTL_S.point * 1000 : TOWN_MISSING_TTL_MS),
					() => {
						try {
							takeVisitorShare(routeWeatherBudget(), 'route_weather', 'points', asker);
						} catch (e) {
							paused = true;
							throw e;
						}
						return readPlace(cell);
					},
					{ ...PAGE, ...OWN_SHARE, staleWhileRefresh: (value) => value !== null }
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
	elevationM: number,
	asker?: string
): Promise<Cached<PointWeather>> {
	const cell = snapToGrid({ lat, lon });
	const ele = quantizeElevation(elevationM);
	return routeElevationCache.getForCaller(
		`routeEle:${cell.lat},${cell.lon}:${ele}`,
		TTL_S.point * 1000,
		async () => {
			takeVisitorShare(routeWeatherBudget(), 'route_weather', 'point', asker);
			const query = pointQuery(cell, false);
			query.set('elevation', String(ele));
			return pointFromApi(await getJson(`/v1/point?${query}`, 30_000));
		},
		{ ...PAGE, ...OWN_SHARE }
	);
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
 * Deduplicated `/v1/gusts-hail/soon` lookup for `0.05°` route cells (batched up to `GUST_HAIL_SOON_MAX = 100`). The cells of a request
 * that fails are `unknown`, as the API says of a place it could not read: never left out, which would read as "no hail to know",
 * and without losing the cells of the other requests. An answer kept from before the API failed has a run too old in the end.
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
	const nowS = Math.floor(Date.now() / 1000);
	const list = [...unique.values()];
	for (let i = 0; i < list.length; i += GUST_HAIL_SOON_MAX) {
		const batch = list.slice(i, i + GUST_HAIL_SOON_MAX);
		const ans = await getGustHailSoon(batch).catch(() => null);
		if (!ans) {
			for (const cell of batch)
				places.set(`${cell.lat},${cell.lon}`, markHailUnread(UNKNOWN_GUST_HAIL, nowS));
			continue;
		}
		if (ans.value.attribution) attribution = ans.value.attribution;
		generatedUtc = ans.value.generatedUtc;
		hailSmallKgM2 = ans.value.hailSmallKgM2;
		batch.forEach((cell, idx) => {
			places.set(`${cell.lat},${cell.lon}`, markHailUnread(ans.value.places[idx], nowS));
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

registerBudgetProvider('point', () => ({ used: budget().used(), limit: pointBudgetLimit }));
registerBudgetProvider('me_point', () => ({ used: meBudget().used(), limit: mePointBudgetLimit }));
registerBudgetProvider('town', () => ({ used: townShare().used(), limit: townBudgetLimit }));
registerBudgetProvider('aurora_alert', () => ({
	used: auroraAlertShare().used(),
	limit: auroraAlertBudgetLimit
}));
registerBudgetProvider('tv_point', () => ({ used: tvBudget().used(), limit: tvPointBudgetLimit }));
registerBudgetProvider('warm', () => ({ used: warmBudget().used(), limit: warmBudgetLimit }));
registerBudgetProvider('range', () => ({ used: rangeShare().used(), limit: RANGE_ASKS_PER_DAY }));
registerBudgetProvider('scene', () => ({
	used: sceneShare().used(),
	limit: SCENE_SHARES * pointBudgetLimit
}));
registerBudgetProvider('route_weather', () => ({
	used: routeWeatherBudget().used(),
	limit: routeWeatherBudgetLimit
}));
