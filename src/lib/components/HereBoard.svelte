<script lang="ts">
	// The weather of "Here" drawn as a dashboard: the sky now in large, the rain of the hour in bars, then one tile per subject
	// with its own small drawing (wind on a compass, air on a gauge, the tide's curve, the sea, the pressure of the last hours,
	// the sky), then the next days. It reads the place's state (`placeState.svelte.ts`) as the cards of "near me" do; a value the
	// API did not give is left out, a tile without data is not drawn. The official warnings and the hazards keep their own
	// cards (`HerePanel`): their words are the issuer's.
	import { untrack } from 'svelte';
	import { sourceName } from '#lib/sourceNames.js';
	import FogLine from '#lib/components/FogLine.svelte';
	import SkyCard from '#lib/components/SkyCard.svelte';
	import YesterdayLine from '#lib/components/YesterdayLine.svelte';
	import { auroraReads } from '#lib/auroraRead.js';
	import { AQI_BANDS, AQI_GAUGE_MAX, aqiColour, gaugePoint } from '#lib/airGauge.js';
	import { translator, type Key } from '#lib/i18n.js';
	import { CARDINALS } from '#lib/langRules.js';
	import { placeHash } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import type { PlaceState } from '#lib/placeState.svelte.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { auroraTonight, type Aurora } from '#lib/sky.js';
	import { highOf, lowOf } from '#lib/timeLoupe.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import { aqiBand, mergePressureSeries, pressureTrend } from '#lib/weatherCharts.js';
	import {
		atNight,
		boardPalette,
		dayColumns,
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
		tempColour,
		wmoKind,
		todayOf
	} from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { dayRainColour, rainTone, wetDay } from '#lib/widget/stripTones.js';

	let { state: s, dark }: { state: PlaceState; dark: boolean } = $props();
	const lang = $derived(s.lang);
	const tr = $derived(translator(lang));
	const f = $derived(placeFormat(lang, s.units));
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));
	// The quantities of rain in the colours of the classes of the rain, as the card's (`rainTone`, `dayRainColour`).
	// In the site's theme itself (`siteTheme.tone`), not the `dark` given: null on the server, so no colour of rain is drawn
	// before the theme is known.
	const tone = $derived(siteTheme.tone);
	const now = $derived(Math.floor(Date.now() / 1000));

	const w = $derived(s.w);
	const c = $derived(w?.current ?? null);
	const hour0 = $derived(w?.hourly?.find((h) => h.t <= now && now < h.t + 3600) ?? null);
	const kind = $derived(atNight(wmoKind(c?.code ?? hour0?.weatherCode), hour0?.isDay !== false));
	const today = $derived(todayOf(w, now));
	const todayLow = $derived(today ? lowOf(today) : null);
	const todayHigh = $derived(today ? highOf(today) : null);

	// --- the aurora of the cell, whose tile is drawn only when one may be seen tonight
	let read = $state.raw<Aurora | null>(null);
	const aurora = $derived(c && auroraTonight(read, s.now) ? read : null);
	let auroraKey: string | null = null;
	$effect(() => {
		const at = s.order.includes('sky') ? s.cell : null;
		const key = at && `${at.lat},${at.lon}`;
		untrack(() => {
			if (auroraKey === key) return;
			auroraKey = key;
			read = null;
			if (!at) return;
			void auroraReads.read(at).then((got) => {
				if (auroraKey === key && got.status === 'ok') read = got.value;
			});
		});
	});
	// Credited where it is shown, and as long as it is.
	$effect(() => {
		s.skyCredit = aurora?.attribution ?? null;
	});

	// --- the rain of the hour
	const bars = $derived(rainBars(w, now));
	const first = $derived(rainFirst(bars, now, measuredNow(w?.rain, now)));
	const half = $derived(rainHalfHour(w?.rain));
	const RAIN_W = 340,
		RAIN_H = 42;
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
	const peak = $derived(ratedPeak(bars));
	const span = $derived(windowSpan(bars, headOf?.window, RAIN_W));

	// --- the wind on a compass: the arrow goes where the wind blows
	const windTo = $derived(c?.windDeg == null ? null : (c.windDeg + 180) % 360);

	// --- the air on a small half gauge
	const eaqi = $derived(w?.air?.eaqi ?? null);
	const G = 92,
		GC = G / 2,
		GR = G / 2 - 7;
	const arcs = $derived(
		AQI_BANDS.filter((b) => b.from < AQI_GAUGE_MAX).map((b, i, all) => {
			const [x0, y0] = gaugePoint(b.from, GC, GC, GR);
			const [x1, y1] = gaugePoint(Math.min(AQI_GAUGE_MAX, all[i + 1]?.from ?? AQI_GAUGE_MAX), GC, GC, GR);
			return { d: `M${x0} ${y0}A${GR} ${GR} 0 0 1 ${x1} ${y1}`, colour: b.colour };
		})
	);
	const needle = $derived(eaqi == null ? null : gaugePoint(eaqi, GC, GC, GR - 11));

	// --- the tide: the next 24 hours of its curve, now at the left
	const tide = $derived(s.order.includes('tide') ? s.tideShown : null);
	const SPARK_W = 150,
		SPARK_H = 38;
	function spark(points: [number, number][]): { d: string; area: string; first: [number, number] } | null {
		if (points.length < 2) return null;
		const t0 = points[0][0],
			t1 = points[points.length - 1][0];
		const vs = points.map((p) => p[1]);
		const lo = Math.min(...vs),
			hi = Math.max(...vs),
			span = hi - lo || 1;
		const xy = points.map(
			([t, v]) => [((t - t0) / (t1 - t0)) * SPARK_W, SPARK_H - 3 - ((v - lo) / span) * (SPARK_H - 6)] as const
		);
		const d = xy.map(([x, y], i) => `${i ? 'L' : 'M'}${x.toFixed(1)} ${y.toFixed(1)}`).join('');
		return { d, area: `${d}L${SPARK_W} ${SPARK_H}L0 ${SPARK_H}Z`, first: [xy[0][0], xy[0][1]] };
	}
	const tideSpark = $derived(
		tide ? spark(tide.heights.filter(([t]) => t >= now - 900 && t <= now + 86_400)) : null
	);
	const tideNext = $derived(
		tide?.now ? [tide.now.nextHigh, tide.now.nextLow].filter((e) => e != null).sort((a, b) => a.t - b.t) : []
	);

	// --- the sea
	const sea = $derived(s.order.includes('sea') ? (w?.marine ?? null) : null);

	// --- the pressure: the last 24 hours and the next ones, with its trend
	const pressure = $derived(w ? mergePressureSeries(w.pressureHistory, w.hourly, now) : []);
	const pressureSpark = $derived(
		spark(
			pressure.filter((p) => p.t >= now - 86_400 && p.t <= now + 6 * 3600).map((p) => [p.t, p.pressureHpa])
		)
	);
	const trend = $derived(pressureTrend(pressure, now));

	// --- the next days
	const days = $derived(
		dayColumns(w, now, lang, 6)
			.filter((d) => !d.today)
			.slice(0, 5)
	);
