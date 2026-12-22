<script lang="ts">
	// The tide of a coastal point over two days, as the API computes it from a global tide model (vigie-api ADR 0015/0105) or, where a
	// national service predicts it, as that service publishes it (ADR 0073; $lib/tideSource says which, under the curve): the
	// curve, the time now, the high and low waters with their ranges, and the French coefficient the API estimates (not the
	// official one). Every figure is the API's. Times are the reader's own; heights are relative to the mean sea level.
	import { onMount } from 'svelte';
	import { number } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import {
		curveGeometry,
		extremesShown,
		midnights,
		showsFrenchCoefficient,
		tideReading,
		type TideCurve
	} from '#lib/tides.js';
	import { tideSourceText } from '#lib/tideSource.js';
	import { DEFAULT_UNITS, height, heightLabel, type Units } from '#lib/units.js';

	let {
		lang,
		curve,
		now,
		units = DEFAULT_UNITS
	}: { lang: Lang; curve: TideCurve; now: number; units?: Units } = $props();
	const tr = $derived(translator(lang));
	const LOCALE = { fr: 'fr-FR', en: 'en-GB' } as const;
	const W = 640;
	const H = 170;
	const GRAD_ID = $props.id();

	// The server does not know the reader's time zone: until the page runs in the browser, times are UTC.
	let local = $state(false);
	onMount(() => (local = true));
	const timeZone = $derived(local ? undefined : 'UTC');
	const hour = (t: number) =>
		new Intl.DateTimeFormat(LOCALE[lang], { hour: '2-digit', minute: '2-digit', timeZone }).format(
			new Date(t * 1000)
		);
	const hourTickLabel = (t: number) => {
		if (lang === 'fr') {
			const hh = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', timeZone })
				.format(new Date(t * 1000))
				.replace(/\s*h$/i, '');
			return `${hh} h`;
		}
		return new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit', timeZone }).format(
			new Date(t * 1000)
		);
	};
	const dayHour = (t: number) =>
		new Intl.DateTimeFormat(LOCALE[lang], {
			weekday: 'short',
			day: 'numeric',
			hour: '2-digit',
			minute: '2-digit',
			timeZone
		}).format(new Date(t * 1000));
	const weekday = (t: number) =>
		new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'long', timeZone }).format(new Date(t * 1000));
	// The heights come in metres; they are written in the unit the person chose.
	const metres = (h: number, digits = 2) =>
		`${number(lang, height(h, units.height), digits)} ${heightLabel(units.height)}`;
	const signed = (h: number, digits = 2) =>
		`${h > 0 ? '+' : ''}${number(lang, height(h, units.height), digits)} ${heightLabel(units.height)}`;

	const geometry = $derived(curveGeometry(curve, W, H, 18));
	const shown = $derived(extremesShown(curve));
	const days = $derived(
		midnights(curve.start, curve.end, (t) => (local ? new Date(t * 1000).getTimezoneOffset() : 0))
	);
	const hourTicks = $derived.by<number[]>(() => {
		const step = 6 * 3600;
		const offsetS = (t: number) => (local ? new Date(t * 1000).getTimezoneOffset() : 0) * 60;
		const out: number[] = [];
		const span = Math.max(1, curve.end - curve.start);
		let localTick = Math.ceil((curve.start - offsetS(curve.start)) / step) * step;
		for (let i = 0; i < 16 && localTick <= curve.end + step; i++, localTick += step) {
			const t = localTick + offsetS(localTick);
			if (t <= curve.start + span * 0.04 || t >= curve.end - span * 0.04) continue;
			if (days.some((d) => Math.abs(d - t) < 3600)) continue;
			out.push(t);
		}
		return out;
	});
	// The API's reading of "now" is of the moment the curve was asked: grown old, it is not told as the tide now (nor the pill
	// and the dot that stand for it); the page asks the curve again (`TideAt.refreshIfOld`).
	const reading = $derived(tideReading(curve, now));
	const nowInside = $derived(now >= curve.start && now <= curve.end && (!curve.now || reading != null));
	const nowPct = $derived(Math.max(0, Math.min(100, (geometry.x(now) / W) * 100)));
	const nowLabelPct = $derived(Math.max(9, Math.min(91, nowPct)));
	const nowDotY = $derived.by<number | null>(() => {
		if (!nowInside) return null;
		if (reading) {
			return (geometry.y(reading.h) / H) * 100;
		}
		const hs = curve.heights;
		for (let i = 1; i < hs.length; i++) {
			if (hs[i][0] >= now) {
				const span = Math.max(1, hs[i][0] - hs[i - 1][0]);
				const ratio = (now - hs[i - 1][0]) / span;
				const val = hs[i - 1][1] + (hs[i][1] - hs[i - 1][1]) * ratio;
				return (geometry.y(val) / H) * 100;
			}
		}
		return null;
	});
	const french = $derived(curve.cell != null && showsFrenchCoefficient(curve.cell.lat, curve.cell.lon));
	const next = $derived(reading?.trend === 'rising' ? reading.nextHigh : (reading?.nextLow ?? null));
	const zero = $derived(geometry.low < 0 && geometry.high > 0 ? geometry.y(0) : null);
	const zeroPct = $derived(zero != null ? (zero / H) * 100 : null);
	const highPct = $derived((geometry.y(geometry.high) / H) * 100);
	const lowPct = $derived((geometry.y(geometry.low) / H) * 100);
	const showZeroLabel = $derived(
		zeroPct != null && Math.abs(zeroPct - highPct) > 16 && Math.abs(lowPct - zeroPct) > 16
	);
	const source = $derived(tideSourceText(lang, curve));
