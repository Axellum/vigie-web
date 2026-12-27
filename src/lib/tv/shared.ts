// What the screen of a personal page shows (`/tv/p/<secret>`, docs/tv.md): one panel for each block of the page,
// in the order the person set, worked out from the answers of the API for the place of the block and formatted in
// the account's units. Pure, like `model.ts`: the same page, the same answers and the same `now` give the same
// screen. A figure the API did not give is `null` and the panel says so.
//
// The size of a block (s, m, l) applies on the site only: on a television every block gets a full panel in the rotation.
import { sourceName } from '../credits';
import { clockAt, firstOfMonth, number } from '../format';
import { t, tOr, type Key, type Lang, inLang } from '../i18n';
import { LOCALE } from '../langRules';
import { rank } from '../levels';
import { countriesNear, countryAt, hazardsNear, warningsAt, type Borders } from '../near';
import { placeStatus, type CountryWarnings } from '../placeStatus';
import type { Card } from '../profiles';
import { warningTitle } from '../rows';
import { untilPhrase } from '../sentence';
import { activityWords, auroraSentence, type Aurora, type AuroraLevel } from '../sky';
import { band, compass, spotsAround, type SurfOverview } from '../surf';
import type { TideCurve } from '../tides';
import type { HazardsData, Level, PointWeather, WarningsData } from '../types';
import { DEFAULT_UNITS, type Units } from '../units';
import { skyLabel } from '../weather';
import type { SharedPage, SharedPlace } from '../server/pageLinks';
import {
	beaufort,
	BEAUFORT_WORD,
	creditOf,
	isDay,
	knots,
	rainView,
	STALE_AFTER_S,
	tideView,
	type Fresh,
	type TvRain,
	type TvSky,
	type TvSwell,
	type TvTide,
	type TvWind
} from './model';
import type { TvParams } from './params';
import { sunWindows } from './sun';
import { tvText, type TvKey } from './text';

/** The cards a screen can draw: all eight cards of a personal page. */
export const TV_CARDS = [
	'official',
	'hazards',
	'weather',
	'surf',
	'sea',
	'tide',
	'sky',
	'air'
] as const satisfies readonly Card[];
export type TvCard = (typeof TV_CARDS)[number];

/** Whether a screen draws this card. */
export const isTvCard = (card: Card): card is TvCard => (TV_CARDS as readonly string[]).includes(card);

/**
 * The most panels on a screen: a page holds up to 24 blocks, but a panel stays 20 seconds and each place costs a reading of the
 * weather a quarter of an hour, from the share of the television screens (`VIGIE_TV_POINT_LOOKUPS_PER_DAY`).
 */
export const MAX_PANELS = 12;

export interface TvAir {
	/** The European index, as the API gives it. No word is added to it: the API does not give its scale. */
	eaqi: number | null;
	pm25: number | null;
	pm10: number | null;
}

export interface TvOfficialItem {
	id: string;
	cc: string;
	level: Level | null;
	title: string;
	area: string | null;
	source: string;
	until: string | null;
	river: boolean;
	distanceKm: number | null;
}

export interface TvOfficial {
	kind: 'nosource' | 'failed' | 'none' | 'country' | 'here';
	level: Level | null;
	count: number;
	country: string | null;
	items: TvOfficialItem[];
}

export interface TvHazardItem {
	id: string;
	level: Level | null;
	category: string;
	title: string;
	distanceKm: number;
}

export interface TvHazards {
	available: boolean;
	radiusKm: number;
	count: number;
	items: TvHazardItem[];
	fires: { count: number; radiusKm: number } | null;
}

export interface TvSurfSpot {
	id: string;
	name: string;
	km: number;
	points: number | null;
	outOf: number | null;
	band: 0 | 1 | 2 | 3 | null;
	swellM: number | null;
	periodS: number | null;
	windKmh: number | null;
	relative: 'offshore' | 'cross-shore' | 'onshore' | null;
	/** The best time, null without the clock of the place (left out, not the hour of another zone). */
	best: { time: string | null; points: number; outOf: number } | null;
}

export interface TvSurf {
	available: boolean;
	radiusKm: number;
	stale: boolean;
	spots: TvSurfSpot[];
}

export interface TvAurora {
	available: boolean;
	estimate: boolean;
	level: AuroraLevel | null;
	sentence: string | null;
	activity: string | null;
	ovation: { strongest: number | null; strongestKm: number | null } | null;
}

