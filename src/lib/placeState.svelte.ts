// Everything the site knows about one place, loaded in the browser: the official warnings of the countries around it,
// the hazards within its radius, the weather of its grid point, the tide, the surf spots, and what these say in one
// sentence. "Near me" shows one of these; "My page" shows one per place of the account. The position never goes to
// the server except rounded to the weather grid (`snapToGrid`), exactly as "near me" always did.
//
// The state owns effects (it loads as its input changes): make it while a component is being created, or inside
// `$effect.root` when it is made later (and call the cleanup it returns when the place goes away).
import { untrack } from 'svelte';
import { SvelteMap } from 'svelte/reactivity';
import type { Feature, FeatureCollection } from 'geojson';
import { auroraReads } from './auroraRead';
import type { Lang } from './i18n';
import { byLevelThenTime, LEVELS, maxLevel } from './levels';
import {
	cellCountries,
	circleBox,
	countriesNear,
	countryAt,
	hazardsNear,
	RAIN_GRID_DEG,
	snapToGrid,
	warningsAt,
	type Borders,
	type Place
} from './near';
import { BordersAround } from './bordersAround.svelte';
import { pointCredits } from './credits';
import {
	droughtOfPlace,
	isCoveredDroughtCountry,
	nearDroughtTerritory,
	nodeAtSea,
	type DroughtResponse
} from './drought';
import {
	answerInForce,
	avalancheOfPlace,
	bulletinOver,
	isCoveredAvalancheCountry,
	type AvalanchesResponse
} from './avalanches';
import {
	inAvalancheRegionBoxes,
	loadAvalancheRegions,
	nodeNearRegionEdge,
	regionAt,
	type AvalancheRegionOutlines
} from './avalancheRegions';
import { catnatOf, isCoveredCatNatCountry, type CatNatResponse } from './catnat';
import {
	climateAltitude,
	climateMayCome,
	climateShown,
	isCoveredClimateCountry,
	type ClimateResponse
} from './climate';
import { pollenPeaks, type PollensResponse } from './pollens';
import { avalancheDetailWanted, droughtDetailWanted, pollensWanted, type DetailsInput } from './placeDetails';
import {
	cellTouchesMartinique,
	communesNear,
	inMartinique,
	type CommuneNear,
	type SargassumResponse
} from './sargassum';
import { cardOrder, cardSlots, wantsSea, type Profile } from './profiles';
import { warningRow } from './rows';
import { placeSentence, type OfficialState } from './sentence';
import { spotsAround, type SurfOverview } from './surf';
import {
	atSeaBeach,
	hasShores,
	readShores,
	shoreAt,
	tideHoldsAt,
	type SeaShores,
	type Shore
} from './sea/shores';
import { TideAt } from './tideAt.svelte';
import { DEFAULT_UNITS, type Units } from './units';
import { keepForecast } from './forecastKept';
import type { WindMap } from './wind';
import { localDayKey, nearestMeasuredFromWindMap } from './weatherCharts';
import type { Hazard, Level, PointWeather as Weather, UncoveredCountry, WarningsData } from './types';
import {
	asOfClock,
	keptWarnings,
	staleWarnings,
	warningsFeed,
	WARNINGS_REFRESH_MS,
	type WarningsFeed,
	type WarningsReading
} from './warningsFeed';
import { due, nextReading, REREAD_MS, RETRY_MS } from './reread';
import { copyAgeMs } from './swRoutes';
import { wallNow } from './wallClock.svelte';
import { unread } from './warningsRead';

/** What the state is made of: the place and its settings, and what every visitor loads with the page. */
export interface PlaceInput {
	place: Place | null;
	radiusKm: number;
	profile: Profile | null;
	lang: Lang;
	/** The units the figures are written in; the default ones when the visitor chose none. */
	units?: Units;
	/** Seconds since the epoch, kept right on a long visit. */
	now: number;
	hazards: Hazard[];
	hazardsAttribution: string | null;
	hazardsDisclaimer?: string | null;
	/** The hazards could not be read (the API did not answer): the empty list says nothing of the place. */
	hazardsFailed?: boolean;
	/** When the list was last read (epoch seconds), when the page could not read it again since. */
	hazardsOldSince?: number | null;
	/** The countries that have official warnings. */
	served: string[];
	uncovered: UncoveredCountry[];
	/**
	 * A place whose cards are short lines (the home map's "here"): what the weather's own answer already says (the drought and
	 * avalanche summaries) is not asked again in full, and what no short card draws (the pollens, the measured wind) is not asked.
	 */
	compact?: boolean;
	/**
	 * A place the visitor keeps (followed in this browser, a place or the home of an account): its weather is read at the node of
	 * the grid of the rain of the hour (about 1 km) and read again every `FINE_REFRESH_S`, so that its rain of the hour, in steps
	 * of 5 minutes where PIAF covers it, is the point's own and fresh. The rest of the forecast is the API's 0.05° cell's.
	 */
	fine?: boolean;
	/**
	 * A followed beach the home page answers for while it shows another place (`followedBeach.svelte.ts`): its weather and its official
	 * warnings, read again at the pace of a beach, and nothing else of what the site knows about a place.
	 */
	answerOnly?: boolean;
	/** A ski area the home page answers for (`followedMountain.svelte.ts`): its official warnings alone, with `answerOnly`. */
	warningsOnly?: boolean;
}

/** How often the weather of a kept place is read again: PIAF's own pace. */
export const FINE_REFRESH_S = 300;
/** The same for another place at a beach, on a page that answers for the beach (`compact`): an answer is not left to grow old. */
export const BEACH_REFRESH_S = 900;

/** `stale`: the site served the warnings from a copy it could not read again (`staleWarnings`). */
type CountryState = {
	status: 'loading' | 'ok' | 'error';
	data?: WarningsData;
	stale?: boolean;
	freshAt?: number;
	old?: boolean;
	/** When a page left open reads them again (ms). */
	againAt?: number;
};
/** One answer of the API about the rounded position, with the position it was asked for. */
type Loaded<T> = { key: string; status: 'loading' | 'ok' | 'error'; value?: T } | null;
/** A page left open reads the avalanche bulletin again as often: the services publish one a day, and amend it when the danger rises. */
const AVALANCHES_REFRESH_S = 15 * 60;
type Extra = 'pollens' | 'catnat' | 'avalanches' | 'climate';

export class PlaceState {
	readonly #input: () => PlaceInput;

	/** The conditions at sea, asked on a click (the profiles that want the sea ask without one). */
	marine = $state(false);
	/** The credit of the sky card, given by the card once it has loaded. */
	skyCredit = $state<string | null>(null);

