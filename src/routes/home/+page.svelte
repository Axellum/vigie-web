<script lang="ts">
	// The home page: one place, as an editorial grid. At the top the band of alerts (the official warnings, the
	// avalanche danger, the storms the model forecasts, the drought restrictions), then one sentence, the weather now, the rain of the hour,
	// the next days, the hours of the day, the air, the water and the mountains, and the shortcuts to the other views. A day, an hour and
	// the titles followed by « › » open the page of the day (/home/day). The place is in the address
	// (`#lat,lon,km`, as on the place's page), else the first place this browser follows, else the visitor chooses one; only a
	// position rounded to the weather grid leaves the browser. A value the API did not give is left out.
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { onMount, untrack } from 'svelte';
	import { afterNavigate, goto } from '$app/navigation';
	import Credits from '#lib/components/Credits.svelte';
	import FogLine from '#lib/components/FogLine.svelte';
	import GoOrNot from '#lib/components/GoOrNot.svelte';
	import GoScene from '#lib/components/GoScene.svelte';
	import HomeStrips from '#lib/components/HomeStrips.svelte';
	import HourStrip from '#lib/components/HourStrip.svelte';
	import PlaceSearch from '#lib/components/PlaceSearch.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import YesterdayLine from '#lib/components/YesterdayLine.svelte';
	import { avalancheLevelLabel, avalancheText, avalancheTone } from '#lib/avalanches.js';
	import { droughtLevelLabel } from '#lib/drought.js';
	import {
		dateAt,
		dayHref,
		hourAt,
		hourSky,
		mmWords,
		sentenceOf,
		servedHours,
		stripHours,
		stripStart,
		withCurrent
	} from '#lib/dayPage.js';
	import { BeachSight } from '#lib/beachSight.svelte.js';
	import { FollowedBeach } from '#lib/followedBeach.svelte.js';
	import { FollowedMountain } from '#lib/followedMountain.svelte.js';
	import { darkAt, hourShown, mountainShown, weatherShown } from '#lib/goScene.js';
	import { BEACH_MAX_AGE_S, TRIP_MAX_AGE_S, beachAnswer, roughOffsetS, tripAnswer } from '#lib/goOrNot.js';
	import { RouteFamily } from '#lib/families/routeFamily.svelte.js';
	import { HomePlace, RADIUS_KM } from '#lib/homePlace.svelte.js';
	import {
		heavyNightWords,
		homeAlerts,
		homeDays,
		rainQuarters,
		rainBarWidth,
		rainSaid
	} from '#lib/homeBoard.js';
	import { askEarly } from '#lib/earlyFetch.js';
	import { stripsUrl, touchedHref } from '#lib/homeStrips.js';
	import { homeStyle } from '#lib/homeStyle.svelte.js';
	import { number, percent } from '#lib/format.js';
	import { rounded } from '#lib/rounded.js';
	import { translator, type Key } from '#lib/i18n.js';
	import { placeHash } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { PlaceNamer } from '#lib/placeNamer.svelte.js';
	import { FINE_REFRESH_S, PlaceState } from '#lib/placeState.svelte.js';
	import { warningHref, warningTitle } from '#lib/rows.js';
	import { wallNow } from '#lib/wallClock.svelte.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import { aqiBand } from '#lib/weatherCharts.js';
	import {
		atNight,
		boardPalette,
		gustWritten,
		measuredNow,
		rainBars,
		rainColour,
		rainFirst,
		rainHalfHour,
		rainHeadOf,
		ratedPeak,
		stepHeight,
		windowSpan,
		NO_RATE_DASH,
		boltSvg,
		stormColour,
		stormKey,
		wmoKind,
		todayOf
	} from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { dayRainColour, rainTone, stripTone, tempTone, wetDay } from '#lib/widget/stripTones.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	const at = new HomePlace();
	const place = $derived(at.place);
	const radiusKm = $derived(at.radiusKm);
	const placeName = $derived(at.name);
	const ready = $derived(at.ready);
	const locate = $derived(at.locate);
	const hash = $derived(at.hash);
	let now = $state(Math.floor(Date.now() / 1000));

	onMount(() => {
		homeStyle.start();
		const stop = at.listen(data.accounts);
		return stop;
	});
	$effect(() => {
		// Each minute, and at once on the return to the page.
		now = Math.floor(wallNow() / 1000);
	});
	// A link of the site to this page (the dock, the ribbon) changes the address without a `hashchange`: read it again.
	afterNavigate(({ to, type }) => {
		if (ready && type !== 'enter' && to?.url.pathname === '/home') at.read();
	});

	// The palette of the drawings follows the site's theme (the visitor's choice, else the system's).
	// The site's one reading of it (`siteTheme`), light until it is known.
	const dark = $derived(siteTheme.dark ?? false);
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));

	// The hours and the days in a style of the card, when one is chosen in the menu. Asked for before the page's own weather: the site
	// reads the two from one answer of the API.
	const strips = $derived(homeStyle.value && place ? stripsUrl(place, at.kept) : null);
	/** The strips that did not come: the site's own blocks instead, until another place or another style. */
	let stripsFailed = $state<string | null>(null);
	const stripsKey = $derived(`${strips} ${homeStyle.value}`);
	/** The strips are slow to come: the site's own blocks until they are drawn. */
	let stripsLate = $state(false);
	const asksStrips = $derived(strips !== null && stripsFailed !== stripsKey);
	const drawsStrips = $derived(asksStrips && !stripsLate);
	$effect(() => {
		if (strips) askEarly(strips);
	});

	// The place's own state, as on the map's "here": what the weather already sums up (the drought, the avalanche danger) is
	// not asked again in full.
	const s = new PlaceState(() => ({
		place,
		radiusKm,
		profile: null,
		lang,
		now,
		hazards: data.hazards,
		hazardsAttribution: data.hazardsAttribution,
		hazardsDisclaimer: data.hazardsDisclaimer,
		served: data.served,
		uncovered: data.uncovered,
		compact: true,
		fine: at.kept
	}));
	$effect(() => {
		// A place read again (another chip of the ribbon) starts from the hour it is read.
		void place;
		untrack(() => (now = Math.floor(Date.now() / 1000)));
	});

	// The units of the place's state, as every card of a place.
	const f = $derived(placeFormat(lang, s.units));
	const w = $derived(s.w);
	const c = $derived(w?.current ?? null);
	const hour0 = $derived(w?.hourly?.find((h) => h.t <= now && now < h.t + 3600) ?? null);
	const kind = $derived(atNight(wmoKind(c?.code ?? hour0?.weatherCode), hour0?.isDay !== false));

	const alerts = $derived(
		homeAlerts({
			warnings: s.here.map((h) => h.warning),
			avalanche: s.avalancheSummary,
			storms: w?.storms ?? null,
			drought: s.drought ?? s.pointDrought
		})
	);
	// Where the official warnings stand, said beside the other alerts unless a warning of the place is in the band: a storm
	// or an avalanche danger never hides that the warnings could not be read.
	const officialWord = $derived.by((): Key | null => {
		if (s.official === 'warnings')
			return alerts.some((a) => a.kind === 'warning')
				? null
				: s.unreadHere
					? 'start.alert.failed'
					: s.unplaced.length
						? 'start.alert.unplaced'
						: 'start.alert.none';
		return (
			{
				none: 'start.alert.none',
				unplaced: 'start.alert.unplaced',
				nosource: 'start.alert.nosource',
				loading: 'start.alert.loading',
				failed: 'start.alert.failed'
			} as const
		)[s.official];
	});

	// --- the rain of the hour
	const bars = $derived(rainBars(w, now));
	const first = $derived(rainFirst(bars, now, measuredNow(w?.rain, now)));
	const half = $derived(rainHalfHour(w?.rain));
	const quarters = $derived(rainQuarters(bars, now));
	const peak = $derived(ratedPeak(bars));
	// « Il pleut », « Il neige », « Pluie dans 10 min »…: the head of the card's rain tile (board.ts, `rainHeadOf`).
	const headOf = $derived(rainHeadOf(w, first, now));
	const rainHead = $derived(headOf && tr(headOf.key, { minutes: headOf.minutes ?? 0 }));
	// When that rain is likely to start, in words and as a band behind the bars.
	const rainWhen = $derived.by(() => {
		const r = headOf?.window;
		if (!r) return null;
		const to = f.hour(r.to, w?.utcOffsetS);
		return r.fromNow
			? tr('towns.rainFromNow', { to })
			: tr('towns.rainBetween', { from: f.hour(r.from, w?.utcOffsetS), to });
	});
	// Drawn at the width it has, so that its words keep their size on a computer; low when there is nothing to draw.
	let rainWidth = $state(0);
	const RAIN_W = $derived(rainWidth || 360);
	const RAIN_H = $derived(bars.some((b) => b.r > 0) ? 56 : 10);
	const span = $derived(windowSpan(bars, headOf?.window, RAIN_W));

	// --- air, water and mountains
	const avalanche = $derived(
		s.avalancheSummary?.status === 'active' && s.avalancheSummary.maxLevel != null ? s.avalancheSummary : null
	);
	const eaqi = $derived(w?.air?.eaqi ?? null);
	/** The strongest hour of a storm forecast, written as in the app: whole from 1, « 0,4 éclair » below, singular under 2 in French. */
	const strikes = (peak: number) => {
		const v = number(lang, peak, peak >= 1 ? 0 : 1);
		const one = lang === 'fr' ? peak < 1 || rounded(peak) < 2 : v === '1';
		return tr(one ? 'start.alert.stormPeakOne' : 'start.alert.stormPeak', { v });
	};

	// --- the answer first, then the hours: the same as the page of the day they open
	const offsetS = $derived(w?.utcOffsetS ?? 0);
	const today = $derived(dateAt(now, offsetS));
	const served = $derived(w ? withCurrent(servedHours(w), w, now) : null);
	const hours0 = $derived(stripStart(today, now, offsetS));
	const hours = $derived(served ? stripHours(served, hours0) : []);
	const dayUrl = $derived(dayHref(hash, w ? today : null));
	const sentence = $derived(
		w &&
			sentenceOf(w, today, hours, now, {
				lang,
				tr,
				offsetS,
				hour: (t) => f.hour(t, offsetS),
				deg: (v) => f.deg(v),
				wind: (v) => f.wind(v),
				mm: (v) => mmWords(lang, v),
				sky: (code) => skyLabel(lang, code)
			})
	);
	/** The figures under the sentence: now, the rain of today, its strongest gust when it is worth one. */
	const figures = $derived.by(() => {
		const d = todayOf(w, now);
		// A figure and its unit stay on one line.
		const mm = d && wetDay(d.rainMm) ? mmWords(lang, d.rainMm).replace(' ', '\u00a0') : null;
		const gust =
			d?.gustMaxKmh != null && gustWritten(d.windMaxKmh, d.gustMaxKmh)
				? f.wind(d.gustMaxKmh).replace(' ', '\u00a0')
				: null;
		return [
			c?.tempC != null ? tr('start.nowT', { t: f.deg(c.tempC) }) : null,
			mm !== null && gust !== null
				? tr('start.mmGustsToday', { mm, v: gust })
				: mm !== null
					? tr('start.mmToday', { v: mm })
					: gust !== null
						? tr('start.gustsToday', { v: gust })
						: null
		].filter((x) => x != null);
	});
	const hourWords = (i: number) => {
		const h = hours[i];
		return [
			f.hour(hours0 + i * 3600, offsetS),
			h ? hourSky(lang, h) : null,
			h?.tempC != null ? `${f.deg(h.tempC)}°` : null
		]
			.filter((x) => x != null)
			.join(', ');
	};

	// --- "shall I go or not?": the beach when the place is at one, else the nearest one followed, and the first route saved in the account
	const trip = new RouteFamily();
	$effect(() => {
		// Asked for an account only: a visitor without one has no route to read.
		if (!at.signedIn) return;
		untrack(
			() =>
				void trip.loadSavedRoutes().then(() => {
					const first = trip.savedRoutes.find((r) => r.profile === 'car') ?? trip.savedRoutes[0];
					if (first) trip.loadSavedRoute(first);
				})
		);
	});
	const away = new FollowedBeach(() => ({
		place,
		kept: at.keeps,
		lang,
		now,
		served: data.served,
		uncovered: data.uncovered
	}));
	/** What the block answers for: the place itself when it is at a beach, else the followed beach. */
	const go = $derived.by(() => {
		if (place && s.atBeach) return w && { s, at: place, name: title, hash };
		if (!away.at || away.naming) return null;
		const { lat, lon, radiusKm: km = RADIUS_KM } = away.at;
		return {
			s: away.state,
			at: { lat, lon },
			name: away.name ?? f.where({ lat, lon }),
			hash: placeHash(away.at, km)
		};
	});
	/** The hours of its beach: those of a followed one are never those of the place on show, its weather unread or not. */
	const goOffsetS = $derived(
		go?.s.w?.utcOffsetS ?? (go?.s === away.state ? roughOffsetS(go.at.lon) : offsetS)
	);
	const goWarnings = $derived(go ? go.s.here.map((h) => h.warning) : []);
	/** The answer of a followed beach is told once its weather and its warnings have answered, well or not; without the borders, which say
	 *  whose warnings are its own, nothing more is waited for. */
	const beach = $derived.by(() => {
		if (!go) return null;
		const { s } = go;
		const asked = s.official === 'loading' && !(s.bordersFailed && !s.loading.length);
		if (s === away.state && (!s.weatherSettled || asked)) return null;
		return beachAnswer(
			{ hourly: [], storms: null, rain: null, ...s.w, utcOffsetS: goOffsetS },
			s.official,
			goWarnings,
			!s.ownRead,
			now,
			s.readAt === null || now - s.readAt > BEACH_MAX_AGE_S
		);
	});
	const goHref = $derived(go && beach ? dayHref(go.hash, dateAt(beach.dayStart, goOffsetS)) : '');
	/** What is drawn of the beach, and the hour of the drawing: that of the answer. */
	const sight = new BeachSight(() =>
		go ? { ...go.at, name: go.s === away.state ? away.siteName : shownName } : null
	);
	const beachAsk = $derived.by(() => {
		if (!go || !beach) return null;
		const hours = go.s.w ? withCurrent(servedHours(go.s.w), go.s.w, now) : new Map();
		const t = hourShown(beach, hours, now, go.s.w?.storms?.peakToUtc);
		const weather = weatherShown(beach, hours.get(t) ?? null, darkAt(goWarnings, t));
		return { t: t + 1800, offsetS: goOffsetS, weather };
	});
	/** The ski area of the place, else that of the nearest kept place at one, beside the beach. */
	const mountain = new FollowedMountain(() => ({
		place,
		kept: at.keeps,
		lang,
		now,
		served: data.served,
		uncovered: data.uncovered
	}));
	const mountainAsk = $derived.by(() => {
		if (!mountain.answer) return null;
		const { t, weather } = mountainShown(mountain.answer, mountain.ends, now, mountain.warnings);
		return {
			t: t + 1800,
			offsetS: mountain.offsetS,
			weather: mountain.onDrawing(weather),
			snowFromM: mountain.snowFromM
		};
	});
	let sceneOpen = $state(false);
	$effect(() => {
		// Another place: its landscape waits for a touch.
		void hash;
		sceneOpen = false;
	});
	$effect(() => {
		// The trip leaves now, whenever the page is looked at: its rain is read again at PIAF's pace while the page is seen.
		trip.nowUtc = now;
		if (document.hidden) return;
		untrack(() => trip.rereadWeather(FINE_REFRESH_S));
	});
	const tripShown = $derived(
		trip.plan && (trip.weather || trip.weatherFailed)
			? tripAnswer(
					trip.windowResult,
					trip.weather?.warnings ?? [],
					trip.weather?.warningsRead === true,
					trip.profile,
					trip.plan.nominalDurationS,
					trip.weatherAt === null || now - trip.weatherAt > TRIP_MAX_AGE_S
				)
			: null
	);
	const tripName = $derived(
		trip.savedRoutes.find((r) => r.id === trip.activeSavedRouteId)?.name ??
			[trip.waypoints[0]?.label, trip.waypoints.at(-1)?.label].filter((x) => x).join(' → ')
	);

	// --- the next days
	const days = $derived(homeDays(w, now, lang));
	const heavyNight = $derived(heavyNightWords(days, lang));
	// The figures of the days in the colours of their steps, as the card's (`stripTones`), in the theme of the palette (light until
	// the site's is known). The rain, in the class of its rate (a day by its wettest hour), takes the site's theme
	// itself (`siteTheme.tone`): null on the server, so no colour of rain is drawn before the theme is known, whether or not the
	// weather is already there when the page is drawn.
	const tone = $derived(dark ? 'dark' : 'light');

	// A place without a name (a position, a link) is named as the app names it.
	const namer = new PlaceNamer(
		() => (placeName ? null : place),
		() => lang
	);
	const shownName = $derived(placeName ?? namer.name);
	const title = $derived(place ? (shownName ?? f.where(place)) : tr('start.title'));
	const toneVar = (tone: string) => `var(--sev-${tone.toLowerCase()})`;
	const windTo = (deg: number | null | undefined) => (deg == null ? null : (deg + 180) % 360);