interface PanelBase {
	/** The id of the block (4 to 12 letters and digits, not the secret). */
	id: string;
	place: string;
}

export type SharedPanel =
	| (PanelBase & { card: 'official'; official: TvOfficial })
	| (PanelBase & { card: 'hazards'; hazards: TvHazards })
	| (PanelBase & { card: 'weather'; sky: TvSky | null; wind: TvWind | null; rain: TvRain })
	| (PanelBase & { card: 'surf'; surf: TvSurf })
	| (PanelBase & {
			card: 'sea';
			swell: TvSwell | null;
			/** The tile says "waves" when the API gave no separate swell. */
			waves: boolean;
			wind: TvWind | null;
			waterC: number | null;
			/** At a beach not known to face the open sea: said in place of "no data". */
			calm: boolean;
	  })
	| (PanelBase & { card: 'tide'; tide: TvTide | null; calm: boolean })
	| (PanelBase & { card: 'sky'; aurora: TvAurora })
	| (PanelBase & { card: 'air'; air: TvAir | null });

export interface SharedScreen {
	title: string;
	now: number;
	/** The clock of the screen, seconds to add to UTC: the time of the first place whose offset the API gave; null when none did. */
	offsetS: number | null;
	theme: 'day' | 'night';
	/** The daylight windows of the first place, so that the screen can turn itself to night. */
	windows: [number, number][];
	/** The account's display units for temperature, wind and height. */
	units: Units;
	fresh: number | null;
	stale: boolean;
	/** Something a panel would show was not available. */
	partial: boolean;
	panels: SharedPanel[];
	credit: string;
}

/** What was read for one block: weather, tide, and aurora when needed. A reading that did not answer is null. */
export interface Reading {
	point: Fresh<PointWeather> | null;
	tide: Fresh<TideCurve> | null;
	aurora?: Fresh<Aurora> | null;
	/** The sea near is not the place's: it is at a sheltered beach, or this could not be read. Nothing of the sea is then shown. */
	noSea?: 'calm' | 'failed';
}

/** Shared site-wide data passed into `buildShared` when official warnings, hazards or surf cards are present. */
export interface SharedContext {
	served?: string[] | null;
	warnings?: Map<string, Fresh<WarningsData> | null>;
	borders?: Borders | null;
	hazards?: Fresh<HazardsData> | null;
	surf?: Fresh<SurfOverview> | null;
}

export interface SharedInput {
	now: number;
	lang: Lang;
	params: Pick<TvParams, 'theme'>;
	page: SharedPage;
	/** By block id. */
	readings: Map<string, Reading>;
	context?: SharedContext;
}

/** The blocks a screen draws, in the order of the page, at most `MAX_PANELS`. */
export function drawnBlocks(page: SharedPage): SharedPage['blocks'] {
	return page.blocks.filter((b) => isTvCard(b.type)).slice(0, MAX_PANELS);
}

/** The big clock of a screen, `hh:mm` in both languages (`screen.es5.js` keeps it going), `offsetS` seconds ahead of UTC. */
export function wallClock(t: number, offsetS: number): string {
	const d = new Date((t + offsetS) * 1000);
	return `${String(d.getUTCHours()).padStart(2, '0')}:${String(d.getUTCMinutes()).padStart(2, '0')}`;
}

function windOf(point: PointWeather | null, lang: Lang): TvWind | null {
	const c = point?.current;
	if (!c || c.windKmh == null) return null;
	const kn = knots(c.windKmh);
	const force = kn == null ? null : beaufort(kn);
	return {
		kn,
		gustKn: knots(c.gustKmh),
		deg: c.windDeg,
		force,
		word: force == null ? null : inLang(lang, BEAUFORT_WORD)[force],
		from: c.windDeg == null ? null : tvText(lang, 'from', { point: compass(lang, c.windDeg) }),
		relative: null,
		bars: []
	};
}

function swellOf(point: PointWeather | null, lang: Lang): TvSwell | null {
	const m = point?.marine;
	if (!m) return null;
	// The swell when the API separates it, else the waves of the sea; both are model values for a cell, not a measurement.
	const swell = m.swellM != null;
	const height = swell ? m.swellM : m.waveM;
	if (height == null) return null;
	const deg = swell ? m.swellDeg : m.waveDeg;
	return {
		m: height,
		periodS: swell ? m.swellPeriodS : m.wavePeriodS,
		from: deg == null ? null : compass(lang, deg),
		bars: []
	};
}

