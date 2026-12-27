<script lang="ts">
	// The whole weather of a town clicked on the home map: the Home Assistant card of vigie-api with its home and Day pages
	// (`HomeCard`, fed by `/data/card.json` and the town's official warnings as the widget page feeds it), then the air, the fires
	// seen by satellite, the drought and the surf spots nearest, from the same answer. A column of the card's hours under the
	// pointer says its whole hour. Where the card draws no home page (its rule `cardDrawsHome`: outside France, or when the API
	// fell back to another forecast), the site's own reading of the place instead, as on the "near me" page. Beside the map on a
	// computer, a sheet from the bottom on a phone. A beach or a ski area of the list of the towns (`kind`) has the same card, with
	// what it is and the button of its own page: "Beach" opens the Sea page of the surf spot nearest to it, 5 km away at most,
	// "Mountain" the Mountain page of the ski area; a beach with no spot that near has no button (the owner's choice for the Home
	// Assistant card, 2026-12-19, taken for the site: "Le masquer"). A beach has its sea over its weather (`BeachFacts`), a ski area
	// the depth of its snow (`said`).
	import { onMount } from 'svelte';
	import { homeStyle } from '#lib/homeStyle.svelte.js';
	import HomeCard from '#lib/widget/components/HomeCard.svelte';
	import BeachFacts from '#lib/components/BeachFacts.svelte';
	import { droughtInBubble } from '#lib/drought.js';
	import PointWeather from '#lib/components/PointWeather.svelte';
	import type { BeachTurns } from '#lib/placeMarks.js';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import SurfSpotRow from '#lib/components/SurfSpotRow.svelte';
	import { number, percentSign } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { fetchEarly } from '#lib/earlyFetch.js';
	import { distanceKm } from '#lib/near.js';
	import { nearSurfSpots, type SurfOverview, type SurfSpotNow } from '#lib/surf.js';
	import { SURF_URL, townCardUrl } from '#lib/townCardRequests.js';
	import { pointFromApi } from '#lib/transform.js';
	import type { PointWeather as Weather } from '#lib/types.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import { hourLabel } from '#lib/widget/boardArt.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { rainTone } from '#lib/widget/stripTones.js';
	import { cardDrawsHome } from '#lib/widget/cardFit.js';
	import { cardData, type CardAnswer, type CardData, type CardWarnings } from '#lib/widget/homeCard.js';
	import type { StaleWarnings as StaleWarningsOf } from '#lib/warningsFeed.js';
	import { pistesHref } from '#lib/skiPistesLink.js';
	import type { SkiPisteIndexItem } from '#lib/skiPistes.js';
	import { BEACH_SPOT_KM, placePagePath, type TownPlaceKind } from '#lib/townPlaces.js';

	let {
		lang,
		name,
		lat,
		lon,
		kind = null,
		placeId = null,
		turns = null,
		said = null,
		dark,
		warnings,
		staleWarnings = [],
		pistes = null,
		onpistes,
		onopen,
		onclose
	}: {
		lang: Lang;
		name: string;
		lat: number;
		lon: number;
		/** A beach or a ski area of the list of the towns, and its id in the API's catalogue; null for a town. */
		kind?: TownPlaceKind | null;
		placeId?: string | null;
		/** The turns of the sea at the beach, those of its pill; null for one of a lake or a river, or when they are not known. */
		turns?: BeachTurns | null;
		/** The snow of the ski area in words, under its name; null: nothing to say. */
		said?: string | null;
		dark: boolean;
		/** The town's official warnings for the card; null while they are read. */
		warnings: CardWarnings | null;
		/** Those that come from an old copy, said under the card, which has no place for it. */
		staleWarnings?: StaleWarningsOf[];
		/** The ski area whose runs the card offers on the relief; null: no button. */
		pistes?: SkiPisteIndexItem | null;
		/** Opens them on this map; absent, or in another tab: their address. */
		onpistes?: (area: SkiPisteIndexItem) => void;
		/** A place the visitor keeps is opened by the home page itself, which reads it at about 1 km; absent: the link to its page. */
		onopen?: () => void;
		onclose: () => void;
	} = $props();
	const tr = $derived(translator(lang));

	let status = $state<'loading' | 'ok' | 'budget' | 'error'>('loading');
	let answer = $state<CardAnswer | null>(null);
	let spots = $state<{ spot: SurfSpotNow; km: number }[]>([]);
	const data = $derived<CardData | null>(answer ? cardData({ name, lang, answer, warnings }) : null);
	const drawsHome = $derived(answer ? cardDrawsHome(answer.point) : false);
	const weather = $derived<Weather | null>(answer ? pointFromApi(answer.point) : null);
	/** "Weather", and what the place is for a beach or a ski area. */
	const heading = $derived(
		kind ? `${tr('frame.family.weather')} · ${tr(`towns.kind.${kind}`)}` : tr('frame.family.weather')
	);
	/** The page a beach's or a ski area's button opens; null: no button. */
	const go = $derived.by(() => {
		if (kind === 'ski_area' && placeId)
			return {
				href: placePagePath('ski_area', placeId),
				label: tr('towns.goMountain'),
				about: tr('towns.goMountainAbout')
			};
		const spot = kind === 'beach' ? spots[0] : undefined;
		if (spot && spot.km <= BEACH_SPOT_KM)
			return {
				href: placePagePath('beach', spot.spot.id),
				label: tr('towns.goBeach'),
				about: tr('towns.goBeachAbout', { name: spot.spot.name, km: number(lang, spot.km, 1) })
			};
		return null;
	});
	const hasMore = $derived(
		!!weather && (!!weather.air || !!weather.fires || droughtInBubble(weather.drought) || spots.length > 0)
	);

	$effect(() => {
		const url = townCardUrl({ lat, lon });
		status = 'loading';
		answer = null;
		let gone = false;
		fetchEarly(url)
			.then(async (r) => {
				if (gone) return;
				if (r.status === 503) status = 'budget';
				else if (!r.ok) status = 'error';
				else {
					answer = (await r.json()) as CardAnswer;
					status = 'ok';
				}
			})
			.catch(() => !gone && (status = 'error'));
		return () => (gone = true);
	});

	$effect(() => {
		spots = [];
		if (!nearSurfSpots({ lat, lon })) return;
		let gone = false;
		fetchEarly(SURF_URL)
			.then((r) => (r.ok ? (r.json() as Promise<SurfOverview>) : null))
			.then((o) => {
				if (gone || !o) return;
				spots = o.spots
					.map((spot) => ({ spot, km: distanceKm({ lat, lon }, spot) }))
					.filter((s) => s.km <= 30)
					.sort((a, b) => a.km - b.km)
					.slice(0, 3);
			})
			.catch(() => {});
		return () => (gone = true);
	});

	// --- a column of the card's hours under the pointer: its whole hour --------------------------------------------------------
	let body: HTMLDivElement;
	/** A line of the tip: its label, its value, the colour of the value and what follows it. */
	type TipLine = [string, string, (string | null)?, string?];
	let tip = $state<{ left: number; top: number; lines: TipLine[]; head: string } | null>(null);
	type RawHour = Record<string, number | boolean | null | undefined>;
	const val = (h: RawHour, k: string) => (typeof h[k] === 'number' ? (h[k] as number) : null);

	function columnAt(
		event: PointerEvent
	): { cols: HTMLElement; index: number; n: number; step: number } | null {
		const cols = event
			.composedPath()
			.find((el): el is HTMLElement => el instanceof HTMLElement && el.classList.contains('cols'));
		if (!cols) return null;
		const hours = [...cols.querySelectorAll('.hr')].map((el) => /(\d{1,2})/.exec(el.textContent ?? '')?.[1]);
		const n = cols.querySelectorAll('.cl').length;
		if (!n || hours.length < 2 || hours.some((h) => h == null)) return null;
		const step = (Number(hours[1]) - Number(hours[0]) + 24) % 24 || 1;
		const rect = cols.getBoundingClientRect();
		const index = Math.floor(((event.clientX - rect.left) / rect.width) * n);
		return index >= 0 && index < n ? { cols, index, n, step } : null;
	}

	function onmove(event: PointerEvent) {
		if (event.pointerType !== 'mouse' || !answer) return void (tip = null);
		const at = columnAt(event);
		const raw = (answer.point as { hourly?: RawHour[]; utc_offset_s?: number } | null) ?? {};
		if (!at || !Array.isArray(raw.hourly)) return void (tip = null);
		const now = Math.floor(Date.now() / 1000);
		const from = now - (now % 3600) + at.index * at.step * 3600;
		const to = from + at.step * 3600;
		const hours = raw.hourly.filter(
			(h) => typeof h.time_utc === 'number' && h.time_utc >= from && h.time_utc < to
		);
		if (!hours.length) return void (tip = null);
		const h0 = hours[0];
		const off = raw.utc_offset_s ?? 0;
		const sum = (k: string) => hours.reduce((a, h) => a + (val(h, k) ?? 0), 0);
		const max = (k: string) => Math.max(...hours.map((h) => val(h, k) ?? -Infinity));
		const codes = hours.map((h) => val(h, 'weather_code')).filter((c): c is number => c != null);
		// Rounded as the card writes it (`number`): -0.5 is 0, -2.5 is -2, never -0. An unknown value is left out with its words,
		// never a dash (« aucun tiret pour une valeur inconnue »), and a line with nothing known with its label.
		const known = (v: number | null): v is number => v != null && Number.isFinite(v);
		const n = (v: number, d = 0) => number(lang, v, d);
		const some = (k: string) => hours.some((h) => known(val(h, k)));
		const join = (...parts: (string | null)[]) => parts.filter((p): p is string => !!p).join(' · ');
		const chance = max('precipitation_probability_pct');
		const wind = hours.reduce((a, h) => a + (val(h, 'wind_kmh') ?? 0), 0) / hours.length;
		const gust = max('wind_gust_kmh');
		const deg = val(h0, 'wind_deg');
		const rain = sum('precipitation_mm');
		const [t0, feels] = [val(h0, 'temp_c'), val(h0, 'feels_like_c')];
		const clouds = [val(h0, 'cloud_low_pct'), val(h0, 'cloud_mid_pct'), val(h0, 'cloud_high_pct')];
		const [dew, hpa] = [val(h0, 'dew_point_c'), val(h0, 'pressure_hpa')];
		const all: TipLine[] = [
			[
				tr('towns.col.temp'),
				known(t0)
					? `${n(t0)}°${known(feels) ? ` (${tr('towns.feels', { t: n(feels) })})` : ''}`
					: known(feels)
						? tr('towns.feels', { t: n(feels) })
						: ''
			],
			// The rain of the hours in the colour of the class of its rate over them, as the card's (`rainTone`).
			some('precipitation_mm')
				? [
						tr('towns.col.rain'),
						`${n(rain, 1)} mm`,
						rainTone(siteTheme.tone, rain, 60 * hours.length),
						Number.isFinite(chance) && chance > 0 ? ` · ${tr('towns.col.chance', { pct: chance })}` : ''
					]
				: [tr('towns.col.rain'), ''],
			[
				tr('towns.col.wind'),
				join(
					some('wind_kmh') ? `${n(wind)} km/h${known(deg) ? ` ${compass(lang, deg)}` : ''}` : null,
					known(gust) ? tr('towns.gusts', { v: n(gust) }) : null
				)
			],
			// The three layers together or not at all: one missing, the others could not be told apart.
			[
				tr('towns.col.clouds'),
				clouds.every(known) ? `${clouds.map((c) => n(c!)).join(' / ')}${percentSign(lang)}` : ''
			],
			[tr('towns.col.dew'), join(known(dew) ? `${n(dew)}°` : null, known(hpa) ? `${n(hpa)} hPa` : null)]
		];
		const lines = all.filter((line) => !!line[1]);
		const iso0 = val(h0, 'freezing_level_m');
		if (known(iso0)) lines.push([tr('towns.col.iso0'), `${n(iso0)} m`]);
		const box = body.getBoundingClientRect();
		const col = at.cols.getBoundingClientRect();
		const colLeft = col.left + (col.width / at.n) * at.index;
		const width = 250;
		tip = {
			// The sky of the hours, left out when none of them has one.
			head: `${hourLabel(lang, from, off)} – ${hourLabel(lang, to, off)}${codes.length ? ` · ${skyLabel(lang, Math.max(...codes))}` : ''}`,
			lines,
			left: Math.max(4, Math.min(colLeft - box.left + col.width / at.n + 6, box.width - width - 4)),
			top: col.bottom - box.top + body.scrollTop + 6
		};
	}

	let closeButton: HTMLButtonElement;
	onMount(() => {
		homeStyle.start();
		closeButton?.focus({ preventScroll: true });
	});
