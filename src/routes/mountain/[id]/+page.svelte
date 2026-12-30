<script lang="ts">
	// The page of one ski area, as the sketch "Montagne B": its cross-section from the foot to the top with the snow the model
	// gives at both and the altitude where the bulletin's danger changes; the bulletin of its massif, once, with the slopes it names
	// and the words of its service. Each thing is said once: the days, with their snow, are on the drawing, and their figures, the
	// neighbouring areas and what the snow model does not say wait in folded rows. A value the API did not give is left out.
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { snowDepths } from '#lib/skiAreas.js';
	import { onMount, untrack } from 'svelte';
	import AvalanchePanel from '#lib/components/AvalanchePanel.svelte';
	import AvalancheWords from '#lib/components/AvalancheWords.svelte';
	import Credits from '#lib/components/Credits.svelte';
	import MoreRow from '#lib/components/MoreRow.svelte';
	import MoreRows from '#lib/components/MoreRows.svelte';
	import MountainScene from '#lib/components/MountainScene.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import {
		answerInForce,
		type AvalanchesResponse,
		avalancheLevelLabel,
		avalancheServiceUrl,
		avalancheText,
		avalancheTone,
		aspectLabel,
		bandText,
		changesInTheDay,
		ratingBands
	} from '#lib/avalanches.js';
	import { pointCredits } from '#lib/credits.js';
	import { percent, dateTimeWords, dayWords } from '#lib/format.js';
	import { homeDays, rainBarWidth, rainSaid } from '#lib/homeBoard.js';
	import { translator } from '#lib/i18n.js';
	import { CARDINALS, LOCALE } from '#lib/langRules.js';
	import {
		ASPECTS,
		aboveValley,
		bulletinOfArea,
		bulletinState,
		dangerSplit,
		heightOf,
		namedAspects,
		section
	} from '#lib/mountain.js';
	import { snapToGrid } from '#lib/near.js';
	import { pistesHref } from '#lib/skiPistesLink.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { mountainKindOf } from '#lib/scene/mountainKinds.js';
	import { sceneOf } from '#lib/scene/scenes.js';
	import {
		boardPalette,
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
		stormKey
	} from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { dayRainColour, rainTone, stripTone, tempTone } from '#lib/widget/stripTones.js';
	import type { PointWeather } from '#lib/types.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	const f = $derived(placeFormat(lang));
	const area = $derived(data.area);
	// By its id: a new object of the same area does not ask its weather again.
	const areaId = $derived(data.area?.id);
	/** The bulletin read again by a page left open, for the area it was read for. */
	let again = $state.raw<{ id: string; value: AvalanchesResponse | null } | null>(null);
	const fresh = $derived(again?.id === areaId ? again : null);
	const av = $derived(fresh ? fresh.value : data.avalanches);

	// The browser's clock, read again every minute: the past steps of the rain drop out, a bulletin past its validity says so.
	let now = $state(0);
	onMount(() => {
		now = Math.floor(Date.now() / 1000);
		const timer = setInterval(() => (now = Math.floor(Date.now() / 1000)), 60_000);
		return () => clearInterval(timer);
	});
	// The site's clock until the browser's is read: a page made from an old copy never shows a bulletin that is over.
	const bra = $derived(bulletinState(av, !fresh && data.avalanchesFailed, now || data.madeAt));
	/** What is in force beside the bulletin of the card; null most of the time. */
	const otherBulletins = $derived.by(() => {
		const held = av && answerInForce(av, now || data.madeAt);
		if (held?.status !== 'active') return null;
		const shown = bra.kind === 'active' ? bra.bulletin.id : null;
		const bulletins = held.bulletins.filter((b) => b.id !== shown);
		return bulletins.length ? { ...held, maxLevel: bulletins[0].maxLevel, bulletins } : null;
	});
	// A page left open reads the bulletin again, and it alone: every 15 minutes, every 5 when there is none to show. A reading that
	// fails changes nothing: the bulletin on show stays until its own end.
	let askedAt = 0;
	$effect(() => {
		const at = now;
		const missing = bra.kind === 'over' || bra.kind === 'unreadable';
		const id = areaId;
		if (!at || document.visibilityState !== 'visible') return;
		if (!askedAt) askedAt = at;
		else if (at - askedAt >= (missing ? 300 : 900)) {
			askedAt = at;
			const a = untrack(() => data.area);
			const node = snapToGrid({ lat: a.lat, lon: a.lon });
			fetch(`/data/avalanches.json?lat=${node.lat}&lon=${node.lon}`, { cache: 'no-cache' })
				.then(async (r) => {
					const own = r.ok ? bulletinOfArea((await r.json()) as AvalanchesResponse, a) : 'other';
					if (own !== 'other' && own?.status !== 'unavailable') again = { id, value: own };
				})
				.catch(() => undefined);
		}
	});

	const bulletin = $derived(bra.kind === 'active' ? bra.bulletin : null);

	// The weather of the valley: the point of the area's cell, asked by the browser as on the place's page.
	let weather = $state<
		{ id: string; status: 'loading' | 'budget' | 'error' } | { id: string; status: 'ok'; value: PointWeather }
	>({ id: '', status: 'loading' });
	$effect(() => {
		void areaId;
		const a = untrack(() => data.area);
		if (!a) return;
		const id = a.id;
		const grid = snapToGrid({ lat: a.lat, lon: a.lon });
		const controller = new AbortController();
		weather = { id, status: 'loading' };
		fetch(`/data/point.json?lat=${grid.lat}&lon=${grid.lon}`, { signal: controller.signal })
			.then(async (r) => {
				if (r.status === 503 && (await r.json().catch(() => ({})))?.reason === 'budget')
					weather = { id, status: 'budget' };
				else if (!r.ok) weather = { id, status: 'error' };
				else weather = { id, status: 'ok', value: (await r.json()) as PointWeather };
			})
			.catch((e: { name?: string }) => {
				if (e?.name !== 'AbortError') weather = { id, status: 'error' };
			});
		return () => controller.abort();
	});
	const w = $derived(weather.status === 'ok' && weather.id === area?.id ? weather.value : null);
	const at = $derived(now);

	// The site's one reading of it (`siteTheme`), dark until it is known.
	const dark = $derived(siteTheme.dark ?? true);
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));

	/** A day of Paris inside a sentence, with its hour when asked: « samedi 20 décembre, 16 h ». */
	const dateOf = (iso: string, withHour = false) => {
		const at = new Date(iso.length === 10 ? `${iso}T12:00:00Z` : iso);
		return withHour
			? dateTimeWords(lang, at.getTime() / 1000, 'Europe/Paris')
			: dayWords(lang, at, 'Europe/Paris');
	};
	const nf = (v: number) => new Intl.NumberFormat(LOCALE[lang]).format(Math.round(v));
	/** An altitude: "2 765 m", its figure and unit kept on one line. */
	const m = (v: number) => `${nf(v)}\u00a0m`;
	const dot = (parts: (string | null | false | undefined)[]) => parts.filter(Boolean).join(' · ');

	// --- the head
	const facts = $derived(
		area
			? dot([
					area.massifName && tr('mountain.massif', { name: area.massifName }),
					area.footM != null &&
						area.topM != null &&
						tr('ski.altitudeRange', { foot: nf(area.footM), top: nf(area.topM) }),
					area.lifts != null && area.lifts > 0 && tr('ski.lifts', { count: area.lifts })
				])
			: ''
	);

	/** The drawing of the mountain, for the few areas that have one. */
	const scene = $derived(area ? (sceneOf(area.id) ?? mountainKindOf(area)) : undefined);
	/** The area whose drawing did not come; the next area has its own. */
	let undrawn = $state<string | null>(null);
	const sceneFailed = $derived(undrawn != null && undrawn === area?.id);
	const drawable = $derived(!!scene && !sceneFailed);
	/**
	 * The drawing says the days, their snow and the rain of the hour: the figures wait in a row. Without it, or with a weather that has
	 * no hours to draw, they are on the page.
	 */
	const drawn = $derived(drawable && (!w || !!w.hourly?.length));
	/** The snow of a day under its icon, in whole centimetres (one decimal under 1 cm). */
	const snowOfDay = (date: string) => {
		const cm = w?.daily.find((d) => d.date === date)?.snowfallCm;
		return cm != null && cm > 0
			? { text: f.unit(cm, 'cm', cm < 1 ? 1 : 0), tone: stripTone(theme, 'snow', cm) }
			: null;
	};

	// --- the cross-section
	const split = $derived(dangerSplit(bulletin));
	const sec = $derived(area ? section(area, split) : null);
	// The drawing in a box of 1000 × 1000 stretched to the figure; its text and pins in HTML, at the same percentages.
	const SW = 1000,
		SH = 1000,
		X0 = 9,
		X1 = 97;
	/** The vertical position of an altitude, in % from the top. */
	const yPct = (alt: number) => (sec ? (1 - heightOf(sec, alt)) * 100 : 0);
	const footX = X0 + 3,
		topX = X1 - 11;
	/**
	 * Where the words of the danger go when its line passes by the label of the foot or of the top, whose room it would take (the
	 * lowest or highest third of the drawing): on the other side of the foot's label, or short of the top's.
	 */
	const bandSide = $derived.by(() => {
		if (!sec || sec.split == null) return '';
		const at = heightOf(sec, sec.split);
		if (Math.abs(at - heightOf(sec, sec.foot)) < 0.32) return 'by-foot';
		// Just under the top, or over it, the words stay above its label.
		const under = heightOf(sec, sec.top) - at;
		return under > 0.06 && under < 0.32 ? 'by-top' : '';
	});
	/** The slope of the area: a line from the foot to the top, then down a little beyond the top. */
	const slope = $derived(
		sec
			? `M${footX * 10} ${yPct(sec.foot) * 10}L${topX * 10} ${yPct(sec.top) * 10}L${X1 * 10} ${(yPct(sec.top) + 12) * 10}L${X1 * 10} ${SH}L${footX * 10} ${SH}Z`
			: ''
	);
	/** The snow of the model along the slope, thicker where it gives more (up to 4 % of the drawing for 2 m and more). */
	const snowBand = $derived.by(() => {
		// Both ends given by the model, and some snow at one of them; none drawn where it gives 0 cm.
		if (!sec || !area || area.footDepthCm == null || area.topDepthCm == null) return '';
		if (area.footDepthCm + area.topDepthCm <= 0) return '';
		const thick = (cm: number) => (cm > 0 ? 0.6 + Math.min(4, cm / 50) : 0);
		const t0 = thick(area.footDepthCm),
			t1 = thick(area.topDepthCm);
		const y0 = yPct(sec.foot) * 10,
			y1 = yPct(sec.top) * 10;
		return `M${footX * 10} ${y0}L${topX * 10} ${y1}L${topX * 10} ${y1 - t1 * 10}L${footX * 10} ${y0 - t0 * 10}Z`;
	});

	// --- the bulletin's rose of slopes
	const named = $derived(new Set(namedAspects(bulletin)));
	const R = 46;
	const petal = (i: number) => {
		const a0 = ((i * 45 - 22.5 - 90) * Math.PI) / 180,
			a1 = ((i * 45 + 22.5 - 90) * Math.PI) / 180;
		const r0 = 16;
		const p = (a: number, r: number) =>
			`${(60 + r * Math.cos(a)).toFixed(1)} ${(60 + r * Math.sin(a)).toFixed(1)}`;
		return `M${p(a0, r0)}L${p(a0, R)}A${R} ${R} 0 0 1 ${p(a1, R)}L${p(a1, r0)}A${r0} ${r0} 0 0 0 ${p(a0, r0)}Z`;
	};
	// A level that changes during the day: each band with its part of the day ("D’abord, à toutes les altitudes : 2 · Limité",
	// "Puis, … : 3 · Marqué"), as the bulletin gives no hour; the bulletin's maximum ends the lines when no band reaches it.
	const dayBands = $derived.by(() => {
		const all = bulletin ? ratingBands(bulletin) : [];
		return changesInTheDay(all) ? all : [];
	});
	const bands = $derived(
		split
			? [
					tr('mountain.above', { m: m(split.m), level: avalancheLevelLabel(lang, split.above) }),
					tr('mountain.below', { m: m(split.m), level: avalancheLevelLabel(lang, split.below) })
				]
			: dayBands.map((b) => {
					const text = bandText(lang, b, m);
					return tr('mountain.band', {
						band: text.charAt(0).toUpperCase() + text.slice(1),
						level: avalancheLevelLabel(lang, b.level)
					});
				})
	);
	const slopesLine = $derived(named.size ? dot([...named].map((a) => aspectLabel(lang, a))) : null);

	// --- the valley: the next days and the rain of the hour
	const days = $derived(homeDays(w, at, lang));
	/** The altitude of that weather when its grid point stands far above the foot: it is then not called « vallée ». */
	const readAt = $derived(aboveValley(area?.footM ?? null, w?.elevationM));
	// The figures of the days in the colours of their steps, as the card's (`stripTones`), in the theme of the palette (dark until
	// the site's is known). The rain takes the site's theme itself (`siteTheme.tone`): null on the server, so no colour of rain is
	// drawn before the theme is known, whether or not the weather is already there when the page is drawn.
	const theme = $derived(dark ? 'dark' : 'light');
	const bars = $derived(rainBars(w, at));
	const first = $derived(rainFirst(bars, at, measuredNow(w?.rain, at)));
	const half = $derived(rainHalfHour(w?.rain));
	const peak = $derived(ratedPeak(bars));
	// « Il pleut », « Il neige », « Pluie dans 10 min »…: the head of the card's rain tile (board.ts, `rainHeadOf`).
	const headOf = $derived(rainHeadOf(w, first, at));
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
	const RW = 360,
		RH = 56;
	const span = $derived(windowSpan(bars, headOf?.window, RW));
	const nowLine = $derived(
		w?.current
			? dot([
					w.current.tempC != null && f.temp(w.current.tempC),
					w.current.feelsLikeC != null && tr('mountain.feels', { v: f.temp(w.current.feelsLikeC) }),
					w.current.humidityPct != null && percent(lang, w.current.humidityPct)
				])
			: null
	);

	// --- the neighbours
	const others = $derived(data.neighbours.filter((a) => a.id !== area?.id).length);
	const deepest = $derived(Math.max(1, ...data.neighbours.map((a) => a.topDepthCm ?? a.footDepthCm ?? 0)));

	/** The colour of the bulletin's level, for the slopes it names and its summary. */
	const tone = $derived(
		bra.kind === 'active' ? `var(--sev-${(avalancheTone(bra.level) ?? 'ORANGE').toLowerCase()})` : undefined
	);
	const credits = $derived([
		data.summary?.attribution,
		data.measures?.attribution,
		av?.attribution,
		...(w ? pointCredits(w) : [])
	]);
	const title = $derived(area ? tr('mountain.pageTitle', { name: area.name }) : tr('mountain.title'));