</script>

<div class="tide card">
	{#if reading}
		<p class="now">
			<strong>{tr(reading.trend === 'rising' ? 'tide.rising' : 'tide.falling')}</strong>
			<span class="data">{signed(reading.h)}</span>
			{#if next}
				· {tr(next.kind === 'high' ? 'tide.nextHigh' : 'tide.nextLow', {
					time: hour(next.t),
					h: signed(next.h)
				})}
			{/if}
		</p>
	{/if}

	<div class="chart">
		<svg viewBox="0 0 {W} {H}" role="img" aria-label={tr('tide.chartLabel')} preserveAspectRatio="none">
			<defs>
				<linearGradient id={GRAD_ID} x1="0" y1="0" x2="0" y2="1">
					<stop offset="0%" class="grad-top" />
					<stop offset="100%" class="grad-bottom" />
				</linearGradient>
			</defs>
			<path d={geometry.area} fill="url(#{GRAD_ID})" />
			{#if zero != null}<line x1="0" x2={W} y1={zero} y2={zero} class="zero" />{/if}
			{#each days as t (t)}
				<line x1={geometry.x(t)} x2={geometry.x(t)} y1="0" y2={H} class="day" />
			{/each}
			{#each hourTicks as t (t)}
				<line x1={geometry.x(t)} x2={geometry.x(t)} y1={H - 8} y2={H} class="tick" />
			{/each}
			<path d={geometry.path} class="line" />
			{#each shown as e (e.t)}
				<circle cx={geometry.x(e.t)} cy={geometry.y(e.h)} r="3.5" class={e.kind} />
			{/each}
			{#if nowInside}
				<line x1={geometry.x(now)} x2={geometry.x(now)} y1="0" y2={H} class="nowline" />
			{/if}
		</svg>
		<div class="y-labels" class:right={nowInside && nowPct < 20} aria-hidden="true">
			<span class="y-label data" style:top="{highPct}%">{signed(geometry.high, 1)}</span>
			{#if showZeroLabel && zeroPct != null}
				<span class="y-label y-zero data" style:top="{zeroPct}%">0 {heightLabel(units.height)}</span>
			{/if}
			<span class="y-label data" style:top="{lowPct}%">{signed(geometry.low, 1)}</span>
		</div>
		{#if nowInside}
			<span class="now-pill" style:left="{nowLabelPct}%" aria-hidden="true">{tr('tide.now')}</span>
			{#if nowDotY != null}
				<span class="now-dot" style:left="{nowPct}%" style:top="{nowDotY}%" aria-hidden="true"></span>
			{/if}
		{/if}
	</div>
	<div class="axis small muted" aria-hidden="true">
		{#each hourTicks as t (t)}
			<span class="hour-tick data" style:left="{(geometry.x(t) / W) * 100}%">{hourTickLabel(t)}</span>
		{/each}
		{#each days as t (t)}
			<span class="day-label"
				><span class="day-space" style:flex-basis="{(geometry.x(t) / W) * 100}%"></span><span class="day-name"
					>{weekday(t)}</span
				></span
			>
		{/each}
	</div>

	<ol class="extremes">
		{#each shown as e (e.t)}
			<li class:past={e.t < now}>
				<span class="kind {e.kind}">
					<span class="dot {e.kind}" aria-hidden="true"></span>
					{tr(e.kind === 'high' ? 'tide.high' : 'tide.low')}
				</span>
				<span class="data muted small when">{dayHour(e.t)}</span>
				<span class="data">{signed(e.h)}</span>
				{#if e.range != null}<span class="muted small">{tr('tide.range', { r: metres(e.range, 1) })}</span
					>{/if}
				{#if e.t < now}<span class="muted small">· {tr('tide.past')}</span>{/if}
			</li>
		{/each}
	</ol>

	{#if french && curve.coefficients.length}
		<p class="coefficients">
			<span>{tr('tide.coefficients')}</span>
			{#each curve.coefficients as c (c.t)}
				<span class="data coefficient" title={dayHour(c.t)}>{c.value}</span>
			{/each}
		</p>
		<p class="muted small">{tr('tide.coefficientNote')}</p>
	{/if}

	<p class="muted small" data-testid="tide-origin">
		{source.origin}
		{local ? '' : tr('tide.utc')}
	</p>
	<p class="warn small">{source.limits}</p>
</div>

<style>
	.tide {
		container: tide / inline-size;
		display: flex;
		flex-direction: column;
		gap: 10px;
		min-width: 0;
	}
	.now {
		margin: 0;
	}
	.chart {
		position: relative;
		width: 100%;
		height: 158px;
	}
	svg {
		width: 100%;
		height: 100%;
		display: block;
		overflow: visible;
	}
	.grad-top {
		stop-color: var(--accent);
		stop-opacity: 0.34;
	}
	.grad-bottom {
		stop-color: var(--accent);
		stop-opacity: 0.02;
	}
	.line {
		fill: none;
		stroke: var(--accent);
		stroke-width: 2.25;
		stroke-linecap: round;
		stroke-linejoin: round;
		vector-effect: non-scaling-stroke;
	}
	.zero {
		stroke: var(--line);
		stroke-dasharray: 4 4;
		vector-effect: non-scaling-stroke;
	}
	.day {
		stroke: var(--line);
		vector-effect: non-scaling-stroke;
	}
	.tick {
		stroke: var(--line);
		opacity: 0.8;
		vector-effect: non-scaling-stroke;
	}
	.nowline {
		stroke: var(--ink);
		stroke-width: 1.5;
		stroke-opacity: 0.72;
		vector-effect: non-scaling-stroke;
	}
	circle.high {
		fill: var(--accent);
	}
	circle.low {
		fill: var(--surface);
		stroke: var(--accent);
		stroke-width: 2;
		vector-effect: non-scaling-stroke;
	}
	.y-labels {
		position: absolute;
		inset: 0;
		pointer-events: none;
	}
	.y-label {
		position: absolute;
		left: 4px;
		transform: translateY(-50%);
		font-size: 11px;
		line-height: 1;
		padding: 2px 5px;
		border-radius: 999px;
		color: var(--muted);
		background: color-mix(in srgb, var(--surface) 82%, transparent);
		backdrop-filter: blur(2px);
		white-space: nowrap;
	}
	.y-labels.right .y-label {
		left: auto;
		right: 4px;
	}
	.y-zero {
		opacity: 0.9;
	}
	.now-pill {
		position: absolute;
		top: -4px;
		transform: translateX(-50%);
		font-size: 10.5px;
		font-weight: 600;
		line-height: 1;
		padding: 3px 6px;
		border-radius: 999px;
		color: var(--surface);
		background: var(--ink);
		pointer-events: none;
		white-space: nowrap;
	}
	.now-dot {
		position: absolute;
		width: 10px;
		height: 10px;
		border-radius: 999px;
		transform: translate(-50%, -50%);
		background: var(--accent);
		border: 2px solid var(--surface);
		box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 32%, transparent);
		pointer-events: none;
	}
	.axis {
		position: relative;
		height: 1.3em;
		margin-top: -4px;
	}
	/* A day is named from its midnight on, or a little before when its name would pass the end of the axis (the space shrinks). */
	.day-label {
		position: absolute;
		inset: 0;
		display: flex;
	}
	.day-space {
		flex: 0 1 auto;
	}
	.day-name {
		flex: none;
		padding-left: 4px;
		font-weight: 600;
		white-space: nowrap;
	}
	/* On a narrow curve (a phone) the name of a day is wider than the six hours before "06 h": the days have a line of their own. */
	@container tide (max-width: 740px) {
		.axis {
			height: 2.6em;
		}
		.day-label {
			top: 1.3em;
		}
	}
	.hour-tick {
		position: absolute;
		transform: translateX(-50%);
		font-size: 10.5px;
		white-space: nowrap;
	}
	.extremes {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
		gap: 6px 14px;
	}
	.extremes li {
		display: flex;
		flex-wrap: wrap;
		gap: 2px 6px;
		align-items: baseline;
	}
	.extremes li.past {
		font-style: italic;
	}
	.kind {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		font-weight: 600;
	}
	.dot {
		display: inline-block;
		width: 7px;
		height: 7px;
		border-radius: 999px;
		flex: none;
	}
	.dot.high {
		background: var(--accent);
	}
	.dot.low {
		background: var(--surface);
		border: 2px solid var(--accent);
	}
	.when {
		flex-basis: 100%;
		order: -1;
	}
	.coefficients {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		align-items: baseline;
		margin: 0;
	}
	.coefficient {
		border: 1px solid var(--line);
		border-radius: 999px;
		padding: 0 8px;
	}
	.warn {
		background: var(--accent-soft);
		border-radius: var(--radius);
		padding: 6px 8px;
		margin: 0;
	}
	p {
		margin: 0;
	}
</style>
