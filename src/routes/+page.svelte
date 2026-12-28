<script module lang="ts">
	import { modelStopped } from '#lib/snowMeasures.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { LazyComponent } from '#lib/lazy.svelte.js';

	// The cards that open on demand (a town, a spot, a beach, an alert, the place here, the wind's legend): their code is left out
	// of the files the page loads first. It comes at the intent (the pointer over a town, the list of alerts reached) or as the
	// card opens, and a card that reads its own data has it asked at the same time ($lib/earlyFetch).
	const lazy = {
		townTip: new LazyComponent(() => import('#lib/components/TownTip.svelte')),
		townCard: new LazyComponent(() => import('#lib/components/TownCard.svelte')),
		spotBubble: new LazyComponent(() => import('#lib/sea/SpotBubble.svelte')),
		groupCard: new LazyComponent(() => import('#lib/components/GroupCard.svelte')),
		beachCard: new LazyComponent(() => import('#lib/components/BeachCard.svelte')),
		skiAreaCard: new LazyComponent(() => import('#lib/components/SkiAreaCard.svelte')),
		skiPistesPanel: new LazyComponent(() => import('#lib/components/SkiPistesPanel.svelte')),
		windCard: new LazyComponent(() => import('#lib/components/WindCard.svelte')),
		hazardFacts: new LazyComponent(() => import('#lib/components/HazardFacts.svelte')),
		forecastDetails: new LazyComponent(() => import('#lib/components/ForecastDetails.svelte')),
		fireDetails: new LazyComponent(() => import('#lib/components/FireDetails.svelte')),
		tideSection: new LazyComponent(() => import('#lib/components/TideSection.svelte')),
		tidePanel: new LazyComponent(() => import('#lib/components/TidePanel.svelte')),
		warningBody: new LazyComponent(() => import('#lib/components/WarningBody.svelte')),
		herePanel: new LazyComponent(() => import('#lib/components/HerePanel.svelte')),
		// The panels that open on demand (the layers, a family's panel and its card, the install sheet): their code comes when the
		// button that opens them is pointed at or reached, or when they open, at the same time as the data they show. The
		// controllers of the layers and of the families stay with the page: a layer kept on from a past visit turns on without them.
		layers: new LazyComponent(() => import('#lib/components/HomeLayersPopover.svelte')),
		install: new LazyComponent(() => import('#lib/components/HomeInstallModal.svelte')),
		skyPanel: new LazyComponent(() => import('#lib/families/SkyPanel.svelte')),
		travelPanel: new LazyComponent(() => import('#lib/families/TravelPanel.svelte')),
		travelCard: new LazyComponent(() => import('#lib/families/TravelCard.svelte')),
		routePanel: new LazyComponent(() => import('#lib/families/RoutePanel.svelte')),
		seaPanel: new LazyComponent(() => import('#lib/sea/SeaPanel.svelte')),
		sargassumPanel: new LazyComponent(() => import('#lib/components/SargassumPanel.svelte')),
		// What the timeline and the radar show over the map: the bar of every forecast of the place here (it comes with the place's
		// weather) and the radar's card (it comes with the radar's images). The radar's state and its images stay with the page.
		timeLoupe: new LazyComponent(() => import('#lib/components/TimeLoupe.svelte')),
		radarCard: new LazyComponent(() => import('#lib/components/RadarCard.svelte')),
		lightningCard: new LazyComponent(() => import('#lib/components/LightningCard.svelte'))
	};
</script>

