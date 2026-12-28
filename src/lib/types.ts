// The site's own view of the Vigie API data. Every field the API did not give stays null.
import type { FeatureCollection, Geometry } from 'geojson';

import type { AvalancheStatus } from './avalanches';
import type { DroughtStatus } from './drought';

export type Level = 'RED' | 'ORANGE' | 'YELLOW' | 'GREEN';

export interface Hazard {
	id: string;
	category: string;
	level: Level | null;
	title: string;
	source: string;
	sources: string[];
	time: number | null;
	value: number | null;
	unit: string | null;
	depthKm: number | null;
	tsunami: boolean | null;
	lon: number;
	lat: number;
	attribution: string | null;
	/** The API has a forecast to draw for it (a storm's cone, a tsunami's arrival times). */
	hasForecast: boolean;
	/** What an earthquake or a volcanic event is close to, nearest first: named active faults, volcanoes the sources
	 * report. Calculated by the API, never a level. [] when nothing is near; null when it was not compared. */
	nearPlaces: NearPlace[] | null;
}

export interface NearPlace {
	name: string;
	/** `fault`, `volcano` or `fire`; another value is shown as the API gave it. */
	kind: string;
	distanceKm: number | null;
	sources?: string[];
}

/**
 * The forecast of a hazard (`/v1/geojson/hazards/{id}/forecast`): features whose `kind` says what they are
 * (cone, track, position, watch_warning for a storm; epicentre, eta for a tsunami), with the values the source
 * gave and nothing else.
 */
export interface HazardForecast {
	hazardId: string;
	title: string | null;
	kind: string | null;
	source: string | null;
	issued: number | null;
	advisory: string | null;
	advisoryUrl: string | null;
	attribution: string | null;
	/** Why there is nothing to draw, in the API's words. */
	reason: string | null;
	bbox: [number, number, number, number] | null;
	features: FeatureCollection;
	/** Identifiers of the official messages the forecast comes from (a tsunami's warnings). */
	messages: string[];
}

export interface HazardsData {
	generated: number | null;
	attribution: string | null;
	disclaimer: string | null;
	items: Hazard[];
}

/** A text of a warning in one language, as the issuer wrote it. */
export interface WarningText {
	language: string;
	senderName: string | null;
	event: string | null;
	headline: string | null;
	description: string | null;
	instruction: string | null;
}

export interface WarningSummary {
	/** The site's id: the message identifier and the area. */
	id: string;
	/** The API's id of the warning, which the API's events list (`alert_ids`); null when it gave none. */
	apiId: string | null;
	cc: string;
	source: string;
	level: Level | null;
	levelOriginal: string | null;
	phenomenon: string | null;
	/** MeteoAlarm's type "rain-flood", which the API counts as a flood; absent for any other. */
	rainFlood?: true;
	area: string | null;
	sent: number | null;
	onset: number | null;
	expires: number | null;
	ends: number | null;
	/** Key of the shape in `WarningsData.shapes`, or null when the warning cannot be placed on a map. */
	shape: string | null;
	/** Short texts (headline and event) in every language the issuer gave. */
	texts: Pick<WarningText, 'language' | 'headline' | 'event'>[];
}

export interface WarningDetail extends Omit<WarningSummary, 'texts'> {
	/** Identifier of the official message (shared by the areas it covers). */
	identifier: string;
	texts: WarningText[];
	issuer: string | null;
	event: string | null;
	status: string | null;
	messageType: string | null;
	link: string | null;
	web: string | null;
	attribution: string | null;
	derived: string[];
	geometrySource: string | null;
	geometry: Geometry | null;
}

/** A country the API serves official warnings for (`/v1/vigilances/countries`). */
export interface ServedCountry {
	country: string;
	sources: string[];
	/** False when the reuse licence of one of its sources is not confirmed. */
	licenceVerified: boolean;
}

/** A country the API reads no official warning for, and why (`no_source`, `law_restricts`…). */
export interface UncoveredCountry {
	country: string;
	reasonCode: string | null;
	/** The API's own words, in English. */
	reason: string | null;
}