</script>

{#if w && c}
	<div class="board" data-testid="here-board">
		<div class="hero">
			<span class="icon" aria-hidden="true">{@html iconSvg(P, kind, 58)}</span>
			<!-- An unknown figure is left out with its words, never a dash (« aucun tiret pour une valeur inconnue »). -->
			{#if c.tempC != null}<span class="t" style:color={tempColour(P, c.tempC)}>{f.deg(c.tempC)}°</span>{/if}
			<div class="d">
				{#if c.code != null}<b>{skyLabel(lang, c.code)}</b>{/if}
				{#if c.feelsLikeC != null || c.humidityPct != null}
					<span
						>{#if c.feelsLikeC != null}{tr('board.feels', {
								t: f.deg(c.feelsLikeC)
							})}{/if}{#if c.feelsLikeC != null && c.humidityPct != null}{' · '}{/if}{#if c.humidityPct != null}{tr(
								'board.humidity',
								{ v: c.humidityPct }
							)}{/if}</span
					>
				{/if}
				<YesterdayLine {lang} weather={w} {f} hash={s.place ? placeHash(s.place, s.radiusKm, null) : ''} />
				<!-- The line of today with something of it known only: never its word alone. -->
				{#if today && (todayLow != null || todayHigh != null || wetDay(today.rainMm))}
					<span
						>{todayLow != null && todayHigh != null
							? tr('board.today', { lo: f.deg(todayLow), hi: f.deg(todayHigh) })
							: todayLow != null || todayHigh != null
								? tr('board.todayOne', { t: f.deg(todayHigh ?? todayLow) })
								: tr('board.todayWord')}{#if wetDay(today.rainMm)}
							{' · '}<span style:color={dayRainColour(tone, today)}>{f.unit(today.rainMm, 'mm')}</span
							>{/if}</span
					>
				{/if}
			</div>
		</div>
		<FogLine {lang} weather={w} place={s.place} />

		{#if w.provider || w.stale}
			<p class="s origin">
				{#if w.stale}{tr('near.weatherStale')}{:else}{sourceName(lang, w.provider ?? '')}{/if}
			</p>
		{/if}

		{#if bars.length}
			<section class="tile wide" aria-label={tr(half ? 'fig.rainHalfHour' : 'fig.rainHour')}>
				<h4>{tr(half ? 'board.rainHalfHour' : 'board.rainHour', { min: bars[0].minutes })}</h4>
				{#if rainHead}<p class="head">
						{rainHead}{#if peak > 0}
							{@const [before, after] = tr('board.peak', { v: '\u0000' }).split('\u0000')}
							<span class="muted"
								>{' · '}{before}<span style:color={rainTone(tone, peak)}>{f.unit(peak, 'mm/h')}</span
								>{after}</span
							>{/if}
					</p>{/if}
				{#if rainWhen}<p class="s">{rainWhen}</p>{/if}
				<svg viewBox="0 0 {RAIN_W} {RAIN_H + 14}" class="rain" aria-hidden="true">
					<rect width={RAIN_W} height={RAIN_H} rx="5" class="well" />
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
								x={i * bw + 2}
								y={RAIN_H - h + 0.5}
								width={bw - 4}
								height={h - 1}
								rx="2"
								fill="none"
								stroke={rainColour(P, 0)}
								stroke-dasharray={NO_RATE_DASH}
								vector-effect="non-scaling-stroke"
							/>
						{:else}
							<rect
								x={i * bw + 1.5}
								y={RAIN_H - h}
								width={bw - 3}
								height={h}
								rx="2"
								fill={b.r > 0 ? rainColour(P, b.r) : 'var(--line)'}
							/>
						{/if}
						{#if i % Math.max(1, Math.round(bars.length / 4)) === 0 && b.known}
							<text x={i * bw + 1} y={RAIN_H + 12} class="lbl">{f.hour(b.at, w?.utcOffsetS)}</text>
						{/if}
					{/each}
				</svg>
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
			</section>
		{/if}

		<div class="grid">
			{#if c.windKmh != null}
				<section class="tile">
					<h4>{tr('board.wind')}</h4>
					<div class="row">
						<svg viewBox="0 0 64 64" width="58" height="58" aria-hidden="true">
							<circle cx="32" cy="32" r="27" class="ring" />
							{#each CARDINALS[lang] as l, i (i)}
								{@const a = (i * Math.PI) / 2}
								<text x={32 + Math.sin(a) * 20} y={32 - Math.cos(a) * 20 + 3.5} class="cardinal">{l}</text>
							{/each}
							{#if windTo != null}
								<g transform="rotate({windTo} 32 32)">
									<line x1="32" y1="48" x2="32" y2="18" class="arrow" />
									<path d="M32 10 L37 20 L27 20 Z" class="head-arrow" />
								</g>
							{/if}
						</svg>
						<div>
							<p class="v">{f.wind(c.windKmh)}</p>
							{#if c.windDeg != null || c.gustKmh != null}
								<p class="s">
									{#if c.windDeg != null}{compass(
											lang,
											c.windDeg
										)}{/if}{#if c.windDeg != null && c.gustKmh != null}{' · '}{/if}{#if c.gustKmh != null}{tr(
											'board.gusts',
											{ v: f.wind(c.gustKmh) }
										)}{/if}
								</p>
							{/if}
						</div>
					</div>
				</section>
			{/if}

			{#if eaqi != null}
				{@const band = aqiBand(eaqi)}
				<section class="tile">
					<h4>{tr('card.air')}</h4>
					<div class="row">
						<svg viewBox="0 0 {G} {GC + 6}" width={G} height={GC + 6} aria-hidden="true">
							{#each arcs as a (a.d)}<path d={a.d} stroke={a.colour} stroke-width="8" fill="none" />{/each}
							{#if needle}
								<line x1={GC} y1={GC} x2={needle[0]} y2={needle[1]} class="needle" />
								<circle cx={GC} cy={GC} r="3.5" class="hub" />
							{/if}
						</svg>
						<div>
							<p class="v aqi" style:border-color={aqiColour(eaqi)}>{eaqi}</p>
							<p class="s">{tr(`wc.air.band.${band}` as Key)}</p>
						</div>
					</div>
				</section>
			{/if}

			{#if tide && tideSpark}
				<section class="tile">
					<h4>{tr('card.tide')}</h4>
					<svg viewBox="0 0 {SPARK_W} {SPARK_H}" class="spark" aria-hidden="true">
						<path d={tideSpark.area} class="area tide" />
						<path d={tideSpark.d} class="line tide" />
						<circle cx={tideSpark.first[0] + 2} cy={tideSpark.first[1]} r="3.5" class="dot tide" />
					</svg>
					{#each tideNext.slice(0, 2) as e (e.t)}
						<p class="s">
							{tr(e.kind === 'high' ? 'fig.nextHigh' : 'fig.nextLow')}
							{f.hour(e.t, w?.utcOffsetS)} ({f.signed(e.h)})
						</p>
					{/each}
				</section>
			{/if}

			{#if sea && (sea.swellM != null || sea.waveM != null)}
				<section class="tile">
					<h4>{tr('card.sea')}</h4>
					<p class="v">
						{f.length(sea.swellM ?? sea.waveM)}{#if sea.swellPeriodS != null}
							<small>{' · '}{Math.round(sea.swellPeriodS)} s</small>{/if}
					</p>
					{#if (sea.swellM != null ? sea.swellDeg : sea.waveDeg) != null}
						<p class="s">
							{tr(sea.swellM != null ? 'board.swellFrom' : 'board.wavesFrom', {
								dir: compass(lang, sea.swellM != null ? sea.swellDeg : sea.waveDeg)
							})}
						</p>
					{/if}
					{#if sea.seaTempC != null}<p class="s">{tr('board.water', { t: f.temp(sea.seaTempC, 0) })}</p>{/if}
				</section>
			{:else if s.seaHeldBack}
				<section class="tile">
					<h4>{tr('card.sea')}</h4>
					<p class="s">
						{tr(
							s.seaHeldBack === 'failed'
								? 'card.shoreFailed'
								: s.tideHolds
									? 'card.wavesUnknown'
									: 'card.seaCalm'
						)}
					</p>
					{#if s.seaHeldBack === 'failed'}
						<button type="button" class="btn quiet" onclick={() => void s.askShores()}
							>{tr('near.seaRetry')}</button
						>
					{/if}
				</section>
			{/if}

			{#if c.pressureHpa != null}
				<section class="tile">
					<h4>{tr('board.pressure')}</h4>
					<p class="v">{Math.round(c.pressureHpa)} <small>hPa</small></p>
					{#if pressureSpark}
						<svg viewBox="0 0 {SPARK_W} {SPARK_H}" class="spark" aria-hidden="true">
							<path d={pressureSpark.d} class="line pres" />
						</svg>
					{/if}
					{#if trend}
						<p class="s">
							{trend.kind === 'rising' ? '↗' : trend.kind === 'falling' ? '↘' : '→'}
							{tr(`wc.baro.${trend.kind}` as Key)}
						</p>
					{/if}
				</section>
			{/if}

			{#if aurora}
				<section class="tile wide">
					<h4>{tr('card.sky')}</h4>
					{#if w.space?.kp != null}
						<p class="v">Kp {Math.round(w.space.kp)} <small>/ 9</small></p>
						<div class="kp" aria-hidden="true">
							<span style:left="{(Math.min(9, w.space.kp) / 9) * 100}%"></span>
						</div>
					{/if}
					<div class="s sky">
						<SkyCard {lang} {aurora} bare />
					</div>
				</section>
			{/if}
		</div>

		{#if days.length}
			<section aria-label={tr('board.days')}>
				<h4 class="sec">{tr('board.days')}</h4>
				<ol class="days">
					{#each days as d (d.date)}
						<li>
							<span class="s"
								>{d.name}{#if d.storm}<span
										class="bolt-of"
										role="img"
										aria-label={tr(stormKey(d.storm))}
										title={tr(stormKey(d.storm))}>{@html boltSvg(12, stormColour(P, d.storm))}</span
									>{/if}</span
							>
							<span aria-hidden="true">{@html iconSvg(P, d.kind, 26)}</span>
							<b style:color={tempColour(P, d.tmax)}>{f.deg(d.tmax)}°</b>
							<span class="s" style:color={tempColour(P, d.tmin)}>{f.deg(d.tmin)}°</span>
						</li>
					{/each}
				</ol>
			</section>
		{/if}
	</div>
{/if}

<style>
	.fine {
		margin: 4px 0 0;
		font-size: 12px;
		line-height: 1.35;
		color: var(--muted);
	}
	.board {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.hero {
		display: flex;
		align-items: center;
		gap: 12px;
		padding: 12px;
		border-radius: 12px;
		background: linear-gradient(135deg, var(--figure-soft), var(--surface));
		border: 1px solid var(--line);
	}
	.icon {
		display: flex;
	}
	.t {
		font: 300 46px/1 var(--font-display);
	}
	.d {
		display: flex;
		flex-direction: column;
		gap: 2px;
		font-size: 13px;
		color: var(--muted);
	}
	.d b {
		color: var(--ink);
		font-size: 16px;
	}
	.grid {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 8px;
	}
	.tile {
		display: flex;
		flex-direction: column;
		gap: 3px;
		min-width: 0;
		padding: 9px 10px;
		border-radius: 10px;
		background: var(--surface);
		border: 1px solid var(--line);
	}
	.tile.wide {
		grid-column: 1 / -1;
	}
	h4,
	.sec {
		margin: 0;
		font: 700 11px/1.2 var(--font-body);
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.head {
		margin: 0;
		font-weight: 600;
		font-size: 14px;
	}
	.row {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.v {
		margin: 0;
		font: 600 21px/1.1 var(--font-display);
	}
	.v small {
		font: 400 12px var(--font-body);
		color: var(--muted);
	}
	.v.aqi {
		border-left: 4px solid;
		padding-left: 5px;
	}
	.s {
		margin: 0;
		color: var(--muted);
		font-size: 12.5px;
		line-height: 1.3;
	}
	.sky :global(p) {
		margin: 0;
	}
	/* The aurora in one sentence and its "Vigie's estimate" badge; the whole of it is on "near me" and the sky page. */
	.sky :global(.sky > :not(.sentence):not(.badge)) {
		display: none;
	}
	.sky :global(.sentence) {
		font-size: 13px;
		font-weight: 600;
		color: var(--ink);
	}
	.sky :global(.badge) {
		margin-top: 3px;
	}
	.rain,
	.spark {
		width: 100%;
		height: auto;
	}
	.well {
		fill: var(--bg);
	}
	/* When the rain announced is likely to start: a band behind the bars, in the ink of the page, never a colour of rain. */
	.when {
		fill: var(--muted);
		opacity: 0.16;
	}
	.when-top {
		fill: var(--muted);
	}
	.lbl {
		font-size: 10.5px;
		fill: var(--muted);
	}
	.ring {
		fill: none;
		stroke: var(--line);
		stroke-width: 2;
	}
	.cardinal {
		font-size: 8px;
		fill: var(--muted);
		text-anchor: middle;
	}
	.arrow {
		stroke: var(--figure);
		stroke-width: 3;
		stroke-linecap: round;
	}
	.head-arrow {
		fill: var(--figure);
	}
	.needle {
		stroke: var(--ink);
		stroke-width: 2.5;
		stroke-linecap: round;
	}
	.hub {
		fill: var(--ink);
	}
	.line {
		fill: none;
		stroke-width: 2;
	}
	.area {
		opacity: 0.16;
	}
	.tide {
		stroke: var(--figure);
		fill: var(--figure);
	}
	.line.tide {
		fill: none;
	}
	.pres {
		stroke: var(--muted);
	}
	.kp {
		position: relative;
		height: 7px;
		margin: 4px 4px 2px;
		border-radius: 4px;
		background: linear-gradient(90deg, var(--sev-green), var(--sev-yellow), var(--sev-red));
	}
	.kp span {
		position: absolute;
		top: 50%;
		width: 12px;
		height: 12px;
		border-radius: 50%;
		transform: translate(-50%, -50%);
		background: var(--surface);
		border: 2.5px solid var(--ink);
	}
	.days {
		list-style: none;
		margin: 6px 0 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(5, 1fr);
		gap: 6px;
	}
	.days li {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 2px;
		padding: 6px 2px;
		border-radius: 10px;
		background: var(--surface);
		border: 1px solid var(--line);
	}
</style>