<script lang="ts">
	import Seo from '#lib/components/Seo.svelte';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import Time from '#lib/components/Time.svelte';
	import { flushSync, onMount, tick, untrack } from 'svelte';
	import { browser } from '$app/env';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { SvelteMap, SvelteSet } from 'svelte/reactivity';
	import type { Feature, FeatureCollection } from 'geojson';
	import AlertRow from '#lib/components/AlertRow.svelte';
	import HoldSheet from '#lib/components/HoldSheet.svelte';
	import { placeFormat } from '#lib/placeFormat.js';
	import LayerRow from '#lib/components/LayerRow.svelte';
	import LazyNote from '#lib/components/LazyNote.svelte';
	import { askEarly } from '#lib/earlyFetch.js';
	import { tideUrl } from '#lib/tideAt.svelte.js';
	import { warmTownCard } from '#lib/townCardRequests.js';
	import { communePath } from '#lib/sea/communes.js';
	import { communeText, ofCommune } from '#lib/sea/communes-text.js';
	import { focusFirst } from '#lib/focusFirst.js';
	import { warmSpot } from '#lib/sea/spotRequests.js';
	import HomeTopSearchPill from '#lib/components/HomeTopSearchPill.svelte';
	import HomeQuickDock, { type QuickLayerItem } from '#lib/components/HomeQuickDock.svelte';
	import HomeTopActionsPill, { type AlertBadgeCounts } from '#lib/components/HomeTopActionsPill.svelte';
	import type { HomeModeKey } from '#lib/components/HomeLayersPopover.svelte';
	import WelcomeCard from '#lib/components/WelcomeCard.svelte';
	import { isFirstVisit, noteAccount, noteClosed } from '#lib/firstVisit.js';
	import { nearView, visitorSays, worldView, type VisitorView } from '#lib/visitorView.js';
	import HomeContextDrawer from '#lib/components/HomeContextDrawer.svelte';
	import HomeTimelineIsland from '#lib/components/HomeTimelineIsland.svelte';
	import HomeSourcesModal from '#lib/components/HomeSourcesModal.svelte';
	import { HomeShellState } from '#lib/homeShell.svelte.js';
	import { dateTimeWords, number } from '#lib/format.js';
	import { TideLayer } from '#lib/tideLayer.svelte.js';
	import { TideFieldLayer } from '#lib/tideFieldLayer.svelte.js';
	import { askedBack, othersStepBack, restoredWhile } from '#lib/tideBackoff.js';
	import { tideSourceText } from '#lib/tideSource.js';
	import type { TideCurve } from '#lib/tides.js';
	import { SargassumLayer } from '#lib/sargassumLayer.svelte.js';
	import { islandSentence, MARTINIQUE_BOX, sargassumText } from '#lib/sargassum.js';
	import { IgnLayers } from '#lib/ignLayers.svelte.js';
	import { pillLine, placeSaid } from '#lib/placeMarks.js';
	import { TownLayer } from '#lib/townLayer.svelte.js';
	import type { TownInView } from '#lib/townMarkers.js';
	import { keepView, RENEW_EVENT, tabStore, takeView } from '#lib/freshVersion.js';
	import { pillLabel, rainShown, type TownReading } from '#lib/townWeather.js';
	import { hazardsFreshAt } from '#lib/hazardsFreshAt.svelte.js';
	import { fetchHazards, HAZARDS_STALE_MS } from '#lib/hazardsReading.svelte.js';
	import { due, REREAD_MS } from '#lib/reread.js';
	import { sourceName } from '#lib/sourceNames.js';
	import { keptOnFailure } from '#lib/staleCopy.js';
	import {
		asOfClock,
		keptWarnings,
		staleWarnings,
		warningsFeed,
		WARNINGS_REFRESH_MS
	} from '#lib/warningsFeed.js';
	import { wallNow } from '#lib/wallClock.svelte.js';
	import { unread } from '#lib/warningsRead.js';
	import { pollWhileVisible } from '#lib/pollVisible.js';
	import { LightningLayer } from '#lib/lightningLayer.svelte.js';
	import { RadarLayer } from '#lib/radarLayer.svelte.js';
	import { MapMoment } from '#lib/mapMoment.svelte.js';
	import { RainFieldLayer } from '#lib/rainFieldLayer.svelte.js';
	import { CLOUD_FRAME_OPTIONS, CloudFieldLayer } from '#lib/cloudFieldLayer.svelte.js';
	import { ObservedRainLayer } from '#lib/observedRainLayer.svelte.js';
	import { formatObservedLatency } from '#lib/observedRain.js';
	import { radarCreditKey, radarTime } from '#lib/radar.js';
	import { WindLayer } from '#lib/windLayer.svelte.js';
	import { WindFieldLayer } from '#lib/windFieldLayer.svelte.js';
	import { windTime } from '#lib/wind.js';
	import { SeaFamily } from '#lib/sea/seaFamily.svelte.js';
	import { SkyFamily } from '#lib/families/skyFamily.svelte.js';
	import { TravelFamily } from '#lib/families/travelFamily.svelte.js';
	import { RouteFamily } from '#lib/families/routeFamily.svelte.js';
	import { beachCount, seaText } from '#lib/sea/text.js';
	import { PlaceNamer } from '#lib/placeNamer.svelte.js';
	import { PlaceState } from '#lib/placeState.svelte.js';
	import LevelPill from '#lib/components/LevelPill.svelte';
	import MapView, { type Selection } from '#lib/components/MapView.svelte';
	import {
		eventInView,
		eventTitle,
		FAMILIES,
		familyLabel,
		hazardsOf,
		isWorldView,
		MIN_IMPACT,
		worldSentence,
		zoneSentence,
		type Family,
		type WorldEvent,
		type WorldEvents
	} from '#lib/events.js';
	import {
		applyFilter,
		filterQuery,
		folded,
		foldedSummary,
		isFiltered,
		parseFilter,
		type EventFilter
	} from '#lib/filters.js';
	import {
		readFollowed,
		sameKeptSpot,
		sameSpot,
		type AccountPlace,
		type FollowedPlace,
		type AccountKept
	} from '#lib/followed.js';
	import {
		countriesNear,
		countryAt,
		distanceKm,
		parsePlace,
		placeHash,
		snapToGrid,
		warningsAt,
		type Borders,
		type Place
	} from '#lib/near.js';
	import { noneHere, placeLine, placeStatus, type PlaceStatus } from '#lib/placeStatus.js';
	import { untilPhrase, type OfficialState } from '#lib/sentence.js';
	import { BordersAround } from '#lib/bordersAround.svelte.js';
	import { cardWarnings, type CardWarnings } from '#lib/widget/homeCard.js';
	import { fireLevel, tilesInView } from '#lib/fires.js';
	import {
		boxesOverlap,
		coveredInView,
		geometryBox,
		grow,
		LEVEL_ZOOM_WIDTH,
		levelZoom,
		pointInBox,
		type Box
	} from '#lib/geo.js';
	import { countryName, t, tOr, translator, type Key } from '#lib/i18n.js';
	import { filterBeachesForMap } from '#lib/beachesMap.js';
	import { filterSkiAreasForMap } from '#lib/skiAreas.js';
	import { IGN_RELIEF_ATTRIBUTION } from '#lib/ignTerrain.js';
	import {
		buildSkiLiftsGeoJson,
		buildSkiPistesGeoJson,
		evaluatePisteDay,
		extractSkiForecastDays,
		parisDateHour,
		type SkiColorMode,
		type SkierLevel,
		type SkiPisteIndexData,
		type SkiPistesAreaData
	} from '#lib/skiPistes.js';
	import { mayHavePistes, PISTES_PARAM, pistesAreaOf } from '#lib/skiPistesLink.js';
	import { pointCredits } from '#lib/credits.js';
	import { byLevelThenTime, LEVELS } from '#lib/levels.js';
	import { hazardHref, hazardRow, warningHref, warningRow, warningTitle, type Row } from '#lib/rows.js';
	import type {
		BeachMapData,
		FireTile,
		Hazard,
		HazardForecast,
		Level,
		PointWeather,
		SkiSnowSummaryData,
		WarningDetail,
		WarningsData
	} from '#lib/types.js';
	import { countryLevels, tintFeatures, tintStates, type WorldBorders } from '#lib/worldTints.js';
	import { zoneFeatures } from '#lib/zoneFeatures.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	/** Zoom from which the official warnings of the countries in view are loaded. */
	// Low enough for the Europe and United States shortcuts on a laptop screen.
	const WARNINGS_MIN_ZOOM = 2.3;
	/** A country whose warnings failed is asked again after this delay, not at every move of the map. */
	const WARNINGS_RETRY_MS = 30_000;

	// Writable deriveds: they follow a new page load, and the browser refreshes them in between.
	let hazards = $derived<Hazard[]>(data.hazards?.items ?? []);
	let hazardsAttribution = $derived<string | null>(data.hazards?.attribution ?? null);
	let hazardsDisclaimer = $derived<string | null>(data.hazards?.disclaimer ?? null);
	// The hazards from a copy the site could not read again are said old, with the time of their bulletin; kept on show when
	// they cannot be read again only while they were last read fresh less than the bound ago (`keptOnFailure`), else they leave.
	// A page loaded from such a copy counts from when the site last read it fresh (`hazardsReadAt`), as the site itself does: its age
	// on the server's clock (`data.now`, when the page was made), carried to the browser's when the page arrives.
	let hazardsStale = $derived(data.stale);
	let hazardsGenerated = $derived<number | null>(data.hazards?.generated ?? null);
	const hazardsFresh = hazardsFreshAt(() => data);
	let hazardsDown = $derived(data.hazards === null);
	let now = $derived(data.now);

	// --- the point: the API's events, the strongest first, of the area the map shows ---------------------------
	/** How many events the list shows before "show all". */
	const POINT_ROWS = 12;
	let view = $state<Box | null>(null);
	let zoom = $state(0);
	// The zoom that chooses a model's grid (rain and wind forecast): a phone's map, narrower, reaches AROME over France whole too.
	let viewportWidth = $state(LEVEL_ZOOM_WIDTH);
	let topBarHeight = $state(0);
	const gridZoom = $derived(levelZoom(zoom, viewportWidth));
	let world = $derived<WorldEvents | null>(data.events);
	let worldStatus = $state<'ok' | 'loading' | 'failed'>('ok');
	let allEvents = $state(false);
	let unfold = $state(false);
	// The fine filters, in the address: they act on the world already read, never on the API.
	// Read from the address once; a change of filter rewrites the address without a new page.
	let filter = $state(parseFilter(page.url.searchParams));
	// "The point" follows the map: the world's at the scale of the world, else the events that touch the area shown.
	const worldScale = $derived(isWorldView(view));
	const zoneEvents = $derived.by(() => {
		const v = view;
		if (!world) return [];
		return worldScale || !v ? world.events : world.events.filter((e) => eventInView(e, v));
	});
	const counting = $derived(zoneEvents.filter((e) => e.impact >= MIN_IMPACT));
	const listed = $derived(applyFilter(zoneEvents, filter, now));
	// Orange and red first; what is below is folded behind one line.
	const strong = $derived(listed.filter((e) => !folded(e)));
	const weak = $derived(listed.filter(folded));
	const families = $derived(
		FAMILIES.map((f) => ({ f, n: counting.filter((e) => e.family === f).length })).filter(
			({ f, n }) => n > 0 || filter.families.includes(f)
		)
	);

	/** The query of the map: its filters, and the ski area whose runs are open. */
	function mapQuery(f: EventFilter): string {
		const query = filterQuery(f);
		if (!skiPistesSession) return query;
		return `${query ? `${query}&` : '?'}${PISTES_PARAM}=${encodeURIComponent(skiPistesSession.areaId)}`;
	}
	function setFilter(next: EventFilter) {
		allEvents = false;
		unfold = false;
		filter = next;
		goto(`/${mapQuery(next)}${location.hash}`, { shallow: true, replace: true });
	}
	const toggleFamily = (f: Family) =>
		setFilter({
			...filter,
			families: filter.families.includes(f) ? filter.families.filter((x) => x !== f) : [...filter.families, f]
		});
	const pointRows = $derived(allEvents ? strong : strong.slice(0, POINT_ROWS));
	const said = $derived(
		world ? (worldScale ? worldSentence(lang, world, hazards) : zoneSentence(lang, zoneEvents, hazards)) : []
	);
	// Warnings with no known level count for little (impact 10): they are counted, not listed.
	const unknown = $derived(
		zoneEvents.filter((e) => e.kind === 'warnings' && !e.level && e.impact < MIN_IMPACT).length
	);
	const levelCounts = $derived(
		Object.fromEntries(LEVELS.map((l) => [l, zoneEvents.filter((e) => e.level === l).length]))
	);
	// The places followed in this browser, and those of the account signed in: cards, shortcuts to "near me".
	let places = $state<(FollowedPlace | AccountPlace)[]>([]);
	/** The places of the account's "My page" (home and places kept there): pins on the map, read at about 1 km. */
	let accountKept = $state<AccountKept[]>([]);
	// The places of this browser are compared to 3 decimals; those of the account (its zones, the places of its page), kept to
	// 0.01° (migration 022), are the points within half a cell of them.
	const browserPoints = $derived(places.filter((p): p is FollowedPlace => !('id' in p)));
	const accountPoints = $derived<(AccountPlace | AccountKept)[]>([
		...places.filter((p): p is AccountPlace => 'id' in p),
		...accountKept
	]);
	function knownAt(at: Place): FollowedPlace | AccountPlace | AccountKept | undefined {
		return browserPoints.find((p) => sameSpot(p, at)) ?? accountPoints.find((a) => sameKeptSpot(a, at));
	}
	let signedIn = $state(false);

	// --- the greeting of who follows no place ($lib/firstVisit): the server writes it in every page, src/app.html hides it
	// before the first paint from the others, and the map opens on the visitor's country, told by the browser alone -----------
	const greeted = browser && isFirstVisit(location);
	let welcome = $state(true);
	let welcomeBox = $state<HTMLElement>();
	const says = greeted ? visitorSays() : null;
	let visitor = $state.raw<VisitorView | null>(says && nearView(says.zone, says.language));
	onMount(() => {
		welcome = greeted;
		delete document.documentElement.dataset.homeKnown;
		if (!says?.zone || visitor) return;
		const { zone, language } = says;
		// The zones of the world (4 kB) come while MapLibre's code does.
		import('#lib/data/visitor-zones.json').then(
			(zones) => {
				// Too late for a map already moved, or once something is chosen on it.
				if (greeting && !mapView?.touched()) visitor = worldView(zone, language, zones.default);
			},
			() => {}
		);
	});
	const visitorUncovered = $derived(
		visitor?.country && !data.served.includes(visitor.country) ? countryName(lang, visitor.country) : null
	);
	function closeWelcome() {
		welcome = false;
		noteClosed();
		// The button that had the focus is gone: the map takes it.
		mapwrap?.querySelector<HTMLElement>('canvas')?.focus({ preventScroll: true });
	}
	/** What the greeting and the bar of the top cover, once drawn. */
	function welcomeCover() {
		if (!welcomeBox || !mapwrap) return null;
		const map = mapwrap.getBoundingClientRect();
		const card = welcomeBox.getBoundingClientRect();
		if (!card.height) return null;
		const wide = window.innerWidth >= 900;
		return {
			top: wide ? 58 : 106,
			left: wide ? card.right - map.left : 0,
			bottom: wide ? 90 : map.bottom - card.top
		};
	}

	async function loadWorld() {
		worldStatus = 'loading';
		try {
			const response = await fetch('/data/events.json');
			if (!response.ok) throw new Error(String(response.status));
			world = (await response.json()) as WorldEvents;
			worldStatus = 'ok';
		} catch {
			worldStatus = 'failed';
		}
	}

	async function loadPlaces() {
		const own = readFollowed();
		places = own;
		// A place just kept from the map: this is no first visit any more.
		if (own.length) welcome = false;
		if (!data.accounts) return;
		try {
			const response = await fetch('/account/places.json');
			if (!response.ok) return;
			const body = (await response.json()) as {
				signedIn?: boolean;
				places: AccountPlace[];
				kept?: AccountKept[];
			};
			signedIn = Boolean(body.signedIn);
			noteAccount(signedIn);
			if (signedIn) welcome = false;
			accountKept = body.kept ?? [];
			const account = body.places;
			places = [...account, ...own.filter((p) => !account.some((a) => sameKeptSpot(a, p)))];
		} catch {
			// The places of this browser are enough.
		}
	}

	// An event unfolds into what makes it: its official warnings, read with its country's, or its hazards.
	let opened = $state<string | null>(null);
	function toggleEvent(e: WorldEvent) {
		opened = opened === e.id ? null : e.id;
		if (opened && e.kind === 'warnings' && e.country && data.served.includes(e.country))
			void loadCountry(e.country);
	}
	function originRows(e: WorldEvent): Row[] {
		if (e.kind !== 'warnings') return hazardsOf(e, hazards).map(hazardRow);
		const ids = new Set(e.alertIds);
		return (countries.get(e.country ?? '')?.data?.warnings ?? [])
			.filter((w) => w.apiId != null && ids.has(w.apiId))
			.map(warningRow)
			.sort(byLevelThenTime);
	}
	const levels = new SvelteSet<Level | 'NONE'>([...LEVELS, 'NONE']);
	const hidden = new SvelteSet<string>();
	type CountryState = {
		status: 'loading' | 'ok' | 'error';
		data?: WarningsData;
		/** Served from a copy the site could not read again (`staleWarnings`). */
		stale?: boolean;
		/** When they were last read fresh (`keptWarnings`). */
		freshAt?: number;
		/** Read too long ago to tell an absence. */
		old?: boolean;
		loadedAt: number;
		boxes?: Map<string, Box>;
	};
	/** As they were read; the page shows `countries`, what they are worth now. */
	const stored = new SvelteMap<string, CountryState>();
	const asOf = asOfClock<CountryState>();
	const countries = $derived(asOf(stored, wallNow()));
	let selection = $state<
		| { kind: 'hazard'; id: string }
		| { kind: 'zone'; cc: string; key: string }
		| { kind: 'warning'; cc: string; id: string }
		| { kind: 'fire'; lon: number; lat: number; props: Record<string, unknown>; cellDeg: number | null }
		| { kind: 'tide'; lon: number; lat: number; name?: string }
		| { kind: 'beach'; id: string }
		| { kind: 'skiArea'; id: string }
		| null
	>(null);
	let detail = $state<{ key: string; status: 'loading' | 'ok' | 'error'; value?: WarningDetail } | null>(
		null
	);
	let mapView: MapView | undefined = $state();
	// Where the map looked just before the page renewed itself for a new version of the site (freshVersion.ts, +layout.svelte).
	const store = tabStore();
	const start = store && takeView(store, Date.now());
	onMount(() => {
		const keep = () => {
			const camera = mapView?.camera();
			if (store && camera) keepView(store, camera, Date.now());
		};
		addEventListener(RENEW_EVENT, keep);
		return () => removeEventListener(RENEW_EVENT, keep);
	});

	const shell = new HomeShellState();
	let timelineHeight = $state(0);

	interface BeforeInstallPromptEvent extends Event {
		prompt(): Promise<void>;
		userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>;
	}
	let deferredInstallPrompt = $state<BeforeInstallPromptEvent | null>(null);

	async function promptInstall() {
		const promptEvent = deferredInstallPrompt;
		if (!promptEvent) return;
		deferredInstallPrompt = null;
		try {
			await promptEvent.prompt();
			await promptEvent.userChoice;
		} catch {
			// User dismissed or browser aborted.
		}
		shell.closeInstall();
	}

	// --- active fires (off until asked: a detection is not an alert) -------------------------------------
	/** A tile of fires is asked again after this delay (the API reads the fires at most every hour). */
	const FIRES_REFRESH_MS = 600_000;
	let showFires = $state(false);
	type FireState = { status: 'loading' | 'ok' | 'off' | 'error'; value?: FireTile; at: number };
	const fireTiles = new SvelteMap<string, FireState>();
	const fireLevelNow = $derived(fireLevel(zoom));
	const fireKeys = $derived.by(() => {
		if (!showFires || !view) return [];
		const level = fireLevelNow;
		return (tilesInView(level, view) ?? []).map(([x, y]) => `${level.id}/${x}_${y}`);
	});

	async function loadFireTile(key: string) {
		fireTiles.set(key, { status: 'loading', value: fireTiles.get(key)?.value, at: Date.now() });
		try {
			const response = await fetch(`/data/fires/${key}.json`);
			if (response.status === 404) fireTiles.set(key, { status: 'off', at: Date.now() });
			else if (!response.ok) throw new Error(String(response.status));
			else fireTiles.set(key, { status: 'ok', value: (await response.json()) as FireTile, at: Date.now() });
		} catch {
			fireTiles.set(key, { status: 'error', at: Date.now() });
		}
	}

	$effect(() => {
		const keys = fireKeys;
		untrack(() => {
			const now = Date.now();
			for (const key of keys) {
				const known = fireTiles.get(key);
				const wait = known?.status === 'error' ? WARNINGS_RETRY_MS : FIRES_REFRESH_MS;
				if (!known || (known.status !== 'loading' && now - known.at > wait)) loadFireTile(key);
			}
		});
	});

	const fireShown = $derived(fireKeys.map((k) => fireTiles.get(k)).filter((f) => f !== undefined));
	const fires = $derived.by((): FeatureCollection | null => {
		if (!showFires) return null;
		const features: Feature[] = [];
		for (const f of fireShown) if (f.value) features.push(...f.value.features.features);
		return { type: 'FeatureCollection', features };
	});
	const fireFirst = $derived(fireShown.find((f) => f.value)?.value ?? null);
	const fireOff = $derived(fireShown.length > 0 && fireShown.every((f) => f.status === 'off'));

	// --- the tide along the coasts (computed by the API; off until asked) --------------------------------
	const tides = new TideLayer();
	const tideField = new TideFieldLayer();
	tideField.onport = (port) => onMapSelect({ kind: 'tide', lon: port.lon, lat: port.lat, name: port.name });
	onMount(() => tideField.restore());
	$effect(() => {
		tides.move(view, zoom);
		tideField.move(view);
	});
	$effect(() => {
		tideField.on = tides.on;
	});
	// The sea does not wait for the visitor: the line of high water "now" and the hours of the ports follow the clock.
	$effect(() => (tides.on ? pollWhileVisible(() => tideField.sync(), 60_000) : undefined));
	$effect(() => {
		tideField.setLang(lang);
	});
	$effect(() => () => tideField.destroy());
	// The other layers but the towns step back while the tides are on (`$lib/tideBackoff`): not drawn, their switches untouched. Asked for by
	// the visitor, they stay beside the tides: the choice is kept in this browser, until they are held back again. An alert
	// opened brings them back for these tides only, and writes nothing.
	const TIDE_OTHERS_KEY = 'vigie-tide-others';
	let othersKept = $state(false);
	let othersForNow = $state(false);
	const othersRestored = $derived(othersKept || othersForNow);
	function keepOthers(on: boolean) {
		othersKept = on;
		othersForNow = false;
		writeBoolLayerChoice(TIDE_OTHERS_KEY, on);
	}
	onMount(() => {
		othersKept = readBoolLayerChoice(TIDE_OTHERS_KEY);
	});
	$effect(() => {
		othersForNow = restoredWhile(tides.on, othersForNow);
	});
	const othersBack = $derived(othersStepBack(tides.on, othersRestored));
	// The curve of the dot picked, once loaded: its panel says whose tide it is.
	let tidePointCurve = $state<TideCurve | null>(null);

	// --- the gases of the stranded sargassum in Martinique (Madininair; off until asked) ---------------------------------------------
	const sargassum = new SargassumLayer();
	$effect(() => {
		void sargassum.on;
		untrack(() => sargassum.sync());
	});
	// Turned on: the map goes to Martinique, the only place the bulletin covers.
	let sargassumWasOn = false;
	$effect(() => {
		const on = sargassum.on;
		if (on && !sargassumWasOn) untrack(() => mapView?.show(MARTINIQUE_BOX, 10));
		sargassumWasOn = on;
	});

	// --- the IGN's layers of France: relief, aerial photo, foreshores, beaches and ski lifts (the choices kept in this browser) ---
	const ign = new IgnLayers();
	onMount(() => ign.restore());

	// --- the rain radar (a card over the map, on while the map is on France or an overseas area it covers) ---------------------------
	const radar = new RadarLayer();
	// The radar's card: its code is asked when the radar asks for its images (the map on an area it covers), or has some to show.
	$effect(() => {
		if (radar.wanted || radar.shown) void lazy.radarCard.load();
	});
	$effect(() => radar.move(view, zoom));
	$effect(() => {
		void radar.wanted;
		void radar.area; // another area: its images are asked now
		void radar.otherAreas; // the view reaches another mosaic: its images are asked too
		untrack(() => radar.sync());
	});
	// An image comes every 5 minutes: the list is asked again then, not before (`RadarLayer.sync` keeps the delay).
	$effect(() => pollWhileVisible(() => radar.sync(), 60_000));
	$effect(() => () => radar.pause());

	// --- the lightning of the last hour (off until the visitor turns it on, and only on a server that shows it) ------------------------
	const lightning = new LightningLayer(() => data.lightning);
	onMount(() => lightning.restore());
	$effect(() => {
		if (lightning.on) void lazy.lightningCard.load();
		untrack(() => lightning.sync());
	});
	$effect(() => pollWhileVisible(() => lightning.sync(), 60_000));

	// --- the forecast rain (Météo-France ARPEGE/AROME overlays; off until the visitor turns it on) ------------------------------
	const rainField = new RainFieldLayer();
	onMount(() => rainField.restore());
	$effect(() => rainField.move(view, gridZoom));
	$effect(() => {
		void rainField.on;
		untrack(() => rainField.sync());
	});
	$effect(() => pollWhileVisible(() => rainField.sync(), 60_000));

	// --- the forecast clouds (AROME, three tiers; off until the visitor turns them on) ------------------------------------------
	const clouds = new CloudFieldLayer();
	onMount(() => clouds.restore());
	$effect(() => {
		void clouds.on;
		untrack(() => clouds.sync());
	});
	$effect(() => pollWhileVisible(() => clouds.sync(), 60_000));
	$effect(() => () => clouds.destroy());

	// --- global observed satellite precipitation (NASA GIBS IMERG 30-min; off until the visitor turns it on) --------------------
	const observedRain = new ObservedRainLayer();
	onMount(() => observedRain.restore());
	$effect(() => {
		void observedRain.on;
		untrack(() => observedRain.sync());
	});
	$effect(() => pollWhileVisible(() => observedRain.sync(), 60_000));
	const observedRainMeta = $derived.by(() => ({
		km: observedRain.data?.resolutionKm ?? null,
		delay:
			observedRain.data?.typicalLatencyMinutes != null
				? formatObservedLatency(observedRain.data.typicalLatencyMinutes)
				: null
	}));

	// --- the measured wind (stations and buoys; off until the visitor turns it on, the choice kept in this browser) ----------
	const wind = new WindLayer();
	onMount(() => wind.restore());
	$effect(() => wind.move(view, zoom));
	$effect(() => {
		void wind.on;
		void view;
		untrack(() => wind.sync());
	});
	// A new observation comes every 6 minutes: `WindLayer.sync` asks again then, not before.
	$effect(() => pollWhileVisible(() => wind.sync(), 60_000));
	// --- the forecast wind (Météo-France's models, drawn as trails; off until the visitor turns it on, kept in this browser) -----
	const flow = new WindFieldLayer();
	onMount(() => flow.restore());
	$effect(() => flow.move(view, gridZoom));
	$effect(() => {
		void flow.on;
		void flow.wanted; // a finer grid needed by the view: its image is asked now
		untrack(() => flow.sync());
	});
	// The list of the hour is asked again every 10 minutes and when the hour turns (`WindFieldLayer.sync` keeps the delays).
	$effect(() => pollWhileVisible(() => flow.sync(), 60_000));
	$effect(() => {
		void tides.keys;
		untrack(() => tides.sync());
	});

	// --- the weather of the towns the base map names (on until the visitor turns it off, the choice kept in this browser) ------
	const towns = new TownLayer();
	onMount(() => towns.restore());
	$effect(() => towns.move(zoom));
	$effect(() => {
		void towns.towns;
		void towns.on;
		void towns.near;
		// The moment of the ruler: at "now" the snapshot of the towns draws the pills, at another moment their cells are asked.
		void towns.at;
		void towns.moment;
		untrack(() => towns.sync());
	});
	// A town's weather is asked again after a quarter of an hour (`TownLayer.sync` keeps the delay), "now" moves on each minute;
	// the snapshot of the towns drawn at "now" is asked again after 5 minutes.
	$effect(() => pollWhileVisible(() => towns.sync(), 60_000));

	// --- the one moment of the map, chosen on the ruler of time under it: the radar, the forecast rain, the forecast wind and the
	// towns' pills follow it. Each layer offers the instants it has images of and shows the one the ruler gives, or nothing when it
	// has none of that instant (never another time's image).
	const moment = new MapMoment(Math.floor(Date.now() / 1000));
	$effect(() => moment.setNow(towns.now));
	$effect(() => () => moment.destroy());
	// The ruler is under the map while a layer that follows it is on.
	let routeOn = $state(false);
	const rulerShown = $derived(
		towns.on || radar.open || rainField.on || flow.on || clouds.on || tides.on || routeOn
	);
	// Held back (the tides are drawn), the rain, the clouds and the wind do not take part in the ruler of time: it does not say "observed radar".
	$effect(() => {
		const times = radar.times;
		const back = othersBack;
		untrack(() => (back ? moment.withdraw('radar') : moment.offer('radar', times)));
	});
	$effect(() => {
		const times = rainField.times;
		const options = rainField.frameOptions;
		const back = othersBack;
		untrack(() => (back ? moment.withdraw('rainField') : moment.offer('rainField', times, options)));
	});
	$effect(() => {
		const times = flow.times;
		const back = othersBack;
		untrack(() =>
			times.length && !back ? moment.offer('flow', times, { stepS: 3600 }) : moment.withdraw('flow')
		);
	});
	// The dots are those of now: not drawn beside the rain of another moment, chosen on the ruler or played by the radar's card.
	const lightningPast = $derived(
		!moment.isNow ||
			// The rain seen by NASA's satellites is that of several hours ago.
			(observedRain.on && observedRain.activeFrame !== null) ||
			(radar.open && radar.data !== null && radar.epoch !== null && radar.epoch !== radar.data.frames.at(-1))
	);
	$effect(() => {
		const latest = moment.isNow;
		const frame = moment.frame('radar');
		// On "now" the radar card keeps its own player over the last half hour; off "now", the ruler chooses its image.
		untrack(() => (latest ? radar.release() : radar.follow(frame?.t ?? null)));
	});
	$effect(() => {
		const frame = moment.frame('rainField');
		untrack(() => rainField.follow(frame?.t ?? null));
	});
	$effect(() => {
		const t = moment.t;
		untrack(() => flow.setTime(t));
	});
	$effect(() => {
		const on = clouds.on && !othersBack;
		const times = clouds.times;
		untrack(() => (on ? moment.offer('clouds', times, CLOUD_FRAME_OPTIONS) : moment.withdraw('clouds')));
	});
	$effect(() => {
		const t = moment.t;
		untrack(() => clouds.setTime(t));
	});
	$effect(() => {
		const on = tides.on;
		const times = tideField.times;
		untrack(() =>
			on && times.length ? moment.offer('tideField', times, { stepS: 3600 }) : moment.withdraw('tideField')
		);
	});
	$effect(() => {
		const t = moment.isNow ? null : moment.t;
		untrack(() => tideField.setTime(t));
	});
	// Five minutes later the tide looks the same: ▶ goes from hour to hour while the tides are drawn.
	$effect(() => {
		moment.strideS = tides.on ? 3600 : 0;
	});
	$effect(() => {
		const playing = moment.playing;
		untrack(() => tideField.setPlaying(playing));
	});
	$effect(() => {
		towns.at = moment.isNow ? null : moment.t;
	});
	// The beaches have no verdict by the hour: off "now", their pins keep the verdict and drop the figures of the current hour.
	const beachesRuled = $derived(rulerShown && !moment.isNow);
	$effect(() => {
		sea.hourShown = !beachesRuled;
	});
	const townPills = $derived(
		towns.pills?.map((p) => {
			const r = p.reading;
			// A beach or a ski area says what it is after its name; a place kept, that it is one.
			const what = p.kind
				? tr('towns.placeName', { name: p.name, kind: tr(`towns.kind.${p.kind}`) })
				: p.name;
			const name = p.own ? tr('hold.pin', { name: what }) : what;
			if (!r) return { ...p, label: name };
			if (!p.kind) return { ...p, label: pillLabel(lang, name, r) };
			const said = [pillLabel(lang, name, r), placeSaid(lang, p)].filter(Boolean).join(', ');
			return { ...p, label: said, line: pillLine(lang, p) };
		}) ?? null
	);
	// The short card under the pointer (not on a touch screen, where a tap opens the whole card), the whole card once clicked.
	let mapwrap: HTMLDivElement | undefined = $state();
	let townHover = $state<{ town: TownInView; left: number; top: number; above: boolean } | null>(null);
	let townPicked = $state<TownInView | null>(null);
	const TIP_W = 300;
	const TIP_H = 330;
	/** The line of a beach or a ski area in the short card: its tide or its snow. */
	const TIP_SAID_H = 24;
	function onTownHover(id: string | null, at: DOMRect | null) {
		const town = id ? towns.towns.find((t) => t.id === id) : null;
		if (!town || !at || !mapwrap || townPicked || !matchMedia('(hover: hover)').matches) {
			townHover = null;
			return;
		}
		// The short card draws the hours and the day of the town's cell: read it if the pill was drawn from the snapshot.
		towns.ensure(town);
		// The pointer over a town: the code of its short card, and of the whole card a click opens.
		void lazy.townTip.load();
		void lazy.townCard.load();
		const box = mapwrap.getBoundingClientRect();
		const tall = TIP_H + (town.kind ? TIP_SAID_H : 0);
		const x = at.left - box.left + at.width / 2 - TIP_W / 2;
		const below = at.bottom - box.top + 8;
		const above = below + tall > box.height && at.top - box.top - 8 - tall >= 0;
		townHover = {
			town,
			left: Math.max(8, Math.min(x, box.width - TIP_W - 8)),
			top: above ? at.top - box.top - 8 : Math.min(below, Math.max(8, box.height - tall - 8)),
			above
		};
	}
	function onTownPick(id: string) {
		townHover = null;
		sea.leave();
		if (selection?.kind === 'beach' || selection?.kind === 'skiArea') selection = null;
		townPicked = towns.towns.find((t) => t.id === id) ?? null;
	}
	/** A place kept, opened from its card as from its pin. */
	function openKept(town: TownInView) {
		townPicked = null;
		// The list its card was opened from goes with it.
		sea.leave();
		setHere(town, town.name);
	}
	function onBaseMapTownPick(town: { name: string; lat: number; lon: number }) {
		townHover = null;
		sea.leave();
		if (selection?.kind === 'beach' || selection?.kind === 'skiArea') selection = null;
		townPicked = {
			id: `${town.name}@${town.lat.toFixed(3)},${town.lon.toFixed(3)}`,
			name: town.name,
			raw: town.name,
			lat: town.lat,
			lon: town.lon
		};
	}
	const townHoverWeather = $derived(townHover ? towns.weatherOf(townHover.town) : null);
	// The cards once their code is here (null before: LazyNote stands in their place and loads it).
	const TownTip = $derived(lazy.townTip.current);
	const TownCard = $derived(lazy.townCard.current);
	const SpotBubble = $derived(lazy.spotBubble.current);
	const GroupCard = $derived(lazy.groupCard.current);
	const BeachCard = $derived(lazy.beachCard.current);
	const SkiAreaCard = $derived(lazy.skiAreaCard.current);
	const SkiPistesPanel = $derived(lazy.skiPistesPanel.current);
	const WindCard = $derived(lazy.windCard.current);
	const HazardFacts = $derived(lazy.hazardFacts.current);
	const ForecastDetails = $derived(lazy.forecastDetails.current);
	const FireDetails = $derived(lazy.fireDetails.current);
	const TideSection = $derived(lazy.tideSection.current);
	const WarningBody = $derived(lazy.warningBody.current);
	const HerePanel = $derived(lazy.herePanel.current);
	const HomeLayersPopover = $derived(lazy.layers.current);
	const HomeInstallModal = $derived(lazy.install.current);
	const SkyPanel = $derived(lazy.skyPanel.current);
	const TravelPanel = $derived(lazy.travelPanel.current);
	const TravelCard = $derived(lazy.travelCard.current);
	const RoutePanel = $derived(lazy.routePanel.current);
	const SeaPanel = $derived(lazy.seaPanel.current);
	const TidePanel = $derived(lazy.tidePanel.current);
	const SargassumPanel = $derived(lazy.sargassumPanel.current);
	const TimeLoupe = $derived(lazy.timeLoupe.current);
	const RadarCard = $derived(lazy.radarCard.current);
	const LightningCard = $derived(lazy.lightningCard.current);

	/** The list of alerts reached by the pointer or the keyboard: the code of what an alert of it opens comes now. */
	function preloadDetails() {
		for (const code of [lazy.warningBody, lazy.hazardFacts, lazy.forecastDetails]) void code.load();
	}
	// The palette of the cards follows the site's theme (the visitor's choice, else the system's).
	// The site's one reading of it (`siteTheme`), light until it is known.
	const dark = $derived(siteTheme.dark ?? false);

	// --- "here": a place of the visitor's (their position or a place searched), its cards in the side panel, the map on it ------
	// The place is in the address (`#lat,lon,km`, as on "near me") and never leaves the browser but rounded, for the weather and its name.
	const HERE_KM = 50;
	let herePlace = $state<Place | null>(null);
	let hereName = $state<string | null>(null);
	let hereOn = $state(false);
	let locate = $state<'idle' | 'busy' | 'denied' | 'unsupported'>('idle');
	const hereState = new PlaceState(() => ({
		place: hereOn ? herePlace : null,
		radiusKm: HERE_KM,
		profile: null,
		lang,
		now,
		hazards,
		hazardsAttribution,
		hazardsDisclaimer,
		hazardsFailed: hazardsDown,
		hazardsOldSince:
			hazardsStale && !hazardsDown && hazardsFresh.value != null
				? Math.floor(hazardsFresh.value / 1000)
				: null,
		served: data.served,
		uncovered: data.uncovered,
		// The home panel draws short lines: what the weather already summarises is not asked again in full.
		compact: true,
		// A place kept in this browser or in the account: read at about 1 km, its rain of the hour every 5 minutes.
		fine: herePlace != null && knownAt(herePlace) != null
	}));
	// The bar of every forecast of the place: its code is asked with the place's weather.
	$effect(() => {
		if (hereOn && herePlace) void lazy.timeLoupe.load();
	});
	const round3 = (v: number) => Math.round(v * 1000) / 1000 + 0;
	// A position has no name: the town the map names nearest to it, when there is one within a few kilometres.
	const HERE_NAME_KM = 8;
	const hereTown = $derived.by(() => {
		const at = herePlace;
		if (!at || hereName) return null;
		let best: { name: string; km: number } | null = null;
		for (const t of towns.towns) {
			// A place kept under a name of the visitor's: the name of the town it stands for, if any.
			const name = t.own ? t.own.of : t.name;
			const km = distanceKm(at, t.own ?? t);
			if (name && km <= HERE_NAME_KM && (!best || km < best.km)) best = { name, km };
		}
		return best?.name ?? null;
	});
	// The same name as on the place's page and the home page (the rule of the app); the town drawn nearest until it is read.
	const hereNamer = new PlaceNamer(
		() => (hereName ? null : herePlace),
		() => lang
	);
	const herePlaceName = $derived(hereName ?? hereNamer.name ?? (hereNamer.read ? null : hereTown));
	// A point held on the map (double click, right click, long press): a sheet to keep it with a name or open it. The places
	// kept have a pill with a star among the towns' (keptPlaces.ts), a pin without figures where the map has none.
	let held = $state<{ at: Place; name: string } | null>(null);
	function townNear(at: Place): string | null {
		let best: { name: string; km: number } | null = null;
		for (const t of towns.towns) {
			const name = t.own ? t.own.of : t.name;
			const km = distanceKm(at, t.own ?? t);
			if (name && km <= HERE_NAME_KM && (!best || km < best.km)) best = { name, km };
		}
		return best?.name ?? null;
	}
	function holdPoint(at: Place) {
		const point = { lat: round3(at.lat), lon: round3(at.lon) };
		const known = knownAt(point);
		held = { at: point, name: known?.name ?? townNear(point) ?? '' };
	}
	const placeFmt = $derived(placeFormat(lang));
	const keptPins = $derived(
		[
			...accountPoints
				.filter((p, i, all) => all.findIndex((q) => sameKeptSpot(q, p)) === i)
				.map((p) => ({ ...p, rounded: true })),
			...browserPoints
				.filter(
					(p, i, all) =>
						all.findIndex((q) => sameSpot(q, p)) === i && !accountPoints.some((a) => sameKeptSpot(a, p))
				)
				.map((p) => ({ ...p, rounded: false }))
		].map((p) => ({ lat: p.lat, lon: p.lon, name: p.name || placeFmt.where(p), rounded: p.rounded }))
	);
	function setHere(at: Place, name: string | null, openDrawer = true) {
		leaveSkiPistes();
		herePlace = { lat: round3(at.lat), lon: round3(at.lon) };
		hereName = name;
		hereOn = true;
		leaveSea();
		leaveSky();
		leaveTravel();
		leaveRoute();
		locate = 'idle';
		selection = null;
		goto(`/${mapQuery(filter)}${placeHash(herePlace, HERE_KM)}`, { shallow: true, replace: true });
		// The map may not be drawn yet (a place in the address): it goes to the place on its first move.
		hereToShow = true;
		showHere();
		if (openDrawer) showDrawerTop();
	}
	// The bar of every forecast of the place at the foot of the map (`TimeLoupe`), once its weather is read with its hours.
	const loupeW = $derived(hereOn && hereState.w?.hourly?.some((h) => h.t > towns.now) ? hereState.w : null);
	let loupeHeight = $state(0);
	let hereToShow = false;
	function showHere() {
		if (!hereToShow || !hereState.frame || !mapView?.made()) return;
		hereToShow = false;
		mapView.show(hereState.frame, 10);
	}
	function leaveHere() {
		hereOn = false;
		locate = 'idle';
		goto(`/${mapQuery(filter)}`, { shallow: true, replace: true });
	}
	function locateMe() {
		hereOn = true;
		herePlace = null;
		hereName = null;
		leaveSea();
		leaveSky();
		leaveTravel();
		leaveRoute();
		selection = null;
		showDrawerTop();
		if (!navigator.geolocation) {
			locate = 'unsupported';
			return;
		}
		locate = 'busy';
		navigator.geolocation.getCurrentPosition(
			(pos) => setHere({ lat: pos.coords.latitude, lon: pos.coords.longitude }, null),
			() => (locate = 'denied'),
			{ enableHighAccuracy: false, timeout: 15_000, maximumAge: 600_000 }
		);
	}
	// --- the sky: NOAA's aurora oval on the map, the aurora tonight for a place in the side panel ---------------------------
	// The place of "here", or a place touched on the map while the family is shown; the oval is read when it is first chosen.
	let skyOn = $state(false);
	const sky = new SkyFamily();
	let skyPlace = $state<Place | null>(null);
	let skyName = $state<string | null>(null);
	// The northern oval and Europe at first (most visitors), around the place once there is one, as on the sky page.
	const skyFrame = (at: Place | null): Box =>
		at
			? [at.lon - 25, Math.max(-85, at.lat - 12), at.lon + 25, Math.min(85, at.lat + 14)]
			: [-45, 38, 60, 80];
	function pickSky() {
		if (skyOn) {
			leaveSky();
			return;
		}
		leaveSkiPistes();
		skyOn = true;
		hereOn = false;
		leaveSea();
		leaveTravel();
		leaveRoute();
		selection = null;
		townPicked = null;
		void sky.load();
		void lazy.skyPanel.load();
		if (!skyPlace && herePlace) {
			skyPlace = herePlace;
			skyName = herePlaceName;
		}
		mapView?.show(skyFrame(skyPlace), 5);
		showDrawerTop();
	}
	function skyAt(at: Place) {
		skyPlace = { lat: round3(at.lat), lon: round3(at.lon) };
		skyName = null;
	}
	function leaveSky() {
		skyOn = false;
	}

	// --- travel: the countries coloured by one ministry's advice, the counts in the side panel, a country's card over the map ---
	let travelOn = $state(false);
	const trips = new TravelFamily();
	function pickTravel() {
		if (travelOn) {
			leaveTravel();
			return;
		}
		leaveSkiPistes();
		travelOn = true;
		hereOn = false;
		leaveSea();
		leaveSky();
		leaveRoute();
		selection = null;
		townPicked = null;
		void trips.load();
		// The card of a country comes with the panel: the next touch on the map opens it.
		void lazy.travelPanel.load();
		void lazy.travelCard.load();
		mapView?.show([-130, -50, 150, 70], 2);
		showDrawerTop();
	}
	function leaveTravel() {
		travelOn = false;
		trips.picked = null;
	}

	// --- route weather: A->B (up to 7 waypoints), GPX/KML/GeoJSON, Google Maps link, 30-min window, saved routes ---
	const route = new RouteFamily();
	$effect(() => {
		route.hiking = data.hiking;
		if (data.hiking) return;
		// A tab opened while the server showed the mode keeps none of its layers once it no longer does: their buttons are gone.
		route.slopesLayerOn = route.sheltersLayerOn = route.terrain10mOn = route.includeBreaks = false;
		route.windowView = '30m';
	});
	$effect(() => {
		route.nowUtc = towns.now;
	});
	$effect(() => {
		route.timelineT = routeOn ? moment.t : null;
	});
	function pickRoute() {
		if (routeOn) {
			leaveRoute();
			return;
		}
		leaveSkiPistes();
		routeOn = true;
		void lazy.routePanel.load();
		hereOn = false;
		leaveSea();
		leaveSky();
		leaveTravel();
		selection = null;
		townPicked = null;
		if (signedIn && route.savedRoutesMeta.status === 'idle') {
			void route.loadSavedRoutes();
		}
		showDrawerTop();
	}
	function leaveRoute() {
		routeOn = false;
		route.pickWaypointIndex = null;
	}
	function showRouteAtTime(t: number) {
		if (t >= moment.now - 300 && t <= moment.now + 48 * 3600) {
			moment.pause();
			moment.selectTime(t);
		}
	}
	function ensureHerePosition(): Promise<Place | null> {
		if (herePlace) return Promise.resolve(herePlace);
		if (typeof navigator === 'undefined' || !navigator.geolocation) return Promise.resolve(null);
		return new Promise((resolve) => {
			navigator.geolocation.getCurrentPosition(
				(pos) => {
					const at: Place = { lat: round3(pos.coords.latitude), lon: round3(pos.coords.longitude) };
					herePlace = at;
					hereName = null;
					resolve(at);
				},
				() => resolve(null),
				{ enableHighAccuracy: false, timeout: 10_000, maximumAge: 300_000 }
			);
		});
	}
	let lastFittedPlan: unknown = null;
	$effect(() => {
		const p = route.plan;
		const f = route.routeFrame;
		if (routeOn && p && f && p !== lastFittedPlan && mapView?.made()) {
			lastFittedPlan = p;
			mapView.show(f, 12);
		}
	});

	// --- the sea: "should you go?" in the side panel, the pins of the spots on the map and the card of a spot over it ----------
	// Ranked around the place of "here" when there is one; the verdicts are read when the family is first chosen.
	let seaOn = $state(false);
	/** The families that put their own things on the map: the weather pills of the towns step aside. The sea does not: its pins sit
	 * among the pills (the spots keep clear of them). */
	const quietTowns = $derived(skyOn || travelOn);
	// The beaches as a layer of the weather family: the pins of the spots of the sea, among the towns' pills, with the activity
	// chosen in the sea family. The choice is kept in this browser, as the towns' is.
	const BEACHES_KEY = 'vigie-beaches-map';
	let beachesOn = $state(false);
	const spotsOn = $derived(seaOn || beachesOn);
	function setBeaches(on: boolean) {
		beachesOn = on;
		if (!on && !seaOn) sea.leave();
		try {
			localStorage.setItem(BEACHES_KEY, JSON.stringify({ on }));
		} catch {
			// a storage that refuses: the choice lasts this visit only
		}
	}
	onMount(() => {
		try {
			beachesOn = JSON.parse(localStorage.getItem(BEACHES_KEY) ?? 'null')?.on === true;
		} catch {
			// nothing kept, or a storage that refuses: off
		}
	});
	// The verdicts are read when the layer is first ticked, as when the family is first chosen.
	$effect(() => {
		if (beachesOn) untrack(() => void sea.load());
	});

	// --- beach surveillance flags catalog & snow-proportional ski areas (lazy-loaded on toggle, cached client-side) ---------
	const BEACH_FLAGS_KEY = 'vigie-beach-flags-map';
	const SKI_AREAS_KEY = 'vigie-ski-map';
	let beachFlagsOn = $state(false);
	let skiOn = $state(false);
	let beachesMap = $state<BeachMapData | null>(null);
	let beachFlagsStatus = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	let skiSummary = $state<SkiSnowSummaryData | null>(null);
	let skiStatus = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	let skiPistesIndex = $state<SkiPisteIndexData | null>(null);
	let skiPistesIndexStatus = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	let skiPistesSession = $state<{
		status: 'loading' | 'ok' | 'outside' | 'error';
		areaId: string;
		data: SkiPistesAreaData | null;
		topWeather: PointWeather | null;
		footWeather: PointWeather | null;
	} | null>(null);
	let skiSelectedDayIdx = $state(0);
	let skiSelectedHour = $state(Math.min(17, Math.max(9, parisDateHour(Date.now() / 1000).hour)));
	let skiColorMode = $state<SkiColorMode>('difficulty');
	let skiLevel = $state<SkierLevel>('intermediate');
	let skiWaitMin = $state(5);
	let skiSelectedPisteId = $state<string | null>(null);
	let skiTerrain3d = $state(false);
	let skiPistesAbort: AbortController | null = null;

	function readBoolLayerChoice(key: string): boolean {
		try {
			const raw = localStorage.getItem(key);
			if (!raw) return false;
			if (raw === '1' || raw === 'true') return true;
			return JSON.parse(raw)?.on === true;
		} catch {
			return false;
		}
	}
	function writeBoolLayerChoice(key: string, on: boolean) {
		try {
			localStorage.setItem(key, JSON.stringify({ on }));
		} catch {
			// storage unavailable
		}
	}
	function setBeachFlags(on: boolean) {
		beachFlagsOn = on;
		if (!on && selection?.kind === 'beach') selection = null;
		writeBoolLayerChoice(BEACH_FLAGS_KEY, on);
	}
	/** The address of the map says whose runs are open, so that it can be kept, sent or read again. */
	function notePistesInAddress(id: string | null) {
		const url = new URL(location.href);
		if (url.searchParams.get(PISTES_PARAM) === id) return;
		if (id) url.searchParams.set(PISTES_PARAM, id);
		else url.searchParams.delete(PISTES_PARAM);
		void goto(url.pathname + url.search + url.hash, {
			replace: true,
			shallow: true,
			reset: false,
			state: page.state
		});
	}
	function closeSkiPistes() {
		if (skiPistesSession) notePistesInAddress(null);
		skiPistesAbort?.abort();
		skiPistesAbort = null;
		skiPistesSession = null;
		skiSelectedPisteId = null;
		skiTerrain3d = false;
	}
	/** Something else is asked of the map or of its side panel, which the runs hide. The map lies flat again at once, before it is
	 * sent elsewhere: the one move would cut the other short. */
	function leaveSkiPistes() {
		if (!skiPistesSession) return;
		closeSkiPistes();
		flushSync();
	}
	function setSkiAreas(on: boolean) {
		skiOn = on;
		if (!on) {
			if (selection?.kind === 'skiArea') selection = null;
			closeSkiPistes();
		}
		writeBoolLayerChoice(SKI_AREAS_KEY, on);
	}
	onMount(() => {
		beachFlagsOn = readBoolLayerChoice(BEACH_FLAGS_KEY);
		skiOn = readBoolLayerChoice(SKI_AREAS_KEY);
	});
	async function loadBeachesMap() {
		if (beachFlagsStatus === 'loading' || beachFlagsStatus === 'ok') return;
		beachFlagsStatus = 'loading';
		try {
			const response = await fetch('/data/beaches.json');
			if (!response.ok) throw new Error(String(response.status));
			const body = (await response.json()) as BeachMapData;
			beachesMap = body;
			beachFlagsStatus = body.status === 'ok' ? 'ok' : 'failed';
		} catch {
			beachFlagsStatus = 'failed';
		}
	}
	async function loadSkiSummary() {
		if (skiStatus === 'loading' || skiStatus === 'ok') return;
		skiStatus = 'loading';
		try {
			const response = await fetch('/data/ski.json');
			if (!response.ok) throw new Error(String(response.status));
			const body = (await response.json()) as SkiSnowSummaryData;
			skiSummary = body;
			skiStatus = body.status === 'ok' ? 'ok' : 'failed';
		} catch {
			skiStatus = 'failed';
		}
	}
	$effect(() => {
		if (beachFlagsOn) untrack(() => void loadBeachesMap());
	});
	let skiPistesIndexRead: Promise<void> | null = null;
	/** The list of the areas with runs, asked once; whoever comes while it is on its way waits for the same answer. */
	function loadSkiPistesIndex(): Promise<void> {
		if (skiPistesIndexStatus === 'ok') return Promise.resolve();
		return (skiPistesIndexRead ??= readSkiPistesIndex().finally(() => (skiPistesIndexRead = null)));
	}
	async function readSkiPistesIndex() {
		skiPistesIndexStatus = 'loading';
		try {
			const response = await fetch('/data/ski/pistes.json');
			if (!response.ok) throw new Error(String(response.status));
			const body = (await response.json()) as SkiPisteIndexData;
			skiPistesIndex = body;
			skiPistesIndexStatus = body.status === 'ok' ? 'ok' : 'failed';
		} catch {
			skiPistesIndexStatus = 'failed';
		}
	}
	/** The runs are drawn on the relief: the rest of the map steps back until they are closed, or the map laid flat. */
	const skiView = $derived(skiPistesSession?.status === 'ok' && skiTerrain3d);
	const mapBack = $derived(othersBack || skiView);
	/** What the card of the runs and the bars cover: the card stands on the right, or at the foot of a phone. */
	function skiCover() {
		const wide = window.innerWidth >= 900;
		const height = mapwrap?.clientHeight ?? window.innerHeight;
		return wide
			? { left: 50, top: 90, right: 440, bottom: 70 }
			: { left: 18, top: 116, right: 18, bottom: Math.round(height * 0.42) };
	}
	/** The runs of the area an address names (`/?pistes=<id>`). */
	async function openSkiPistesOf(id: string) {
		const none = { areaId: id, data: null, topWeather: null, footWeather: null };
		const opening = (skiPistesSession = { status: 'loading', ...none });
		await loadSkiPistesIndex();
		if (skiPistesSession?.areaId !== opening.areaId || skiPistesSession.status !== 'loading') return;
		const area = skiPistesIndex?.areas.find((a) => a.id === id);
		if (area) await openSkiPistes(area);
		else skiPistesSession = { status: skiPistesIndexStatus === 'ok' ? 'outside' : 'error', ...none };
	}
	/** The runs of a ski area, on the relief: from the card of a resort, of the area, or from its address. */
	async function openSkiPistes(
		area: Pick<SkiSnowSummaryData['areas'][number], 'id' | 'lat' | 'lon' | 'footM' | 'topM'>
	) {
		townPicked = null;
		sea.leave();
		// The snow of the last day, which the marks of the runs count, whichever way they were opened.
		void loadSkiSummary();
		// The tides hold the other layers back, the runs among them: these come back, as for an alert opened.
		if (tides.on) othersForNow = true;
		skiPistesAbort?.abort();
		const controller = new AbortController();
		skiPistesAbort = controller;
		skiSelectedPisteId = null;
		skiSelectedDayIdx = 0;
		skiTerrain3d = false;
		notePistesInAddress(area.id);
		skiPistesSession = {
			status: 'loading',
			areaId: area.id,
			data: null,
			topWeather: null,
			footWeather: null
		};
		void lazy.skiPistesPanel.load();
		const grid = snapToGrid({ lat: area.lat, lon: area.lon });
		const topEle = area.topM != null ? Math.max(0, Math.min(4800, Math.round(area.topM))) : null;
		const footEle = area.footM != null ? Math.max(0, Math.min(4800, Math.round(area.footM))) : null;
		const fetchWeather = async (ele: number | null): Promise<PointWeather | null> => {
			if (ele === null) return null;
			const res = await fetch(`/data/point.json?lat=${grid.lat}&lon=${grid.lon}&elevation=${ele}`, {
				signal: controller.signal
			});
			if (!res.ok) return null;
			return (await res.json()) as PointWeather;
		};
		try {
			const [pistesRes, topRes, footRes] = await Promise.allSettled([
				fetch(`/data/ski/pistes/${encodeURIComponent(area.id)}.json`, { signal: controller.signal }).then(
					async (r) => {
						if (!r.ok) throw new Error(String(r.status));
						return (await r.json()) as SkiPistesAreaData;
					}
				),
				fetchWeather(topEle),
				fetchWeather(footEle)
			]);
			if (controller.signal.aborted) return;
			if (pistesRes.status !== 'fulfilled') {
				skiPistesSession = {
					status: 'error',
					areaId: area.id,
					data: null,
					topWeather: null,
					footWeather: null
				};
				return;
			}
			const data = pistesRes.value;
			if (data.status === 'outside_coverage') {
				skiPistesSession = {
					status: 'outside',
					areaId: area.id,
					data,
					topWeather: null,
					footWeather: null
				};
				return;
			}
			skiPistesSession = {
				status: 'ok',
				areaId: area.id,
				data,
				topWeather: topRes.status === 'fulfilled' ? topRes.value : null,
				footWeather: footRes.status === 'fulfilled' ? footRes.value : null
			};
			// The panel first, painted, then the relief: on a slow machine the drawing of the relief holds everything else back.
			await lazy.skiPistesPanel.load();
			await tick();
			await new Promise((painted) => requestAnimationFrame(() => setTimeout(painted)));
			if (controller.signal.aborted) return;
			skiTerrain3d = true;
		} catch (e) {
			if ((e as { name?: string })?.name === 'AbortError') return;
			skiPistesSession = {
				status: 'error',
				areaId: area.id,
				data: null,
				topWeather: null,
				footWeather: null
			};
		}
	}
	$effect(() => {
		if (skiOn)
			untrack(() => {
				void loadSkiSummary();
				void loadSkiPistesIndex();
			});
	});
	const beachPins = $derived(
		beachFlagsOn && beachesMap?.status === 'ok' ? filterBeachesForMap(beachesMap.beaches, view, zoom) : null
	);
	const skiPins = $derived(
		skiOn && skiSummary?.status === 'ok' ? filterSkiAreasForMap(skiSummary.areas, view, zoom) : null
	);
	const selectedBeach = $derived(
		selection?.kind === 'beach'
			? (beachesMap?.beaches.find((b) => b.id === (selection as { id: string }).id) ?? null)
			: null
	);
	const selectedSkiArea = $derived(
		selection?.kind === 'skiArea'
			? (skiSummary?.areas.find((a) => a.id === (selection as { id: string }).id) ?? null)
			: null
	);
	// The card of a place in France: the list of the areas with runs (2 kB), to know whether it offers them.
	$effect(() => {
		if (townPicked && mayHavePistes(townPicked)) untrack(() => void loadSkiPistesIndex());
	});
	const townPistes = $derived(townPicked ? pistesAreaOf(skiPistesIndex?.areas, townPicked) : null);
	const skiPilotIds = $derived(new Set(skiPistesIndex?.areas.map((a) => a.id) ?? []));
	const skiForecastDays = $derived(
		skiPistesSession?.status === 'ok'
			? extractSkiForecastDays(skiPistesSession.topWeather, skiPistesSession.footWeather)
			: []
	);
	const skiActiveDay = $derived(skiForecastDays[skiSelectedDayIdx] ?? skiForecastDays[0] ?? null);
	const skiFresh24 = $derived(
		skiPistesSession?.data
			? (skiSummary?.areas.find((a) => a.id === skiPistesSession!.data!.areaId)?.snowfall24hCm ?? null)
			: null
	);
	const skiEvaluations = $derived(
		skiPistesSession?.status === 'ok' && skiPistesSession.data
			? skiPistesSession.data.pistes.map((piste) =>
					evaluatePisteDay(
						piste,
						skiActiveDay,
						skiPistesSession!.data!.topM,
						skiPistesSession!.data!.footM,
						skiLevel,
						skiWaitMin,
						skiFresh24
					)
				)
			: []
	);
	const skiPistesGeoJson = $derived(
		skiPistesSession?.status === 'ok' && skiEvaluations.length > 0
			? buildSkiPistesGeoJson(skiEvaluations, skiSelectedHour, skiColorMode, skiSelectedPisteId)
			: null
	);
	const skiLiftsGeoJson = $derived(
		skiPistesSession?.status === 'ok' && skiPistesSession.data
			? buildSkiLiftsGeoJson(skiPistesSession.data.lifts)
			: null
	);
	const sea = new SeaFamily(() => ({ lang, at: herePlace }));
	// Held back for the tides, the spots leave the map but the one chosen in the panel.
	const spotPins = $derived(othersBack ? sea.pins.filter((p) => p.id === sea.chosen) : sea.pins);
	const seaPlace = $derived(herePlace ? (herePlaceName ?? seaText(lang, 'myPosition')) : null);
	/** From Biarritz to Dunkirk, with room under it for the ruler of time. */
	const TIDES_BOX: Box = [-6, 42.3, 3, 51.5];
	let seaToShow = false;
	let bubbleBox = $state<HTMLDivElement>();
	function pickSea() {
		if (seaOn) {
			leaveSea();
			return;
		}
		leaveSkiPistes();
		seaOn = true;
		hereOn = false;
		leaveSky();
		leaveTravel();
		leaveRoute();
		selection = null;
		townPicked = null;
		void sea.load();
		void lazy.seaPanel.load();
		seaToShow = true;
		showSea();
		showDrawerTop();
	}
	function showSea() {
		if (!seaToShow || !seaOn || !sea.frame || !mapView?.made()) return;
		seaToShow = false;
		// The tides without a place chosen: the coasts where one high water is seen to travel, rather than the spots.
		mapView.show(tides.on && !herePlace ? TIDES_BOX : sea.frame, 9);
	}
	$effect(() => {
		void sea.frame;
		untrack(showSea);
	});
	function leaveSea() {
		// The tides box is in the sea panel only: leaving the mode puts the tides out, and the rain comes back with them.
		if (seaOn) tides.on = false;
		seaOn = false;
		if (!beachesOn) sea.leave();
	}
	// The sargassum of the island, in the sea's panel: its code comes with the layer, as its data does.
	$effect(() => {
		if (seaOn && sargassum.on) void lazy.sargassumPanel.load();
	});
	// The intent: the pointer over, or the focus on, the button that opens a panel.
	function warmPanel(e: Event) {
		const at = e.target instanceof Element ? e.target : null;
		if (at?.closest('[data-testid="layers-toggle"]')) void lazy.layers.load();
		else if (at?.closest('[data-testid="install-pwa-btn"]')) void lazy.install.load();
		else if (at?.closest('[data-testid="quick-route"]')) void lazy.routePanel.load();
		else if (at?.closest('[data-testid="quick-sky"]')) void lazy.skyPanel.load();
	}
	// A panel that closes while the focus is in it gives the focus back to the button that opened it, rather than to the page
	// (its content leaves with it): the button that had the focus as it opened, or else the first of its buttons still shown
	// (the menu that held it may have closed). Read before the page drops the panel ($effect.pre).
	function focusBackOnClose(isOpen: () => boolean, inside: string, openers: string) {
		let was = false;
		let opener: HTMLElement | null = null;
		$effect.pre(() => {
			const open = isOpen();
			if (open && !was)
				opener = document.activeElement instanceof HTMLElement ? document.activeElement : null;
			if (was && !open && document.activeElement?.closest(inside)) {
				const from = opener;
				void tick().then(() => {
					const shown = (el: Element | null): el is HTMLElement =>
						el instanceof HTMLElement && el.getClientRects().length > 0 && !el.closest(inside);
					const to = shown(from)
						? from
						: [...document.querySelectorAll(openers)].find((el): el is HTMLElement => shown(el));
					to?.focus();
				});
			}
			was = open;
		});
	}
	focusBackOnClose(
		() => shell.layersOpen && !shell.pureMap,
		'#home-layers, .layers-wait',
		'[data-testid="layers-toggle"]'
	);
	focusBackOnClose(
		() => shell.installOpen,
		'.install-modal, .install-wait',
		'[data-testid="more-menu-toggle"]'
	);
	focusBackOnClose(
		() => routeOn,
		'[data-panel="route"]',
		'[data-testid="quick-route"], [data-testid="layers-toggle"]'
	);
	async function openSpot(id: string) {
		sea.chosen = id;
		townPicked = null;
		await tick();
		const spot = sea.overview?.spots.find((x) => x.id === id);
		if (spot) bringOut([spot.lon, spot.lat]);
	}
	/** The card covers the right of the map on a computer, the bottom of the screen on a phone: the place comes out from under it. */
	function bringOut(at: [number, number]) {
		if (!mapwrap || !bubbleBox) return;
		const sheet = matchMedia('(max-width: 899px)').matches;
		const m = mapwrap.getBoundingClientRect();
		const b = bubbleBox.getBoundingClientRect();
		mapView?.reveal(at, {
			right: sheet ? 0 : Math.max(0, m.right - b.left),
			bottom: sheet ? Math.max(0, m.bottom - b.top) : 0
		});
	}
	function closeSpot() {
		const id = sea.chosen;
		sea.chosen = null;
		// Back to the list it was opened from, or to its pill.
		if (id) void tick().then(() => focusFirst([`[data-row="${id}"]`, `[data-beaches~="${id}"]`]));
	}
	/** The beaches of a place, from its pill. */
	async function openGroup(group: { name: string; ids: string[]; kept?: string }) {
		sea.chosen = null;
		sea.group = { name: group.name, ids: group.ids, kept: group.kept };
		townPicked = null;
		shell.closeLayers();
		await lazy.groupCard.load();
		await tick();
		const at = sea.groupPins[0];
		if (at) bringOut([at.lon, at.lat]);
	}
	/** The weather of a kept place in a few figures, as on its pill. */
	const keptText = (r: TownReading | null): string | null =>
		r?.temp == null
			? null
			: [`${number(lang, r.temp, 0)}°`, rainShown(r) ? `${number(lang, r.rainMm, 1)} mm` : null]
					.filter(Boolean)
					.join(' · ');
	/** The rows of the list: the kept place its pill is too, with its weather, then the beaches. */
	const groupRows = $derived.by(() => {
		const kept = sea.group?.kept ? townPills?.find((p) => p.id === sea.group!.kept) : null;
		return [
			...(kept
				? [
						{
							id: kept.id,
							name: kept.name,
							text: keptText(kept.reading),
							kept: tr('hold.pin', { name: kept.name })
						}
					]
				: []),
			...sea.groupPins.map((p) => ({
				id: p.id,
				name: p.name,
				text: [p.text, p.wind].filter(Boolean).join(' · '),
				verdict: p.verdict
			}))
		];
	});
	/** A row of the list: its card, over the list, which is there again once it closes. The row is gone: the keyboard goes to the card. */
	async function openRow(id: string) {
		if (sea.group?.kept === id) {
			townPicked = towns.towns.find((t) => t.id === id) ?? null;
			return;
		}
		await openSpot(id);
		await lazy.spotBubble.load();
		await tick();
		if (sea.chosen === id) focusFirst(['[data-testid="spot-bubble"] .close']);
	}
	/** The card of a town closed; back to the list, when it was opened from there. */
	function closeTown() {
		const row = sea.group?.kept === townPicked?.id ? townPicked?.id : null;
		townPicked = null;
		if (row) void tick().then(() => focusFirst([`[data-row="${CSS.escape(row)}"]`]));
	}
	function closeGroup() {
		const id = sea.group?.ids[0];
		sea.group = null;
		if (id) void tick().then(() => focusFirst([`[data-beaches~="${id}"]`]));
	}
	function pickHere() {
		if (hereOn) leaveHere();
		else if (herePlace) setHere(herePlace, hereName);
		else locateMe();
	}
	function handleTopHere() {
		if (hereOn) leaveHere();
		else locateMe();
	}
	function pickMode(mode: HomeModeKey) {
		if (mode === 'here') pickHere();
		else if (mode === 'sea') pickSea();
		else if (mode === 'sky') pickSky();
		else if (mode === 'travel') pickTravel();
		else pickRoute();
		// On a phone the layers' panel lies over the sheet the mode opens: left open, the mode seemed to do nothing. As for the tides.
		if (drawerModes[mode] && matchMedia('(max-width: 899px)').matches) shell.closeLayers();
	}
	// "Marées" in the layers' panel: ticked, the tides are on and the sea mode opens with their box; unticked, they go out.
	function openTides(on: boolean) {
		if (on) {
			leaveSkiPistes();
			tides.on = true;
			if (!seaOn) pickSea();
			shell.closeLayers();
		} else tides.on = false;
	}
	function resetToWorld() {
		leaveSkiPistes();
		if (hereOn) leaveHere();
		leaveSea();
		leaveSky();
		leaveTravel();
		leaveRoute();
		selection = null;
		townPicked = null;
		mapView?.show(VIEWS[0].box, 2);
	}
	onMount(() => {
		// Read from the browser and first: `page.url` does not follow what the map writes in its address, and going back to the map
		// would open again runs that were closed; a place in the address then writes it anew.
		const pistes = new URL(location.href).searchParams.get(PISTES_PARAM);
		const at = parsePlace(location.hash);
		if (at) {
			setHere(at, readFollowed().find((f) => sameSpot(f, at))?.name ?? null, false);
			if (start) hereToShow = false;
		}
		// From the sea page ("Tides map"): the sea mode with the tides on, for this visit only (nothing is stored).
		else if (page.url.searchParams.get('marees') === '1') {
			tides.on = true;
			pickSea();
			// Read once: a reload does not turn the tides on again.
			const clean = new URL(page.url.href);
			clean.searchParams.delete('marees');
			void goto(clean.pathname + clean.search + clean.hash, {
				replace: true,
				shallow: true,
				reset: false,
				state: page.state
			});
		}
		// A link to the runs of a ski area: they open on the relief, whatever else the address holds.
		if (pistes) void openSkiPistesOf(pistes);
		shell.hydrate({
			innerWidth: window.innerWidth,
			innerHeight: window.innerHeight,
			forceDrawerOpen: Boolean(at || isFiltered(filter) || selection || seaOn || skyOn || travelOn || routeOn)
		});
		const onBeforeInstall = (e: Event) => {
			e.preventDefault();
			deferredInstallPrompt = e as BeforeInstallPromptEvent;
		};
		const onAppInstalled = () => {
			deferredInstallPrompt = null;
			shell.closeInstall();
		};
		window.addEventListener('beforeinstallprompt', onBeforeInstall);
		window.addEventListener('appinstalled', onAppInstalled);
		const onTurned = () => shell.resize(window.innerWidth, window.innerHeight);
		window.addEventListener('resize', onTurned);
		return () => {
			window.removeEventListener('resize', onTurned);
			window.removeEventListener('beforeinstallprompt', onBeforeInstall);
			window.removeEventListener('appinstalled', onAppInstalled);
		};
	});

	// --- App-First floating islands state & dynamic offsets --------------------------------------------------
	const timelineVisible = $derived(!shell.pureMap && rulerShown);
	const mapFootCss = $derived(
		shell.pureMap
			? '0px'
			: timelineVisible && timelineHeight > 0
				? `calc(${timelineHeight}px + 28px + env(safe-area-inset-bottom, 0px))`
				: 'calc(28px + env(safe-area-inset-bottom, 0px))'
	);
	const rainBadgesShown = $derived(
		!shell.pureMap &&
			!shell.layersOpen &&
			!othersBack &&
			((observedRain.on && !!observedRain.activeFrame) || (rainField.on && !!rainField.active))
	);
	const activeLayersCount = $derived(
		Number(showFires) +
			Number(towns.on) +
			Number(beachesOn) +
			Number(beachFlagsOn) +
			Number(skiOn) +
			Number(radar.open && radar.reaches) +
			Number(lightning.on) +
			Number(observedRain.on) +
			Number(rainField.on) +
			Number(flow.on) +
			Number(wind.on) +
			Number(clouds.on) +
			Number(tides.on) +
			Number(sargassum.on) +
			ign.count
	);

	// --- warnings of the countries in view -------------------------------------------------------------
	// The same list as long as the same countries are in view: a move of the map inside them starts nothing again.
	let visibleLast: string[] = [];
	const visibleCountries = $derived.by(() => {
		const next = view && zoom >= WARNINGS_MIN_ZOOM ? coveredInView(view, data.served) : [];
		if (next.length !== visibleLast.length || next.some((cc, i) => cc !== visibleLast[i])) visibleLast = next;
		return visibleLast;
	});

	async function loadCountry(cc: string) {
		const previous = stored.get(cc);
		if (previous?.status === 'loading') return;
		const age = previous ? Date.now() - previous.loadedAt : Infinity;
		if (previous?.status === 'ok' && age < WARNINGS_REFRESH_MS) return;
		if (previous?.status === 'error' && age < WARNINGS_RETRY_MS) return;
		stored.set(cc, {
			...(previous ?? {}),
			status: previous?.data ? 'ok' : 'loading',
			loadedAt: Date.now()
		});
		// Read with the other countries asked for in the same turn (and with the state of a place), in one request; a country
		// read before, from the network: the copy of the service worker would be the reading before.
		const reading = await warningsFeed.read(cc, WARNINGS_REFRESH_MS, previous != null);
		const kept = keptWarnings(stored.get(cc), reading, Date.now());
		if (reading && kept?.data === reading.data) {
			const boxes = new Map<string, Box>();
			for (const [key, geometry] of Object.entries(reading.data.shapes)) {
				const box = geometryBox(geometry);
				if (box) boxes.set(key, box);
			}
			// Dated by when the browser received it: a reading shared with another asker is not newer than it is.
			stored.set(cc, { status: 'ok', ...kept, loadedAt: reading.fetchedAt, boxes });
		} else if (kept) {
			// Not read again: the warnings on show stay, said old with their time.
			stored.set(cc, { status: 'ok', ...kept, boxes: previous?.boxes, loadedAt: Date.now() });
		} else {
			// Never read: the list says that they could not be.
			stored.set(cc, { status: 'error', loadedAt: Date.now() });
		}
	}

	$effect(() => {
		const wanted = visibleCountries;
		// The loads read and write the country states: untracked, so that a new state does not start them again.
		untrack(() => {
			for (const cc of wanted) void loadCountry(cc);
		});
	});

	const loading = $derived(visibleCountries.filter((cc) => countries.get(cc)?.status === 'loading'));
	const failedCountries = $derived(
		visibleCountries.filter((cc) => {
			const state = countries.get(cc);
			// An old reading that still holds warnings is told with its time instead (`staleCountries`).
			return state?.status === 'error' || (unread(state) && !(state?.old && state.data?.warnings.length));
		})
	);
	const staleCountries = $derived(staleWarnings(visibleCountries, (cc) => countries.get(cc)));

	// --- the places followed: what is in force there, matched in this browser as "near me" does ---------------
	let borders = $state.raw<Borders | null>(null);
	const placeCountries = $derived(places.map((p) => countriesNear(p, data.served)));
	$effect(() => {
		const wanted = new Set(placeCountries.flat());
		untrack(() => {
			for (const cc of wanted) void loadCountry(cc);
		});
	});
	// The country a followed place is in, from the simplified borders of the whole world: the page does not send the node of the
	// place's cell, so it must not ask for the borders of its area either (borderAreas.ts).
	$effect(() => {
		if (places.length && !borders)
			import('#lib/data/borders.json').then((m) => (borders = m.default as unknown as Borders));
	});
	// The country of the town whose card is open: the borders around it, since the card asks for the weather of its cell.
	const townBorders = new BordersAround();
	$effect(() => {
		if (townPicked && !borders) void townBorders.load(townPicked);
	});
	// The official warnings of the town whose card is open, for the card as the widget gives them (`cardWarnings`): those of the
	// countries around it, which the map has mostly read already; null while one of them is still read (the card then waits).
	const townCountries = $derived(townPicked ? countriesNear(townPicked, data.served) : []);
	$effect(() => {
		const wanted = townCountries;
		untrack(() => {
			for (const cc of wanted) void loadCountry(cc);
		});
	});
	const townWarnings = $derived.by((): CardWarnings | null => {
		const town = townPicked;
		if (!town) return null;
		const here = townCountries
			.flatMap((cc) => {
				const d = countries.get(cc)?.data;
				return d ? warningsAt(d, town).here : [];
			})
			.sort((a, b) => byLevelThenTime(warningRow(a.warning), warningRow(b.warning)));
		const around = borders ?? townBorders.of(town);
		const country = around ? countryAt(around, town) : undefined;
		let state: OfficialState;
		if (
			townCountries.length === 0 ||
			(here.length === 0 && (country === null || (country !== undefined && !data.served.includes(country))))
		)
			state = 'nosource';
		else if (here.length) state = 'warnings';
		else {
			const states = townCountries.map((cc) => countries.get(cc)?.status);
			if (states.includes('loading') || states.includes(undefined) || country === undefined) return null;
			state = states.includes('error') ? 'failed' : country ? noneHere(countries.get(country)) : 'none';
		}
		const credits = new Set(
			townCountries.flatMap((cc) => {
				const d = countries.get(cc)?.data;
				return d && here.some((h) => h.warning.cc === cc)
					? [...d.attributions, ...(d.disclaimer ? [d.disclaimer] : [])]
					: [];
			})
		);
		const after = country ? noneHere(countries.get(country)) : 'none';
		return cardWarnings(state, here, lang, towns.now, [...credits].join(' · ') || null, after);
	});
	const cards = $derived(
		places.map((p, i) => {
			const country = borders ? countryAt(borders, p) : undefined;
			const status = placeStatus(
				p,
				placeCountries[i].map((cc) => ({ cc, state: countries.get(cc) })),
				country,
				data.served
			);
			// Warnings from an old reading are never told without its time.
			const old = staleWarnings(placeCountries[i], (cc) => countries.get(cc)).find(
				(c) =>
					c.readAt != null &&
					(status.kind === 'here'
						? status.warnings.some((w) => w.cc === c.cc)
						: status.kind === 'country' && c.cc === country)
			);
			const line = placeLine(lang, status, now);
			return {
				p,
				status,
				line: old ? `${line} · ${tr('point.lastRead', { time: dateTimeWords(lang, old.readAt!) })}` : line
			};
		})
	);
	// "Nothing in force" and "no source" are not levels: they never take a level's colour.
	const cardClass = (s: PlaceStatus) =>
		s.kind === 'here' || s.kind === 'country'
			? `sev-${s.level ?? 'NONE'}`
			: s.kind === 'none' || s.kind === 'nosource'
				? s.kind
				: 'sev-NONE';

	// --- what the map shows, by kind -----------------------------------------------------------------------
	const levelKey = (l: Level | null) => l ?? 'NONE';
	const allRows = $derived.by(() => {
		const rows: { row: Row; placed: boolean; inView: boolean }[] = [];
		for (const h of hazards) {
			rows.push({ row: hazardRow(h), placed: true, inView: !view || pointInBox(view, h.lon, h.lat) });
		}
		for (const cc of visibleCountries) {
			const state = countries.get(cc);
			if (!state?.data) continue;
			for (const w of state.data.warnings) {
				const box = w.shape ? state.boxes?.get(w.shape) : undefined;
				rows.push({
					row: warningRow(w),
					placed: !!w.shape,
					inView: !view || !box || boxesOverlap(view, box)
				});
			}
		}
		return rows;
	});

	const categories = $derived.by(() => {
		const order = [
			'VIGILANCE',
			'EARTHQUAKE',
			'HURRICANE',
			'VOLCANO',
			'FLOOD',
			'TSUNAMI',
			'TORNADO',
			'WILDFIRE',
			'EXTREME_RAIN',
			'SOLAR_STORM'
		];
		const present = new Set(allRows.map((r) => r.row.category));
		present.add('VIGILANCE');
		return [...present].sort((a, b) => ((order.indexOf(a) + 100) % 100) - ((order.indexOf(b) + 100) % 100));
	});
	const categoryCount = (c: string) =>
		allRows.filter((r) => r.row.category === c && (worldScale || !r.placed || r.inView)).length;

	// --- what the map draws -------------------------------------------------------------------------
	const mapHazards = $derived(
		hazards.filter((h) => !hidden.has(h.category) && levels.has(levelKey(h.level)))
	);
	// The zones of every country read so far, not only of those in view: a move of the map then changes nothing in this list,
	// and the map (which draws them from `WARNINGS_MIN_ZOOM`, highest level on top) is sent a country's zones once. A zone that
	// did not change is the same object from one list to the next, and the list itself is the same when no zone changed.
	const NO_ZONES: FeatureCollection = { type: 'FeatureCollection', features: [] };
	const zoneParts = new Map<string, { data: WarningsData; shown: string; features: Feature[] }>();
	let zonesLast = NO_ZONES;
	const zones = $derived.by((): FeatureCollection => {
		if (hidden.has('VIGILANCE')) return NO_ZONES;
		const shown = [...levels].sort().join();
		const features: Feature[] = [];
		for (const [cc, state] of countries) {
			if (!state.data) continue;
			let part = zoneParts.get(cc);
			if (part?.data !== state.data || part.shown !== shown) {
				part = {
					data: state.data,
					shown,
					features: zoneFeatures(cc, state.data, (l) => levels.has(levelKey(l)), part?.features)
				};
				zoneParts.set(cc, part);
			}
			for (const f of part.features) features.push(f);
		}
		const last = zonesLast.features;
		if (features.length !== last.length || features.some((f, i) => f !== last[i]))
			zonesLast = { type: 'FeatureCollection', features };
		return zonesLast;
	});
	// The countries at world scale (A3), below the zoom the zones start from: each in the colour of its highest warning in force,
	// from the world's events the page already has. The borders (45 kB) are read once, as the page opens.
	let worldBorders = $state.raw<WorldBorders | null>(null);
	onMount(() => {
		import('#lib/data/world-borders.json')
			.then((m) => (worldBorders = m.default as unknown as WorldBorders))
			.catch(() => {
				// The map stays without tints: the zones still come when zoomed in.
			});
	});
	const tints = $derived.by((): FeatureCollection | null => {
		if (!worldBorders || travelOn || hidden.has('VIGILANCE')) return null;
		const levelsIn = countryLevels(world, (l) => levels.has(levelKey(l)));
		const missing = (world?.missing ?? []).map((m) => m.country);
		return tintFeatures(worldBorders, tintStates(Object.keys(worldBorders), levelsIn, data.served, missing));
	});
	const tintsShown = $derived(tints !== null && tints.features.length > 0 && zoom < WARNINGS_MIN_ZOOM);
	// The lightning's card stands over the radar's, or on a phone over the key of the countries when that one is at the foot.
	let radarCardH = $state(0);
	let tintsKeyH = $state(0);
	let lightningCardH = $state(0);
	const radarCardShown = $derived(radar.shown && !(radar.ruled && radar.none));
	const lightningLift = $derived(
		Math.max(
			radarCardShown ? radarCardH : 0,
			viewportWidth < 900 && tintsShown && !shell.layersOpen ? tintsKeyH : 0
		)
	);
	const tintsQuiet = $derived(tints?.features.some((f) => f.properties?.state === 'quiet') ?? false);
	const tintsNone = $derived(tints?.features.some((f) => f.properties?.state === 'none') ?? false);
	const mapSelected = $derived.by((): Selection | null => {
		if (!selection) return null;
		if (selection.kind === 'hazard') return { kind: 'hazard', id: selection.id };
		if (
			selection.kind === 'fire' ||
			selection.kind === 'tide' ||
			selection.kind === 'beach' ||
			selection.kind === 'skiArea'
		)
			return null;
		if (selection.kind === 'zone') return { kind: 'zone', key: `${selection.cc}|${selection.key}` };
		const w = countries
			.get(selection.cc)
			?.data?.warnings.find((x) => x.id === (selection as { id: string }).id);
		return w?.shape ? { kind: 'zone', key: `${selection.cc}|${w.shape}` } : null;
	});

	// --- selection and detail ---------------------------------------------------------------------------
	function showDrawerTop() {
		leaveSkiPistes();
		shell.showInDrawer();
		void tick().then(() => document.getElementById('home-context-body')?.scrollTo({ top: 0 }));
	}
	async function openAlertsInDrawer() {
		leaveSkiPistes();
		shell.showInDrawer();
		await tick();
		const behavior: ScrollBehavior = matchMedia('(prefers-reduced-motion: reduce)').matches
			? 'auto'
			: 'smooth';
		document
			.querySelector('[data-testid="drawer-viewport-alerts"]')
			?.scrollIntoView({ block: 'start', behavior });
	}

	function onMapSelect(s: Selection) {
		if (s.kind === 'route-stop') {
			route.selectedSampleIndex = s.index;
			const ws = route.displayedSamples[s.index];
			if (ws) showRouteAtTime(ws.t);
			showDrawerTop();
			return;
		}
		if (travelOn && s.kind === 'zone') {
			trips.picked = s.key;
			townPicked = null;
			return;
		}
		if (s.kind === 'spot') {
			// A beach of the list open stays of that list; another one is on its own.
			if (sea.group && !sea.group.ids.includes(s.id)) sea.group = null;
			void openSpot(s.id);
			return;
		}
		if (s.kind === 'spots') {
			void openGroup(s);
			return;
		}
		if (s.kind === 'beach') {
			townPicked = null;
			sea.leave();
			trips.picked = null;
			selection = { kind: 'beach', id: s.id };
			shell.closeLayers();
			return;
		}
		if (s.kind === 'skiArea') {
			townPicked = null;
			sea.leave();
			trips.picked = null;
			selection = { kind: 'skiArea', id: s.id };
			shell.closeLayers();
			return;
		}
		townPicked = null;
		if (s.kind === 'hazard') selection = { kind: 'hazard', id: s.id };
		else if (s.kind === 'fire') selection = { ...s, cellDeg: fireLevelNow.cellDeg };
		else if (s.kind === 'tide') selection = { kind: 'tide', lon: s.lon, lat: s.lat, name: s.name };
		else if (s.kind === 'zone') {
			const [cc, key] = [s.key.slice(0, 2), s.key.slice(3)];
			const inZone = countries.get(cc)?.data?.warnings.filter((w) => w.shape === key) ?? [];
			selection = inZone.length === 1 ? { kind: 'warning', cc, id: inZone[0].id } : { kind: 'zone', cc, key };
		}
		showDrawerTop();
	}

	function pick(row: Row) {
		leaveSkiPistes();
		townPicked = null;
		if (row.kind === 'hazard') {
			selection = { kind: 'hazard', id: row.hazard.id };
			mapView?.show([row.hazard.lon, row.hazard.lat]);
		} else {
			selection = { kind: 'warning', cc: row.warning.cc, id: row.warning.id };
			const box = row.warning.shape
				? countries.get(row.warning.cc)?.boxes?.get(row.warning.shape)
				: undefined;
			if (box) mapView?.show(box);
		}
		showDrawerTop();
	}

	$effect(() => {
		const s = selection;
		if (s?.kind !== 'warning') return;
		const key = `${s.cc}/${s.id}`;
		if (detail?.key === key) return;
		detail = { key, status: 'loading' };
		fetch(`/data/warning/${s.cc}/${encodeURIComponent(s.id)}.json`)
			.then((r) => (r.ok ? r.json() : Promise.reject(r.status)))
			.then((value: WarningDetail) => {
				if (detail?.key === key) detail = { key, status: 'ok', value };
			})
			.catch(() => {
				if (detail?.key === key) detail = { key, status: 'error' };
			});
	});

	const selectedHazard = $derived(
		selection?.kind === 'hazard' ? hazards.find((h) => h.id === (selection as { id: string }).id) : undefined
	);
	// The forecast of a selected storm or tsunami: drawn on the map, told in the panel.
	let forecast = $state<{ id: string; status: 'loading' | 'ok' | 'error'; value?: HazardForecast } | null>(
		null
	);
	async function loadForecast(id: string) {
		forecast = { id, status: 'loading' };
		try {
			const response = await fetch(`/data/forecast/${encodeURIComponent(id)}.json`);
			if (!response.ok) throw new Error(String(response.status));
			const value = (await response.json()) as HazardForecast;
			if (forecast?.id !== id) return;
			forecast = { id, status: 'ok', value };
			if (value.bbox) mapView?.show(grow(value.bbox, 0.1), 6);
		} catch {
			if (forecast?.id === id) forecast = { id, status: 'error' };
		}
	}
	$effect(() => {
		const h = selectedHazard;
		untrack(() => {
			if (!h?.hasForecast) forecast = null;
			else if (forecast?.id !== h.id) void loadForecast(h.id);
		});
	});

	const zoneWarnings = $derived.by(() => {
		const s = selection;
		if (s?.kind !== 'zone') return [];
		return (countries.get(s.cc)?.data?.warnings ?? [])
			.filter((w) => w.shape === s.key)
			.map(warningRow)
			.sort(byLevelThenTime);
	});
	const selectedWarning = $derived.by(() => {
		const s = selection;
		if (s?.kind !== 'warning') return undefined;
		return countries.get(s.cc)?.data?.warnings.find((w) => w.id === s.id);
	});
	const sameArea = $derived.by(() => {
		const w = selectedWarning;
		if (!w?.area) return [];
		return (countries.get(w.cc)?.data?.warnings ?? [])
			.filter((o) => o.id !== w.id && o.area === w.area)
			.map(warningRow)
			.sort(byLevelThenTime);
	});

	// --- shortcuts ----------------------------------------------------------------------------------------
	const VIEWS: { key: Key; box: Box }[] = [
		{ key: 'views.world', box: [-170, -58, 190, 75] },
		{ key: 'views.europe', box: [-25, 34, 45, 71] },
		{ key: 'views.france', box: [-5.5, 41.2, 9.8, 51.3] },
		{ key: 'views.usa', box: [-125, 24, -66, 50] },
		{ key: 'views.westPacific', box: [110, -48, 180, 40] }
	];

	// The countries whose warnings the page shows: on the map, in an event unfolded, on the cards of the places.
	const openedCountry = $derived(
		world?.events.find((e) => e.id === opened && e.kind === 'warnings')?.country ?? null
	);
	const shownCountries = $derived([
		...new Set([...visibleCountries, ...placeCountries.flat(), ...(openedCountry ? [openedCountry] : [])])
	]);
	const credits = $derived.by(() => {
		const set = new Set<string>();
		for (const part of (hazardsAttribution ?? '').split(' | ')) if (part) set.add(part);
		for (const cc of shownCountries) for (const a of countries.get(cc)?.data?.attributions ?? []) set.add(a);
		for (const e of [...pointRows, ...(unfold ? weak : [])]) if (e.attribution) set.add(e.attribution);
		return [...set];
	});
	const selectedHasFireNear = $derived(selectedHazard?.nearPlaces?.some((p) => p.kind === 'fire') ?? false);
	const anyHazardHasFireNear = $derived(hazards.some((h) => h.nearPlaces?.some((p) => p.kind === 'fire')));
	const disclaimers = $derived([
		...new Set(
			[
				...shownCountries.map((cc) => countries.get(cc)?.data?.disclaimer),
				world?.disclaimer,
				anyHazardHasFireNear ? hazardsDisclaimer : null
			].filter(Boolean)
		)
	] as string[]);

	/** The credit of the weather of a summit, asked in the card of a ski area. */
	let summitCredit = $state<string | null>(null);
	const allCredits = $derived.by(() => {
		const list: (string | null | undefined)[] = [...credits];
		if (hereOn) {
			if (hereState.w) list.push(...pointCredits(hereState.w));
			if (hereState.tideShown?.attribution) list.push(hereState.tideShown.attribution);
			if (hereState.skyCredit) list.push(hereState.skyCredit);
			if (hereState.drought?.attribution) list.push(hereState.drought.attribution);
			if (hereState.catnat?.attribution) list.push(hereState.catnat.attribution);
			if (hereState.avalancheSummary?.attribution) list.push(hereState.avalancheSummary.attribution);
			if (hereState.climate?.attribution) list.push(hereState.climate.attribution);
			if (hereState.pollens?.attribution) list.push(hereState.pollens.attribution);
			if (hereState.sargassum?.attribution) list.push(hereState.sargassum.attribution);
			if (hereState.nearestMeasured?.attribution) list.push(hereState.nearestMeasured.attribution);
			if (hereState.withSurf && hereState.surfNear.length && hereState.surfAll?.value?.attribution)
				list.push(hereState.surfAll.value.attribution);
		}
		if (seaOn && sea.overview?.attribution) list.push(sea.overview.attribution);
		if (skyOn) {
			if (sky.aurora?.attribution) list.push(sky.aurora.attribution);
			if (sky.oval?.attribution) list.push(sky.oval.attribution);
		}
		if (travelOn && trips.attribution) list.push(trips.attribution);
		if (!othersBack && showFires && fireFirst?.attribution) list.push(fireFirst.attribution);
		if (towns.on) list.push(...towns.attributions);
		if (tides.on && tides.attribution) list.push(tides.attribution);
		list.push(...tideField.attributions);
		if (sargassum.attribution) list.push(sargassum.attribution);
		if (!othersBack && observedRain.on && observedRain.data?.attribution)
			list.push(observedRain.data.attribution);
		if (!othersBack && rainField.on && rainField.field?.attribution) list.push(rainField.field.attribution);
		if (!othersBack && flow.on && flow.field?.attribution) list.push(flow.field.attribution);
		if (!othersBack && wind.on && wind.data?.attribution) list.push(wind.data.attribution);
		if (!othersBack && radar.open && radar.covered && radar.data?.attribution)
			list.push(radar.data.attribution);
		if (!othersBack && radar.open && radar.covered && radar.nowcastAttribution)
			list.push(radar.nowcastAttribution);
		if (!othersBack) for (const credit of radar.otherAttributions) list.push(credit);
		if (!othersBack && lightning.attribution) list.push(lightning.attribution);
		if (ign.on) list.push(tr('relief.credit'));
		if (ign.photo) list.push(tr('photo.credit'));
		if (ign.details) list.push(tr('details.credit'));
		if (routeOn && route.plan?.attribution) list.push(route.plan.attribution);
		if (routeOn && route.weather) {
			for (const c of route.weather.attributions) list.push(c);
		}
		if (routeOn && route.profile === 'foot' && route.slopesLayerOn)
			list.push(tr('route.hiking.slopesCredit'));
		if (routeOn && route.profile === 'foot' && route.sheltersLayerOn && route.shelters?.attribution)
			list.push(route.shelters.attribution);
		if (routeOn && route.profile === 'foot' && route.terrain10mOn && route.terrain10m?.attribution)
			list.push(route.terrain10m.attribution);
		if (beachFlagsOn && beachesMap?.attribution) list.push(beachesMap.attribution);
		if (skiOn && skiSummary?.attribution) list.push(skiSummary.attribution);
		if (skiPistesSession?.status === 'ok' && skiPistesSession.data?.attribution)
			list.push(skiPistesSession.data.attribution);
		if (skiPistesSession?.status === 'ok')
			list.push(skiPistesSession.topWeather?.attribution, skiPistesSession.footWeather?.attribution);
		if (skiTerrain3d) list.push(IGN_RELIEF_ATTRIBUTION);
		if (selection?.kind === 'skiArea') list.push(summitCredit);
		if (!othersBack && clouds.on) list.push(clouds.field?.attribution);
		return list;
	});
	const allDisclaimers = $derived(
		[
			...disclaimers,
			hereOn && hereState.hasFireNear ? hazardsDisclaimer : null,
			showFires ? fireFirst?.disclaimer : null,
			beachFlagsOn ? beachesMap?.note : null,
			skiOn ? tr('ski.disclaimer') : null,
			skiPistesSession?.status === 'ok' ? tr('ski.pistes.disclaimer') : null
		].filter(Boolean) as string[]
	);
	const missingSourcesText = $derived(
		world?.missing.length
			? tr('point.missing', {
					sources: [
						...new Set(
							world.missing.map((m) =>
								m.country
									? `${sourceName(lang, m.source)} (${countryName(lang, m.country)})`
									: sourceName(lang, m.source)
							)
						)
					].join(', ')
				})
			: null
	);
	const viewportAlertCounts = $derived.by((): AlertBadgeCounts => {
		const counts: AlertBadgeCounts = { RED: 0, ORANGE: 0, YELLOW: 0 };
		const countLevel = (l: Level | null) => {
			if (l === 'RED') counts.RED++;
			else if (l === 'ORANGE') counts.ORANGE++;
			else if (l === 'YELLOW') counts.YELLOW++;
		};
		if (worldScale || !view) {
			if (world) {
				return {
					RED: world.counts.RED,
					ORANGE: world.counts.ORANGE,
					YELLOW: world.counts.YELLOW
				};
			}
			for (const h of hazards) countLevel(h.level);
			return counts;
		}
		const loadedWarningCountries = new Set<string>();
		for (const cc of visibleCountries) {
			const state = countries.get(cc);
			if (state?.status !== 'ok' || !state.data) continue;
			loadedWarningCountries.add(cc);
			for (const w of state.data.warnings) {
				const box = w.shape ? state.boxes?.get(w.shape) : undefined;
				if (!box || boxesOverlap(view, box)) countLevel(w.level);
			}
		}
		if (world) {
			for (const e of zoneEvents) {
				if (e.kind === 'warnings' && e.country && loadedWarningCountries.has(e.country)) continue;
				countLevel(e.level);
			}
		} else {
			for (const h of hazards) {
				if (pointInBox(view, h.lon, h.lat)) countLevel(h.level);
			}
		}
		return counts;
	});
	const drawerModes = $derived<Record<HomeModeKey, boolean>>({
		here: hereOn,
		sea: seaOn,
		sky: skyOn,
		travel: travelOn,
		route: routeOn
	});
	// The clouds draw themselves: held back, they keep their switch and stop drawing.
	$effect(() => {
		clouds.retired = mapBack;
	});
	/**
	 * A button of the dock while its layer is held back for the tides: on but not drawn, the button is not lit, and a touch brings
	 * the layers back instead of turning this one off. Off, the touch turns it on, which brings them back too (below).
	 */
	function broughtBack(on: boolean): boolean {
		if (!othersBack || !on) return false;
		keepOthers(true);
		return true;
	}
	// The layers the tides hold back that the visitor has on. One more while the tides are drawn: they are asked for, and all
	// come back, as by the button. An alert opened from the lists: they come back too, for these tides only.
	const heldLayers = $derived(
		[showFires, beachesOn, beachFlagsOn, skiOn, radar.open, observedRain.on].filter(Boolean).length +
			[rainField.on, flow.on, wind.on, clouds.on, lightning.on].filter(Boolean).length
	);
	let heldBefore = Infinity;
	$effect(() => {
		const count = heldLayers;
		untrack(() => {
			if (askedBack(tides.on, heldBefore, count)) keepOthers(true);
			heldBefore = count;
		});
	});
	$effect(() => {
		if (selection && selection.kind !== 'tide') untrack(() => (othersForNow = tides.on));
	});
	const quickDockItems = $derived<QuickLayerItem[]>([
		{
			id: 'weather',
			labelKey: 'frame.family.weather',
			icon: 'weather',
			active: towns.on,
			onclick: () => (towns.on = !towns.on)
		},
		{
			id: 'rain',
			labelKey: 'frame.rainTitle',
			icon: 'rain',
			active: (radar.open || rainField.on) && !othersBack,
			onclick: () => {
				const was = radar.open || rainField.on;
				if (broughtBack(was)) return;
				radar.open = !was;
				rainField.on = !was;
			}
		},
		{
			id: 'wind',
			labelKey: 'frame.windTitle',
			icon: 'wind',
			active: (flow.on || wind.on) && !othersBack,
			onclick: () => {
				if (!broughtBack(flow.on || wind.on)) flow.on = !flow.on;
			}
		},
		{
			id: 'beaches',
			labelKey: 'nav.sea',
			icon: 'beaches',
			// Opens (or leaves) the sea mode: its spots' pins are on the map in it and its panel holds the tides. Lit while the
			// mode is open only; the pins and the flags kept from the layers' panel have their own rows there.
			active: seaOn,
			onclick: pickSea
		},
		{
			id: 'ski',
			labelKey: 'calques.mountainGroup',
			icon: 'ski',
			active: skiOn && !othersBack,
			onclick: () => {
				if (!broughtBack(skiOn)) setSkiAreas(!skiOn);
			}
		},
		{
			id: 'route',
			labelKey: 'frame.family.route',
			icon: 'route',
			active: routeOn,
			onclick: pickRoute
		},
		{
			id: 'sky',
			labelKey: 'frame.family.sky',
			icon: 'sky',
			active: skyOn,
			onclick: pickSky
		}
	]);
	const hasRightDetail = $derived(
		Boolean(
			townPicked ||
			(spotsOn && (sea.chosenSpot || sea.groupPins.length)) ||
			(travelOn && trips.picked) ||
			skiPistesSession ||
			(selection?.kind === 'beach' && selectedBeach) ||
			(selection?.kind === 'skiArea' && selectedSkiArea)
		)
	);
	/** The greeting is in view: it steps aside while something is chosen on the map. */
	const greeting = $derived(
		welcome &&
			!(hasRightDetail || held || selection || hereOn || seaOn || skyOn || travelOn || routeOn) &&
			!(shell.pureMap || shell.layersOpen)
	);
	const hasDetailCard = $derived(
		!shell.pureMap &&
			Boolean(
				townPicked ||
				(spotsOn && (sea.chosen || sea.groupPins.length)) ||
				(travelOn && trips.picked) ||
				skiPistesSession ||
				selection
			)
	);
	function closeDetailCard() {
		if (skiPistesSession) closeSkiPistes();
		else if (townPicked) closeTown();
		else if (spotsOn && sea.chosen) closeSpot();
		else if (spotsOn && sea.group) closeGroup();
		else if (travelOn && trips.picked) trips.picked = null;
		else if (selection) selection = null;
	}
	function onWindowKeyDown(e: KeyboardEvent) {
		const target = e.target as HTMLElement | null;
		const isTyping =
			target?.matches('input, textarea, select, [contenteditable="true"]') || target?.isContentEditable;
		if (e.key === 'Escape') {
			if (shell.handleEscape(hasDetailCard, closeDetailCard)) e.preventDefault();
			return;
		}
		if (isTyping || e.ctrlKey || e.metaKey || e.altKey) return;
		if (e.key === 'f' || e.key === 'F') {
			e.preventDefault();
			shell.togglePureMap();
			return;
		}
		if (e.key === ' ' && rulerShown) {
			const active = document.activeElement as HTMLElement | null;
			if (
				active === document.body ||
				active?.matches('.mapwrap canvas') ||
				active?.classList.contains('app-viewport')
			) {
				e.preventDefault();
				moment.toggle();
			}
			return;
		}
		if (
			(e.key === 'ArrowLeft' || e.key === 'ArrowRight') &&
			rulerShown &&
			(target === document.body || target?.matches('.mapwrap canvas'))
		) {
			e.preventDefault();
			moment.pause();
			moment.step(e.key === 'ArrowRight' ? 1 : -1);
		}
	}

	onMount(() => {
		if (!world) void loadWorld();
		void loadPlaces();
		const tick = setInterval(() => (now = Math.floor(Date.now() / 1000)), 60_000);
		// Only while the tab is on screen; back from the background, the list is asked at once if it is a minute old.
		const refresh = async () => {
			try {
				const value = await fetchHazards();
				// Without a network, the last copy of the service worker, of any age: past the bound it is no reading.
				if (!keptOnFailure(value.freshAt, Date.now(), HAZARDS_STALE_MS)) throw new Error('old copy');
				hazards = value.items;
				hazardsAttribution = value.attribution;
				hazardsDisclaimer = value.disclaimer;
				hazardsGenerated = value.generated;
				hazardsStale = value.stale;
				hazardsFresh.value = value.freshAt;
				hazardsDown = false;
			} catch {
				// Not read again: the list on show stays, said old, while under the bound; past it, it leaves and the page says
				// that the API does not answer. The next refresh tries again.
				if (keptOnFailure(hazardsFresh.value, Date.now(), HAZARDS_STALE_MS)) hazardsStale = true;
				else {
					hazards = [];
					hazardsAttribution = null;
					hazardsDown = true;
				}
			}
			// Those of the places followed and of the town on show too, wherever the map looks.
			for (const cc of new Set([...visibleCountries, ...placeCountries.flat(), ...townCountries]))
				void loadCountry(cc);
		};
		const stopRefresh = pollWhileVisible(refresh, 60_000);
		// A page the browser kept, opened without a network: its list is not left a minute as if it had just been read.
		const readAt = hazardsFresh.value;
		if (readAt != null && due(readAt + REREAD_MS, Date.now()) && !document.hidden) void refresh();
		return () => {
			clearInterval(tick);
			stopRefresh();
		};
	});