	// --- official warnings of the countries around the place -------------------------------------------
	/** As they were read; the page shows `countries`, what they are worth now. */
	readonly stored = new SvelteMap<string, CountryState>();
	readonly #asOf = asOfClock<CountryState>();
	readonly countries = $derived(this.#asOf(this.stored, wallNow()));
	#countriesLast: string[] = [];
	/** The same list as long as the same countries are around: the clock of the page, in its input, reads nothing again. */
	readonly nearCountries = $derived.by(() => {
		const next = this.place ? countriesNear(this.place, this.served) : [];
		const last = this.#countriesLast;
		if (next.length !== last.length || next.some((cc, i) => cc !== last[i])) this.#countriesLast = next;
		return this.#countriesLast;
	});
	readonly results = $derived.by(() => {
		const out = new Map<string, ReturnType<typeof warningsAt>>();
		const place = this.place;
		if (!place) return out;
		for (const cc of this.nearCountries) {
			const state = this.countries.get(cc);
			if (state?.data) out.set(cc, warningsAt(state.data, place));
		}
		return out;
	});
	readonly here = $derived(
		[...this.results.values()]
			.flatMap((r) => r.here)
			.sort((a, b) => byLevelThenTime(warningRow(a.warning), warningRow(b.warning)))
	);
	readonly around = new BordersAround();
	/** The simplified borders around the place, loaded with the first place of each area (`borderAreas.ts`): null while they load. */
	readonly borders = $derived(this.place ? this.around.of(this.place) : null);
	/** They could not be loaded (a file of the site that fails): no country will be known, and nothing waits for one. */
	readonly bordersFailed = $derived(this.place != null && this.around.failed(this.place));
	/** The country the place is in: undefined while the borders load, null outside every covered country. */
	readonly country = $derived(this.place && this.borders ? countryAt(this.borders, this.place) : undefined);
	/** Why the API reads no source for that country, when it says (a known reason code only). */
	readonly why = $derived(
		this.country ? (this.uncovered.find((u) => u.country === this.country && u.reasonCode) ?? null) : null
	);
	/** Warnings without an area can only be said to concern the country the place is in. */
	readonly unplaced = $derived(
		[...this.results.entries()]
			.filter(([cc, r]) => cc === this.country && r.unplaced.length > 0)
			.map(([cc, r]) => ({ cc, n: r.unplaced.length, level: maxLevel(r.unplaced.map((w) => w.level)) }))
	);
	readonly loading = $derived(
		this.nearCountries.filter((cc) => this.countries.get(cc)?.status === 'loading')
	);
	/** The countries around whose warnings are not known: the site could not read them, or the API could not read their sources. */
	readonly failed = $derived(
		this.nearCountries.filter((cc) => {
			const state = this.countries.get(cc);
			// An old reading that still holds warnings is told with its time instead (`staleCountries`).
			return state?.status === 'error' || (unread(state) && !(state?.old && state.data?.warnings.length));
		})
	);
	/** The API could not read the sources of the place's own country: no all-clear, whatever else is found. */
	readonly unreadHere = $derived(this.country != null && unread(this.countries.get(this.country)));
	/**
	 * The warnings of the place's own country are known, each with its area: without it, a warning found here (a neighbour's, a yellow
	 * one) does not tell that nothing stronger is in force.
	 */
	readonly ownRead = $derived(
		this.country != null &&
			this.countries.get(this.country)?.status === 'ok' &&
			!this.unreadHere &&
			this.unplaced.length === 0
	);
	/** The countries of the place whose warnings on show are an old copy: the card says so, with their time. */
	readonly staleCountries = $derived(staleWarnings(this.nearCountries, (cc) => this.countries.get(cc)));
	readonly official = $derived.by((): OfficialState => {
		if (
			this.nearCountries.length === 0 ||
			(this.here.length === 0 &&
				(this.country === null || (this.country !== undefined && !this.served.includes(this.country))))
		)
			return 'nosource';
		if (this.here.length) return 'warnings';
		if (this.loading.length || this.country === undefined) return 'loading';
		if (this.nearCountries.some((cc) => this.countries.get(cc)?.status === 'error')) return 'failed';
		if (this.unplaced.length) return 'unplaced';
		// A neighbour whose sources did not answer is named beside (`failed`); the place's own country decides.
		return this.unreadHere ? 'failed' : 'none';
	});
	readonly officialCredits = $derived([
		...new Set(
			[...this.results.entries()]
				.filter(([, r]) => r.here.length > 0)
				.flatMap(([cc]) => {
					const d = this.countries.get(cc)?.data;
					return d ? [...d.attributions, ...(d.disclaimer ? [d.disclaimer] : [])] : [];
				})
		)
	]);

	// --- hazards around ---------------------------------------------------------------------------------
	readonly near = $derived(this.place ? hazardsNear(this.hazards, this.place, this.radiusKm) : []);

	// --- weather of the grid point ----------------------------------------------------------------------
	weather = $state<{
		key: string;
		status: 'loading' | 'ok' | 'error' | 'budget';
		value?: Weather & { stale?: boolean };
	} | null>(null);
	readonly cell = $derived(this.place ? snapToGrid(this.place) : null);
	/** The same, for what is asked beside the weather and the warnings: null where nothing else is wanted (`answerOnly`). */
	readonly asked = $derived(this.answerOnly ? null : this.cell);
	/** The rounded position the answers about it are keyed with. */
	readonly cellKey = $derived(this.cell ? `${this.cell.lat},${this.cell.lon}` : null);
	/**
	 * The countries a place of the cell may be in (`cellCountries` of its node): what is asked of a country's services is decided on
	 * them, the same for every place of the cell (ADR 0092 of vigie-api); what is shown, on the place's own `country`. Undefined
	 * while the borders load.
	 */
	readonly cellCountries = $derived(
		this.cell && this.borders ? cellCountries(this.borders, this.cell) : undefined
	);
	readonly withSea = $derived(this.marine || wantsSea(this.profile));
	/** Where the weather is asked: the cell's node, or for a kept place the node of the rain's grid. */
	readonly weatherNode = $derived(
		this.place && !this.warningsOnly ? (this.fine ? snapToGrid(this.place, RAIN_GRID_DEG) : this.cell) : null
	);
	readonly weatherKey = $derived(
		this.weatherNode ? `${this.weatherNode.lat},${this.weatherNode.lon},${this.withSea},${this.fine}` : null
	);
	/** The last weather asked for (a newer one wins) and when it was asked (epoch seconds, the page's clock). */
	#wanted: string | null = null;
	#triedAt = 0;
	/** That last reading failed: a beach's is made again a minute later, not at its pace. */
	#lastFailed = false;
	/** The place the weather on show is for: a kept place's status known late reads it again without a blank. */
	#shownFor: string | null = null;
	/** When the weather on show was read (epoch seconds): said beside a kept place's rain, read again at PIAF's pace. */
	readAt = $state<number | null>(null);
	/** The answer on show was read at about 1 km (false: the kept places' share of the day was used up, the 5 km cell's). */
	#fineRead = $state(false);
	/** The API gave the forecast of the kept place at its node too (`x-vigie-fine-forecast`), not only the rain. */
	#fineForecastRead = $state(false);
	/** The weather on show; without its sea until the place is known not to be at a sheltered beach (`shore`). */
	readonly w = $derived.by(() => {
		const value = this.weather?.status === 'ok' ? (this.weather.value ?? null) : null;
		return value?.marine && this.shore !== 'open' ? { ...value, marine: null } : value;
	});
	/**
	 * The weather of this place has answered, well or not: what it summarises (drought, avalanche, the first day) is there, or
	 * known to be missing. What is asked after it waits for this, and holds what it has while the weather is read again.
	 */
	/** The weather on show is the kept place's own reading at about 1 km (not the 5 km one shown while it is asked). */
	readonly shownFine = $derived(
		this.fine && this.#fineRead && this.weather?.status === 'ok' && this.weather.key === this.weatherKey
	);
	/** The forecast on show (temperature, wind, days) is the kept place's own at about 1 km too. */
	readonly shownFineForecast = $derived(this.shownFine && this.#fineForecastRead);
	/** The reading of the sea alone, where the weather on show was read without it: made again, or failed. Null otherwise. */
	#seaRead = $state<{ key: string; status: 'loading' | 'error' | 'budget' } | null>(null);
	readonly #sea = $derived(
		this.withSea && this.#seaRead?.key === this.weatherKey ? this.#seaRead.status : null
	);
	/** The sea of the place is asked and its answer not in: the weather on show was read without it. */
	readonly seaPending = $derived(
		this.withSea &&
			(this.weather?.key !== this.weatherKey || this.weather?.status === 'loading' || this.#sea === 'loading')
	);
	/** The sea could not be read, the weather of the place staying on show; why, as `weather.status` says it. */
	readonly seaFailed = $derived(this.#sea === 'error' || this.#sea === 'budget' ? this.#sea : null);
	readonly weatherSettled = $derived(
		this.weather != null && this.weather.key === this.weatherKey && this.weather.status !== 'loading'
	);
	// Nearby measured station/buoy (from the site's cached `/data/wind.json`) for honest forecast-vs-measured comparison. It is
	// read when the detail of the weather card is opened (`measuredWanted`), not with the place: no short card draws it.
	measuredWanted = $state(false);
	measuredState = $state<Loaded<WindMap>>(null);
	readonly nearestMeasured = $derived(
		this.place && this.measuredState?.status === 'ok'
			? nearestMeasuredFromWindMap(this.place, this.measuredState.value, 30)
			: null
	);

	// --- VigiEau drought restrictions (FR/DROM only, omitted outside covered zones) ------------------------
	droughtState = $state<{
		key: string;
		status: 'loading' | 'ok' | 'error';
		value?: DroughtResponse | null;
	} | null>(null);
	/**
	 * Whether France (a territory VigiEau covers) is within 2 km of the place, on the borders: undefined while they load. An answer
	 * the API read on the French part of the cell, its node being outside, is shown only then (`droughtOfPlace`, ADR 0092 of
	 * vigie-api).
	 */
	readonly nearFrance = $derived(
		this.place && this.borders ? nearDroughtTerritory(this.borders, this.place) : undefined
	);
	/** The weather's summary of the drought, when it is the place's to show. */
	readonly pointDrought = $derived(droughtOfPlace(this.w?.drought, this.nearFrance));
	readonly droughtCovered = $derived(isCoveredDroughtCountry(this.country) || this.pointDrought != null);
	readonly drought = $derived(
		this.droughtCovered &&
			this.droughtState?.status === 'ok' &&
			this.droughtState.key === this.cellKey &&
			this.droughtState.value &&
			this.droughtState.value.status !== 'outside_coverage' &&
			this.droughtState.value.status !== 'invalid_query'
			? droughtOfPlace(this.droughtState.value, this.nearFrance)
			: null
	);
	readonly hasDrought = $derived(this.drought != null || (this.droughtCovered && this.pointDrought != null));
	/** The drought shown was read on the French part of the cell, not at its node: the card says so. */
	readonly droughtCellPart = $derived(this.drought?.cellPart ?? this.pointDrought?.cellPart ?? null);
	/** That node is at sea: the card says « la partie terrestre », not « la partie française » of a coast that is all French. */
	readonly droughtAtSea = $derived(
		this.droughtCellPart != null &&
			this.cell != null &&
			!!this.borders &&
			// A place past the border, on the coast too (Monaco, La Panne), keeps « la partie française ».
			isCoveredDroughtCountry(this.country) &&
			nodeAtSea(this.borders, this.cell)
	);
	// The decrees and usages of the zones, and the bulletin in full, are asked where a card draws them (`placeDetails.ts`).
	readonly droughtWanted = $derived(droughtDetailWanted(this.#details()));

	// --- pollen (Europe), recognised natural disasters (France), avalanche bulletins (Alps) ---------------
	// Each is asked only where it can exist; outside, the API's `outside_coverage` hides it too.
	pollensState = $state<Loaded<PollensResponse>>(null);
	catnatState = $state<Loaded<CatNatResponse>>(null);
	avalanchesState = $state<Loaded<AvalanchesResponse>>(null);
	readonly pollens = $derived(
		this.pollensState?.status === 'ok' && this.pollensState.value?.status === 'available'
			? this.pollensState.value
			: null
	);
	readonly pollenPeaks = $derived(this.pollens ? pollenPeaks(this.pollens) : []);
	// The gases of the stranded sargassum (Madininair): one bulletin for the whole of Martinique, read only for a place there; the
	// communes within the radius, the nearest first, worked out here.
	sargassumState = $state<Loaded<SargassumResponse>>(null);
	readonly sargassumCovered = $derived(this.place != null && inMartinique(this.place));
	/** The bulletin is asked where the cell touches the box of Martinique, decided on its node; shown only for a place in it. */
	readonly sargassumAsked = $derived(this.asked != null && cellTouchesMartinique(this.asked));
	readonly sargassum = $derived(
		this.sargassumCovered &&
			this.sargassumState?.status === 'ok' &&
			this.sargassumState.value?.status === 'available'
			? this.sargassumState.value
			: null
	);
	readonly sargassumNear = $derived<CommuneNear[]>(
		this.sargassum && this.place ? communesNear(this.sargassum, this.place, this.radiusKm) : []
	);
	readonly catnatCovered = $derived(isCoveredCatNatCountry(this.country));
	/** Asked where the cell touches a country the service covers, whichever side the place is on; shown where the place is in one. */
	readonly catnatAsked = $derived(this.cellCountries?.some(isCoveredCatNatCountry) ?? false);
	readonly catnat = $derived(
		this.catnatCovered &&
			this.catnatState?.status === 'ok' &&
			this.catnatState.value &&
			this.catnatState.value.status !== 'outside_coverage'
			? catnatOf(this.catnatState.value, this.place)
			: null
	);
	// The normals and records of the Météo-France station nearest the place (France and overseas), for the month of the
	// forecast's first day (else the reader's own month).
	climateState = $state<Loaded<ClimateResponse>>(null);
	readonly climateCovered = $derived(isCoveredClimateCountry(this.country));
	/** As the disasters: asked on the countries of the cell, shown on the place's. */
	readonly climateAsked = $derived(this.cellCountries?.some(isCoveredClimateCountry) ?? false);
	readonly climateMonth = $derived.by(() => {
		const first = this.w?.daily[0]?.date;
		const m = first ? Number(first.slice(5, 7)) : NaN;
		return m >= 1 && m <= 12 ? m : new Date().getMonth() + 1;
	});
	readonly climate = $derived.by(() => {
		const here = this.climateState?.key.startsWith(`${this.cellKey}&`) ?? false;
		const v =
			this.climateCovered && here && this.climateState?.status === 'ok' ? this.climateState.value : null;
		return climateShown(v) ? v : null;
	});
	/** The card of the climate may still come (`climateMayCome`): its answer is asked after the weather's, late. */
	readonly climatePending = $derived(
		this.place != null &&
			climateMayCome(
				this.bordersFailed ? null : this.country,
				(this.climateState?.key.startsWith(`${this.cellKey}&`) ?? false) &&
					this.climateState?.status !== 'loading'
			)
	);
	readonly avalanchesCovered = $derived(isCoveredAvalancheCountry(this.country));
	// The avalanche region of the place and of the node of its cell, found in the browser on the API's outlines ($lib/avalancheRegions,
	// loaded near the mountains only): the API answers for the node, and lists the answer of every region of its cell. They are
	// loaded for a node near the mountains, not a place: a place whose node is outside the boxes is in no region (the boxes are
	// grown by more than a cell), and what the page asks must not depend on the place (ADR 0092 of vigie-api).
	regionOutlines = $state.raw<AvalancheRegionOutlines | 'failed' | null>(null);
	readonly regionsNeeded = $derived(this.asked != null && inAvalancheRegionBoxes(this.asked));
	readonly #outlines = $derived(
		this.regionsNeeded && this.regionOutlines !== 'failed' ? this.regionOutlines : 'none'
	);
	/** The region of the place: null outside every region, undefined while the outlines load. */
	readonly placeRegion = $derived(
		this.#outlines === 'none' || !this.place
			? null
			: this.#outlines
				? regionAt(this.#outlines, this.place)
				: undefined
	);
	readonly nodeRegion = $derived(
		this.#outlines === 'none' || !this.cell
			? null
			: this.#outlines
				? regionAt(this.#outlines, this.cell)
				: undefined
	);
	/** The place is in another region than the node of its cell: the weather's summary is not the place's. */
	readonly regionDiffers = $derived(
		this.placeRegion !== undefined && this.nodeRegion !== undefined && this.placeRegion !== this.nodeRegion
	);
	/**
	 * An edge of a region near the node of the cell (`nodeNearRegionEdge`): the answer of the cell is asked, whichever side of it
	 * the place is on. False without outlines (none needed, or they failed), undefined while they load.
	 */
	readonly nodeNearRegionEdge = $derived(
		this.#outlines === 'none' || !this.cell
			? false
			: this.#outlines
				? nodeNearRegionEdge(this.#outlines, this.cell)
				: undefined
	);
	/** The summary the weather came with is past its validity (a page left open): the danger of another day, not of now. */
	readonly #summaryOver = $derived(
		this.w?.avalanche?.status === 'active' && bulletinOver(this.w.avalanche, this.now)
	);
	/** The answer in full is asked, too, for the node whose summary is over: the weather alone would not bring the next bulletin. */
	readonly avalanchesWanted = $derived(avalancheDetailWanted(this.#details()) || this.#summaryOver);
	/** The answer of the place's own region, as it came. */
	readonly #ownAnswer = $derived.by(() => {
		const state = this.avalanchesState;
		if (!this.avalanchesCovered || state?.status !== 'ok' || state.key !== this.cellKey || !state.value)
			return null;
		if (this.placeRegion === undefined) return null;
		return this.#outlines === 'none' ? state.value : avalancheOfPlace(state.value, this.placeRegion);
	});
	/** The same without the bulletins past their validity. */
	readonly #ownAvalanches = $derived(this.#ownAnswer && answerInForce(this.#ownAnswer, this.now));
	readonly avalanches = $derived(
		this.#ownAvalanches?.status === 'active' || this.#ownAvalanches?.status === 'confirmed_none'
			? this.#ownAvalanches
			: null
	);
	/**
	 * The bulletin as one line says it: the full answer when it was read, else the weather's own summary of it, which is the node's
	 * region's: not where the place is in another region, nor where an edge of a region comes near the node (`nodeNearRegionEdge`),
	 * where the site and the API may not find the node in the same region. There only the answer of the cell says the place's region:
	 * nothing while it loads, or when it failed, rather than a massif that may not be the place's.
	 */
	readonly avalancheSummary = $derived(
		!this.avalanchesCovered || this.placeRegion === undefined
			? null
			: this.regionDiffers || this.nodeNearRegionEdge !== false
				? this.avalanches
				: (this.avalanches ?? (this.#summaryOver ? null : this.w?.avalanche) ?? null)
	);

	/** The service answers that it could not read the bulletin of the place's own region: not a place without avalanches. */
	readonly avalancheUnavailable = $derived(
		this.placeRegion != null && this.#ownAvalanches?.status === 'unavailable'
	);
	/** The cell and the region whose danger the page has shown, until a service answers that there is none. */
	#dangerShownAt = $state<string | null>(null);
	readonly #dangerKey = $derived(`${this.cellKey}|${this.placeRegion}`);
	/** The bulletin the page has is over and the next one is not there: said, since its danger goes from the page. */
	readonly avalancheOver = $derived(
		this.weatherSettled &&
			this.avalanchesCovered &&
			this.avalancheSummary == null &&
			(this.#dangerShownAt === this.#dangerKey ||
				(this.#summaryOver && !this.regionDiffers && this.nodeNearRegionEdge === false) ||
				(this.#ownAnswer?.status === 'active' && this.#ownAvalanches?.status === 'unavailable'))
	);
	/** Nothing in force in the answer of the cell, whichever side of an edge the place is on: how often it is asked must not tell. */
	readonly #cellAnswerOver = $derived.by(() => {
		const state = this.avalanchesState;
		if (state?.status !== 'ok' || !state.value) return true;
		return answerInForce(state.value, this.now).status === 'unavailable';
	});

	/** The tide of the same rounded position, computed by the API; no card where the model has no point near. */
	readonly tide = new TideAt();
	#shores = $state<{ status: 'loading' | 'error' } | { status: 'ok'; value: SeaShores } | null>(null);
	/** The list of the beaches holds those of France: it is needed where a place of the cell may be in France. */
	readonly #shoresNeeded = $derived(
		this.bordersFailed
			? true
			: this.cellCountries === undefined
				? undefined
				: this.cellCountries.some(hasShores)
	);
	/**
	 * Whether the waves and the tide, which are those of the open sea near the cell, may be shown at the place: `calm` when it is at a
	 * beach that does not face the open sea, or is not known to. `open` too where no beach says otherwise, and where there is no sea.
	 */
	readonly shore = $derived.by((): Shore | 'loading' | 'failed' => {
		if (!this.place || this.tide.none || this.#shoresNeeded === false) return 'open';
		if (this.#shores?.status === 'error') return 'failed';
		if (this.#shores?.status !== 'ok') return 'loading';
		return shoreAt(this.#shores.value, this.place) ?? 'open';
	});
	/** Whether the place is at a beach of that list by the sea, whichever way it faces: false until it is read, and where it is not needed. */
	readonly atBeach = $derived(
		this.place != null &&
			this.#shoresNeeded === true &&
			this.#shores?.status === 'ok' &&
			atSeaBeach(this.#shores.value, this.place)
	);
	/** Why the sea that was read near the place is not shown there; null where none was read: inland, or not known yet. */
	readonly seaHeldBack = $derived(
		(this.shore === 'calm' || this.shore === 'failed') &&
			(this.tide.value || (this.weather?.status === 'ok' && this.weather.value?.marine))
			? this.shore
			: null
	);
	/** Whether the tide of the open sea is that of the place: also at a beach whose waves are not known, when the sea joins it widely. */
	readonly tideHolds = $derived(
		this.shore === 'open' ||
			(this.shore === 'calm' &&
				this.#shores?.status === 'ok' &&
				this.place != null &&
				tideHoldsAt(this.#shores.value, this.place))
	);
	/** The tide on show: none at a sheltered beach. */
	readonly tideShown = $derived(this.tideHolds ? this.tide.value : null);

	// --- surf spots around, for the sea profiles --------------------------------------------------------
	surfAll = $state<{ status: 'loading' | 'ok' | 'error'; value?: SurfOverview } | null>(null);
	readonly withSurf = $derived(wantsSea(this.profile));
	readonly surfNear = $derived(
		this.surfAll?.value && this.place
			? spotsAround(this.surfAll.value.spots, this.place, this.radiusKm, 5)
			: []
	);

	// --- the place in one sentence, and its cards -------------------------------------------------------
	readonly sentence = $derived(
		this.place
			? placeSentence({
					lang: this.lang,
					profile: this.profile,
					official: this.official,
					warnings: this.here.map((h) => h.warning),
					hazards: this.near,
					weather: this.w,
					now: this.now,
					units: this.units
				})
			: []
	);
	readonly order = $derived(
		cardOrder(this.profile, this.here.length > 0).filter(
			(c) =>
				(c !== 'tide' || (!this.tide.none && (this.shore !== 'calm' || this.tideHolds))) &&
				(c !== 'surf' || this.withSurf) &&
				(c !== 'climate' || this.climate != null)
		)
	);

	/** Where the cards stand: those of `order`, and the room of the climate's while it may still come (`cardSlots`). */
	readonly slots = $derived(
		cardSlots(
			cardOrder(this.profile, this.here.length > 0),
			this.order,
			this.climatePending ? ['climate'] : []
		)
	);

	/** Asks now for what the cards of the place read themselves, for a page that loads their code with the place's data, not
	 *  before it ($lib/lazy.svelte): the aurora of the sky card (NearSky), through the reads that the card then finds. */
	warmCards(): void {
		if (this.cell && this.order.includes('sky')) void auroraReads.read(this.cell);
	}

	// --- map ---------------------------------------------------------------------------------------------
	readonly zones = $derived.by((): FeatureCollection => {
		const byShape = new Map<string, { cc: string; shape: string; levels: Level[] }>();
		for (const h of this.here) {
			const { cc, shape, level } = h.warning;
			if (!shape) continue;
			const key = `${cc}:${shape}`;
			const entry = byShape.get(key) ?? { cc, shape, levels: [] };
			entry.levels.push(level as Level);
			byShape.set(key, entry);
		}
		const features: Feature[] = [];
		for (const [key, { cc, shape, levels }] of byShape) {
			const geometry = this.countries.get(cc)?.data?.shapes[shape];
			if (geometry)
				features.push({ type: 'Feature', geometry, properties: { key, level: maxLevel(levels) ?? 'NONE' } });
		}
		const rank = (f: Feature) => LEVELS.length - LEVELS.indexOf(f.properties?.level as Level);
		features.sort((a, b) => rank(a) - rank(b));
		return { type: 'FeatureCollection', features };
	});
	readonly frame = $derived(this.place ? circleBox(this.place, this.radiusKm) : null);
	readonly mapPlace = $derived(this.place ? { ...this.place, radiusKm: this.radiusKm } : null);

	/** The credits of what is shown for the place: the warnings found here, the hazards around, the weather, the sky,
	 *  the tide and the surf spots. */
	readonly hasFireNear = $derived(this.near.some((n) => n.hazard.nearPlaces?.some((p) => p.kind === 'fire')));
	readonly credits = $derived([
		...this.officialCredits,
		this.near.length ? this.hazardsAttribution : null,
		this.hasFireNear ? this.hazardsDisclaimer : null,
		...(this.w ? pointCredits({ ...this.w, drought: this.pointDrought }) : []),
		this.drought?.attribution ?? null,
		this.catnat?.attribution ?? null,
		this.avalancheSummary?.attribution ?? null,
		this.climate?.attribution ?? null,
		this.pollens?.attribution ?? null,
		this.sargassum?.attribution ?? null,
		this.skyCredit,
		this.tideShown?.attribution ?? null,
		this.nearestMeasured?.attribution ?? null,
		this.withSurf && this.surfNear.length ? (this.surfAll?.value?.attribution ?? null) : null
	]);

	/** Loads the borders around the place (the `$effect` of the constructor); a failure is said, never a load without end. */
	async loadBorders(read?: (area: string) => Promise<Borders>): Promise<void> {
		if (this.place) await this.around.load(this.place, read);
	}

	constructor(input: () => PlaceInput) {
		this.#input = input;

		$effect(() => {
			const wanted = this.nearCountries;
			// The loads read and write the states: untracked, so that a new state does not start them again.
			untrack(() => {
				for (const cc of wanted) void this.loadCountry(cc);
			});
		});

		$effect(() => {
			// Each minute and on the return to the page, for the readings to make again while it stays open. A page in the
			// background asks nothing.
			wallNow();
			if (document.hidden) return;
			untrack(() => this.rereadCountries());
		});

		$effect(() => {
			void this.loadBorders();
		});

		$effect(() => {
			if (!this.regionsNeeded) return;
			untrack(() => {
				if (this.regionOutlines || this.#regionsLoading) return;
				this.#regionsLoading = true;
				loadAvalancheRegions().then(
					(o) => (this.regionOutlines = o),
					// Without the outlines the place shows the answer of its node, as before them.
					() => (this.regionOutlines = 'failed')
				);
			});
		});

		$effect(() => {
			// What decides the reading, read here to follow it (the node is a new object for each place).
			if (this.weatherNode && this.weatherKey) untrack(() => void this.followWeather());
		});

		// A kept place: its rain of the hour read again at PIAF's pace while the page is open and seen (the clock of the page
		// ticks each minute, so 5 to 6 minutes; a page whose clock stands still, the account's, reads once), the figures on show
		// kept meanwhile.
		$effect(() => {
			const now = this.now;
			if (!(this.fine || (this.compact && this.atBeach)) || !this.weatherNode || !this.weatherKey) return;
			if (typeof document !== 'undefined' && document.visibilityState !== 'visible') return;
			untrack(() => {
				const own = this.fine && !this.answerOnly;
				const every = own ? FINE_REFRESH_S : this.#lastFailed ? RETRY_MS / 1000 : BEACH_REFRESH_S;
				const w = this.weather;
				if (w?.key !== this.weatherKey || now - this.#triedAt < every) return;
				// A beach answered for alone says that nothing was read: a first reading that failed is made again too.
				if (w.status === 'ok' || (this.answerOnly && w.status !== 'loading'))
					void this.#loadWeather(w.key, this.weatherNode!, this.withSea, this.fine, true, !own);
			});
		});

		// What is announced for tomorrow at a kept place, kept in this browser: « And yesterday, was Vigie right? » (`forecastKept`).
		$effect(() => {
			const { cell, w } = this;
			// The answer of this very place, not that of the one just left.
			if (this.weather?.key !== this.weatherKey || this.answerOnly) return;
			if (!this.fine || !this.climateCovered || !cell || !w || w.elevationM == null || !w.generated) return;
			// The day of the answer, by the server's clock: a wrong clock here, or an old copy, never makes today's forecast the day before's.
			keepForecast(cell, w.elevationM, localDayKey(w.generated, w.utcOffsetS), w.daily);
		});

		$effect(() => {
			const at = this.asked;
			const settled = this.weatherSettled;
			const wanted = this.droughtWanted;
			// Until the weather has answered nothing is decided: what is held stays (it is drawn only for its own position).
			if (at && !settled) return;
			if (!at || !wanted) {
				if (this.droughtState) this.droughtState = null;
				return;
			}
			const key = `${at.lat},${at.lon}`;
			untrack(() => {
				if (this.droughtState?.key !== key) void this.#loadDrought(key, at);
			});
		});

		// The pollens are asked inside the area of the model (and not by a compact place, whose cards draw none), the recognised
		// disasters where the service reads them.
		for (const [kind, wanted] of [
			['pollens', () => pollensWanted(this.compact, this.asked)],
			['catnat', () => this.catnatAsked]
		] as const) {
			$effect(() => {
				const at = this.asked;
				const covered = wanted();
				untrack(() => this.#follow(kind, at && covered ? at : null));
			});
		}
		$effect(() => {
			const at = this.asked;
			const settled = this.weatherSettled;
			const wanted = this.avalanchesWanted;
			// As for the drought: the weather says whether the place is in a massif, so nothing is asked before it.
			if (at && !settled) return;
			untrack(() => this.#follow('avalanches', at && wanted ? at : null));
		});
		$effect(() => {
			const status = this.avalancheSummary?.status;
			const key = this.#dangerKey;
			if (status === 'active') this.#dangerShownAt = key;
			else if (status === 'confirmed_none') this.#dangerShownAt = null;
		});
		// A page left open reads the bulletin again, or it would keep the danger of the morning after the evening's came out.
		$effect(() => {
			const now = this.now;
			const at = this.asked;
			const missing = this.#cellAnswerOver;
			if (!at || !this.avalanchesWanted) return;
			if (typeof document !== 'undefined' && document.visibilityState !== 'visible') return;
			untrack(() => void this.#rereadAvalanches(at, now, missing));
		});
		$effect(() => {
			const at = this.asked;
			const covered = this.climateAsked;
			const month = this.climateMonth;
			const elevation = climateAltitude(this.w);
			const settled = this.weatherSettled;
			// The month is the forecast's first day, the altitude the forecast's: asked once the weather has said them, not twice.
			if (at && covered && !settled) return;
			const extra = `&month=${month}${elevation}`;
			untrack(() => this.#follow('climate', at && covered ? at : null, extra));
		});

		$effect(() => {
			const at = this.asked;
			untrack(() => this.tide.follow(at));
		});
		$effect(() => {
			// Asked once the tide says that there is a sea near, not for a place inland.
			const status = this.tide.state?.status;
			if (!this.#shoresNeeded || (status !== 'ok' && status !== 'error')) return;
			untrack(() => void this.askShores());
		});

		// The reading of "now" of the tide grows old: the curve is asked again (the clock moves every minute).
		$effect(() => {
			if (!this.tide.value?.now) return;
			const now = this.tide.now;
			untrack(() => this.tide.refreshIfOld(now));
		});

		$effect(() => {
			if (!this.sargassumAsked) return;
			untrack(() => void this.#loadSargassum());
		});

		$effect(() => {
			// Only the open detail of the weather card draws the measured wind (see `measuredWanted`).
			const at = this.measuredWanted && !this.compact ? this.cell : null;
			untrack(() => void this.#loadMeasured(at));
		});

		$effect(() => {
			if (!this.withSurf || !this.place) return;
			untrack(() => {
				if (this.surfAll && this.surfAll.status !== 'error') return;
				this.surfAll = { status: 'loading' };
				fetch('/data/surf.json')
					.then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
					.then((value: SurfOverview) => (this.surfAll = { status: 'ok', value }))
					.catch(() => (this.surfAll = { status: 'error' }));
			});
		});
	}

	#regionsLoading = false;

	#details(): DetailsInput {
		return {
			compact: this.compact,
			settled: this.weatherSettled,
			answered: this.w != null,
			// The node's weather as it answered: `pointDrought` keeps or drops a summary read on the French part of the cell by
			// whether France is near the place, which is for what is shown, not for what is asked.
			drought: this.w?.drought ?? null,
			avalanche: this.w?.avalanche ?? null,
			// The node's, never the place's: two places of one cell ask the same.
			cellCountries: this.cellCountries,
			nodeNearRegionEdge: this.nodeNearRegionEdge
		};
	}

	get place(): Place | null {
		return this.#input().place;
	}
	get radiusKm(): number {
		return this.#input().radiusKm;
	}
	get profile(): Profile | null {
		return this.#input().profile;
	}
	get lang(): Lang {
		return this.#input().lang;
	}
	get units(): Units {
		return this.#input().units ?? DEFAULT_UNITS;
	}
	get now(): number {
		return this.#input().now;
	}
	get hazards(): Hazard[] {
		return this.#input().hazards;
	}
	get hazardsAttribution(): string | null {
		return this.#input().hazardsAttribution;
	}
	get hazardsDisclaimer(): string | null {
		return this.#input().hazardsDisclaimer ?? null;
	}
	get hazardsFailed(): boolean {
		return this.#input().hazardsFailed ?? false;
	}
	get hazardsOldSince(): number | null {
		return this.#input().hazardsOldSince ?? null;
	}
	get compact(): boolean {
		return this.#input().compact ?? false;
	}
	get fine(): boolean {
		return this.#input().fine ?? false;
	}
	get answerOnly(): boolean {
		return this.#input().answerOnly ?? false;
	}
	get warningsOnly(): boolean {
		return this.#input().warningsOnly ?? false;
	}
	get served(): string[] {
		return this.#input().served;
	}
	get uncovered(): UncoveredCountry[] {
		return this.#input().uncovered;
	}

	/** Reads again the warnings of the countries around whose time has come (`REREAD_MS`, `RETRY_MS`). */
	rereadCountries(feed: WarningsFeed = warningsFeed) {
		for (const cc of this.nearCountries) {
			const known = this.stored.get(cc);
			if (known && known.status !== 'loading' && due(known.againAt, Date.now()))
				void this.loadCountry(cc, feed);
		}
	}

	/** Reads a country's warnings, unless it was a moment ago; `feed`: the page's, or a test's. */
	async loadCountry(cc: string, feed: WarningsFeed = warningsFeed) {
		const previous = this.stored.get(cc);
		const now = Date.now();
		if (previous?.status === 'loading' || (previous?.status === 'ok' && !due(previous.againAt, now))) return;
		// What is on show, a failure too, stays until the answer comes.
		this.stored.set(cc, { ...(previous ?? { status: 'loading' }), againAt: now + REREAD_MS });
		let reading: WarningsReading | null = null;
		try {
			// Through the feed of the page: one request for the countries asked for together, and a country the home map
			// has just read is not read again.
			reading = await feed.read(cc, WARNINGS_REFRESH_MS, previous != null);
		} catch {
			// As without an answer.
		}
		const kept = keptWarnings(previous, reading, Date.now());
		const againAt = nextReading(reading !== null, now, Date.now());
		this.stored.set(cc, kept ? { status: 'ok', ...kept, againAt } : { status: 'error', againAt });
	}

	#placeId(): string | null {
		return this.place ? `${this.place.lat},${this.place.lon}` : null;
	}

	/** Reads the weather of the place unless it is the one on show or asked; the effect of the constructor calls it, or a test. */
	async followWeather() {
		const at = this.weatherNode;
		const key = this.weatherKey;
		if (!at || !key) return;
		if (this.weather?.key === key) {
			// Another place of the same cell: the answer on show is its own too.
			if (this.weather.status === 'ok') this.#shownFor = this.#placeId();
			return;
		}
		// The same place asked again at another node (its kept status arrived with the account's places, or was dropped):
		// what is on show stays until the new answer. So it does when the sea is asked of the same place.
		const keep = this.weather?.status === 'ok' && this.#shownFor === this.#placeId();
		await this.#loadWeather(key, at, this.withSea, this.fine, keep);
	}

	/** Reads the list of the beaches, unless it is there or asked; again after a failure. */
	async askShores() {
		if (this.#shores && this.#shores.status !== 'error') return;
		this.#shores = { status: 'loading' };
		try {
			this.#shores = { status: 'ok', value: await readShores() };
		} catch {
			this.#shores = { status: 'error' };
		}
	}

	/** Asks the conditions at sea, on a touch; again when their reading failed. */
	async askSea() {
		if (!this.withSea) {
			this.marine = true;
			return;
		}
		const at = this.weatherNode;
		const key = this.weatherKey;
		if (!at || !key || this.weather?.key !== key) return;
		if (this.seaFailed) {
			this.#seaRead = { key, status: 'loading' };
			await this.#loadWeather(key, at, true, this.fine, true);
		} else if (this.weather.status === 'error' || this.weather.status === 'budget')
			await this.#loadWeather(key, at, true, this.fine);
	}

	/**
	 * Reads the weather of `at`; `keep` (a kept place's next reading, or the same place at another node) keeps what is on show
	 * until the new answer is there, and a failure of the same reading keeps it too: its time of reading says how old it is. Where
	 * only the sea was asked in addition, a failure is the sea's alone: the weather already read stays. `again`: from the network,
	 * not the copy of the browser or of the service worker, which would be the reading before.
	 */
	async #loadWeather(key: string, at: Place, sea: boolean, fine = false, keep = false, again = false) {
		const place = this.#placeId();
		this.#wanted = key;
		this.#triedAt = Math.floor(Date.now() / 1000);
		if (!keep) this.weather = { key, status: 'loading' };
		// A failure replaces what is on show only when that is not this very reading (a first one, or another node's).
		const failed = (status: 'budget' | 'error') => {
			if (this.#wanted !== key) return;
			this.#lastFailed = true;
			const shown = keep && this.weather?.status === 'ok' ? this.weather : null;
			if (shown && sea && shown.key === `${at.lat},${at.lon},false,${fine}`) {
				// Kept as the answer to this reading (what waits for the weather goes on, a kept place is read again at its pace).
				this.weather = { ...shown, key };
				this.#seaRead = { key, status };
			} else if (shown?.key === key) {
				if (this.#seaRead) this.#seaRead = { key, status };
			} else this.weather = { key, status };
		};
		try {
			const response = await fetch(
				`/data/point.json?lat=${at.lat}&lon=${at.lon}${sea ? '&marine=1' : ''}${fine ? '&fine=1' : ''}`,
				again ? { cache: 'no-cache' } : undefined
			);
			if (response.status === 503) {
				const body = await response.json().catch(() => ({}));
				if (body?.reason === 'budget') {
					failed('budget');
					return;
				}
			}
			if (!response.ok) throw new Error(String(response.status));
			const value = await response.json();
			if (this.#wanted === key) {
				this.#fineRead = fine && response.headers.get('x-vigie-fine') !== '0';
				this.#fineForecastRead = this.#fineRead && response.headers.get('x-vigie-fine-forecast') === '1';
				this.weather = { key, status: 'ok', value };
				this.#seaRead = null;
				// The place may have moved within its cell meanwhile: the answer is that place's too.
				this.#shownFor = this.weatherKey === key ? this.#placeId() : place;
				this.#lastFailed = false;
				// The service worker's copy counts from when it was kept: without a network it is served whatever its age.
				this.readAt = Math.floor((Date.now() - copyAgeMs(response.headers, Date.now())) / 1000);
			}
		} catch {
			failed('error');
		}
	}

	/** Ask `/data/<kind>.json` for the rounded position (and `extra` query), once per position; forget it when there is none. */
	async #follow(kind: Extra, at: Place | null, extra = '') {
		const field = `${kind}State` as const;
		if (!at) {
			if (this[field]) this[field] = null;
			return;
		}
		const key = `${at.lat},${at.lon}${extra}`;
		if (this[field]?.key === key) return;
		this[field] = { key, status: 'loading' };
		try {
			const response = await fetch(`/data/${kind}.json?lat=${at.lat}&lon=${at.lon}${extra}`);
			if (!response.ok) throw new Error(String(response.status));
			const value = await response.json();
			if (this[field]?.key === key) this[field] = { key, status: 'ok', value };
		} catch {
			if (this[field]?.key === key) this[field] = { key, status: 'error' };
		}
	}

	#avalanchesAskedAt: { key: string; at: number } | null = null;

	/** The bulletins again, those on show kept until the answer comes; asked of the site itself, not of the browser's own copy. */
	async #rereadAvalanches(at: Place, now: number, missing: boolean) {
		const key = `${at.lat},${at.lon}`;
		const state = this.avalanchesState;
		if (state?.key !== key || state.status === 'loading') return;
		const last = this.#avalanchesAskedAt;
		if (last?.key !== key) {
			this.#avalanchesAskedAt = { key, at: now };
			return;
		}
		if (now - last.at < (missing ? REREAD_MS / 1000 : AVALANCHES_REFRESH_S)) return;
		this.#avalanchesAskedAt = { key, at: now };
		try {
			const response = await fetch(`/data/avalanches.json?lat=${at.lat}&lon=${at.lon}`, {
				cache: 'no-cache'
			});
			if (!response.ok) return;
			const value = (await response.json()) as AvalanchesResponse;
			if (this.avalanchesState?.key === key) this.avalanchesState = { key, status: 'ok', value };
		} catch {
			// The next minute whose time has come asks again; what is over is dropped by the clock, not by an answer.
		}
	}

	async #loadSargassum() {
		// The same answer for every place of the island: read once, again after an error.
		if (this.sargassumState && this.sargassumState.status !== 'error') return;
		this.sargassumState = { key: 'martinique', status: 'loading' };
		try {
			const response = await fetch('/data/sargassum.json');
			if (!response.ok) throw new Error(String(response.status));
			this.sargassumState = {
				key: 'martinique',
				status: 'ok',
				value: (await response.json()) as SargassumResponse
			};
		} catch {
			this.sargassumState = { key: 'martinique', status: 'error' };
		}
	}

	async #loadMeasured(at: Place | null) {
		if (!at) {
			if (this.measuredState) this.measuredState = null;
			return;
		}
		const w = Math.max(-180, Math.floor(at.lon - 1));
		const s = Math.max(-90, Math.floor(at.lat - 1));
		const e = Math.min(180, Math.ceil(at.lon + 1));
		const n = Math.min(90, Math.ceil(at.lat + 1));
		const bbox = `${w},${s},${e},${n}`;
		if (this.measuredState?.key === bbox) return;
		this.measuredState = { key: bbox, status: 'loading' };
		try {
			const response = await fetch(`/data/wind.json?bbox=${bbox}`);
			if (!response.ok) throw new Error(String(response.status));
			const value = (await response.json()) as WindMap;
			if (this.measuredState?.key === bbox) this.measuredState = { key: bbox, status: 'ok', value };
		} catch {
			if (this.measuredState?.key === bbox) this.measuredState = { key: bbox, status: 'error' };
		}
	}

	async #loadDrought(key: string, at: Place) {
		this.droughtState = { key, status: 'loading' };
		try {
			const response = await fetch(`/data/drought.json?lat=${at.lat}&lon=${at.lon}`);
			if (!response.ok) throw new Error(String(response.status));
			const value = (await response.json()) as DroughtResponse;
			if (this.droughtState?.key === key) this.droughtState = { key, status: 'ok', value };
		} catch {
			if (this.droughtState?.key === key) this.droughtState = { key, status: 'error' };
		}
	}
}