function skyOf(
	point: PointWeather | null,
	place: SharedPlace,
	now: number,
	offsetS: number | null,
	lang: Lang
): TvSky | null {
	const c = point?.current;
	if (!c) return null;
	// The sun of the day at the place, from the equation of `sun.ts`: a time of day only when the clock of the place is known.
	const today =
		offsetS == null
			? null
			: sunWindows(place.lat, place.lon, now).find(([rise, set]) => now < set && set - rise < 86_400);
	return {
		tempC: c.tempC,
		feelsC: c.feelsLikeC,
		label: c.code != null ? skyLabel(lang, c.code) : null,
		uv: c.uv,
		waterC: null,
		rise: today && offsetS != null ? clockAt(lang, today[0], offsetS) : null,
		set: today && offsetS != null ? clockAt(lang, today[1], offsetS) : null
	};
}

/** The date as words at a place whose clock is `offsetS` seconds ahead of UTC: `dimanche 8 novembre`. */
export function dateAt(lang: Lang, t: number, offsetS: number): string {
	return firstOfMonth(
		lang,
		new Intl.DateTimeFormat(LOCALE[lang], {
			timeZone: 'UTC',
			weekday: 'long',
			day: 'numeric',
			month: 'long'
		}).format((t + offsetS) * 1000)
	);
}

/** The offset of the clock of a place, seconds ahead of UTC, from the weather answer; null when the API did not give one. */
const offsetOf = (point: Fresh<PointWeather> | null): number | null => {
	const s = point?.value.utcOffsetS;
	return typeof s === 'number' && Number.isFinite(s) ? s : null;
};

function officialOf(
	place: SharedPlace,
	now: number,
	lang: Lang,
	context?: SharedContext
): { view: TvOfficial; attributions: (string | null | undefined)[]; missing: boolean } {
	const served = context?.served ?? null;
	const country = context?.borders ? countryAt(context.borders, place) : null;
	if (!served) {
		return {
			view: { kind: 'failed', level: null, count: 0, country, items: [] },
			attributions: [],
			missing: true
		};
	}
	const nearCcs = countriesNear(place, served);
	const warningsMap = context?.warnings ?? new Map<string, Fresh<WarningsData> | null>();
	const near: { cc: string; state: CountryWarnings }[] = nearCcs.map((cc) => {
		const w = warningsMap.get(cc);
		if (!w) return { cc, state: { status: 'error' } };
		return { cc, state: { status: 'ok', data: w.value } };
	});
	const status = placeStatus(place, near, country, served);
	const attributions: (string | null | undefined)[] = [];
	const items: TvOfficialItem[] = [];
	for (const cc of nearCcs) {
		const w = warningsMap.get(cc);
		if (!w) continue;
		attributions.push(...w.value.attributions);
		const found = warningsAt(w.value, place);
		for (const h of found.here) {
			const end = h.warning.ends ?? h.warning.expires;
			items.push({
				id: `${h.warning.cc}:${h.warning.id}`,
				cc: h.warning.cc,
				level: h.warning.level,
				title: warningTitle(h.warning, lang),
				area: h.warning.area,
				source: sourceName(lang, h.warning.source),
				until: end && end > now ? untilPhrase(lang, end, now) : null,
				river: h.river,
				distanceKm: h.distanceKm
			});
		}
	}
	items.sort((a, b) => rank(b.level) - rank(a.level));
	if (status.kind === 'here') {
		return {
			view: {
				kind: 'here',
				level: status.level,
				count: items.length,
				country,
				items: items.slice(0, 4)
			},
			attributions,
			missing: false
		};
	}
	if (status.kind === 'country') {
		return {
			view: { kind: 'country', level: status.level, count: status.n, country, items: [] },
			attributions,
			missing: false
		};
	}
	return {
		view: {
			kind: status.kind === 'loading' ? 'failed' : status.kind,
			level: null,
			count: 0,
			country,
			items: []
		},
		attributions,
		missing: status.kind === 'failed' || status.kind === 'loading'
	};
}