export interface Coverage {
	source: string;
	/** Tells apart the services of one source (Norway has two). */
	sourceId: string | null;
	country: string;
	status: string;
	warningsInFeed: number | null;
	warningsNotMatchable: number | null;
	/** How long ago the API last read the source, in seconds, when it answered; null: not said. */
	fetchedAgeS: number | null;
	/** `stale` for being incomplete, not old: the age of the parts that were read, in seconds; null: not said. */
	copyAgeS?: number | null;
	note: string | null;
}

export interface WarningsData {
	cc: string;
	generated: number | null;
	coverage: Coverage[];
	attributions: string[];
	disclaimer: string | null;
	shapes: Record<string, Geometry>;
	warnings: WarningSummary[];
}

export interface Provider {
	name: string;
	healthy: boolean | null;
	[key: string]: unknown;
}

/** What PE-AROME gives for the three hours that end at `to`; a percentage the API did not give is null. */
/** One step of 15 minutes of Météo-France's AROME-PI model (`/v1/point` `short_term.steps`). */
export interface ShortTermStep {
	/** The end of the step, epoch seconds (UTC). */
	t: number;
	rainMm: number | null;
	gustKmh: number | null;
	visibilityM: number | null;
	hailKgM2: number | null;
	/** `none`, `rain`, `snow`, `freezing`, `hail`... as the API names it. */
	precipitation: string | null;
}

export interface EnsembleWindow {
	to: number;
	rain1Pct: number | null;
	rain5Pct: number | null;
	snowPct: number | null;
	gust30ktPct: number | null;
	hailPct: number | null;
	stormPct: number | null;
}

/** One hour of the point's weather forecast (`/v1/point` `hourly`); missing provider values stay null. */
export interface HourlyWeatherPoint {
	/** Epoch seconds (UTC). */
	t: number;
	tempC: number | null;
	feelsLikeC: number | null;
	dewPointC: number | null;
	precipMm: number | null;
	precipProbPct: number | null;
	windKmh: number | null;
	windGustKmh: number | null;
	windDeg: number | null;
	cloudCoverPct: number | null;
	cloudLowPct: number | null;
	cloudMidPct: number | null;
	cloudHighPct: number | null;
	pressureHpa: number | null;
	uvIndex: number | null;
	shortwaveWm2: number | null;
	weatherCode: number | null;
	isDay: boolean | null;
	freezingLevelM?: number | null;
}

/** One past barometric sample (`/v1/point` `pressure_history`). */
export interface PressureHistoryPoint {
	/** Epoch seconds (UTC). */
	t: number;
	pressureHpa: number;
}

/** One hour of air quality forecast (`/v1/point` `air_hourly`); missing values stay null. */
export interface AirHourlyPoint {
	/** Epoch seconds (UTC). */
	t: number;
	pm25: number | null;
	pm10: number | null;
	ozone: number | null;
	nitrogenDioxide: number | null;
	dust: number | null;
	europeanAqi: number | null;
}

/** A series of the API at a fixed step from `startUtc` (`/v1/point` `temp_hourly`): a value an instant, null when unknown. */
export interface StepSeries {
	/** Epoch seconds (UTC) of the first step: the hour under way. */
	startUtc: number;
	/** Length of a step (seconds). */
	stepS: number;
	values: (number | null)[];
}

/** A temperature (°C) at an instant (epoch seconds); `whole` when its night or its day has not begun: every hour of it is known. */
export interface TimedTemperature {
	c: number;
	t: number;
	whole: boolean;
}