</script>

<!-- The place is in the address, which a search engine never sends: the page has nothing of its own to index. -->
<Seo title={tr('start.title')} description={tr('start.description')} noindex />

<div class="page start" data-testid="start">
	{#if !ready}
		<div class="wait" aria-hidden="true"></div>
	{:else if !place}
		<section class="choose">
			<h1>{tr('start.choose')}</h1>
			<p class="muted">{tr('start.chooseHint')}</p>
			<div class="pick">
				<div class="search"><PlaceSearch {lang} onpick={(p, label) => at.show(p, label)} /></div>
				<button type="button" class="btn" onclick={at.locateMe} disabled={locate === 'busy'}>
					{locate === 'busy' ? tr('near.locating') : tr('near.locate')}
				</button>
			</div>
			{#if locate === 'denied'}<p class="note">{tr('near.denied')}</p>{/if}
			{#if locate === 'unsupported'}<p class="note">{tr('near.unsupported')}</p>{/if}
		</section>
	{:else}
		<h1 class="sr">{title}</h1>
		<div class="grid" class:waiting={!w && (s.weather == null || s.weather.status === 'loading')}>
			<section
				class="tile alerts"
				class:quiet={alerts.length === 0}
				class:reading={s.official === 'loading'}
				aria-label={tr('start.alerts')}
				data-testid="start-alerts"
			>
				<ul>
					{#each alerts as a, i (i)}
						<li style:--tone={toneVar(a.tone)}>
							{#if a.kind === 'warning'}
								<a href={warningHref(a.warning)}
									><span class="dot"></span>{warningTitle(a.warning, lang)}{#if a.more > 0}
										<span class="more">+{a.more}</span>{/if}</a
								>
							{:else if a.kind === 'avalanche'}
								<span class="lvl sev-{avalancheTone(a.level) ?? 'NONE'}" aria-hidden="true">{a.level}</span>
								<span
									>{tr('start.alert.avalanche', { n: a.level })}{#if a.region}{' · '}{a.region}{/if}</span
								>
							{:else if a.kind === 'storm'}
								<span class="bolt" aria-hidden="true">ϟ</span>
								<span
									>{tr(`start.alert.storm.${a.level}` as Key)}{#if a.peak != null}{' '}<span class="muted"
											>({strikes(a.peak)})</span
										>{/if}</span
								>
							{:else}
								<span class="dot"></span>
								<span>{tr('start.alert.drought', { level: droughtLevelLabel(lang, a.level) })}</span>
							{/if}
						</li>
					{/each}
					{#if officialWord}<li class="calm" class:unknown={officialWord !== 'start.alert.none'}>
							<span class="dot"></span>{tr(officialWord)}
						</li>{/if}
				</ul>
				{#if s.here.length || s.unplaced.length}<StaleWarnings
						{lang}
						countries={s.staleCountries}
						tone="hint"
					/>{/if}
				<a class="see" href="/near{hash}">{tr('start.seePlace')} ›</a>
			</section>

			<div class="answer" data-testid="start-answer">
				{#if sentence}<p class="say">{sentence}</p>{/if}
				{#if figures.length}<p class="muted">{figures.join(' · ')}</p>{/if}
			</div>

			{#if go || mountain.at || tripShown}
				<section class="gos" aria-label={tr('go.title')} data-testid="start-go">
					{#if go}<GoOrNot
							{lang}
							activity="beach"
							name={go.name}
							answer={beach?.answer ?? null}
							tomorrow={beach?.tomorrow}
							href={goHref || dayHref(go.hash, null)}
							hour={(t) => f.hour(t, goOffsetS)}
							scene={sight.scene}
							ask={beachAsk}
							onopen={beach && go.s.w && sight.drawn ? () => (sceneOpen = true) : undefined}
						/>{/if}
					{#if go?.s.w && beach && sight.drawn && sceneOpen}<GoScene
							{lang}
							beach={sight.drawn}
							name={go.name}
							said={beach}
							w={go.s.w}
							warnings={goWarnings}
							{now}
							{f}
							href={goHref}
							onclose={() => (sceneOpen = false)}
						/>{/if}
					{#if mountain.at}<GoOrNot
							{lang}
							activity="mountain"
							name={mountain.at.name}
							answer={mountain.answer?.answer ?? null}
							tomorrow={mountain.answer?.tomorrow}
							href="/mountain/{mountain.at.id}"
							hour={(t) => f.hour(t, mountain.offsetS)}
							mountain={mountain.scene}
							ask={mountainAsk}
						/>{/if}
					{#if tripShown}<GoOrNot
							{lang}
							activity="trip"
							name={tripName}
							answer={tripShown}
							night={hour0?.isDay === false}
							href="/{hash}"
							hour={(t) => f.hour(t, offsetS)}
						/>{/if}
				</section>
			{/if}

			<section class="tile now" aria-labelledby="start-now">
				<header>
					<h2 id="start-now">{tr('start.now')} · {title}</h2>
					<time class="data" datetime={new Date(now * 1000).toISOString()}>{f.hour(now, w?.utcOffsetS)}</time>
				</header>
				{#if c}
					<div class="hero">
						<span class="icon" aria-hidden="true">{@html iconSvg(P, kind, 64)}</span>
						{#if c.tempC != null}<span class="t" style:color={tempTone(tone, c.tempC)}>{f.deg(c.tempC)}°</span
							>{/if}
						<div class="d">
							{#if c.code != null}<b>{skyLabel(lang, c.code)}</b>{/if}
							{#if c.feelsLikeC != null}<span>{tr('board.feels', { t: f.deg(c.feelsLikeC) })}</span>{/if}
							<YesterdayLine {lang} weather={w} {f} {hash} />
							{#if c.rainMm != null && c.rainMm > 0}
								<!-- The rain of the last hour, a rate, in the colour of its class, as the card's. -->
								{@const [before, after] = tr('start.rainNow', { v: '\u0000' }).split('\u0000')}
								<span class="data"
									>{before}<span style:color={rainTone(siteTheme.tone, c.rainMm)}
										>{f.unit(c.rainMm, 'mm')}</span
									>{after}</span
								>
							{/if}
							{#if c.windKmh != null}
								<span class="wind-now">
									{#if windTo(c.windDeg) != null}<svg
											viewBox="0 0 24 24"
											width="16"
											height="16"
											aria-hidden="true"
											><g transform="rotate({windTo(c.windDeg)} 12 12)"
												><path d="M12 3 17 13h-4v8h-2v-8H7Z" fill="currentColor" /></g
											></svg
										>{/if}
									<span
										><b class="data">{f.wind(c.windKmh)}</b>{#if c.windDeg != null}{' '}{compass(
												lang,
												c.windDeg
											)}{/if}{#if c.gustKmh != null}{' · '}<span class="whole"
												>{tr('board.gusts', { v: f.wind(c.gustKmh) })}</span
											>{/if}</span
									>
								</span>
							{/if}
						</div>
					</div>
					<FogLine {lang} weather={w} {place} />
				{:else if s.weather?.status === 'loading'}
					<p class="muted">{tr('start.loading')}</p>
				{:else if s.weather}
					<p class="note">{tr('error.api')}</p>
				{/if}
			</section>

			<section class="tile rain" aria-labelledby="start-rain">
				<header>
					<h2 id="start-rain">
						<a href={dayUrl}>{tr(half ? 'start.rainHalf' : 'start.rain')}<span aria-hidden="true">›</span></a>
					</h2>
				</header>
				{#if bars.length}
					{#if rainHead}<p class="head">
							{rainHead}{#if peak > 0}
								{@const [before, after] = tr('board.peak', { v: '\u0000' }).split('\u0000')}
								<span class="muted"
									>{' · '}{before}<span style:color={rainTone(siteTheme.tone, peak)}
										>{f.unit(peak, 'mm/h')}</span
									>{after}</span
								>{/if}
						</p>{/if}
					{#if rainWhen}<p class="muted when-words">{rainWhen}</p>{/if}
					<div class="bars" bind:clientWidth={rainWidth}>
						<svg viewBox="0 0 {RAIN_W} {RAIN_H + 14}" height={RAIN_H + 14} aria-hidden="true">
							{#if span}
								<rect class="when" x={span.x} width={span.width} height={RAIN_H} rx="4" />
								<rect class="when-top" x={span.x} width={span.width} height="3" rx="1.5" />
							{/if}
							{#each bars as b, i (b.at)}
								{@const bw = RAIN_W / bars.length}
								{@const h = stepHeight(b, RAIN_H - 4)}
								{#if b.noRate}
									<!-- A step wet with no rate known: a dashed outline, never a bar of a rain measured (the card's noRateMark). -->
									<rect
										class="no-rate"
										x={i * bw + 2.5}
										y={RAIN_H - h + 0.5}
										width={bw - 5}
										height={h - 1}
										rx="3"
										fill="none"
										stroke={rainColour(P, 0)}
										stroke-dasharray={NO_RATE_DASH}
										vector-effect="non-scaling-stroke"
									/>
								{:else}
									<rect
										x={i * bw + 2}
										y={RAIN_H - h}
										width={bw - 4}
										height={h}
										rx="3"
										fill={b.r > 0 ? rainColour(P, b.r) : 'var(--line)'}
									/>
								{/if}
								{#if i % Math.max(1, Math.round(bars.length / 3)) === 0 && b.known}
									{@const last = i > 0 && RAIN_W - i * bw < 48}
									<!-- The hour of a last bar ends with it: written from its left, it would be cut by the edge. -->
									<text
										x={last ? (i + 1) * bw - 2 : i * bw + 2}
										y={RAIN_H + 12}
										class="lbl"
										text-anchor={last ? 'end' : 'start'}>{f.hour(b.at, w?.utcOffsetS)}</text
									>
								{/if}
							{/each}
						</svg>
					</div>
					<!-- Under a dry hour, four times « 0 mm » would say again what the title says. -->
					{#if quarters.some((q) => q.mm !== 0)}
						<ol class="quarters">
							{#each quarters as q, i (q.from)}
								<li>
									<span>{tr('start.quarter', { from: i * 15, to: (i + 1) * 15 })}</span>
									<!-- A quarter hour's rain by its rate (×4), in its class of rain; one whose only rain has no rate known
									     says the fact known, the word of the block's title, with no figure. -->
									{#if q.mm != null}<b class="data" style:color={rainTone(siteTheme.tone, q.mm, 15, 2)}
											>{f.unit(q.mm, 'mm', 2)}</b
										>{:else}<b class="word">{tr('start.quarterRain')}</b>{/if}
								</li>
							{/each}
						</ol>
					{/if}
					{#if s.shownFine && s.readAt}
						<!-- A kept place: read at about 1 km; said when only quarter hours exist there. -->
						<p class="fine">
							{bars[0]?.minutes === 5
								? tr(s.shownFineForecast ? 'start.rainFineAll' : 'start.rainFine', {
										time: f.hour(s.readAt, w?.utcOffsetS)
									})
								: tr('w.rainQuarterOnly')}
						</p>
					{/if}
				{:else if w}
					<p class="muted">{tr('start.rainNone')}</p>
				{:else if s.weather?.status === 'loading'}
					<p class="muted">{tr('start.loading')}</p>
				{/if}
			</section>

			{#if asksStrips && homeStyle.value && strips && place}
				<div class="card-strips" class:late={stripsLate}>
					{#key `${place.lat},${place.lon}`}
						<HomeStrips
							style={homeStyle.value}
							{lang}
							{dark}
							name={title}
							label={tr('homeStyle.strips')}
							url={strips}
							readAt={s.readAt}
							bind:late={stripsLate}
							onopen={(key, offset) => void goto(touchedHref(hash, key, dateAt(now, offset), offset))}
							onfail={() => (stripsFailed = stripsKey)}
						/>
					{/key}
				</div>
			{/if}

			<section class="tile days" hidden={drawsStrips} aria-labelledby="start-days">
				<header>
					<h2 id="start-days">
						<a href={dayUrl}>{tr('start.days')}<span aria-hidden="true">›</span></a>
					</h2>
					<span class="hint">{tr('start.touchDay')}</span>
				</header>
				{#if days.length}
					<ol>
						{#each days as d (d.date)}
							{@const bar = rainBarWidth(days, d.mm)}
							<li class:today={d.today}>
								<span class="name"
									><a href={dayHref(hash, d.date)}>{d.name}</a>{#if d.storm}<span
											class="bolt-of"
											role="img"
											aria-label={tr(stormKey(d.storm))}
											title={tr(stormKey(d.storm))}>{@html boltSvg(13, stormColour(P, d.storm))}</span
										>{/if}</span
								>
								<span class="icon" aria-hidden="true">{@html iconSvg(P, d.kind, 34)}</span>
								<span class="temps data"
									><b style:color={tempTone(tone, d.tmax)}>{f.deg(d.tmax)}°</b>
									<span class="muted" style:color={tempTone(tone, d.tmin)}>{f.deg(d.tmin)}°</span></span
								>
								<!-- A bar on the wet days only; a dry day keeps its room, so that the days stay in line. -->
								<span class="rainbar" class:dry={bar == null} aria-hidden="true"
									><span style:width="{bar ?? 0}%" style:background={rainColour(P, d.rainPeakMmH ?? 0)}
									></span></span
								>
								<span class="facts data">
									{#if rainSaid(d) === 'amount'}<span
											style:color={dayRainColour(siteTheme.tone, {
												rainMm: d.mm,
												rainPeakMmH: d.rainPeakMmH
											})}>{f.unit(d.mm, 'mm', 1)}</span
										>{:else if rainSaid(d) === 'dry'}<span class="muted">{tr('day.dry')}</span>{/if}
									{#if d.snowCm != null && d.snowCm > 0}<span
											class="snow"
											style:color={stripTone(tone, 'snow', d.snowCm)}>❄ {f.unit(d.snowCm, 'cm', 1)}</span
										>{:else if d.rainProbabilityPct != null}<span
											class="muted"
											style:color={stripTone(tone, 'chance', d.rainProbabilityPct)}
											>{percent(lang, d.rainProbabilityPct)}</span
										>{/if}
								</span>
								{#if d.windMaxKmh != null}
									<!-- The gusts after the wind, never joined to it by a dash (the owner, 2026-12-20: "take the dash away"), when 5 km/h or
										more above it, as on the card (board.ts, `gustWritten`). -->
									<span class="wind data" style:color={stripTone(tone, 'wind', d.windMaxKmh)}>
										{#if windTo(d.windDeg) != null}<svg
												viewBox="0 0 24 24"
												width="13"
												height="13"
												aria-hidden="true"
												><g transform="rotate({windTo(d.windDeg)} 12 12)"
													><path d="M12 3 17 13h-4v8h-2v-8H7Z" fill="currentColor" /></g
												></svg
											>{/if}
										<span>{f.wind(d.windMaxKmh)}</span>
										{#if d.gustMaxKmh != null && gustWritten(d.windMaxKmh, d.gustMaxKmh)}<span
												class="gust"
												style:color={stripTone(tone, 'gust', d.gustMaxKmh)}
												title={tr('board.gusts', { v: f.wind(d.gustMaxKmh) })}
												>{tr('board.gustsShort', { v: f.wind(d.gustMaxKmh).split(/\s/)[0] })}</span
											>{/if}
									</span>
								{/if}
							</li>
						{/each}
					</ol>
					{#if heavyNight}
						<p class="night">
							<svg viewBox="3 2 19 21" width="17" height="17" aria-hidden="true"
								><path d="M15.5 3.2a7 7 0 1 0 5.3 9.6 5.6 5.6 0 0 1-5.3-9.6Z" fill={P.icon.moon} /><path
									d="M6 17.5l-1.4 4M11 17.5l-1.4 4M16 17.5l-1.4 4"
									stroke={rainTone(siteTheme.tone, 3, 60, 1)}
									stroke-width="2.4"
									stroke-linecap="round"
								/></svg
							>
							<span>{heavyNight}</span>
						</p>
					{/if}
				{:else if s.weather?.status === 'loading'}
					<p class="muted">{tr('start.loading')}</p>
				{/if}
			</section>

			{#if !w || hours.some((h) => h?.tempC != null)}
				<section class="tile hours" hidden={drawsStrips} aria-labelledby="start-hours">
					<header>
						<h2 id="start-hours">
							<a href={dayUrl}>{tr('start.hours')}<span aria-hidden="true">›</span></a>
						</h2>
						<span class="hint">{tr('start.touchHour')}</span>
					</header>
					{#if w}<HourStrip
							{hours}
							start={hours0}
							{offsetS}
							{f}
							{P}
							label={tr('start.hours')}
							words={hourWords}
							dayName={(date) => days.find((d) => d.date === date)?.name ?? f.day(date)}
							href={(i) => dayHref(hash, today, hourAt(hours0, offsetS) + i)}
						/>{/if}
				</section>
			{/if}

			<section class="tile massif" aria-labelledby="start-massif">
				<header><h2 id="start-massif">{tr('start.massif')}</h2></header>
				{#if avalanche}
					<p class="bra" style:--tone={toneVar(avalancheTone(avalanche.maxLevel) ?? 'none')}>
						<span class="lvl sev-{avalancheTone(avalanche.maxLevel) ?? 'NONE'}" aria-hidden="true"
							>{avalanche.maxLevel}</span
						>
						<span>
							<b
								>{avalancheText(lang, 'summary', {
									level: avalancheLevelLabel(lang, avalanche.maxLevel ?? 0)
								})}</b
							>
							{#if avalanche.regionName}<span class="muted">{avalanche.regionName}</span>{/if}
						</span>
					</p>
				{:else if s.avalancheOver || s.avalancheUnavailable}
					<p class="muted small" data-testid="start-avalanche-unread">
						<b>{avalancheText(lang, 'title')}</b><br />{avalancheText(lang, 'unavailable')}
					</p>
				{/if}
				<dl>
					{#if c?.pressureHpa != null}
						<div>
							<dt>{tr('start.pressure')}</dt>
							<dd class="data">{Math.round(c.pressureHpa)} hPa</dd>
						</div>
					{/if}
					{#if c?.humidityPct != null}
						<div>
							<dt>{tr('start.humidity')}</dt>
							<dd class="data">{percent(lang, c.humidityPct)}</dd>
						</div>
					{/if}
					{#if eaqi != null}
						<div>
							<dt>{tr('start.air', { v: Math.round(eaqi) })}</dt>
							<dd>{tr(`wc.air.band.${aqiBand(eaqi)}` as Key)}</dd>
						</div>
					{/if}
					{#if w?.air && (w.air.pm25 != null || w.air.pm10 != null)}
						<!-- The particles known only, each with its name, never a dash for the other. -->
						{@const pm = [
							[tr('start.pm25'), w.air.pm25],
							[tr('start.pm10'), w.air.pm10]
						].filter((p): p is [string, number] => p[1] != null)}
						<div>
							<dt>{pm.map(([name]) => name).join(' / ')}</dt>
							<dd class="data">{pm.map(([, v]) => f.unit(v, '', 1).trim()).join(' / ')} µg/m³</dd>
						</div>
					{/if}
					{#if w?.river?.todayM3s != null}
						<div>
							<dt>{tr('start.river')}</dt>
							<dd class="data">{f.unit(w.river.todayM3s, 'm³/s', 1)}</dd>
						</div>
					{/if}
					{#if c?.uv != null}
						<div>
							<dt>{tr('start.uv')}</dt>
							<dd class="data">{f.unit(c.uv, '', 1).trim()}</dd>
						</div>
					{/if}
				</dl>
				{#if w && !avalanche && c?.pressureHpa == null && c?.humidityPct == null && eaqi == null && w.air?.pm25 == null && w.air?.pm10 == null && w.river?.todayM3s == null && c?.uv == null}
					<p class="muted">{tr('start.massifNone')}</p>
				{/if}
			</section>

			<nav class="tile links" aria-labelledby="start-links">
				<header><h2 id="start-links">{tr('start.links')}</h2></header>
				<a href="/near{hash}"><b>{tr('start.placeLink')}</b><span>{tr('start.placeLinkHint')}</span></a>
				<a href="/{place ? placeHash(place, RADIUS_KM) : ''}"
					><b>{tr('start.mapLink')}</b><span>{tr('start.mapLinkHint')}</span></a
				>
				<a href="/sea"><b>{tr('start.seaLink')}</b><span>{tr('start.seaLinkHint')}</span></a>
			</nav>
		</div>
		<footer class="foot">
			<Credits {lang} credits={s.credits} />
			<span class="data muted">{shownName ? `${shownName} · ` : ''}{f.where(place)}</span>
		</footer>
	{/if}
</div>

<style>
	.fine {
		margin: 6px 0 0;
		font-size: 12px;
		line-height: 1.35;
		color: var(--muted);
	}
	/* The whole width of the screen, as the map: the grid holds one place. */
	.page.start {
		max-width: 1600px;
		padding-block: 14px;
	}
	.start {
		padding: 14px var(--gutter-r) 14px var(--gutter);
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	/* The foot of the page stays under the screen until the place is known: it would be seen, then pushed away. */
	.wait {
		min-height: 100vh;
	}
	.sr {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
		white-space: nowrap;
	}
	.choose {
		max-width: 640px;
		margin: 6vh auto;
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.choose h1 {
		font: 700 32px/1.1 var(--font-display);
		margin: 0;
	}
	.pick {
		display: flex;
		gap: 10px;
		flex-wrap: wrap;
		align-items: start;
	}
	.pick .search {
		flex: 1 1 280px;
	}
	.muted {
		color: var(--muted);
	}
	.note {
		color: var(--muted);
		font-size: 14px;
	}
	.data {
		font-family: var(--font-data);
	}
	.grid {
		display: grid;
		gap: 12px;
		grid-template-columns: repeat(12, minmax(0, 1fr));
		grid-template-areas:
			'alerts alerts alerts alerts alerts alerts alerts alerts alerts alerts alerts alerts'
			'answer answer answer answer answer answer answer answer answer answer answer answer'
			'go go go go go go go go go go go go'
			'now now now now rain rain rain rain rain rain rain rain'
			'days days days days days days days hours hours hours hours hours'
			'massif massif massif massif massif massif massif links links links links links';
	}
	.tile {
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		padding: 14px 16px;
		min-width: 0;
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	/* The room of the weather while it is read, its height once there (measured at 412 and 1280 px): what follows does not move. */
	.waiting .now {
		min-height: 154px;
	}
	/* The bars of a dry hour, the most common: the quarters of a wet one come under them. */
	.waiting .rain {
		min-height: 112px;
	}
	.waiting .days {
		min-height: 262px;
	}
	.waiting .hours {
		min-height: 269px;
	}
	.waiting .massif {
		min-height: 190px;
	}
	.tile header {
		display: flex;
		justify-content: space-between;
		align-items: baseline;
		gap: 8px;
	}
	h2 {
		margin: 0;
		font: 600 12px/1.2 var(--font-body);
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.alerts {
		grid-area: alerts;
		flex-direction: row;
		align-items: center;
		padding: 10px 14px;
		border-color: color-mix(in srgb, var(--sev-orange) 45%, var(--line));
	}
	.alerts.quiet {
		border-color: var(--line);
	}
	.alerts ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-wrap: wrap;
		gap: 6px 18px;
		flex: 1;
		min-width: 0;
	}
	.alerts li {
		display: flex;
		align-items: center;
		gap: 8px;
		font-weight: 600;
		color: var(--ink);
	}
	.alerts li a {
		color: inherit;
		display: inline-flex;
		align-items: center;
		gap: 8px;
	}
	.dot {
		width: 10px;
		height: 10px;
		border-radius: 50%;
		background: var(--tone, var(--sev-green));
		flex: none;
	}
	.calm {
		--tone: var(--sev-green);
		font-weight: 500 !important;
	}
	/* Not read, no source, not placed: nothing to say it is calm. */
	.calm.unknown {
		--tone: var(--sev-none);
		color: var(--muted);
	}
	.lvl {
		display: inline-grid;
		place-items: center;
		min-width: 24px;
		height: 24px;
		border-radius: 6px;
		background: var(--tone);
		color: var(--on-sev);
		font: 700 14px/1 var(--font-data);
	}
	.lvl.sev-YELLOW {
		color: var(--on-yellow);
	}
	.lvl.sev-GREEN,
	.lvl.sev-ORANGE {
		color: var(--on-orange);
	}
	.bolt {
		color: var(--tone);
		font-weight: 700;
	}
	.more {
		color: var(--muted);
		font-weight: 500;
	}
	.see {
		flex: none;
		font-size: 13px;
		font-weight: 600;
		padding: 5px 12px;
		border: 1px solid var(--line);
		border-radius: 999px;
		color: var(--ink);
		text-decoration: none;
	}
	.now {
		grid-area: now;
	}
	.hero {
		display: flex;
		align-items: center;
		gap: 14px;
	}
	.icon {
		display: flex;
	}
	.t {
		font: 600 54px/1 var(--font-display);
		color: var(--figure);
	}
	.d {
		display: flex;
		flex-direction: column;
		gap: 2px;
		font-size: 14px;
		color: var(--muted);
	}
	.d b {
		font-size: 18px;
		color: var(--ink);
	}
	.wind-now {
		display: inline-flex;
		align-items: center;
		gap: 5px;
	}
	.wind-now svg {
		color: var(--figure);
		flex: none;
	}
	.d .wind-now b {
		font-size: 14px;
	}
	/* On the next line as a whole, and cut only where a line is too short for it. */
	.whole {
		display: inline-block;
	}
	.rain {
		grid-area: rain;
	}
	.head {
		margin: 0;
		font-weight: 600;
	}
	/* When the rain announced is likely to start: a band behind the bars, in the ink of the page, never a colour of rain. */
	.when {
		fill: var(--muted);
		opacity: 0.16;
	}
	.when-top {
		fill: var(--muted);
	}
	.when-words {
		margin: 0;
		font-size: 13px;
	}
	.bars svg {
		display: block;
		width: 100%;
	}
	.lbl {
		font: 10px var(--font-data);
		fill: var(--muted);
	}
	.quarters {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: 6px;
	}
	.quarters li {
		border: 1px solid var(--line);
		border-radius: 8px;
		padding: 5px 4px;
		display: flex;
		flex-direction: column;
		align-items: center;
		font-size: 11px;
		color: var(--muted);
	}
	/* No colour of its own: a quarter hour written 0 is in the ink of the page, the others in their class (`rainTone`). */
	.quarters b {
		font-size: 13px;
	}
	.quarters b.word {
		font-weight: 600;
		color: var(--ink);
	}
	.tile[hidden] {
		display: none;
	}
	/* The room of the two blocks it stands for, side by side on a computer, one over the other on a phone. */
	.card-strips {
		grid-row: days-start / hours-end;
		grid-column: 1 / -1;
		min-width: 0;
		padding-block: 6px;
	}
	/* Under the blocks of the site that stand for them: as wide as they will be, which the card measures, and no height. */
	.card-strips.late {
		align-self: start;
		height: 0;
		padding: 0;
		overflow: hidden;
		visibility: hidden;
	}
	.massif {
		grid-area: massif;
	}
	.bra {
		margin: 0;
		display: flex;
		gap: 10px;
		align-items: center;
	}
	.bra > span:last-child {
		display: flex;
		flex-direction: column;
		font-size: 14px;
	}
	.bra .lvl {
		min-width: 36px;
		height: 36px;
		font-size: 20px;
	}
	dl {
		margin: 0;
		display: grid;
		grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
		gap: 10px;
	}
	dt {
		font-size: 12px;
		color: var(--muted);
	}
	dd {
		margin: 0;
		font-size: 14px;
	}
	/* Its room is kept from the start, whatever the answer says: nothing under it moves. */
	.answer {
		grid-area: answer;
		min-height: 52px;
	}
	.gos {
		grid-area: go;
		display: flex;
		flex-wrap: wrap;
		gap: 12px;
	}
	.answer p {
		margin: 0;
		font-size: 15px;
	}
	.answer .say {
		font: 600 24px/1.2 var(--font-display);
	}
	h2 a {
		color: inherit;
		text-decoration: none;
	}
	h2 a span {
		margin-left: 4px;
		color: var(--accent);
	}
	h2 a:hover {
		color: var(--accent);
	}
	.hint {
		font-size: 12px;
		color: var(--muted);
	}
	.hours {
		grid-area: hours;
	}
	.days {
		grid-area: days;
	}
	.days ol {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(6, minmax(0, 1fr));
		gap: 8px;
	}
	.days li {
		position: relative;
		border: 1px solid var(--line);
		border-radius: 10px;
		padding: 10px;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 6px;
		min-width: 0;
		font-size: 13px;
	}
	.night {
		display: flex;
		align-items: center;
		gap: 8px;
		margin: 10px 0 0;
		font-size: 13px;
		line-height: 1.3;
	}
	.night svg {
		flex: none;
	}
	.days li.today {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	/* An answer without hours: the days take their room. */
	.grid:not(:has(.hours)) .days {
		grid-column: 1 / -1;
	}
	.name {
		font-weight: 700;
	}
	/* The whole cell opens its day. */
	.name a {
		color: inherit;
		text-decoration: none;
	}
	.name a::after {
		content: '';
		position: absolute;
		inset: 0;
		border-radius: 10px;
	}
	.days li:hover {
		border-color: var(--accent);
	}
	.temps b {
		font-size: 18px;
	}
	.rainbar {
		width: 100%;
		height: 5px;
		border-radius: 3px;
		background: var(--line);
		overflow: hidden;
	}
	.rainbar span {
		display: block;
		height: 100%;
		background: var(--figure);
	}
	.rainbar.dry {
		visibility: hidden;
	}
	.facts {
		width: 100%;
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		gap: 4px;
		color: var(--figure);
	}
	.snow {
		color: var(--ink);
	}
	.facts > span,
	.wind {
		white-space: nowrap;
	}
	.wind {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		font-size: 12px;
		flex-wrap: wrap;
		justify-content: center;
	}
	.links {
		grid-area: links;
	}
	.links a {
		display: flex;
		flex-direction: column;
		padding: 10px 12px;
		border: 1px solid var(--line);
		border-radius: 10px;
		color: var(--ink);
		text-decoration: none;
	}
	.links a:hover {
		border-color: var(--accent);
	}
	.links a span {
		font-size: 12px;
		color: var(--muted);
	}
	.foot {
		display: flex;
		justify-content: space-between;
		align-items: start;
		gap: 12px;
		flex-wrap: wrap;
		font-size: 12px;
	}
	@media (max-width: 1099px) {
		.grid {
			grid-template-columns: repeat(2, minmax(0, 1fr));
			grid-template-areas:
				'alerts alerts'
				'answer answer'
				'go go'
				'now rain'
				'days days'
				'hours hours'
				'massif links';
		}
	}
	/* On a phone the grid folds into pairs: the alerts two by two, the figures of now two by two, the days as rows. */
	@media (max-width: 700px) {
		.grid {
			grid-template-columns: minmax(0, 1fr);
			grid-template-areas: 'alerts' 'answer' 'go' 'now' 'rain' 'days' 'hours' 'massif' 'links';
		}
		.alerts {
			flex-direction: column;
			align-items: stretch;
			border: none;
			background: none;
			padding: 0;
		}
		.alerts ul {
			display: grid;
			grid-template-columns: 1fr 1fr;
			gap: 8px;
		}
		.alerts li {
			border: 1px solid color-mix(in srgb, var(--tone) 55%, var(--line));
			background: color-mix(in srgb, var(--tone) 12%, var(--surface));
			border-radius: 12px;
			padding: 10px;
			font-size: 14px;
		}
		.alerts li .muted {
			font-size: 12px;
			font-weight: 500;
		}
		/* Alone on its line, an alert takes the whole of it: a warning is then two lines, not five in half the width. */
		.alerts li.calm,
		.alerts li:nth-child(odd):last-child,
		.alerts li:nth-child(odd):has(+ .calm) {
			grid-column: 1 / -1;
		}
		/* The room of a warning of two lines while the warnings are read. */
		.alerts.reading li:only-child {
			min-height: 64px;
		}
		.waiting .now {
			min-height: 135px;
		}
		.see {
			align-self: flex-start;
		}
		.t {
			font-size: 48px;
		}
		.links {
			display: grid;
			grid-template-columns: 1fr 1fr;
		}
		.links header {
			grid-column: 1 / -1;
		}
		/* Every figure of a day stays, under each other in a narrow column, never wider than its cell: a column takes the room of its
		   words, and the strip scrolls where six do not fit (snow, large text). */
		.days ol {
			gap: 4px;
			grid-template-columns: none;
			grid-auto-flow: column;
			grid-auto-columns: minmax(max-content, 1fr);
			overflow-x: auto;
			overscroll-behavior-x: contain;
			padding: 2px 0;
		}
		.days {
			padding-inline: 8px;
		}
		.days li {
			padding: 8px 2px;
			gap: 4px;
			font-size: 11px;
		}
		.days .wind {
			font-size: 11px;
			flex-direction: column;
			gap: 2px;
		}
		.days .facts,
		.days .wind {
			font-family: var(--font-body);
		}
		.temps {
			display: flex;
			flex-direction: column;
			align-items: center;
		}
		.facts {
			flex-direction: column;
			align-items: center;
			font-size: 11px;
		}
	}
</style>