function hazardsOf(
	place: SharedPlace,
	radiusKm: number,
	lang: Lang,
	point: PointWeather | null,
	hazardsData: Fresh<HazardsData> | null | undefined
): { view: TvHazards; attributions: (string | null | undefined)[]; missing: boolean } {
	const fires =
		point?.fires && point.fires.count != null
			? { count: point.fires.count, radiusKm: point.fires.radiusKm ?? radiusKm }
			: null;
	if (!hazardsData) {
		return {
			view: { available: false, radiusKm, count: 0, items: [], fires },
			attributions: [point?.fires?.attribution],
			missing: true
		};
	}
	const near = hazardsNear(hazardsData.value.items, place, radiusKm);
	near.sort((a, b) => rank(b.hazard.level) - rank(a.hazard.level) || a.distanceKm - b.distanceKm);
	return {
		view: {
			available: true,
			radiusKm,
			count: near.length,
			items: near.slice(0, 4).map(({ hazard, distanceKm }) => ({
				id: hazard.id,
				level: hazard.level,
				category: tOr(lang, `cat.${hazard.category}` as Key, hazard.category),
				title: hazard.title,
				distanceKm
			})),
			fires
		},
		attributions: [hazardsData.value.attribution, point?.fires?.attribution],
		missing: false
	};
}

function surfOf(
	place: SharedPlace,
	radiusKm: number,
	zone: number | null,
	surfData: Fresh<SurfOverview> | null | undefined,
	lang: Lang
): { view: TvSurf; attributions: (string | null | undefined)[]; missing: boolean } {
	if (!surfData) {
		return {
			view: { available: false, radiusKm, stale: false, spots: [] },
			attributions: [],
			missing: true
		};
	}
	const spots = spotsAround(surfData.value.spots, place, radiusKm, 3);
	return {
		view: {
			available: true,
			radiusKm,
			stale: surfData.value.stale,
			spots: spots.map((s) => ({
				id: s.id,
				name: s.name,
				km: s.km,
				points: s.now?.rating?.points ?? null,
				outOf: s.now?.rating?.outOf ?? null,
				band: band(s.now?.rating ?? null),
				swellM: s.now?.swell.height ?? null,
				periodS: s.now?.swell.period ?? null,
				windKmh: s.now?.wind.speed ?? null,
				relative: s.now?.wind.relative ?? null,
				best: s.best
					? {
							time: zone == null ? null : clockAt(lang, s.best.t, zone),
							points: s.best.points,
							outOf: s.best.outOf
						}
					: null
			}))
		},
		attributions: [surfData.value.attribution],
		missing: false
	};
}

function auroraOf(
	lang: Lang,
	auroraData: Fresh<Aurora> | null | undefined
): { view: TvAurora; attributions: (string | null | undefined)[]; missing: boolean } {
	const aurora = auroraData?.value ?? null;
	if (!aurora) {
		return {
			view: {
				available: false,
				estimate: false,
				level: null,
				sentence: null,
				activity: null,
				ovation: null
			},
			attributions: [],
			missing: true
		};
	}
	const place = aurora.place;
	const activity = activityWords(lang, aurora.kpMax24h);
	return {
		view: {
			available: Boolean(place || activity),
			estimate: place != null,
			level: place?.estimate?.level ?? null,
			sentence: place ? auroraSentence(lang, place) : null,
			activity,
			ovation: place?.ovation
				? { strongest: place.ovation.strongest, strongestKm: place.ovation.strongestKm }
				: null
		},
		attributions: [aurora.attribution],
		missing: !place && aurora.unavailable.length > 0 && !activity
	};
}