/** Weather at one point of the API's grid (`/v1/point`). Every value the API did not give stays null. */
export interface PointWeather {
	/** The grid point that was asked: the visitor's position rounded to the weather grid. */
	lat: number;
	lon: number;
	generated: number | null;
	utcOffsetS: number | null;
	provider: string | null;
	/**
	 * The altitude (m) the temperatures are given for: the ground of the grid point (`forecast_elevation_m`). Null when the API does
	 * not know it, absent from an API that does not say it yet.
	 */
	elevationM?: number | null;
	fallback: boolean;
	/** Credit for `current` and `daily`; the other blocks carry their own. */
	attribution: string | null;
	current: {
		tempC: number | null;
		feelsLikeC: number | null;
		humidityPct: number | null;
		pressureHpa: number | null;
		windKmh: number | null;
		gustKmh: number | null;
		windDeg: number | null;
		rainMm: number | null;
		code: number | null;
		uv: number | null;
	} | null;
	daily: {
		date: string;
		code: number | null;
		tminC: number | null;
		tmaxC: number | null;
		rainMm: number | null;
		rainProbabilityPct: number | null;
		windMaxKmh: number | null;
		uvMax: number | null;
		/** The snow of the day (cm), its strongest gust (km/h) and where its wind comes from (degrees); null when not given. */
		snowfallCm?: number | null;
		gustMaxKmh?: number | null;
		windDeg?: number | null;
		/**
		 * The wettest hour of the day, mm in an hour (`rain_hourly`, else the hours of `hourly`): its rain takes the class
		 * of that hour, as on the card; null when no hour of the day is known.
		 */
		rainPeakMmH?: number | null;
		/** The hours of sunshine of the day; null when not given. */
		sunshineH?: number | null;
		/**
		 * The rain of the night that follows the day, 20:00 to 8:00 at the place, mm, when the API calls it heavy (`night_rain`, its
		 * ADR 0128): the icon of a day is that of its daytime and does not show it. Null for any other night, and an unknown one.
		 */
		heavyNightMm?: number | null;
		/**
		 * The lowest of the night that ends in the morning of the day and the highest of its daylight, with their hour (`night_low` and
		 * `day_high`, ADR 0142 of the API): `tminC` and `tmaxC` are those of the 24 hours of the date. Null when over or not given.
		 */
		nightLow?: TimedTemperature | null;
		dayHigh?: TimedTemperature | null;
	}[];
	/**
	 * The warmest hour of today against that of yesterday, 8:00 to 20:00 at the place, and the 24 hours of each day
	 * (`compared_with_yesterday`, ADR 0141 of vigie-api): both from the same models, neither measured. Null when not known.
	 */
	yesterday?: {
		/** 20:00 of the day compared (UTC seconds): not to be announced from then on. */
		untilUtc: number;
		todayMaxC: number;
		yesterdayMaxC: number;
		differenceC: number;
		/** The API finds the difference worth a mention of its own. */
		notable: boolean;
		/** 0:00 to 23:00 local time. */
		todayC: (number | null)[];
		yesterdayC: (number | null)[];
	} | null;
	/**
	 * Rain over the next hour, in steps, and whether it rains now as Météo-France's radar measured it (ADR 0082, 0100 and 0101 of
	 * vigie-api). The tiles of a radar frame the API may name (`radar_tile_url_template`) are not used (their terms).
	 */
	rain: {
		stepMinutes: number | null;
		mmPerStep: number[] | null;
		expected60: boolean | null;
		maxMmH: number | null;
		attribution: string | null;
		/** When the first step starts (epoch seconds UTC); absent from an older API, which counts from its answer. */
		startUtc?: number | null;
		/**
		 * The 5-minute rain rates, in mm/h: the hour with Météo-France's PIAF (France), the half hour with Météo-France's radar
		 * extended by Vigie (Martinique, Guadeloupe); null elsewhere.
		 */
		rate5mMmH?: number[] | null;
		/**
		 * How long the steps cover, in minutes: 60, or 30 in Martinique and Guadeloupe (Météo-France's radar extended by Vigie),
		 * where nothing is said of the rain after the half hour. Absent from an older API, which covers the hour.
		 */
		horizonMinutes?: number | null;
		/**
		 * Whether it rains now (ADR 0082 and 0100 of vigie-api): from Météo-France's radar when its latest image was read at the
		 * place (`wetNowSource` `radar`: rain measured on the place, or the forecast's step of now wet with a shower measured within
		 * 5 km), else from the forecast's step of now (`forecast`); null when unknown. Absent from an older API.
		 */
		wetNow?: boolean | null;
		wetNowSource?: 'radar' | 'forecast' | null;
		/** The end of the 5 minutes of rain of the radar image read for `wetNow` (epoch seconds UTC); null when none was read. */
		radarUtc?: number | null;
		/**
		 * The rain the radar measured in the pixel of the place, and the strongest within 1 km of it, mm/h: the lowest rate of their
		 * class (0.1, 0.5, 1, 2, 4, 8, 16, 32, 64; 0 when none). Null when no image was read.
		 */
		radarMmH?: number | null;
		radarNearMmH?: number | null;
	} | null;
	/**
	 * The lightning AROME forecasts in the next 24 hours around the point (France), as Vigie's level of its peak: a model forecast,
	 * never a warning. Null when the API gave none (outside France, source off, nothing reaching "possible").
	 */
	storms?: {
		level: 'possible' | 'likely' | 'strong';
		peakPer100km2: number | null;
		/** The end of the first hour of the peak (epoch seconds UTC). */
		peakToUtc: number | null;
		attribution: string | null;
	} | null;
	/**
	 * The fog the nearest usable ground station measures (vigie-api ADR 0123), only when it measures some: null says nothing,
	 * neither "no fog" nor why. A measure at the station, never a forecast. Absent from an older answer.
	 */
	measuredFog?: {
		station: { lat: number; lon: number };
		/** When it was measured (epoch seconds UTC), and how long the API says it may be shown. */
		measuredUtc: number;
		maxAgeMinutes: number;
	} | null;
	/**
	 * What Météo-France's AROME-PI model forecasts for the next hours, as levels (France only, null elsewhere). A model
	 * forecast, never a warning: the API keeps it out of the local alert level.
	 */
	shortTerm: {
		runUtc: number | null;
		gust: { level: 'none' | 'strong' | 'very_strong'; maxKmh: number | null; at: number | null };
		hail: { level: 'none' | 'small_hail' | 'hail'; at: number | null };
		visibility: { level: 'none' | 'reduced' | 'very_reduced'; minM: number | null; at: number | null };
		/** The kinds of precipitation of the steps that are not rain (`snow`, `freezing`, `hail`...), in order. */
		precipitation: { kind: string; first: number | null }[];
		/**
		 * The model's steps of 15 minutes, soonest first: the rain of each step, the gusts, the visibility and the hail. Absent
		 * from an older answer.
		 */
		steps?: ShortTermStep[];
		attribution: string | null;
	} | null;
	/**
	 * The ensemble forecast of Météo-France (PE-AROME) for the next 24 hours, in windows of three hours (France only, null
	 * elsewhere or when the API gave none). Chances for the area around the point, never a warning.
	 */
	probabilities: {
		runUtc: number | null;
		/** The windows, soonest first; each is named by the instant its three hours end. */
		windows: EnsembleWindow[];
		attribution: string | null;
	} | null;
	air: {
		eaqi: number | null;
		usAqi: number | null;
		pm25: number | null;
		pm10: number | null;
		dust: number | null;
		stale: boolean;
		attribution: string | null;
	} | null;
	/** River discharge at the point (GloFAS): the raw values only, not the API's heuristic level. */
	river: {
		todayM3s: number | null;
		meanM3s: number | null;
		maxM3s: number | null;
		stale: boolean;
		attribution: string | null;
	} | null;
	marine: {
		waveM: number | null;
		waveDeg: number | null;
		wavePeriodS: number | null;
		swellM: number | null;
		swellDeg: number | null;
		swellPeriodS: number | null;
		currentKmh: number | null;
		currentDeg: number | null;
		/** The temperature of the sea at the point, °C: a value of an ocean model for a cell of about 8 km, not a measurement at the beach. */
		seaTempC: number | null;
		stale: boolean;
		attribution: string | null;
	} | null;
	space: {
		kp: number | null;
		storm: string | null;
		attribution: string | null;
	} | null;
	/** The active fires seen by satellite around the point in 24 hours (NASA FIRMS), as the API sums them up:
	 * derived figures, never an alert. Null when the API has no fire data. */
	fires: {
		radiusKm: number | null;
		count: number | null;
		nearestKm: number | null;
		maxFrpMw: number | null;
		latest: number | null;
		/** When the API last read FIRMS: the detections are from before. */
		readAt: number | null;
		stale: boolean;
		attribution: string | null;
		disclaimer: string | null;
	} | null;
	/** French VigiEau drought summary around the point, null outside coverage; "unavailable" when it could not be read. */
	drought: DroughtStatus | null;
	/** The avalanche bulletin's summary inside a covered massif; null outside, or when the bulletin could not be read. */
	avalanche: AvalancheStatus | null;
	/** Optional hourly weather forecast series (up to 72 hours); null when absent. */
	hourly?: HourlyWeatherPoint[] | null;
	/** Optional 3-hour medium-range forecast series (+72 h to +168 h); empty when absent. */
	mediumHourly?: HourlyWeatherPoint[];
	/** Optional temperature at the start of each hour over the 14 days (`temp_hourly`, °C); null when absent. */
	tempHourly?: StepSeries | null;
	/** Optional rain (mm) and weather code of each hour over the 14 days (`rain_hourly`, `code_hourly`); null when absent. */
	rainHourly?: StepSeries | null;
	codeHourly?: StepSeries | null;
	/**
	 * The stormy hours of the place, by the start of each hour, from the earliest (`stormHoursOf` of transform.ts): 1 possible,
	 * 2 likely, 3 strong. Only the stormy ones; none: an empty list.
	 */
	stormHours?: { t: number; level: 1 | 2 | 3 }[];
	/** Optional past barometric pressure series (up to 24 hours); null when absent. */
	pressureHistory?: PressureHistoryPoint[] | null;
	/** Optional hourly air quality series (up to 72 hours); null when absent. */
	airHourly?: AirHourlyPoint[] | null;
	/** Optional disclaimer attached to the point response (for example NASA FIRMS on nearby fires). */
	disclaimer: string | null;
}