</script>

<Seo title={tr('home.title')} description={tr('home.description')} />
{#snippet rainBadges()}
	{#if observedRain.on && observedRain.activeFrame}
		<div class="rf-badge" role="status" data-testid="observed-rain-badge">
			<span class="eyebrow">
				{tr('observedRain.badge', {
					time: radarTime(lang, observedRain.activeFrame.timeUtc)
				})}
			</span>
			<span class="rf-badge-note">
				{#if observedRainMeta.km !== null && observedRainMeta.delay !== null}
					{tr('observedRain.notRadarShort', {
						km: observedRainMeta.km,
						delay: observedRainMeta.delay
					})}
				{:else}
					{tr('observedRain.notRadarShortPlain')}
				{/if}
			</span>
		</div>
	{/if}
	{#if rainField.on && rainField.active}
		<div class="rf-badge" role="status" data-testid="rain-field-badge">
			<span class="eyebrow">
				{tr(rainField.badgeKey, {
					model: rainField.active.level.model,
					lead: rainField.active.frame.leadHours,
					time: windTime(lang, rainField.active.frame.validUtc)
				})}
			</span>
			<span class="rf-badge-note">{tr('rainField.notRadarShort')}</span>
		</div>
	{/if}
{/snippet}

<svelte:window bind:innerWidth={viewportWidth} onkeydown={onWindowKeyDown} />

<!-- What the site is, for search engines: a WebSite in schema.org terms. -->
<svelte:head>
	{@html `<script type="application/ld+json">${JSON.stringify({
		'@context': 'https://schema.org',
		'@type': 'WebSite',
		name: 'Vigie',
		url: `${data.origin}/`,
		description: tr('home.description'),
		inLanguage: lang
	}).replace(/</g, '\\u003c')}</script>`}
</svelte:head>

{#snippet eventItem(e: WorldEvent)}
	<li>
		<button
			type="button"
			class="event sev-{e.level ?? 'NONE'}"
			aria-expanded={opened === e.id}
			onclick={() => toggleEvent(e)}
		>
			<span class="t">{eventTitle(lang, e, hazards)}</span>
			<span class="m">
				{e.level ? t(lang, `level.${e.level}` as Key) : t(lang, 'level.none')}
				{#if e.end && e.end > now}· {untilPhrase(lang, e.end, now)}{/if}
				<!-- The hazards' sources by name (GDACS, USGS…); the warnings' sources are credited below. -->
				{#if e.kind !== 'warnings' && e.sources.length}· {e.sources.join(', ')}{/if}
			</span>
		</button>
		{#if opened === e.id}
			{@const rows = originRows(e)}
			{@const served = e.kind === 'warnings' && !!e.country && data.served.includes(e.country)}
			{@const state = served ? countries.get(e.country ?? '') : undefined}
			<div class="origin">
				{#if rows.length}
					<p class="small muted">
						{tr(e.kind === 'warnings' ? 'point.origin' : 'point.originHazards', { n: rows.length })}
					</p>
					<div class="list">
						{#each rows as row (row.key)}<AlertRow {lang} {row} {now} onpick={pick} />{/each}
					</div>
				{:else if e.kind !== 'warnings'}
					<p class="hint">{tr('point.noHazard')}</p>
				{:else if !served || state?.status === 'error'}
					<p class="hint">
						{e.country
							? tr('list.failedWarnings', { countries: countryName(lang, e.country) })
							: tr('list.failedWarningsHere')}
					</p>
				{:else if !state?.data}
					<p class="hint">
						{e.country
							? tr('list.loadingWarnings', { countries: countryName(lang, e.country) })
							: tr('list.loadingWarningsHere')}
					</p>
				{:else}
					<p class="hint">{tr('point.changed')}</p>
				{/if}
				<div class="links">
					{#if e.bbox}
						<button type="button" class="btn quiet" onclick={() => e.bbox && mapView?.show(e.bbox, 6)}
							>{tr('point.show')}</button
						>
					{/if}
					{#if served && e.country}
						<a href="/country/{e.country.toLowerCase()}">{countryName(lang, e.country)}</a>
					{/if}
				</div>
			</div>
		{/if}
	</li>
{/snippet}

<div
	class="app-viewport"
	class:pure={shell.pureMap}
	class:drawer-open={shell.drawerOpen}
	class:timeline-open={timelineVisible && shell.timelineOpen}
	class:greeting
	class:ski-view={skiView}
	class:top-wrapped={!shell.pureMap && topBarHeight > 56}
	style:--map-foot={mapFootCss}
	style:--top-bar-h={topBarHeight > 0 ? `${topBarHeight}px` : undefined}
>
	{#if !greeting}<h1 id="home-title" class="visually-hidden">{tr('home.localTitle')}</h1>{/if}
	<!-- A route being drawn is kept nowhere: the page does not renew itself meanwhile. -->
	<div
		class="mapwrap"
		data-in-use={routeOn || held ? '' : undefined}
		data-playing={moment.playing ? '' : undefined}
		bind:this={mapwrap}
	>
		<MapView
			bind:this={mapView}
			{lang}
			frame={start ? null : (visitor?.box ?? null)}
			cover={welcomeCover}
			{start}
			hazards={mapBack ? [] : mapHazards}
			zones={mapBack ? NO_ZONES : travelOn ? trips.zones : zones}
			zonesFrom={travelOn ? 0 : WARNINGS_MIN_ZOOM}
			countries={mapBack ? null : tints}
			aurora={skyOn ? (sky.oval?.features ?? null) : null}
			selected={spotsOn && sea.chosen
				? { kind: 'spot', id: sea.chosen }
				: travelOn
					? trips.picked
						? { kind: 'zone', key: trips.picked }
						: null
					: mapSelected}
			pins={spotsOn && !skiView ? spotPins : null}
			beachPins={mapBack ? null : beachPins}
			skiPins={mapBack ? null : skiPins}
			skiPistes={othersBack ? null : skiPistesGeoJson}
			skiLifts={othersBack ? null : skiLiftsGeoJson}
			{skiTerrain3d}
			skiRuns={skiPistesSession?.data?.pistes ?? null}
			{skiCover}
			onskipiste={(id) => (skiSelectedPisteId = id)}
			forecast={forecast?.status === 'ok' ? forecast.value?.features : null}
			fires={mapBack ? null : fires}
			tides={tides.features}
			{tideField}
			sargassum={sargassum.pins(lang)}
			radar={mapBack ? null : radar.onMap(tr(radar.creditKey), (area) => tr(radarCreditKey(area)))}
			lightning={mapBack || lightningPast ? null : lightning.features}
			lightningCredit={tr('lightning.credit')}
			rainField={mapBack ? null : rainField.onMap(tr('rainField.credit'))}
			rainWarm={rainField.warm}
			onrainmissing={() => rainField.missing()}
			{clouds}
			observedRain={mapBack ? null : observedRain.onMap(tr('observedRain.credit'))}
			relief={skiView ? null : ign.reliefOnMap(tr('relief.credit'))}
			photo={skiView ? null : ign.photoOnMap(tr('photo.credit'))}
			details={skiView
				? null
				: ign.detailsOnMap(tr('details.credit'), {
						chairlift: tr('details.chairlift'),
						gondola: tr('details.gondola'),
						other: tr('details.lift')
					})}
			wind={wind.data && !mapBack ? { points: wind.data.points, unit: wind.unit } : null}
			flow={mapBack ? null : flow.grids}
			towns={quietTowns || skiView ? null : townPills}
			ontown={quietTowns ? undefined : onBaseMapTownPick}
			ontowns={(list) => (towns.towns = list)}
			townPlaces={towns.places}
			ontownhover={onTownHover}
			ontownpick={onTownPick}
			place={hereOn ? hereState.mapPlace : null}
			routeLine={routeOn ? route.routeLine : null}
			routeStops={routeOn ? route.routeStops : null}
			hikingSlopes={routeOn && route.profile === 'foot' && route.slopesLayerOn
				? { credit: tr('route.hiking.slopesCredit') }
				: null}
			routeShelters={routeOn ? route.routeSheltersGeoJson : null}
			routeBailoutLine={routeOn ? route.routeBailoutLineGeoJson : null}
			onpick={routeOn && route.pickWaypointIndex !== null
				? (at) => route.pickWaypointOnMap(at)
				: skyOn
					? skyAt
					: hereOn && !herePlace
						? (at) => setHere(at, null)
						: undefined}
			globe
			onselect={onMapSelect}
			onhold={routeOn ? undefined : holdPoint}
			kept={routeOn || travelOn ? null : keptPins}
			onkeptpick={(p) => setHere(p, p.name)}
			onmoving={(v, z) => rainField.moving(v, levelZoom(z, viewportWidth))}
			onmove={(v, z) => {
				view = v;
				zoom = z;
				showHere();
				showSea();
			}}
		/>
		{#if held}
			{#key held}<HoldSheet
					{lang}
					at={held.at}
					name={held.name}
					account={signedIn}
					inAccount={accountKept.some((k) => sameKeptSpot(k, held!.at))}
					radiusKm={HERE_KM}
					onopen={(at, name) => {
						held = null;
						setHere(at, name);
					}}
					onkept={() => void loadPlaces()}
					onclose={() => (held = null)}
				/>{/key}
		{/if}

		{#if !shell.pureMap}
			{#if othersBack}
				<!-- the radar is held back while the tides are drawn: its card with it -->
			{:else if RadarCard}
				<RadarCard {lang} {radar} bind:height={radarCardH} />
			{:else if radar.shown && !(radar.ruled && radar.none)}
				<div class="card-wait radar-wait"><LazyNote code={lazy.radarCard} {lang} /></div>
			{/if}

			{#if LightningCard && !othersBack}
				<LightningCard
					{lang}
					{lightning}
					{view}
					{dark}
					past={lightningPast}
					lift={lightningLift}
					bind:height={lightningCardH}
				/>
			{/if}

			{#if tintsShown && !othersBack && !shell.layersOpen}
				<div bind:offsetHeight={tintsKeyH} class="tints-key" data-testid="country-tints-key">
					<p class="eyebrow">{tr('map.tints.title')}</p>
					<ul>
						{#each ['RED', 'ORANGE', 'YELLOW'] as const as level (level)}
							<li>
								<span class="swatch" style:background="var(--sev-{level.toLowerCase()})"></span>{tr(
									`level.${level}`
								)}
							</li>
						{/each}
						{#if tintsQuiet}<li><span class="swatch quiet"></span>{tr('card.nothing')}</li>{/if}
						{#if tintsNone}<li><span class="swatch none"></span>{tr('card.noSource')}</li>{/if}
					</ul>
				</div>
			{/if}

			{#if rainBadgesShown}
				<div
					class="map-badges"
					class:above-radar={radar.shown && !(radar.ruled && radar.none)}
					class:above-tints={tintsShown &&
						!shell.layersOpen &&
						!(radar.shown && !(radar.ruled && radar.none))}
					style:bottom={lightning.on && !othersBack && viewportWidth < 900 && lightningCardH
						? `calc(var(--radar-bottom) + ${lightningCardH + (lightningLift ? lightningLift + 8 : 0) + 8}px)`
						: null}
				>
					{@render rainBadges()}
				</div>
			{/if}

			{#if townHover && townHoverWeather}
				{#if TownTip}
					<TownTip
						{lang}
						name={townHover.town.name}
						placeKind={townHover.town.kind ?? null}
						said={placeSaid(lang, towns.stateNow(townHover.town))}
						weather={townHoverWeather}
						now={towns.now}
						{dark}
						left={townHover.left}
						top={townHover.top}
						above={townHover.above}
					/>
				{:else}
					<LazyNote code={lazy.townTip} {lang} quiet />
				{/if}
			{/if}

			{#if travelOn && trips.picked}
				{#if TravelCard}
					<TravelCard {lang} {trips} onclose={() => (trips.picked = null)} />
				{:else}
					<div class="card-wait town-wait"><LazyNote code={lazy.travelCard} {lang} /></div>
				{/if}
			{/if}

			{#if spotsOn && sea.chosenSpot}
				<div class="bubble-slot" bind:this={bubbleBox}>
					{#if SpotBubble}
						{#key sea.chosenSpot.id}
							<SpotBubble
								{lang}
								spot={sea.chosenSpot}
								surf={sea.chosenSurf}
								activity={sea.active}
								unit={sea.choice.unit}
								onpick={(id) => sea.choose(id)}
								onclose={closeSpot}
							/>
						{/key}
					{:else}
						<div class="card-wait">
							<LazyNote
								code={lazy.spotBubble}
								{lang}
								warm={() => sea.chosenSpot && warmSpot(sea.chosenSpot)}
							/>
						</div>
					{/if}
				</div>
			{:else if spotsOn && sea.group && sea.groupPins.length && !townPicked}
				<div class="bubble-slot" bind:this={bubbleBox}>
					{#if GroupCard}
						<GroupCard
							{lang}
							kind={beachCount(lang, sea.groupPins.length)}
							title={sea.group.name}
							rows={groupRows}
							more={sea.groupCommune
								? {
										href: communePath(sea.groupCommune.id),
										text: communeText(lang, 'ofCommune', { of: ofCommune(lang, sea.groupCommune.name) })
									}
								: null}
							closeLabel={seaText(lang, 'group.close')}
							onpick={openRow}
							onclose={closeGroup}
						/>
					{:else}
						<div class="card-wait"><LazyNote code={lazy.groupCard} {lang} /></div>
					{/if}
				</div>
			{/if}

			{#if townPicked}
				{#if TownCard}
					<TownCard
						{lang}
						name={townPicked.name}
						lat={townPicked.lat}
						lon={townPicked.lon}
						kind={townPicked.kind ?? null}
						placeId={townPicked.placeId ?? null}
						turns={towns.turns(townPicked)}
						said={townPicked.kind === 'ski_area' ? placeSaid(lang, towns.stateNow(townPicked)) : null}
						{dark}
						warnings={townWarnings}
						staleWarnings={townWarnings?.vigilances.length
							? staleWarnings(townCountries, (cc) => countries.get(cc))
							: []}
						pistes={townPistes}
						onpistes={(area) => void openSkiPistes(area)}
						onopen={townPicked.own ? () => townPicked && openKept(townPicked) : undefined}
						onclose={closeTown}
					/>
				{:else}
					<div class="card-wait town-wait">
						<LazyNote
							code={lazy.townCard}
							{lang}
							warm={() => townPicked && warmTownCard(townPicked, towns.turns(townPicked) !== null)}
						/>
					</div>
				{/if}
			{/if}

			{#if skiPistesSession}
				<div class="poi-card-slot poi-card-solid">
					{#if skiPistesSession.status === 'loading'}
						<p class="muted small">{tr('ski.pistes.loading')}</p>
					{:else if skiPistesSession.status === 'outside'}
						<p class="muted small">{tr('ski.pistes.outside')}</p>
						<button type="button" class="link-btn" onclick={closeSkiPistes}>{tr('shell.close')}</button>
					{:else if skiPistesSession.status === 'error' || !skiPistesSession.data}
						<p class="muted small">{tr('ski.pistes.failed')}</p>
						<button type="button" class="link-btn" onclick={closeSkiPistes}>{tr('shell.close')}</button>
					{:else if SkiPistesPanel}
						<SkiPistesPanel
							{lang}
							area={skiPistesSession.data}
							evaluations={skiEvaluations}
							days={skiForecastDays}
							selectedDayIdx={skiSelectedDayIdx}
							selectedHour={skiSelectedHour}
							colorMode={skiColorMode}
							skierLevel={skiLevel}
							waitMin={skiWaitMin}
							selectedPisteId={skiSelectedPisteId}
							terrain3d={skiTerrain3d}
							hasWeather={skiActiveDay !== null}
							weatherAttribution={skiPistesSession.topWeather?.attribution ??
								skiPistesSession.footWeather?.attribution ??
								null}
							onselectday={(idx) => (skiSelectedDayIdx = idx)}
							onselecthour={(h) => (skiSelectedHour = h)}
							oncolormode={(m) => (skiColorMode = m)}
							onlevel={(lvl) => (skiLevel = lvl)}
							onwait={(w) => (skiWaitMin = w)}
							onselectpiste={(id) => (skiSelectedPisteId = id)}
							ontoggle3d={() => (skiTerrain3d = !skiTerrain3d)}
							onclose={closeSkiPistes}
						/>
					{:else}
						<LazyNote code={lazy.skiPistesPanel} {lang} />
					{/if}
				</div>
			{:else if selection?.kind === 'beach' && selectedBeach}
				<div class="poi-card-slot">
					{#if BeachCard}
						<BeachCard
							{lang}
							beach={selectedBeach}
							seaSpots={sea.overview?.spots ?? null}
							attribution={beachesMap?.attribution}
							note={beachesMap?.note}
							onclose={() => (selection = null)}
						/>
					{:else}
						<LazyNote code={lazy.beachCard} {lang} />
					{/if}
				</div>
			{:else if selection?.kind === 'skiArea' && selectedSkiArea}
				<div class="poi-card-slot">
					{#if SkiAreaCard}
						<SkiAreaCard
							{lang}
							area={selectedSkiArea}
							modelDate={skiSummary && !modelStopped(skiSummary) ? skiSummary.modelDate : null}
							attribution={skiSummary?.attribution}
							hasPistes={skiPilotIds.has(selectedSkiArea.id)}
							onopenpistes={() => void openSkiPistes(selectedSkiArea)}
							onsummitcredit={(credit) => (summitCredit = credit)}
							onclose={() => (selection = null)}
						/>
					{:else}
						<LazyNote code={lazy.skiAreaCard} {lang} />
					{/if}
				</div>
			{/if}

			{#if wind.on && !othersBack}
				{#if WindCard}
					<WindCard {lang} {wind} />
				{:else}
					<div class="card-wait wind-wait"><LazyNote code={lazy.windCard} {lang} /></div>
				{/if}
			{/if}
		{/if}
	</div>

	<div class="ui-overlay">
		<!-- The pointer and the focus only ask for the code of a panel here (warmPanel); the buttons are the controls. -->
		<!-- svelte-ignore a11y_no_static_element_interactions -->
		<div
			class="home-top-bar"
			bind:clientHeight={topBarHeight}
			onpointerover={warmPanel}
			onfocusin={warmPanel}
		>
			{#if !shell.pureMap}
				<HomeTopSearchPill
					{lang}
					{hereOn}
					locating={locate === 'busy'}
					greetingSearchId={greeting ? 'welcome-search' : null}
					onreset={resetToWorld}
					onpick={(p, label) => setHere(p, knownAt(p)?.name ?? label)}
					onhere={handleTopHere}
				/>
				<HomeQuickDock {lang} items={quickDockItems} />
			{/if}

			<HomeTopActionsPill
				{lang}
				pureMap={shell.pureMap}
				layersOpen={shell.layersOpen}
				moreMenuOpen={shell.moreMenuOpen}
				{activeLayersCount}
				alertCounts={viewportAlertCounts}
				accounts={data.accounts}
				{signedIn}
				onopenalerts={() => void openAlertsInDrawer()}
				ontogglelayers={() => shell.toggleLayers()}
				ontogglemore={() => shell.toggleMoreMenu()}
				onclosemore={() => shell.closeMoreMenu()}
				ontogglepure={() => shell.togglePureMap()}
				oninstall={() => shell.openInstall()}
			/>
		</div>

		{#if shell.layersOpen && !shell.pureMap}
			{#if HomeLayersPopover}
				<HomeLayersPopover
					{lang}
					open={shell.layersOpen}
					pureMap={shell.pureMap}
					{dark}
					modes={drawerModes}
					onpickmode={pickMode}
					tidesOn={tides.on}
					onsettides={openTides}
					{towns}
					{radar}
					lightning={data.lightning ? lightning : null}
					{observedRain}
					{rainField}
					{clouds}
					{flow}
					{wind}
					momentIsNow={moment.isNow}
					{zoom}
					bind:beachesOn
					onsetbeaches={setBeaches}
					{beachesRuled}
					seaStatus={sea.status}
					bind:beachFlagsOn
					onsetbeachflags={setBeachFlags}
					{beachFlagsStatus}
					bind:skiOn
					onsetski={setSkiAreas}
					{skiStatus}
					{categories}
					{hidden}
					{categoryCount}
					{levels}
					{levelCounts}
					worldLoaded={Boolean(world)}
					bind:showFires
					{fireOff}
					{fireFirst}
					fireLoading={fireShown.some((f) => f.status === 'loading')}
					fireError={fireShown.some((f) => f.status === 'error')}
					fireTruncated={fireShown.some((f) => f.value?.truncated)}
					fireCellDeg={fireLevelNow.cellDeg}
					{ign}
					views={VIEWS}
					onview={(box) => {
						leaveSkiPistes();
						mapView?.show(box, 6);
					}}
					onclose={() => shell.closeLayers()}
				/>
			{:else}
				<div class="card-wait layers-wait"><LazyNote code={lazy.layers} {lang} /></div>
			{/if}
		{/if}

		{#if !shell.pureMap}
			{#snippet drawerSelection()}
				{#if selection && selection.kind !== 'beach' && selection.kind !== 'skiArea'}
					<section class="detail">
						<button type="button" class="back" onclick={() => (selection = null)}>{tr('detail.back')}</button>
						{#if selection.kind === 'hazard' && selectedHazard}
							<div class="head">
								<LevelPill {lang} level={selectedHazard.level} />
								<h2>{selectedHazard.title}</h2>
								<p class="muted">{tOr(lang, `cat1.${selectedHazard.category}`, selectedHazard.category)}</p>
							</div>
							{#if HazardFacts}
								<HazardFacts
									{lang}
									hazard={selectedHazard}
									disclaimer={selectedHasFireNear ? hazardsDisclaimer : null}
								/>
							{:else}
								<LazyNote code={lazy.hazardFacts} {lang} />
							{/if}
							{#if selectedHazard.hasForecast}
								{#if forecast?.status === 'ok' && forecast.value}
									{#if ForecastDetails}
										<ForecastDetails {lang} forecast={forecast.value} />
									{:else}
										<LazyNote code={lazy.forecastDetails} {lang} />
									{/if}
								{:else if forecast?.status === 'error'}
									<p class="muted">{tr('fc.failed')}</p>
								{:else}
									<p class="muted">{tr('fc.loading')}</p>
								{/if}
							{/if}
							<a href={hazardHref(selectedHazard)}>{tr('detail.open')}</a>
						{:else if selection.kind === 'fire'}
							{#if FireDetails}
								<FireDetails
									{lang}
									lon={selection.lon}
									lat={selection.lat}
									props={selection.props}
									cellDeg={selection.cellDeg}
									windowHours={fireFirst?.windowHours ?? null}
								/>
							{:else}
								<LazyNote code={lazy.fireDetails} {lang} />
							{/if}
						{:else if selection.kind === 'tide'}
							<!-- The dots are the model's tide; the curve of the point can be a national service's ($lib/tideSource). -->
							<p class="eyebrow">
								{tidePointCurve ? tideSourceText(lang, tidePointCurve).title : tr('frame.tides')}
							</p>
							{#if selection.name}<h2>{selection.name}</h2>{/if}
							<p class="muted small">
								{tr('tide.point', {
									lat: number(lang, selection.lat, 3),
									lon: number(lang, selection.lon, 3)
								})}
							</p>
							{#if TideSection}
								<TideSection
									{lang}
									at={{ lat: selection.lat, lon: selection.lon }}
									bind:curve={tidePointCurve}
								/>
							{:else}
								<LazyNote
									code={lazy.tideSection}
									{lang}
									warm={() => selection?.kind === 'tide' && askEarly(tideUrl(selection))}
								/>
							{/if}
						{:else if selection.kind === 'zone'}
							<div class="head">
								<p class="eyebrow">{tr('detail.zone')} · {countryName(lang, selection.cc)}</p>
								<h2>{tr('detail.zoneWarnings', { n: zoneWarnings.length })}</h2>
							</div>
							<div class="list">
								{#each zoneWarnings as row (row.key)}
									<AlertRow {lang} {row} {now} onpick={pick} />
								{/each}
							</div>
						{:else if selection.kind === 'warning' && selectedWarning}
							<div class="head">
								<LevelPill {lang} level={selectedWarning.level} />
								<h2>{warningTitle(selectedWarning, lang)}</h2>
								<p class="muted">
									{[selectedWarning.area, countryName(lang, selectedWarning.cc)].filter(Boolean).join(' · ')}
								</p>
							</div>
							{#if detail?.status === 'ok' && detail.value}
								{#if WarningBody}
									<WarningBody {lang} detail={detail.value} />
								{:else}
									<LazyNote code={lazy.warningBody} {lang} />
								{/if}
							{:else if detail?.status === 'error'}
								<p class="muted">{tr('detail.failed')}</p>
							{:else}
								<p class="muted">{tr('detail.loading')}</p>
							{/if}
							<a href={warningHref(selectedWarning)}>{tr('detail.open')}</a>
							{#if sameArea.length}
								<div class="list">
									<p class="small muted">{tr('detail.alsoHere', { area: selectedWarning.area ?? '' })}</p>
									{#each sameArea as row (row.key)}
										<AlertRow {lang} {row} {now} onpick={pick} />
									{/each}
								</div>
							{/if}
						{:else}
							<p class="muted">{tr('detail.failed')}</p>
						{/if}
					</section>
				{:else if skyOn}
					<section class="block">
						{#if SkyPanel}
							<SkyPanel {lang} {sky} place={skyPlace} name={skyName} />
						{:else}
							<LazyNote code={lazy.skyPanel} {lang} />
						{/if}
					</section>
				{:else if travelOn}
					<section class="block">
						{#if TravelPanel}
							<TravelPanel {lang} {trips} />
						{:else}
							<LazyNote code={lazy.travelPanel} {lang} />
						{/if}
					</section>
				{:else if routeOn}
					<section class="block" data-panel="route">
						{#if RoutePanel}
							<RoutePanel
								{lang}
								{route}
								accounts={data.accounts}
								{signedIn}
								here={herePlace}
								now={moment.now}
								timelineT={moment.t}
								onensurehere={ensureHerePosition}
								onshowtime={showRouteAtTime}
								onfit={() => route.routeFrame && mapView?.show(route.routeFrame, 12)}
								onclose={leaveRoute}
							/>
						{:else}
							<LazyNote code={lazy.routePanel} {lang} />
						{/if}
					</section>
				{:else if seaOn}
					<section class="block">
						{#if SeaPanel}
							<SeaPanel {lang} {sea} place={seaPlace}>
								{#snippet layers()}
									<LayerRow
										name={tr('frame.tides')}
										source={tr('frame.tidesSub')}
										testid="tide-toggle"
										bind:checked={tides.on}
									/>
									{#if tides.on}
										<p class="muted small" aria-live="polite" data-testid="tides-back-note">
											{othersRestored ? tr('tide.restored') : tr('tide.back')}
											<button
												type="button"
												class="restore"
												data-testid="tides-restore"
												onclick={() => keepOthers(!othersRestored)}
												>{othersRestored ? tr('tide.hold') : tr('tide.restore')}</button
											>
										</p>
										{#if TidePanel}
											<TidePanel
												{lang}
												field={tideField}
												{dark}
												t={moment.t}
												isNow={moment.isNow}
												moments={moment.notches}
												ontime={(t) => {
													moment.pause();
													moment.selectTime(t);
												}}
											/>
										{:else}
											<LazyNote code={lazy.tidePanel} {lang} />
										{/if}
										{#if (tideField.status === 'failed' && !tideField.meta) || tideField.gridStatus === 'failed'}
											<p class="muted small">{tr('tide.fieldFailed')}</p>
										{/if}
										<p class="muted small">{tides.tooFar ? tr('tide.zoomIn') : tr('tide.legend')}</p>
										{#if tides.failed}<p class="muted small">{tr('tide.layerFailed')}</p>{/if}
										<p class="muted small">
											{tr('tide.limits')}
											{#if tideField.meta?.model}{tr('tide.model', { model: tideField.meta.model })}{/if}
										</p>
									{/if}
									<LayerRow
										name={sargassumText(lang, 'layer')}
										source={sargassumText(lang, 'layerSub')}
										testid="sargassum-toggle"
										bind:checked={sargassum.on}
									/>
									{#if sargassum.on}
										{#if sargassum.value}
											<div class="sargassum-island" data-testid="sargassum-island">
												<p class="sentence">{islandSentence(lang, sargassum.value, 'island')}</p>
												{#if SargassumPanel}
													<SargassumPanel {lang} value={sargassum.value} communes={sargassum.communes} />
												{:else}
													<LazyNote code={lazy.sargassumPanel} {lang} />
												{/if}
												<p class="muted small">
													{sargassumText(lang, 'islandMarkers')}
													{sargassumText(lang, 'elsewhere')}
												</p>
											</div>
										{:else if sargassum.failed}
											<p class="muted small">{sargassumText(lang, 'unavailable')}</p>
										{:else}
											<p class="muted small">{sargassumText(lang, 'loading')}</p>
										{/if}
									{/if}
								{/snippet}
							</SeaPanel>
						{:else}
							<LazyNote code={lazy.seaPanel} {lang} />
						{/if}
					</section>
				{:else if hereOn}
					<section class="block">
						{#if herePlace}
							{#if HerePanel}
								<HerePanel
									state={hereState}
									name={herePlaceName}
									radiusKm={HERE_KM}
									{dark}
									onback={leaveHere}
								/>
							{:else}
								<LazyNote code={lazy.herePanel} {lang} warm={() => hereState.warmCards()} />
							{/if}
						{:else}
							<p class="eyebrow">{tr('here.eyebrow')}</p>
							<p class="muted">
								{locate === 'busy'
									? tr('here.locating')
									: locate === 'denied'
										? tr('near.denied')
										: locate === 'unsupported'
											? tr('near.unsupported')
											: tr('near.choose')}
							</p>
							<button type="button" class="btn quiet" onclick={leaveHere}>{tr('here.back')}</button>
						{/if}
					</section>
				{/if}
			{/snippet}

			{#snippet drawerAlertsList()}
				{#if world}
					<section
						class="block"
						aria-labelledby="point-list"
						onpointerenter={preloadDetails}
						onfocusin={preloadDetails}
					>
						<h3 id="point-list" class="eyebrow">
							{tr('point.list')} · <span class="data">{listed.length}</span>
						</h3>
						<ol class="events">
							{#each pointRows as e (e.id)}{@render eventItem(e)}{/each}
						</ol>
						{#if !listed.length}
							<p class="muted">{isFiltered(filter) ? tr('filter.none') : tr('point.nothing')}</p>
						{:else if !strong.length}
							<p class="muted">{tr('point.noStrong')}</p>
						{/if}
						{#if strong.length > POINT_ROWS}
							<button type="button" class="btn quiet" onclick={() => (allEvents = !allEvents)}>
								{allEvents ? tr('point.less') : tr('point.more', { n: strong.length })}
							</button>
						{/if}
						{#if weak.length}
							<button type="button" class="fold" aria-expanded={unfold} onclick={() => (unfold = !unfold)}>
								<span aria-hidden="true">{unfold ? '−' : '+'}</span>
								{tr(unfold ? 'point.foldedOpen' : 'point.folded', { what: foldedSummary(lang, weak) })}
							</button>
							{#if unfold}
								<ol class="events">
									{#each weak as e (e.id)}{@render eventItem(e)}{/each}
								</ol>
							{/if}
						{/if}
						{#if unknown}<p class="hint">{tr('point.unknown', { n: unknown })}</p>{/if}
						{#if hazardsDown}<p class="muted">{tr('error.api')}</p>
						{:else if hazardsStale}
							<p class="hint stale-hazards">
								{tr('list.staleHazards')}
								{#if hazardsGenerated != null}{tr('home.asOf')} <Time {lang} unix={hazardsGenerated} />{/if}
							</p>
						{/if}
						{#if loading.length}
							<p class="hint">
								{tr('list.loadingWarnings', {
									countries: loading.map((cc) => countryName(lang, cc)).join(', ')
								})}
							</p>
						{/if}
						{#if failedCountries.length}
							<p class="hint">
								{tr('list.failedWarnings', {
									countries: failedCountries.map((cc) => countryName(lang, cc)).join(', ')
								})}
							</p>
						{/if}
						<StaleWarnings {lang} countries={staleCountries} tone="hint" />
						<p class="muted small">{tr('point.note')}</p>
					</section>
				{:else if hazardsDown}
					<p class="muted">{tr('error.api')}</p>
				{/if}
			{/snippet}

			{#if greeting}
				<WelcomeCard
					{lang}
					uncovered={visitorUncovered}
					bind:element={welcomeBox}
					onpick={(at, name) => {
						closeWelcome();
						setHere(at, name);
					}}
					onhere={() => {
						closeWelcome();
						locateMe();
					}}
					onmap={closeWelcome}
				/>
			{/if}

			<HomeContextDrawer
				{lang}
				drawerOpen={shell.drawerOpen}
				hideOnMobile={hasRightDetail}
				ontoggledrawer={() => shell.toggleDrawer()}
				followed={cards}
				accounts={data.accounts}
				{signedIn}
				hasSelection={Boolean(
					(selection && selection.kind !== 'beach' && selection.kind !== 'skiArea') ||
					skyOn ||
					travelOn ||
					routeOn ||
					seaOn ||
					hereOn
				)}
				selection={drawerSelection}
				alertSummary={viewportAlertCounts}
				{worldScale}
				worldLoaded={Boolean(world)}
				{worldStatus}
				{said}
				generated={world?.generated ?? null}
				{missingSourcesText}
				listedCount={listed.length}
				{filter}
				{families}
				{levels}
				{levelCounts}
				onsetfilter={setFilter}
				ontogglefamily={toggleFamily}
				ontogglelevel={(level) => (levels.has(level) ? levels.delete(level) : levels.add(level))}
				alertsList={drawerAlertsList}
			/>

			{#if timelineVisible}
				{#snippet loupeStrip()}
					{#if loupeW}
						{#if TimeLoupe}
							<TimeLoupe
								{lang}
								w={loupeW}
								now={towns.now}
								units={hereState.units}
								{dark}
								name={herePlaceName}
								mapAt={moment.isNow ? null : moment.t}
								onpick={(t) => {
									moment.pause();
									moment.selectTime(t);
								}}
								bind:height={loupeHeight}
							/>
						{:else}
							<LazyNote code={lazy.timeLoupe} {lang} />
						{/if}
					{/if}
				{/snippet}
				<HomeTimelineIsland
					{lang}
					{moment}
					timelineOpen={shell.timelineOpen}
					drawerOpen={shell.drawerOpen}
					ontoggle={() => shell.toggleTimeline()}
					bind:height={timelineHeight}
					loupe={loupeW ? loupeStrip : undefined}
					source={othersBack ? tr('frame.tidesSub') : undefined}
				/>
			{/if}

			<HomeSourcesModal
				{lang}
				sourcesOpen={shell.sourcesOpen}
				credits={allCredits}
				disclaimers={allDisclaimers}
				ontogglesources={() => shell.toggleSources()}
				onclosesources={() => shell.closeSources()}
			/>
		{/if}

		{#if shell.installOpen}
			{#if HomeInstallModal}
				<HomeInstallModal
					{lang}
					open={shell.installOpen}
					canPrompt={Boolean(deferredInstallPrompt)}
					onpromptinstall={promptInstall}
					onclose={() => shell.closeInstall()}
				/>
			{:else}
				<div class="card-wait install-wait"><LazyNote code={lazy.install} {lang} /></div>
			{/if}
		{/if}
	</div>
</div>

<style>
	/* The map fills the screen above the site's dock (src/routes/+layout.svelte), all of it as a "pure map". */
	.app-viewport {
		position: relative;
		width: 100%;
		height: 100%;
		overflow: hidden;
		--map-top: 58px;
		--map-ctrl-left: 0px;
		--wind-left: 12px;
		--wind-top: 64px;
		--tints-left: 12px;
		--tints-bottom: calc(10px + var(--map-foot, 0px));
		--radar-left: 12px;
		--radar-right: auto;
		--radar-bottom: calc(10px + var(--map-foot, 0px));
	}
	/* The greeting takes the place of the side panel, and on a phone that of everything at the foot of the map; not for who follows
	   a place, whom src/app.html marks until the page has read it. */
	:global(html:not([data-home-known])) .greeting :global(.context-drawer) {
		display: none;
	}
	@media (max-width: 899px) {
		:global(html:not([data-home-known])) .greeting :global(:is(.tints-key, .map-badges, .card-wait)),
		:global(html:not([data-home-known]))
			.greeting
			:global(:is(.timeline-island, [data-testid='radar-card'], [data-testid='lightning-card'])) {
			display: none;
		}
	}
	@media (max-width: 639px) {
		.app-viewport:not(.pure) {
			--map-top: 106px;
			--wind-top: 108px;
		}
	}
	/* The runs on the snow: only the search, the card of the runs and the map. */
	.ski-view
		:global(
			:is(
				.context-drawer,
				.timeline-island,
				.tints-key,
				.map-badges,
				.radar-wait,
				.quick-dock,
				button.globe,
				[data-testid='radar-card'],
				[data-testid='lightning-card']
			)
		) {
		display: none;
	}
	@media (max-width: 899px) {
		.ski-view .poi-card-slot {
			max-height: 52dvh;
		}
		/* Two fingers do it, and the buttons stood over the runs. */
		.ski-view :global(.maplibregl-ctrl-top-right) {
			display: none;
		}
	}
	.app-viewport.top-wrapped {
		--map-top: calc(var(--top-bar-h, 96px) + 18px);
		--wind-top: calc(var(--top-bar-h, 96px) + 20px);
	}
	.app-viewport.top-wrapped :global(.layers-popover) {
		top: calc(var(--top-bar-h, 96px) + 20px);
		max-height: calc(100dvh - var(--top-bar-h, 96px) - 96px);
	}
	@media (min-width: 900px) {
		.app-viewport.top-wrapped :global(.context-drawer) {
			top: calc(var(--top-bar-h, 96px) + 24px);
			max-height: calc(100dvh - var(--top-bar-h, 96px) - 110px);
		}
	}
	@media (max-width: 899px) {
		.app-viewport:not(.pure) {
			--tints-bottom: calc(52px + var(--map-foot, 0px));
			--radar-bottom: calc(52px + var(--map-foot, 0px));
		}
	}
	/* A phone held sideways: the drawer is a chip beside the folded bar of time, on one line at the foot of the map. */
	@media (min-width: 520px) and (max-width: 899px) and (max-height: 480px) and (orientation: landscape) {
		.app-viewport:not(.pure) {
			--tints-left: max(12px, env(safe-area-inset-left, 0px));
			--tints-bottom: calc(8px + var(--map-foot, 0px));
			--radar-left: max(12px, env(safe-area-inset-left, 0px));
			--radar-bottom: calc(8px + var(--map-foot, 0px));
		}
		/* The drawer opened there is a column over the corner of these cards. */
		.app-viewport.drawer-open :global(:is([data-testid='radar-card'], [data-testid='lightning-card'])) {
			display: none;
		}
	}
	/* There the bar of time, once opened, has the room under the search to itself: the drawer's chip, the cards of the radar, which the
	   bar plays too, and of the lightning, and the keys are back once it is folded. */
	@media (min-width: 520px) and (max-height: 480px) and (orientation: landscape) {
		.app-viewport.timeline-open :global(.context-drawer),
		.app-viewport.timeline-open :global(:is([data-testid='radar-card'], [data-testid='lightning-card'])),
		.app-viewport.timeline-open :is(.tints-key, .map-badges) {
			display: none;
		}
	}
	@media (min-width: 900px) {
		.app-viewport:not(.pure) {
			--radar-left: auto;
			--radar-right: 12px;
			--radar-bottom: calc(34px + var(--map-foot, 0px));
		}
		.app-viewport.drawer-open:not(.pure) {
			--map-ctrl-left: 316px;
			--wind-left: 324px;
			--wind-top: 64px;
			--tints-left: 324px;
		}
		.app-viewport.drawer-open.top-wrapped:not(.pure) {
			--wind-top: calc(var(--top-bar-h, 96px) + 20px);
		}
		.app-viewport:not(.drawer-open):not(.pure) {
			--wind-left: 12px;
			--wind-top: 112px;
		}
		.app-viewport.top-wrapped:not(.drawer-open):not(.pure) {
			--wind-top: calc(var(--top-bar-h, 96px) + 64px);
		}
	}
	/* The largest phones held sideways are as wide as a small computer, with a notch. */
	@media (min-width: 900px) and (max-height: 480px) and (orientation: landscape) {
		.app-viewport:not(.pure) {
			--radar-right: max(12px, env(safe-area-inset-right, 0px));
		}
		.app-viewport:not(.drawer-open):not(.pure) {
			--tints-left: max(12px, env(safe-area-inset-left, 0px));
		}
		.app-viewport.drawer-open:not(.pure) {
			--tints-left: calc(312px + max(12px, env(safe-area-inset-left, 0px)));
		}
	}
	.mapwrap {
		position: absolute;
		inset: 0;
		min-width: 0;
		min-height: 0;
	}
	.ui-overlay {
		position: absolute;
		inset: 0;
		pointer-events: none;
	}
	.home-top-bar {
		position: absolute;
		top: max(10px, env(safe-area-inset-top, 10px), calc(env(titlebar-area-y, 0px) + 4px));
		left: max(12px, env(safe-area-inset-left, 12px), env(titlebar-area-x, 0px));
		right: max(
			12px,
			env(safe-area-inset-right, 12px),
			calc(100vw - env(titlebar-area-x, 0px) - env(titlebar-area-width, 100vw) + 12px)
		);
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		pointer-events: none;
		z-index: 38;
	}
	.home-top-bar > :global(.actions-wrap) {
		margin-left: auto;
	}
	.mapwrap :global(.tip) {
		z-index: 34;
	}
	.mapwrap :global(.townCard),
	.mapwrap :global(.travelCard) {
		z-index: 33;
	}
	/* The card of a spot: over the right of the map on a computer, a sheet at the bottom of the screen on a phone. */
	/* Where a card shows "Loading…" until its code is here (LazyNote): a plain island, placed like the card. */
	.card-wait {
		box-sizing: border-box;
		padding: 10px 14px;
		background: var(--island-bg-strong, var(--surface));
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: var(--island-radius, 14px);
		box-shadow: var(--island-shadow, 0 1px 4px rgba(0, 0, 0, 0.25));
		color: var(--island-ink, inherit);
	}
	/* Where the town's card will be: a sheet from the bottom of the screen on a phone, at the top right of the map beyond. */
	.town-wait {
		position: fixed;
		z-index: 33;
		left: 0;
		right: 0;
		bottom: 0;
		border-radius: 18px 18px 0 0;
		padding-bottom: calc(10px + env(safe-area-inset-bottom, 0px));
	}
	/* Where the layers will be: at the top right, as their panel. */
	.layers-wait {
		position: absolute;
		z-index: 36;
		top: max(62px, calc(env(safe-area-inset-top, 10px) + 52px));
		right: 12px;
	}
	@media (max-width: 639px) {
		.layers-wait {
			top: max(110px, calc(env(safe-area-inset-top, 10px) + 100px));
		}
	}
	/* Where the install sheet will be: in the middle of the screen. */
	.install-wait {
		position: fixed;
		z-index: 40;
		left: 50%;
		top: 50%;
		transform: translate(-50%, -50%);
	}
	/* Where the radar's card will be: at the foot of the map, as the card. */
	.radar-wait {
		position: absolute;
		z-index: 3;
		left: var(--radar-left, 10px);
		right: var(--radar-right, auto);
		bottom: var(--radar-bottom, calc(34px + var(--map-foot, 0px)));
	}
	.wind-wait {
		position: absolute;
		z-index: 3;
		left: var(--wind-left, 10px);
		top: var(--wind-top, 10px);
	}
	@media (min-width: 900px) {
		.town-wait {
			position: absolute;
			z-index: 7;
			left: auto;
			bottom: auto;
			top: 62px;
			right: 12px;
			border-radius: var(--island-radius, 14px);
			padding-bottom: 10px;
		}
	}
	.bubble-slot {
		position: fixed;
		left: 0;
		right: 0;
		bottom: 0;
		z-index: 33;
		max-height: 62dvh;
		display: flex;
		flex-direction: column;
	}
	.bubble-slot :global(.bubble) {
		border-radius: 16px 16px 0 0;
		padding-bottom: env(safe-area-inset-bottom, 0px);
	}
	@media (min-width: 900px) {
		.mapwrap :global(.townCard) {
			top: 62px;
			right: 12px;
			bottom: calc(10px + var(--map-foot, 0px));
		}
		.mapwrap :global(.travelCard) {
			top: 62px;
			right: 52px;
			max-height: calc(100% - 72px - var(--map-foot, 0px));
		}
		.bubble-slot {
			position: absolute;
			left: auto;
			top: 62px;
			right: 52px;
			bottom: calc(10px + var(--map-foot, 0px));
			width: min(480px, calc(100% - 120px));
			max-height: none;
			z-index: 33;
			justify-content: flex-start;
		}
		.bubble-slot :global(.bubble) {
			border-radius: 14px;
		}
	}
	.poi-card-slot {
		position: fixed;
		left: 0;
		right: 0;
		bottom: 0;
		z-index: 33;
		max-height: 68dvh;
		overflow-y: auto;
		padding: 14px 14px calc(14px + env(safe-area-inset-bottom, 0px));
		background: var(--island-bg-strong);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: 18px 18px 0 0;
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
	}
	.poi-card-slot.poi-card-solid {
		background: var(--surface);
		backdrop-filter: none;
		-webkit-backdrop-filter: none;
	}
	@media (min-width: 900px) {
		.poi-card-slot {
			position: absolute;
			left: auto;
			top: 62px;
			right: 12px;
			bottom: auto;
			width: min(390px, calc(100% - 360px));
			max-height: calc(100% - 76px - var(--map-foot, 0px));
			padding: 14px;
			border-radius: var(--island-radius);
		}
	}
	.block,
	.detail {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.events {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		border-top: 1px solid var(--line);
	}
	.events li {
		display: flex;
		flex-direction: column;
		border-bottom: 1px solid var(--line);
		padding-bottom: 6px;
	}
	.event {
		display: flex;
		flex-direction: column;
		gap: 2px;
		width: 100%;
		text-align: left;
		background: none;
		border: 0;
		border-left: 4px solid var(--c);
		padding: 8px 0 2px 10px;
		font: inherit;
		color: var(--ink);
		cursor: pointer;
	}
	.event .t {
		font-weight: 600;
		overflow-wrap: anywhere;
	}
	.event .m {
		font-size: 12.5px;
		color: var(--muted);
	}
	.origin {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding: 4px 0 6px 14px;
	}
	.origin .links {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 6px 14px;
		font-size: 13px;
	}
	.fold {
		align-self: flex-start;
		background: none;
		border: 0;
		padding: 4px 0;
		font: inherit;
		font-size: 13.5px;
		color: var(--accent);
		cursor: pointer;
		text-align: left;
	}
	.map-badges {
		position: absolute;
		left: var(--tints-left, 12px);
		bottom: var(--tints-bottom, calc(10px + var(--map-foot, 0px)));
		z-index: 3;
		max-width: calc(100% - 24px);
		display: flex;
		flex-direction: column;
		gap: 6px;
		pointer-events: none;
	}
	@media (min-width: 900px) {
		.map-badges.above-tints {
			left: calc(var(--tints-left, 12px) + 312px);
		}
	}
	@media (max-width: 899px) {
		.map-badges.above-tints {
			bottom: calc(114px + var(--map-foot, 0px));
		}
		.map-badges.above-radar {
			bottom: calc(194px + var(--map-foot, 0px));
		}
	}
	@media (min-width: 520px) and (max-width: 899px) and (max-height: 480px) and (orientation: landscape) {
		.map-badges.above-tints {
			bottom: calc(66px + var(--map-foot, 0px));
		}
		.map-badges.above-radar {
			bottom: calc(108px + var(--map-foot, 0px));
		}
	}
	.rf-badge {
		padding: 6px 10px;
		background: var(--island-bg, color-mix(in srgb, var(--surface) 93%, transparent));
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: var(--radius);
		box-shadow: var(--island-shadow, 0 1px 4px rgba(0, 0, 0, 0.25));
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	.rf-badge-note {
		font-size: 11.5px;
		color: var(--island-muted, var(--muted));
	}
	/* The key of the countries tinted at world scale, where the radar's card stands closer in (it only shows over France). */
	.tints-key {
		position: absolute;
		left: var(--tints-left, 12px);
		bottom: var(--tints-bottom, calc(10px + var(--map-foot, 0px)));
		z-index: 3;
		padding: 7px 10px 8px;
		background: var(--island-bg, color-mix(in srgb, var(--surface) 93%, transparent));
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: var(--radius);
		box-shadow: var(--island-shadow, 0 1px 4px rgba(0, 0, 0, 0.25));
		pointer-events: none;
	}
	.tints-key .eyebrow {
		margin: 0 0 3px;
	}
	.tints-key ul {
		list-style: none;
		margin: 0;
		padding: 0;
		font-size: 12px;
		line-height: 1.55;
	}
	.tints-key .swatch {
		display: inline-block;
		width: 14px;
		height: 10px;
		margin-right: 6px;
		border-radius: 2px;
		vertical-align: -1px;
		opacity: 0.85;
	}
	.tints-key .swatch.quiet {
		background: color-mix(in srgb, var(--sev-none) 45%, transparent);
	}
	.tints-key .swatch.none {
		background: repeating-linear-gradient(135deg, var(--nosource-line) 0 1.5px, var(--nosource-bg) 1.5px 5px);
		opacity: 1;
	}
	@media (max-width: 520px), (max-height: 480px) and (orientation: landscape) {
		.tints-key {
			max-width: calc(100% - 24px);
			padding: 5px 8px 6px;
		}
		.tints-key ul {
			display: flex;
			flex-wrap: wrap;
			column-gap: 10px;
			font-size: 11.5px;
			line-height: 1.5;
		}
		.tints-key .swatch {
			width: 12px;
			height: 9px;
			margin-right: 4px;
		}
	}
	.list {
		display: flex;
		flex-direction: column;
		border-top: 1px solid var(--line);
	}
	.hint {
		font-size: 13px;
		color: var(--muted);
		background: var(--bg);
		border-radius: var(--radius);
		padding: 8px 10px;
	}
	.back {
		align-self: flex-start;
		border: 1px solid var(--line);
		background: var(--surface);
		border-radius: var(--radius);
		padding: 5px 10px;
		cursor: pointer;
		font-size: 13px;
	}
	.head {
		display: flex;
		flex-direction: column;
		gap: 6px;
		align-items: flex-start;
	}
	.head h2 {
		font-size: 24px;
		overflow-wrap: anywhere;
	}
	.sargassum-island {
		margin-top: 4px;
	}
	.sargassum-island .sentence {
		margin: 0;
		font-family: var(--font-display);
		font-size: 20px;
		font-weight: 700;
		line-height: 1.2;
	}
	.sargassum-island .small {
		margin: 6px 0 0;
	}
	.restore {
		font: inherit;
		padding: 0;
		border: 0;
		background: none;
		color: var(--accent);
		text-decoration: underline;
		text-underline-offset: 2px;
		cursor: pointer;
	}
</style>
