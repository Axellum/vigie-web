<script lang="ts">
	// The home page: one place on one screen, as an editorial grid. At the top the band of alerts (the official warnings, the
	// avalanche danger, the storms the model forecasts, the drought restrictions), then the weather now, the rain of the hour, the
	// air, the water and the mountains, the next five days and the shortcuts to the other views. The place is in the address
	// (`#lat,lon,km`, as on the place's page), else the first place this browser follows, else the visitor chooses one; only a
	// position rounded to the weather grid leaves the browser. A value the API did not give is left out.
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { onMount, untrack } from 'svelte';
	import { afterNavigate, goto } from '$app/navigation';
	import { page } from '$app/state';
	import Credits from '#lib/components/Credits.svelte';
	import PlaceSearch from '#lib/components/PlaceSearch.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import { avalancheLevelLabel, avalancheText, avalancheTone } from '#lib/avalanches.js';
	import { droughtLevelLabel } from '#lib/drought.js';
	import {
		FOLLOWED_EVENT,
		FOLLOWED_KEY,
		readFollowed,
		sameSpot,
		type AccountPlace,
		type FollowedPlace,
		type AccountKept
	} from '#lib/followed.js';
	import { homeAlerts, homeDays, rainQuarters, rainBarWidth } from '#lib/homeBoard.js';
	import { percent } from '#lib/format.js';
	import { translator, type Key } from '#lib/i18n.js';
	import { parsePlace, placeHash, type Place } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { PlaceNamer } from '#lib/placeNamer.svelte.js';
	import { PlaceState } from '#lib/placeState.svelte.js';
	import { warningHref, warningTitle } from '#lib/rows.js';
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
		NO_RATE_DASH,
		boltSvg,
		stormColour,
		stormKey,
		wmoKind
	} from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { dayRainColour, rainTone, stripTone, tempTone } from '#lib/widget/stripTones.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	/** The radius of the warnings and hazards around the place when its address gives none: the map's "here". */
	const RADIUS_KM = 50;
	let place = $state<Place | null>(null);
	let radiusKm = $state(RADIUS_KM);
	let placeName = $state<string | null>(null);
	let followed = $state<FollowedPlace[]>([]);
	/** The places of the account signed in (none without one): a place kept there is read as closely as a followed one. */
	let account = $state<AccountPlace[]>([]);
	/** The places of the account's "My page": read at about 1 km too. */
	let accountKept = $state<AccountKept[]>([]);
	/** False until the browser has read the address and the followed places: the page waits rather than flash its choice. */
	let ready = $state(false);
	let locate = $state<'idle' | 'busy' | 'denied' | 'unsupported'>('idle');
	let now = $state(Math.floor(Date.now() / 1000));

	const round3 = (v: number) => Math.round(v * 1000) / 1000 + 0;

	function readHash() {
		const read = parsePlace(location.hash);
		if (!read) {
			const first = followed[0];
			if (first) {
				show(first, first.name, first.radiusKm);
				return;
			}
			place = null;
			return;
		}
		if (!place || place.lat !== read.lat || place.lon !== read.lon) {
			const searched = page.state.searchedPlace;
			placeName =
				followed.find((p) => sameSpot(p, read))?.name ??
				(searched?.hash === location.hash ? searched.label : null);
		}
		place = { lat: read.lat, lon: read.lon };
		radiusKm = read.radiusKm ?? RADIUS_KM;
	}

	/** Shows a place and writes it in the address, without a new entry in the history. */
	function show(at: Place, name: string | null, km = RADIUS_KM) {
		place = { lat: round3(at.lat), lon: round3(at.lon) };
		placeName = name ?? followed.find((p) => sameSpot(p, at))?.name ?? null;
		radiusKm = km;
		goto(placeHash(place, radiusKm), { shallow: true, replace: true });
	}

	function locateMe() {
		if (!('geolocation' in navigator)) {
			locate = 'unsupported';
			return;
		}
		locate = 'busy';
		navigator.geolocation.getCurrentPosition(
			(position) => {
				locate = 'idle';
				show({ lat: position.coords.latitude, lon: position.coords.longitude }, null);
			},
			() => (locate = 'denied'),
			{ enableHighAccuracy: false, timeout: 15_000, maximumAge: 600_000 }
		);
	}

	// The followed places change in this tab (a place followed on its page) or in another one: their names follow.
	function readAgain(event?: Event) {
		if (event instanceof StorageEvent && event.key !== FOLLOWED_KEY && event.key !== null) return;
		followed = readFollowed();
		if (place) placeName = followed.find((p) => sameSpot(p, place!))?.name ?? placeName;
		else readHash();
	}

	onMount(() => {
		followed = readFollowed();
		if (data.accounts)
			fetch('/account/places.json')
				.then((r) => (r.ok ? r.json() : null))
				.then((body: { places?: AccountPlace[]; kept?: AccountKept[] } | null) => {
					account = body?.places ?? [];
					accountKept = body?.kept ?? [];
				})
				.catch(() => {
					// Without the account's places, its places are read as any other.
				});
		readHash();
		ready = true;
		window.addEventListener('hashchange', readHash);
		window.addEventListener(FOLLOWED_EVENT, readAgain);
		window.addEventListener('storage', readAgain);
		const clock = setInterval(() => (now = Math.floor(Date.now() / 1000)), 60_000);
		return () => {
			window.removeEventListener('hashchange', readHash);
			window.removeEventListener(FOLLOWED_EVENT, readAgain);
			window.removeEventListener('storage', readAgain);
			clearInterval(clock);
		};
	});
	// A link of the site to this page (the dock, the ribbon) changes the address without a `hashchange`: read it again.
	afterNavigate(({ to, type }) => {
		if (ready && type !== 'enter' && to?.url.pathname === '/home') readHash();
	});

	// The palette of the drawings follows the site's theme (the visitor's choice, else the system's).
	// The site's one reading of it (`siteTheme`), light until it is known.
	const dark = $derived(siteTheme.dark ?? false);
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));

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
		// A place kept in this browser or in the account: read at about 1 km, its rain of the hour every 5 minutes.
		fine: place != null && [...followed, ...account, ...accountKept].some((p) => sameSpot(p, place!))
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
			return alerts.some((a) => a.kind === 'warning') ? null : 'start.alert.none';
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
	const rainHead = $derived.by(() => {
		const h = rainHeadOf(w, first, now);
		return h && tr(h.key, { minutes: h.minutes ?? 0 });
	});
	const RAIN_W = 360,
		RAIN_H = 56;

	// --- air, water and mountains
	const avalanche = $derived(
		s.avalancheSummary?.status === 'active' && s.avalancheSummary.maxLevel != null ? s.avalancheSummary : null
	);
	const eaqi = $derived(w?.air?.eaqi ?? null);

	// --- the next days
	const days = $derived(homeDays(w, now, lang));
	// The figures of the days in the colours of their steps, as the card's (`stripTones`), in the theme of the palette (light until
	// the site's is known). The rain, in the class of the radar of its rate (a day by its wettest hour), takes the site's theme
	// itself (`siteTheme.tone`): null on the server, so no colour of rain is drawn before the theme is known, whether or not the
	// weather is already there when the page is drawn.
	const tone = $derived(dark ? 'dark' : 'light');

	// A place without a name (a position, a link) is named as the app names it.
	const namer = new PlaceNamer(
		() => (placeName ? null : place),
		() => lang
	);
	const shownName = $derived(placeName ?? namer.name);
	const hash = $derived(place ? placeHash(place, radiusKm) : '');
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
				<div class="search"><PlaceSearch {lang} onpick={(p, label) => show(p, label)} /></div>
				<button type="button" class="btn" onclick={locateMe} disabled={locate === 'busy'}>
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
								<span class="lvl" aria-hidden="true">{a.level}</span>
								<span
									>{tr('start.alert.avalanche', { n: a.level })}{#if a.region}{' · '}{a.region}{/if}</span
								>
							{:else if a.kind === 'storm'}
								<span class="bolt" aria-hidden="true">ϟ</span>
								<span
									>{tr(`start.alert.storm.${a.level}` as Key)}{#if a.peak != null}{' '}<span class="muted"
											>({tr('start.alert.stormPeak', { v: f.unit(a.peak, '', 2).trim() })})</span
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
				<a class="see" href="/near{hash}">{tr('start.seePlace')} ›</a>
			</section>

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
							{#if c.rainMm != null && c.rainMm > 0}
								<!-- The rain of the last hour, a rate, in the colour of its class of the radar, as the card's. -->
								{@const [before, after] = tr('start.rainNow', { v: '\u0000' }).split('\u0000')}
								<span class="data"
									>{before}<span style:color={rainTone(siteTheme.tone, c.rainMm)}
										>{f.unit(c.rainMm, 'mm')}</span
									>{after}</span
								>
							{/if}
						</div>
					</div>
					<div class="minis">
						{#if c.windKmh != null}
							<div class="mini">
								<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" class="arrow">
									{#if windTo(c.windDeg) != null}
										<g transform="rotate({windTo(c.windDeg)} 12 12)">
											<path d="M12 3 17 13h-4v8h-2v-8H7Z" fill="currentColor" />
										</g>
									{:else}<circle cx="12" cy="12" r="5" fill="currentColor" />{/if}
								</svg>
								<div>
									<b class="data">{f.wind(c.windKmh)}</b>
									<span
										>{#if c.windDeg != null}{compass(
												lang,
												c.windDeg
											)}{/if}{#if c.windDeg != null && c.gustKmh != null}{' · '}{/if}{#if c.gustKmh != null}{tr(
												'board.gusts',
												{ v: f.wind(c.gustKmh) }
											)}{/if}</span
									>
								</div>
							</div>
						{/if}
						{#if c.pressureHpa != null}
							<div class="mini">
								<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true">
									<path
										d="M4 17a8 8 0 1 1 16 0M12 17l4-6"
										fill="none"
										stroke="currentColor"
										stroke-width="2"
										stroke-linecap="round"
									/>
								</svg>
								<div>
									<b class="data">{Math.round(c.pressureHpa)} hPa</b>
									<span>{tr('start.pressure')}</span>
								</div>
							</div>
						{/if}
						{#if c.humidityPct != null}
							<div class="mini">
								<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true">
									<path
										d="M12 3s6 7 6 11a6 6 0 0 1-12 0c0-4 6-11 6-11Z"
										fill="none"
										stroke="currentColor"
										stroke-width="2"
									/>
								</svg>
								<div>
									<b class="data">{percent(lang, c.humidityPct)}</b>
									<span>{tr('start.humidity')}</span>
								</div>
							</div>
						{/if}
						{#if eaqi != null}
							<div class="mini">
								<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true">
									<circle cx="12" cy="12" r="8" fill="none" stroke="currentColor" stroke-width="2" />
									<path d="M8 14a4 4 0 0 0 8 0" fill="none" stroke="currentColor" stroke-width="2" />
								</svg>
								<div>
									<b>{tr(`wc.air.band.${aqiBand(eaqi)}` as Key)}</b>
									<span>{tr('start.air', { v: Math.round(eaqi) })}</span>
								</div>
							</div>
						{/if}
					</div>
				{:else if s.weather?.status === 'loading'}
					<p class="muted">{tr('start.loading')}</p>
				{:else if s.weather}
					<p class="note">{tr('error.api')}</p>
				{/if}
			</section>

			<section class="tile rain" aria-labelledby="start-rain">
				<header><h2 id="start-rain">{tr(half ? 'start.rainHalf' : 'start.rain')}</h2></header>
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
					<svg viewBox="0 0 {RAIN_W} {RAIN_H + 14}" class="bars" aria-hidden="true">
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
									stroke={P.rainLight}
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
					{#if quarters.length}
						<ol class="quarters">
							{#each quarters as q, i (q.from)}
								<li>
									<span>{tr('start.quarter', { from: i * 15, to: (i + 1) * 15 })}</span>
									<!-- A quarter hour's rain by its rate (×4), in the class of the radar; one whose only rain has no rate known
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

			<section class="tile massif" aria-labelledby="start-massif">
				<header><h2 id="start-massif">{tr('start.massif')}</h2></header>
				{#if avalanche}
					<p class="bra" style:--tone={toneVar(avalancheTone(avalanche.maxLevel) ?? 'none')}>
						<span class="lvl" aria-hidden="true">{avalanche.maxLevel}</span>
						<span>
							<b
								>{avalancheText(lang, 'summary', {
									level: avalancheLevelLabel(lang, avalanche.maxLevel ?? 0)
								})}</b
							>
							{#if avalanche.regionName}<span class="muted">{avalanche.regionName}</span>{/if}
						</span>
					</p>
				{/if}
				<dl>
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
				{#if w && !avalanche && w.air?.pm25 == null && w.air?.pm10 == null && w.river?.todayM3s == null && c?.uv == null}
					<p class="muted">{tr('start.massifNone')}</p>
				{/if}
			</section>

			<section class="tile days" aria-labelledby="start-days">
				<header><h2 id="start-days">{tr('start.days')}</h2></header>
				{#if days.length}
					<ol>
						{#each days as d, i (d.date)}
							{@const bar = rainBarWidth(days, d.mm)}
							<li class:today={i === 0}>
								<span class="name"
									>{d.name}{#if d.storm}<span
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
									><span style:width="{bar ?? 0}%"></span></span
								>
								<span class="facts data">
									{#if d.mm != null}<span
											style:color={dayRainColour(siteTheme.tone, {
												rainMm: d.mm,
												rainPeakMmH: d.rainPeakMmH
											})}>{f.unit(d.mm, 'mm', 1)}</span
										>{/if}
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
												>{tr('board.gustsShort', { v: f.wind(d.gustMaxKmh).split(' ')[0] })}</span
											>{/if}
									</span>
								{/if}
							</li>
						{/each}
					</ol>
				{:else if s.weather?.status === 'loading'}
					<p class="muted">{tr('start.loading')}</p>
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
	/* The whole width of the screen, as the map: the grid holds one place on one screen. */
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
			'now now now now now rain rain rain rain massif massif massif'
			'days days days days days days days days days links links links';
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
		min-height: 262px;
	}
	.waiting .rain {
		min-height: 212px;
	}
	.waiting .massif {
		min-height: 142px;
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
	.minis {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 8px;
	}
	.mini {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 8px 10px;
		border: 1px solid var(--line);
		border-radius: 10px;
		color: var(--figure);
		min-width: 0;
	}
	.mini div {
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	.mini b {
		color: var(--ink);
		font-size: 15px;
	}
	.mini span {
		color: var(--muted);
		font-size: 12px;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}
	.rain {
		grid-area: rain;
	}
	.head {
		margin: 0;
		font-weight: 600;
	}
	.bars {
		width: 100%;
		height: auto;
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
		grid-template-columns: 1fr 1fr;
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
	.days {
		grid-area: days;
	}
	.days ol {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(5, minmax(0, 1fr));
		gap: 8px;
	}
	.days li {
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
	.days li.today {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	.name {
		font-weight: 700;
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
				'now now'
				'rain massif'
				'days days'
				'links links';
		}
	}
	/* On a phone the grid folds into pairs: the alerts two by two, the figures of now two by two, the days as rows. */
	@media (max-width: 700px) {
		.grid {
			grid-template-columns: minmax(0, 1fr);
			grid-template-areas: 'alerts' 'now' 'rain' 'massif' 'links' 'days';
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
		.alerts li.calm {
			grid-column: 1 / -1;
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
		.days ol {
			grid-template-columns: minmax(0, 1fr);
		}
		.days li {
			display: grid;
			grid-template-columns: 54px 36px minmax(0, 1fr) auto;
			grid-template-areas: 'name icon bar temps' 'name icon facts temps' 'name icon wind temps';
			align-items: center;
			gap: 2px 10px;
		}
		.days .name {
			grid-area: name;
		}
		.days .icon {
			grid-area: icon;
		}
		.days .temps {
			grid-area: temps;
		}
		.days .rainbar {
			grid-area: bar;
		}
		.days .facts {
			grid-area: facts;
		}
		.days .wind {
			grid-area: wind;
			justify-content: start;
		}
	}
</style>