/** One tile of the active fires (`/data/fires/<level>/<x>_<y>.json`). */
export interface FireTile {
	/** Points: a cell (`n` detections, `frp` the highest power in MW, `t` the latest time) or a detection (`t` time,
	 * `frp`, `c` confidence, `s` satellite, `d` day or night). A value the API did not give is absent. */
	features: FeatureCollection;
	/** The API kept only the strongest detections of the tile. */
	truncated: boolean;
	windowHours: number | null;
	stale: boolean;
	attribution: string | null;
	disclaimer: string | null;
}

/** Official beach surveillance flag colour; null when off-season or unpublished. */
export type BeachFlag = 'green' | 'yellow' | 'red' | 'purple';

/** One beach entry unpacked from `/v1/beaches/map`. */
export interface BeachMapEntry {
	id: string;
	name: string;
	lat: number;
	lon: number;
	water: string;
	country: string | null;
	flag: BeachFlag | null;
}

/** Full compact beaches catalog from `/v1/beaches/map` (or `unavailable` fallback). */
export interface BeachMapData {
	status: 'ok' | 'unavailable';
	generatedUtc: number | null;
	osmDataUtc: string | null;
	ignReadUtc: string | null;
	count: number;
	beaches: BeachMapEntry[];
	attribution: string | null;
	note: string | null;
}