</script>

<Seo {title} description={area ? tr('mountain.description', { name: area.name }) : tr('mountain.lead')} />

<!-- « Il neige · jusqu’à 2 mm/h »: the rate in the colour of its class. -->
{#snippet rainWords()}
	{@const [before, after] = tr('board.peak', { v: '\u0000' }).split('\u0000')}
	{rainHead}{#if peak > 0}{` · ${before}`}<span style:color={rainTone(siteTheme.tone, peak)}
			>{f.unit(peak, 'mm/h')}</span
		>{after}{/if}
{/snippet}
{#snippet official()}
	<p class="small">
		<a href={avalancheServiceUrl(av?.coveredBy ?? null)} target="_blank" rel="noopener noreferrer"
			>{avalancheText(lang, 'official')}</a
		>
	</p>
{/snippet}
{#snippet rainFirstLine()}
	{#if rainHead && drawn}<p data-testid="mountain-rain">{@render rainWords()}</p>{/if}
{/snippet}
<!-- The days in figures and the rain of the hour: folded where the drawing of the mountain says the days, whole without it. -->
{#snippet valley(level: 'h2' | 'h4')}
	<section class="valley" aria-labelledby="m-days">
		<header>
			<svelte:element this={level} id="m-days" class="kicker">
				{readAt == null ? tr('mountain.days') : tr('mountain.daysAt', { alt: `${nf(readAt)}\u00a0m` })}
			</svelte:element>
			{#if rainHead && !drawn}<span class="tag data">{@render rainWords()}</span>{/if}
		</header>
		{#if days.length}
			<ol class="days">
				{#each days as d (d.date)}
					{@const bar = rainBarWidth(days, d.mm)}
					<!-- No amount, yet a high chance: the chance speaks, never "dry". A day of snow says its snow. -->
					{@const likely = d.mm != null && rainSaid(d) == null && !(d.snowCm != null && d.snowCm > 0)}
					<li class:today={d.today}>
						<b
							>{d.name}{#if d.storm}<span
									class="bolt-of"
									role="img"
									aria-label={tr(stormKey(d.storm))}
									title={tr(stormKey(d.storm))}>{@html boltSvg(13, stormColour(P, d.storm))}</span
								>{/if}</b
						>
						<span class="icon" aria-hidden="true">{@html iconSvg(P, d.kind, 30)}</span>
						{#if d.snowCm != null && d.snowCm > 0}<span
								class="snowfall data"
								style:color={stripTone(theme, 'snow', d.snowCm)}>❄ {f.unit(d.snowCm, 'cm', 1)}</span
							>{/if}
						<span class="data"
							><span style:color={tempTone(theme, d.tmin)}>{f.deg(d.tmin)}°</span> /
							<span style:color={tempTone(theme, d.tmax)}>{f.deg(d.tmax)}°</span></span
						>
						<span class="muted small data"
							>{#if rainSaid(d) === 'amount'}<span
									style:color={dayRainColour(siteTheme.tone, {
										rainMm: d.mm,
										rainPeakMmH: d.rainPeakMmH
									})}>{f.unit(d.mm, 'mm', 1)}</span
								>{:else if rainSaid(d) === 'dry'}<span>{tr('day.dry')}</span>{:else if likely}<span
									>{tr('day.wetChance', { v: percent(lang, d.rainProbabilityPct) })}</span
								>{/if}{#if (rainSaid(d) || likely) && d.windMaxKmh != null}{' · '}{/if}{#if d.windMaxKmh != null}<span
									style:color={stripTone(theme, 'wind', d.windMaxKmh)}
									>{tr('mountain.wind', { v: f.wind(d.windMaxKmh) })}</span
								>{/if}</span
						>
						<!-- A bar on the wet days only; a dry day keeps its room, so that the days stay in line. -->
						<span class="rainbar" class:dry={bar == null} aria-hidden="true"
							><span style:width="{bar ?? 0}%" style:background={rainColour(P, d.rainPeakMmH ?? 0)}
							></span></span
						>
					</li>
				{/each}
			</ol>
		{:else if weather.status === 'loading'}
			<p class="muted">{tr('start.loading')}</p>
		{:else if weather.status === 'budget'}
			<p class="muted">{tr('near.weatherBudget')}</p>
		{:else}
			<p class="muted">{tr('mountain.weatherNone')}</p>
		{/if}
		{#if bars.length || nowLine}
			<div class="hour">
				<div>
					<svelte:element this={level === 'h2' ? 'h3' : 'h5'} class="hour-title"
						>{tr(half ? 'mountain.rainHalf' : 'mountain.rain')}</svelte:element
					>
					{#if rainWhen}<p class="muted small">{rainWhen}</p>{/if}
					{#if nowLine}<p class="muted small">{tr('mountain.now', { line: nowLine })}</p>{/if}
				</div>
				{#if bars.length}
					<svg viewBox="0 0 {RW} {RH + 14}" class="bars" aria-hidden="true">
						{#if span}
							<rect class="when" x={span.x} width={span.width} height={RH} rx="4" />
							<rect class="when-top" x={span.x} width={span.width} height="3" rx="1.5" />
						{/if}
						{#each bars as b, i (b.at)}
							{@const bw = RW / bars.length}
							{@const h = stepHeight(b, RH - 4)}
							{#if b.noRate}
								<!-- A step wet with no rate known: a dashed outline, never a bar of a rain measured (the card's noRateMark). -->
								<rect
									class="no-rate"
									x={i * bw + 2.5}
									y={RH - h + 0.5}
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
									y={RH - h}
									width={bw - 4}
									height={h}
									rx="3"
									fill={b.r > 0 ? rainColour(P, b.r) : 'var(--line)'}
								/>
							{/if}
							{#if i % Math.max(1, Math.round(bars.length / 3)) === 0 && b.known}
								<text x={i * bw + 2} y={RH + 12} class="tick start">{f.hour(b.at, w?.utcOffsetS)}</text>
							{/if}
						{/each}
					</svg>
				{/if}
			</div>
		{/if}
	</section>
{/snippet}
{#snippet neighbours()}
	<section class="neighbours" aria-label={tr('mountain.neighbours')}>
		<p class="muted small">{tr('mountain.neighboursNote')}</p>
		<ul>
			{#each data.neighbours as n (n.id)}
				<li class:self={n.id === area.id}>
					{#if n.id === area.id}
						<b aria-current="page">{n.name}</b>
					{:else}
						<a href="/mountain/{encodeURIComponent(n.id)}">{n.name}</a>
					{/if}
					<span class="meter" aria-hidden="true"
						><span style:width="{Math.round(((n.topDepthCm ?? n.footDepthCm ?? 0) / deepest) * 100)}%"
						></span></span
					>
					{#if snowDepths(lang, n)}<span class="data depth">{snowDepths(lang, n)}</span>{/if}
					{#if n.lifts}<span class="muted small data">{tr('ski.lifts', { count: n.lifts })}</span>{/if}
				</li>
			{/each}
		</ul>
	</section>
{/snippet}

<div class="page">
	<p class="back"><a href="/mountain">{tr('mountain.back')}</a></p>
	{#if area}
		<header class="head">
			<h1>{area.name}</h1>
			{#if facts}<p class="muted">{facts}</p>{/if}
			{#if data.hasPistes}
				<a class="runs" href={pistesHref(area.id)} data-testid="mountain-pistes">
					<svg viewBox="0 0 20 20" aria-hidden="true"
						><path d="M2.5 16.5L10 3.5l7.5 13zM10 3.5c-2 4 3 5 1 8s-2 3-2 5" /></svg
					>
					{tr('ski.pistes.open')}
				</a>
			{/if}
		</header>

		{#if scene}
			{#key area.id}
				<MountainScene
					{lang}
					{scene}
					{area}
					below={data.snowBelow}
					model={data.modelStopped && data.summary?.modelDate
						? tr('mountain.modelStopped', { date: dateOf(data.summary.modelDate) })
						: null}
					dayNote={snowOfDay}
					first={rainFirstLine}
					bind:failed={() => sceneFailed, (failed) => (undrawn = failed ? (area?.id ?? null) : null)}
					{w}
					waiting={weather.status === 'loading' || weather.id !== area.id}
					{now}
					{f}
					{P}
					where={readAt == null ? tr('mountain.scene.valley') : tr('mountain.scene.at', { alt: m(readAt) })}
				/>
			{/key}
		{/if}

		<div class="board">
			<section class="card section" aria-labelledby="m-section">
				<header>
					<h2 id="m-section" class="kicker">{tr('mountain.section')}</h2>
					{#if data.summary?.modelDate}<span class="tag data"
							>{tr(data.modelStopped ? 'mountain.modelStopped' : 'mountain.model', {
								date: dateOf(data.summary.modelDate)
							})}</span
						>{/if}
				</header>
				{#if sec}
					<figure>
						<svg viewBox="0 0 {SW} {SH}" preserveAspectRatio="none" aria-hidden="true">
							{#each sec.ticks as t (t)}
								<line
									x1={X0 * 10}
									x2={X1 * 10}
									y1={yPct(t) * 10}
									y2={yPct(t) * 10}
									class="grid"
									vector-effect="non-scaling-stroke"
								/>
							{/each}
							{#if split && sec.split != null}
								<rect
									x={X0 * 10}
									y="0"
									width={(X1 - X0) * 10}
									height={yPct(sec.split) * 10}
									class="danger sev-{avalancheTone(split.above)}"
								/>
							{/if}
							<path d={slope} class="ground" vector-effect="non-scaling-stroke" />
							{#if snowBand}<path d={snowBand} class="snow" />{/if}
							{#if split && sec.split != null}
								<line
									x1={X0 * 10}
									x2={X1 * 10}
									y1={yPct(sec.split) * 10}
									y2={yPct(sec.split) * 10}
									class="split"
									vector-effect="non-scaling-stroke"
								/>
							{/if}
						</svg>
						<!-- The text and the pins in HTML: readable and round at any width. -->
						{#each sec.ticks as t (t)}
							<span class="tick data" style:top="{yPct(t)}%"
								>{new Intl.NumberFormat(LOCALE[lang]).format(t)}</span
							>
						{/each}
						<span class="pin foot" style:left="{footX}%" style:top="{yPct(sec.foot)}%"></span>
						<span class="pin top" style:left="{topX}%" style:top="{yPct(sec.top)}%"></span>
						<p class="lab top" style:left="{topX}%" style:top="{yPct(sec.top)}%">
							<b class="data">{tr('mountain.top', { m: m(sec.top) })}</b>
							{#if area.topDepthCm != null}<span>{tr('mountain.snow', { cm: area.topDepthCm })}</span>{/if}
						</p>
						<p class="lab foot" style:left="{footX}%" style:top="{yPct(sec.foot)}%">
							<b class="data">{tr('mountain.foot', { m: m(sec.foot) })}</b>
							{#if area.footDepthCm != null}<span>{tr('mountain.snow', { cm: area.footDepthCm })}</span>{/if}
						</p>
						{#if split && sec.split != null}
							<p
								class="band-lab above {bandSide} sev-{avalancheTone(split.above)}"
								style:top="{yPct(sec.split)}%"
							>
								{tr('mountain.above', { m: m(split.m), level: avalancheLevelLabel(lang, split.above) })}
							</p>
							<p class="band-lab below {bandSide}" style:top="{yPct(sec.split)}%">
								{tr('mountain.below', { m: m(split.m), level: avalancheLevelLabel(lang, split.below) })}
							</p>
						{/if}
					</figure>
				{:else}
					<p class="muted">{tr('mountain.noSection')}</p>
				{/if}
				<!-- The drawing says it from where the snow starts. -->
				{#if area.snowlineM != null && !drawable}
					<p class="muted small">{tr('ski.snowline', { m: nf(area.snowlineM) })}</p>
				{/if}
				{#if data.modelStopped}
					<div class="measures">
						{#if data.measures?.measures.length}
							<p class="muted small">{tr('mountain.measures')}</p>
							<ul>
								{#each data.measures.measures as s (s.name)}
									<li class="small">
										<b class="data">{tr('mountain.snow', { cm: s.depthCm })}</b>
										{tr('mountain.measureAt', {
											name: s.name,
											m: m(s.elevationM),
											km: s.distanceKm < 1 ? '< 1' : nf(s.distanceKm),
											date: dateOf(new Date(s.observedUtc * 1000).toISOString().slice(0, 10))
										})}
									</li>
								{/each}
							</ul>
						{:else}
							<p class="muted small">{tr('mountain.measuresNone')}</p>
						{/if}
					</div>
				{/if}
			</section>

			<section class="card bra" aria-labelledby="m-bra" style:--tone={tone}>
				<header>
					<h2 id="m-bra" class="kicker">
						{av?.regionName ? tr('mountain.bra', { region: av.regionName }) : tr('mountain.braTitle')}
					</h2>
					{#if bra.kind === 'active' && bra.bulletin.validUntil}<span class="tag"
							>{tr('mountain.until', { date: dateOf(bra.bulletin.validUntil, true) })}</span
						>{:else if bra.kind === 'over'}<span class="tag expired"
							>{tr('mountain.expired', {
								date: dateOf(new Date(bra.until * 1000).toISOString(), true)
							})}</span
						>{/if}
				</header>
				{#if bra.kind === 'active'}
					<div class="bra-main">
						<svg
							viewBox="0 0 120 120"
							width="132"
							height="132"
							role="img"
							aria-label={slopesLine
								? tr('mountain.slopes', { list: slopesLine })
								: tr('mountain.slopesNone')}
						>
							{#each ASPECTS as a, i (a)}
								<path d={petal(i)} class="petal" class:on={named.has(a)} />
							{/each}
							{#each CARDINALS[lang] as l, i (l)}
								<text
									x={60 + 56 * Math.sin((i * Math.PI) / 2)}
									y={60 - 56 * Math.cos((i * Math.PI) / 2) + 4}
									class="cardinal">{l}</text
								>
							{/each}
						</svg>
						<div>
							<p class="level sev-{avalancheTone(bra.level)}">
								<b class="data">{bra.level}</b>
								<span>{avalancheLevelLabel(lang, bra.level)}</span>
							</p>
							{#each bands as b (b)}<p class="band" class:drawn={!!(split && sec?.split != null)}>
									{b}
								</p>{/each}
							{#if slopesLine}<p class="slopes">{tr('mountain.slopes', { list: slopesLine })}</p>{/if}
						</div>
					</div>
					{#if bra.stale}
						<p class="warn">{avalancheText(lang, 'stale')}</p>
					{/if}
					{#if bra.bulletin.highlights || bra.bulletin.tendency}
						<blockquote lang={bra.bulletin.lang ?? undefined}>
							{bra.bulletin.highlights ?? ''}
							{#if bra.bulletin.tendency}<span class="muted small"
									>{tr('mountain.tendency', { text: bra.bulletin.tendency })}</span
								>{/if}
						</blockquote>
					{/if}
					<div class="words">
						<AvalancheWords {lang} bulletin={bra.bulletin} withTendency={false} />
						<p class="muted small">{avalancheText(lang, 'advice')}</p>
					</div>
				{:else if bra.kind === 'over'}
					<p class="warn">{tr('mountain.expiredNote')}</p>
					{@render official()}
				{:else if bra.kind === 'none'}
					{#if !otherBulletins}<p class="muted">{avalancheText(lang, 'none')}</p>{/if}
					{@render official()}
				{:else if bra.kind === 'unreadable'}
					<p class="warn">{avalancheText(lang, 'unavailable')}</p>
					{@render official()}
				{:else}
					<p class="muted">{tr('mountain.braOutside')}</p>
				{/if}
				<!-- The other bulletins in force of the same cell (a second one for the afternoon), and one whose level is not known. -->
				{#if otherBulletins}<AvalanchePanel {lang} value={otherBulletins} />{/if}
			</section>

			{#if !drawn}
				<div class="card">{@render valley('h2')}</div>
			{/if}
		</div>

		<MoreRows {lang}>
			{#if drawn}
				<MoreRow id="mountain.days" title={tr('mountain.daysRow')} hint={tr('mountain.daysHint')}>
					{@render valley('h4')}
				</MoreRow>
			{/if}
			{#if others}
				<MoreRow id="mountain.neighbours" title={tr('mountain.neighbours')} hint={String(others)}>
					{@render neighbours()}
				</MoreRow>
			{/if}
			<MoreRow id="mountain.model" title={tr('mountain.modelRow')} hint={tr('mountain.modelHint')}>
				<p>{tr('ski.disclaimer')}</p>
			</MoreRow>
		</MoreRows>
		<Credits {lang} {credits} />
	{:else}
		<h1>{tr('mountain.title')}</h1>
		<p class="muted">{tr('mountain.failed')}</p>
	{/if}
</div>

<style>
	.measures {
		margin-top: 0.75rem;
	}

	.page {
		max-width: 1320px;
		margin: 0 auto;
		padding: 16px 20px 32px;
	}
	.back {
		margin: 0 0 6px;
	}
	.head h1 {
		margin: 0 0 4px;
	}
	.head p {
		margin: 0 0 6px;
	}
	.runs {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		margin: 4px 0 12px;
		padding: 10px 16px 10px 13px;
		border-radius: 999px;
		background: var(--accent);
		color: var(--surface);
		font: 600 15px/1 var(--font-body);
		text-decoration: none;
	}
	.runs:hover,
	.runs:focus-visible {
		filter: brightness(1.08);
	}
	.runs svg {
		width: 18px;
		height: 18px;
		fill: none;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.board {
		display: grid;
		grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
		gap: 14px;
		margin-top: 14px;
	}
	.card {
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		padding: 14px 16px;
		min-width: 0;
	}
	.board {
		margin-bottom: 14px;
	}
	.card > header,
	.valley > header {
		display: flex;
		justify-content: space-between;
		align-items: baseline;
		gap: 10px;
		flex-wrap: wrap;
		margin-bottom: 8px;
	}
	.kicker {
		margin: 0;
		font-size: 12px;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.tag {
		font-size: 12px;
		border: 1px solid var(--line);
		border-radius: 999px;
		padding: 2px 10px;
		color: var(--muted);
	}
	.small {
		font-size: 12px;
	}
	figure {
		position: relative;
		margin: 0;
		height: 300px;
	}
	/* As tall as the bulletin beside it. */
	@media (min-width: 861px) {
		.card:has(> figure) {
			display: flex;
			flex-direction: column;
		}
		.card > figure {
			flex: 1 0 300px;
		}
	}
	figure svg {
		display: block;
		width: 100%;
		height: 100%;
	}
	.grid {
		stroke: var(--line);
		stroke-dasharray: 2 4;
	}
	.tick {
		position: absolute;
		left: 0;
		width: 8%;
		transform: translateY(-50%);
		text-align: right;
		font-size: 11px;
		color: var(--muted);
	}
	.danger {
		opacity: 0.14;
		fill: var(--sev-orange);
	}
	.danger.sev-GREEN {
		fill: var(--sev-green);
	}
	.danger.sev-YELLOW {
		fill: var(--sev-yellow);
	}
	.danger.sev-RED {
		fill: var(--sev-red);
	}
	.ground {
		fill: color-mix(in srgb, #4aa3f0 22%, transparent);
		stroke: color-mix(in srgb, #4aa3f0 55%, var(--text));
		stroke-width: 1.5;
	}
	/* White snow edged in blue: seen on the dark ground and on the light one. */
	.snow {
		fill: #f4f8fb;
		stroke: #2f86d6;
		stroke-width: 1.5;
		vector-effect: non-scaling-stroke;
	}
	.split {
		stroke: var(--sev-orange);
		stroke-width: 2;
		stroke-dasharray: 8 6;
	}
	.pin {
		position: absolute;
		width: 12px;
		height: 12px;
		margin: -6px 0 0 -6px;
		border-radius: 50%;
		border: 2px solid var(--surface);
	}
	.pin.foot {
		background: #4aa3f0;
	}
	.pin.top {
		background: #3ccf91;
	}
	.lab {
		position: absolute;
		margin: 0;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: 8px;
		padding: 4px 8px;
		font-size: 12px;
		display: flex;
		flex-direction: column;
		line-height: 1.3;
		white-space: nowrap;
	}
	/* The top's label to the left of its pin, the foot's above and to the right of its own. */
	.lab.top {
		transform: translate(calc(-100% - 12px), -50%);
		border-color: #3ccf91;
	}
	.lab.foot {
		transform: translate(10px, calc(-100% - 8px));
		border-color: #4aa3f0;
	}
	.band-lab {
		position: absolute;
		left: 10%;
		margin: 0;
		font-size: 12px;
		font-weight: 600;
		white-space: nowrap;
	}
	/* Clear of the label of the foot (its pin at 12 %, 10 px, then 125 px at most) or of the top (which ends at 86 %): on two lines
	   where one does not fit. */
	.band-lab.by-foot {
		left: auto;
		right: 4%;
		max-width: calc(84% - 145px);
		white-space: normal;
		text-align: right;
	}
	.band-lab.by-top {
		max-width: calc(76% - 113px);
		white-space: normal;
	}
	.band-lab.above {
		transform: translateY(calc(-100% - 4px));
		color: var(--orange-ink);
	}
	.band-lab.above.sev-GREEN {
		color: color-mix(in srgb, var(--sev-green) 70%, var(--text));
	}
	.band-lab.above.sev-YELLOW {
		color: color-mix(in srgb, var(--sev-yellow) 70%, var(--text));
	}
	.band-lab.above.sev-RED {
		color: var(--sev-red);
	}
	.band-lab.below {
		transform: translateY(4px);
		color: var(--muted);
	}
	/* A phone whose text is twice as large: on two lines rather than past the edge. */
	@media (max-width: 280px) {
		.band-lab {
			right: 0;
			white-space: normal;
		}
	}
	.bra-main {
		display: flex;
		gap: 16px;
		align-items: center;
	}
	.petal {
		fill: color-mix(in srgb, var(--muted) 22%, transparent);
		stroke: var(--surface);
		stroke-width: 2;
	}
	.petal.on {
		fill: var(--tone, var(--sev-orange));
	}
	.cardinal {
		font: 600 10px var(--font-body);
		fill: var(--muted);
		text-anchor: middle;
	}
	.level {
		display: flex;
		align-items: center;
		gap: 10px;
		margin: 0 0 6px;
		font-size: 20px;
		font-weight: 700;
	}
	.level b {
		display: inline-grid;
		place-items: center;
		width: 40px;
		height: 40px;
		border-radius: 8px;
		color: var(--on-orange);
		background: var(--sev-orange);
	}
	.level.sev-GREEN b {
		background: var(--sev-green);
		color: #10261a;
	}
	.level.sev-YELLOW b {
		background: var(--sev-yellow);
		color: #222;
	}
	.level.sev-RED b {
		color: #fff;
		background: var(--sev-red);
	}
	.warn {
		margin: 8px 0 0;
		font-size: 14px;
		font-weight: 600;
		color: var(--orange-ink);
	}
	.tag.expired {
		color: var(--orange-ink);
		border-color: currentColor;
	}
	.band,
	.slopes {
		margin: 0 0 4px;
		font-size: 14px;
	}
	.slopes {
		color: color-mix(in srgb, var(--tone, var(--sev-orange)) 75%, var(--text));
	}
	blockquote {
		margin: 12px 0 0;
		border-left: 3px solid var(--tone, var(--sev-orange));
		padding: 8px 12px;
		background: color-mix(in srgb, var(--text) 4%, transparent);
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.days {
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
		padding: 8px;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 3px;
		text-align: center;
		font-size: 14px;
	}
	.days li.today {
		border-color: var(--accent);
	}
	.snowfall {
		color: #4aa3f0;
		font-weight: 700;
	}
	.rainbar {
		width: 100%;
		height: 4px;
		border-radius: 2px;
		background: var(--line);
		overflow: hidden;
	}
	.rainbar span {
		display: block;
		height: 100%;
		background: #4aa3f0;
	}
	.rainbar.dry {
		visibility: hidden;
	}
	.hour {
		display: grid;
		grid-template-columns: minmax(0, 1fr) minmax(0, 1.6fr);
		gap: 12px;
		align-items: center;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid var(--line);
	}
	.hour-title {
		margin: 0;
		font-size: 14px;
	}
	.hour p {
		margin: 2px 0 0;
	}
	text.tick {
		fill: var(--muted);
		/* The shift of the scale's marks is not for the hours under the bars. */
		transform: none;
	}
	/* When the rain announced is likely to start: a band behind the bars, in the ink of the page, never a colour of rain. */
	.when {
		fill: var(--muted);
		opacity: 0.16;
	}
	.when-top {
		fill: var(--muted);
	}
	.bars {
		width: 100%;
		height: auto;
	}
	.neighbours ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.neighbours li {
		display: grid;
		grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr) auto;
		grid-template-areas: 'name meter depth' 'name meter lifts';
		align-items: center;
		gap: 2px 12px;
		border: 1px solid var(--line);
		border-radius: 10px;
		padding: 8px 12px;
	}
	.neighbours li > :first-child {
		grid-area: name;
	}
	.neighbours li.self {
		border-color: var(--accent);
		background: color-mix(in srgb, var(--accent) 8%, transparent);
	}
	.meter {
		grid-area: meter;
		height: 6px;
		border-radius: 3px;
		background: var(--line);
		overflow: hidden;
	}
	.meter span {
		display: block;
		height: 100%;
		background: #4aa3f0;
	}
	.depth {
		grid-area: depth;
		text-align: right;
	}
	.neighbours li .small {
		grid-area: lifts;
		text-align: right;
	}
	.words {
		display: flex;
		flex-direction: column;
		gap: 6px;
		margin-top: 10px;
	}
	.words p {
		margin: 0;
	}
	/* The cross-section writes both levels on its line; on a phone it has no room for the lower one. */
	@media (min-width: 861px) {
		.band.drawn {
			display: none;
		}
	}
	@media (max-width: 860px) {
		.board {
			grid-template-columns: minmax(0, 1fr);
		}
		figure {
			height: 240px;
		}
		/* The top's label under its pin, the band below the line said in the bulletin's card only: room for both labels. */
		.lab.top {
			transform: translate(calc(-100% + 8px), 12px);
		}
		.band-lab.below {
			display: none;
		}
		.neighbours li {
			grid-template-columns: minmax(0, 1fr) auto;
			grid-template-areas: 'name depth' 'meter lifts';
			row-gap: 6px;
		}
		.days {
			grid-template-columns: minmax(0, 1fr);
		}
		.days li {
			flex-direction: row;
			flex-wrap: wrap;
			justify-content: flex-start;
			text-align: left;
			column-gap: 12px;
			padding: 6px 10px;
		}
		.days li > b {
			width: 4.5em;
		}
		.days .rainbar {
			display: none;
		}
		.hour {
			grid-template-columns: minmax(0, 1fr);
		}
		.bra-main svg {
			width: 104px;
			height: 104px;
		}
	}
</style>