export function buildShared(input: SharedInput): SharedScreen {
	const { now, lang, page, readings, context } = input;
	const blocks = drawnBlocks(page);
	const units: Units = { ...DEFAULT_UNITS, ...page.units };

	const offsetS =
		blocks.map((b) => offsetOf(readings.get(b.id)?.point ?? null)).find((o): o is number => o != null) ??
		null;
	const first = blocks[0]?.place;
	const windows = first ? sunWindows(first.lat, first.lon, now) : [];
	const day = input.params.theme === 'auto' ? isDay(windows, [], now) : input.params.theme === 'day';

	const extraCredits: (string | null | undefined)[] = [];
	let contextMissing = false;
	const panels: SharedPanel[] = blocks.map((b): SharedPanel => {
		const read = readings.get(b.id) ?? { point: null, tide: null };
		const point = read.point?.value ?? null;
		const base = { id: b.id, place: b.place.name };
		const zone = offsetOf(read.point) ?? offsetS;
		switch (b.type as TvCard) {
			case 'official': {
				const built = officialOf(b.place, now, lang, context);
				extraCredits.push(...built.attributions);
				if (built.missing) contextMissing = true;
				return { ...base, card: 'official', official: built.view };
			}
			case 'hazards': {
				const built = hazardsOf(b.place, b.place.radiusKm, lang, point, context?.hazards);
				extraCredits.push(...built.attributions);
				if (built.missing) contextMissing = true;
				return { ...base, card: 'hazards', hazards: built.view };
			}
			case 'weather':
				return {
					...base,
					card: 'weather',
					sky: skyOf(point, b.place, now, zone, lang),
					wind: windOf(point, lang),
					rain: rainView(read.point, now)
				};
			case 'surf': {
				const built = surfOf(b.place, b.place.radiusKm, zone, context?.surf, lang);
				extraCredits.push(...built.attributions);
				if (built.missing) contextMissing = true;
				return { ...base, card: 'surf', surf: built.view };
			}
			case 'sea': {
				const marine = read.noSea ? null : (point?.marine ?? null);
				return {
					...base,
					card: 'sea',
					swell: point && marine ? swellOf(point, lang) : null,
					waves: marine?.swellM == null,
					wind: windOf(point, lang),
					waterC: marine?.seaTempC ?? null,
					calm: read.noSea === 'calm'
				};
			}
			case 'tide':
				return {
					...base,
					card: 'tide',
					// Without the clock of the place the times of the tides would be those of another zone: they are left out.
					tide: tideView(
						read.noSea ? null : (read.tide?.value ?? null),
						now,
						lang,
						b.place,
						24,
						zone == null ? () => '' : (l, t) => clockAt(l, t, zone)
					),
					calm: read.noSea === 'calm'
				};
			case 'sky': {
				const built = auroraOf(lang, read.aurora);
				extraCredits.push(...built.attributions);
				if (built.missing) contextMissing = true;
				return { ...base, card: 'sky', aurora: built.view };
			}
			default:
				return {
					...base,
					card: 'air',
					air: point?.air ? { eaqi: point.air.eaqi, pm25: point.air.pm25, pm10: point.air.pm10 } : null
				};
		}
	});

	const all: (Fresh<unknown> | null | undefined)[] = blocks.flatMap((b) => {
		const r = readings.get(b.id);
		return r ? [r.point, r.tide, r.aurora] : [];
	});
	if (blocks.some((b) => b.type === 'hazards') && context?.hazards) all.push(context.hazards);
	if (blocks.some((b) => b.type === 'surf') && context?.surf) all.push(context.surf);
	if (blocks.some((b) => b.type === 'official') && context?.warnings) {
		for (const w of context.warnings.values()) if (w) all.push(w);
	}
	const answered = all.filter((r): r is Fresh<unknown> => r != null);
	const fresh = answered.length ? Math.floor(Math.min(...answered.map((r) => r.fetchedAt)) / 1000) : null;
	const credit = creditOf([
		...blocks.flatMap((b) => {
			const r = readings.get(b.id);
			if (!r) return [];
			const p = r.point?.value;
			return [
				b.type === 'weather' || b.type === 'sea' || b.type === 'air' ? p?.attribution : null,
				b.type === 'weather' ? p?.rain?.attribution : null,
				b.type === 'sea' && !r.noSea && p?.marine ? p.marine.attribution : null,
				b.type === 'air' ? p?.air?.attribution : null,
				b.type === 'tide' && !r.noSea ? r.tide?.value.attribution : null
			];
		}),
		...extraCredits
	]);
	return {
		title: page.title,
		now,
		offsetS,
		theme: day ? 'day' : 'night',
		windows,
		units,
		fresh,
		stale: answered.some((r) => r.stale) || (fresh != null && now - fresh > STALE_AFTER_S),
		partial:
			contextMissing ||
			blocks.some((b) => {
				const r = readings.get(b.id);
				if (r?.noSea === 'failed') return true;
				if (b.type === 'weather' || b.type === 'sea' || b.type === 'air') return !r?.point;
				if (b.type === 'tide') return !r?.point || (!r.tide && !r.noSea);
				if (b.type === 'sky') return !r?.aurora;
				return false;
			}),
		panels,
		credit
	};
}

/** The caption of a card, in the language of the page. */
export const cardLabel = (lang: Lang, card: TvCard): string => tvText(lang, `card.${card}` as TvKey);

/** The EAQI and the particles as the screen writes them (a figure the API did not give is nothing: its tile leaves it out). */
export const airFigure = (lang: Lang, v: number | null, digits = 0): string =>
	v == null ? '' : number(lang, v, digits);