export type SnowModelStatus = 'available' | 'outside_coverage' | 'unavailable';

export interface SkiLiftKinds {
	drag: number;
	chair: number;
	gondola: number;
	other: number;
}

/** Precomputed snow model summary and snowfall forecast for one ski area (`/v1/ski/snow-summary`). */
export interface SkiAreaSummary {
	id: string;
	name: string;
	lat: number;
	lon: number;
	country: string | null;
	footM: number | null;
	topM: number | null;
	lifts: number | null;
	liftKinds: SkiLiftKinds | null;
	massifCode: number | null;
	massifName: string | null;
	snowModelStatus: SnowModelStatus;
	footDepthCm: number | null;
	topDepthCm: number | null;
	snowlineM: number | null;
	snowFillRatio: number | null;
	snowfall24hCm: number | null;
	snowfall48hCm: number | null;
}

/** Full ski areas snow summary payload from `/v1/ski/snow-summary` (or `unavailable` fallback). */
export interface SkiSnowSummaryData {
	status: 'ok' | 'unavailable';
	generatedUtc: number | null;
	generatedAt: string | null;
	modelDate: string | null;
	osmDataUtc: string | null;
	ignReadUtc: string | null;
	count: number;
	areas: SkiAreaSummary[];
	derived: string[];
	attribution: string | null;
	note: string | null;
}