</script>

<section class="townCard" aria-label={tr('towns.cardOf', { name })} data-testid="town-card">
	<header>
		<div>
			<p class="kind">{heading} · <b>{name}</b></p>
			{#if said}<p class="said" data-testid="place-said">{said}</p>{/if}
			<a
				class="link"
				href="/near#{lat.toFixed(3)},{lon.toFixed(3)}"
				onclick={(event) => {
					if (!onopen || event.ctrlKey || event.metaKey || event.shiftKey) return;
					event.preventDefault();
					onopen();
				}}>{tr('towns.placePage')}</a
			>
			{#if go || pistes}<div class="gos">
					{#if go}
						<a class="go" href={go.href} title={go.about} aria-label={go.about} data-testid="place-go">
							<svg viewBox="0 0 20 20" aria-hidden="true">
								{#if kind === 'beach'}
									<path
										d="M2 8c2-1.6 4-1.6 6 0s4 1.6 6 0 3-1.2 4-.4M2 13.5c2-1.6 4-1.6 6 0s4 1.6 6 0 3-1.2 4-.4"
									/>
								{:else}
									<path d="M2.5 16.5L10 3.5l7.5 13zM6.8 9.2L10 10.8 13.2 9.2" />
								{/if}
							</svg>
							<span>{go.label}</span>
						</a>
					{/if}
					{#if pistes}
						<a
							class="go"
							href={pistesHref(pistes.id)}
							title={tr('ski.pistes.openAbout', { name: pistes.name })}
							aria-label={tr('ski.pistes.openAbout', { name: pistes.name })}
							data-testid="place-pistes"
							onclick={(event) => {
								if (!onpistes || !pistes || event.ctrlKey || event.metaKey || event.shiftKey) return;
								event.preventDefault();
								onpistes(pistes);
							}}
						>
							<svg viewBox="0 0 20 20" aria-hidden="true"
								><path d="M2.5 16.5L10 3.5l7.5 13zM10 3.5c-2 4 3 5 1 8s-2 3-2 5" /></svg
							>
							<span>{tr('ski.pistes.open')}</span>
						</a>
					{/if}
				</div>{/if}
		</div>
		<button type="button" class="x" bind:this={closeButton} aria-label={tr('towns.close')} onclick={onclose}>
			<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
		</button>
	</header>
	<!-- svelte-ignore a11y_no_static_element_interactions -->
	<div class="body" bind:this={body} onpointermove={onmove} onpointerleave={() => (tip = null)}>
		{#if status === 'loading'}
			<p class="muted small">{tr('detail.loading')}</p>
		{:else if status === 'budget'}
			<p class="note">{tr('near.weatherBudget')}</p>
		{:else if status === 'error'}
			<p class="note">{tr('near.weatherFailed')}</p>
		{/if}
		{#if kind === 'beach'}<BeachFacts {lang} {lat} {lon} {weather} {turns} />{/if}
		{#if data && drawsHome}
			<div class="card"><HomeCard {name} {lang} {dark} {data} style={homeStyle.value ?? 'sky'} /></div>
			<StaleWarnings {lang} countries={staleWarnings} />
		{:else if weather}
			<div class="own" data-testid="town-card-own">
				<PointWeather {lang} {weather} place={{ lat, lon }} parts={['now', 'rain', 'charts', 'days']} />
			</div>
		{/if}
		{#if weather && hasMore}
			<div class="more">
				<PointWeather {lang} {weather} parts={['air', 'fires', 'drought']} />
				{#if spots.length}
					<section class="part">
						<h3>{tr('towns.spots')}</h3>
						{#each spots as s (s.spot.id)}<SurfSpotRow {lang} spot={s.spot} km={s.km} />{/each}
					</section>
				{/if}
			</div>
		{/if}
		{#if tip}
			<div class="coltip" style:left="{tip.left}px" style:top="{tip.top}px" role="tooltip">
				<b>{tip.head}</b>
				{#each tip.lines as [k, v, colour, after] (k)}<div class="l">
						<span>{k}</span><span><span style:color={colour}>{v}</span>{after ?? ''}</span>
					</div>{/each}
			</div>
		{/if}
	</div>
</section>

<style>
	.townCard {
		position: absolute;
		z-index: 7;
		top: 10px;
		right: 10px;
		bottom: 10px;
		width: min(452px, calc(100% - 20px));
		display: flex;
		flex-direction: column;
		/* 94 % opaque over the map, not the 84 % of the islands: its figures in the colours of the classes of the rain stay
		   readable at 4.5 over the darkest or lightest radar (src/lib/components/rainColours.test.ts). */
		background: color-mix(in srgb, var(--island-bg-strong, var(--surface)) 37.5%, var(--surface));
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: var(--island-radius, 14px);
		box-shadow: var(--island-shadow, 0 10px 30px rgba(0, 0, 0, 0.28));
		overflow: hidden;
	}
	header {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 8px;
		padding: 10px 12px 8px 14px;
		border-bottom: 1px solid var(--line);
	}
	.kind {
		margin: 0;
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	.kind b {
		color: var(--ink);
		font: 700 17px/1.2 var(--font-display);
		text-transform: none;
		letter-spacing: 0;
	}
	.said {
		margin: 2px 0;
		font-size: 14px;
	}
	.said::first-letter {
		text-transform: uppercase;
	}
	.link {
		font-size: 13px;
	}
	.link::after {
		content: ' ›';
	}
	/* The button of a beach's or a ski area's own page. */
	.gos {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin: 8px 0 0;
	}
	.go {
		display: flex;
		width: fit-content;
		align-items: center;
		gap: 6px;
		padding: 6px 12px 6px 9px;
		border: 1px solid var(--accent);
		border-radius: 999px;
		background: color-mix(in srgb, var(--accent) 12%, transparent);
		color: var(--ink);
		font: 600 14px/1 var(--font-body);
		text-decoration: none;
	}
	.go:hover,
	.go:focus-visible {
		background: color-mix(in srgb, var(--accent) 22%, transparent);
	}
	.go svg {
		width: 16px;
		height: 16px;
		fill: none;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.x {
		flex: none;
		width: 32px;
		height: 32px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: 8px;
		background: var(--island-bg-subtle, var(--surface));
		color: var(--island-ink, var(--ink));
		cursor: pointer;
	}
	.x svg {
		width: 14px;
		height: 14px;
		stroke: currentColor;
		stroke-width: 2;
		fill: none;
		stroke-linecap: round;
	}
	.body {
		position: relative;
		flex: 1;
		overflow-y: auto;
		padding: 0 0 12px;
	}
	.body > p {
		margin: 14px;
	}
	.card {
		min-height: 200px;
	}
	.own {
		display: flex;
		flex-direction: column;
		gap: 10px;
		padding: 10px 12px 0;
	}
	.own :global(.part) {
		margin: 0;
	}
	.own :global(.card),
	.more :global(.card),
	.more > .part {
		background: var(--island-bg-subtle, var(--surface));
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: 12px;
		padding: 12px;
	}
	.more {
		display: flex;
		flex-direction: column;
		gap: 10px;
		padding: 10px 12px 0;
	}
	.more :global(.part) {
		margin: 0;
	}
	.more h3 {
		margin: 0 0 4px;
		font-size: 15px;
	}
	.coltip {
		position: absolute;
		z-index: 2;
		width: 250px;
		padding: 8px 10px;
		/* As the card: 94 % opaque, its rain in the colour of its class readable over the radar. */
		background: color-mix(in srgb, var(--island-bg-strong, var(--surface)) 37.5%, var(--surface));
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: 10px;
		box-shadow: 0 6px 18px rgba(0, 0, 0, 0.25);
		font: 400 12px/1.35 var(--font-body);
		pointer-events: none;
	}
	.coltip b {
		display: block;
		margin-bottom: 4px;
		font-size: 13px;
	}
	.coltip .l {
		display: flex;
		justify-content: space-between;
		gap: 8px;
	}
	.coltip .l span:first-child {
		color: var(--muted);
	}
	/* A phone: a sheet from the bottom, over the lower part of the map. */
	@media (max-width: 899px) {
		/* A sheet over the page, from the bottom of the screen: the map is too short on a phone for the whole card. */
		.townCard {
			position: fixed;
			z-index: 33;
			top: auto;
			left: 0;
			right: 0;
			bottom: 0;
			width: auto;
			height: min(78dvh, 680px);
			border-radius: 18px 18px 0 0;
			border-bottom: 0;
		}
		.townCard::before {
			content: '';
			display: block;
			width: 40px;
			height: 5px;
			margin: 7px auto 0;
			border-radius: 3px;
			background: var(--line);
		}
		header {
			padding-top: 4px;
		}
	}
</style>
