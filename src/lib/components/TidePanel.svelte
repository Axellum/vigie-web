<script lang="ts">
	// The key of the map of the tides and what goes with it, in the sea panel: the three questions the map answers (where the sea is
	// high or low now, when high water comes, how far the water rises), one sentence, the colours, then the figures of the ports in
	// view, the reason (the Moon and the Sun) and two weeks of coefficients. The ports, the gauges and the coefficients are those of
	// France: away from its coasts, the panel keeps the key and the Moon, and says nothing it does not know.
	import { firstOfMonth, shortWeekday } from '#lib/format.js';
	import { onMount } from 'svelte';
	import TideDial from '#lib/components/TideDial.svelte';
	import { translator, type Lang } from '#lib/i18n.js';
	import { moonPath, moonPhase, moonSun } from '#lib/moonSun.js';
	import type { TideFieldLayer } from '#lib/tideFieldLayer.svelte.js';
	import { TIDE_VIEWS } from '#lib/tideField.js';
	import { keyGradient, RANGE_STEPS_M, TIDE_COLOURS } from '#lib/tideFieldPalette.js';
	import {
		coefficientAt,
		dayCoefficient,
		instantOfDay,
		journey,
		portNow,
		TIDE_PORTS,
		tideForce
	} from '#lib/tidePorts.js';
	import { tideClock, tideMetres, tideSentence, tideWhy } from '#lib/tideText.js';

	let {
		lang,
		field,
		dark,
		t,
		isNow,
		moments,
		ontime
	}: {
		lang: Lang;
		field: TideFieldLayer;
		dark: boolean;
		/** The instant of the map (epoch seconds). */
		t: number;
		isNow: boolean;
		/** The instants the ruler of time can stop at. */
		moments: readonly { t: number }[];
		/** A day of the two weeks was chosen: the map goes to this instant. */
		ontime: (t: number) => void;
	} = $props();
	const tr = $derived(translator(lang));
	const LOCALE = { fr: 'fr-FR', en: 'en-GB' } as const;
	const FRANCE_LON = 2;

	// The times are the reader's own, which the server does not know: nothing is written before the page runs.
	let local = $state(false);
	onMount(() => (local = true));

	const theme = $derived(dark ? 'dark' : 'light');
	const near = $derived(field.near.length > 0);
	const data = $derived(near ? field.ports : null);
	const inView = $derived((data?.ports ?? []).filter((p) => field.near.some((port) => port.id === p.id)));
	const day = (at: number, options: Intl.DateTimeFormatOptions) =>
		firstOfMonth(lang, new Intl.DateTimeFormat(LOCALE[lang], options).format(new Date(at * 1000)));
	/** The words of a sentence, one in two to stress. */
	const parts = $derived(tideSentence(lang, field.view, t, inView).split('*'));

	const gaps = $derived(
		isNow ? [...(data?.gaps ?? [])].sort((a, b) => Math.abs(b.cm) - Math.abs(a.cm)).slice(0, 5) : []
	);
	const gapMost = $derived(Math.max(30, ...gaps.map((g) => Math.abs(g.cm))));
	const signed = (cm: number) => `${cm > 0 ? '+' : cm < 0 ? '−' : ''}${Math.abs(cm)}\u00a0cm`;
	const trip = $derived(field.view === 'when' ? journey(data?.ports ?? [], t) : []);
	const ranges = $derived(
		field.view === 'range'
			? TIDE_PORTS.flatMap((port) => {
					const now = portNow(data?.ports.find((p) => p.id === port.id)?.extremes ?? [], t);
					return now ? [{ name: port.name, m: now.range }] : [];
				}).sort((a, b) => b.m - a.m)
			: []
	);
	const RANGE_MOST = RANGE_STEPS_M[RANGE_STEPS_M.length - 1];

	const coefficient = $derived(coefficientAt(data?.coefficients ?? [], t));
	const phase = $derived(tr(`tide.moon.${moonPhase(moonSun(t).elongation)}`));

	/** The fourteen days from today, each from the reader's midnight to the next. */
	const days = $derived.by(() => {
		if (!local || !data) return [];
		const today = new Date();
		const midnight = (n: number) =>
			new Date(today.getFullYear(), today.getMonth(), today.getDate() + n).getTime() / 1000;
		return Array.from({ length: 14 }, (_, n) => {
			const from = midnight(n);
			const to = midnight(n + 1);
			const { elongation } = moonSun((from + to) / 2);
			return { from, to, elongation, value: dayCoefficient(data.coefficients, from, to) };
		});
	});
	const lastTime = $derived(field.times[field.times.length - 1] ?? 0);
	/** The instant of a day nearest the hour now looked at, that the ruler can stop at and the map can draw; null without one. */
	function instantOf(from: number, to: number): number | null {
		const at = new Date(t * 1000);
		const then = new Date(from * 1000);
		then.setHours(at.getHours(), at.getMinutes());
		return instantOfDay(moments, from, Math.min(to, lastTime + 1), then.getTime() / 1000);
	}
	/** The arrows go from one question to the next, as in any group of radio buttons. */
	function onViewKey(e: KeyboardEvent) {
		const by =
			{ ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key as 'ArrowRight' | 'ArrowLeft'] ?? 0;
		if (!by || e.altKey || e.ctrlKey || e.metaKey) return;
		// The page's own arrows move the time.
		e.preventDefault();
		e.stopPropagation();
		const next = (TIDE_VIEWS.indexOf(field.view) + by + TIDE_VIEWS.length) % TIDE_VIEWS.length;
		field.setView(TIDE_VIEWS[next]);
		(e.currentTarget as HTMLElement).parentElement?.querySelectorAll('button')[next]?.focus();
	}
</script>

<div class="tide-panel {theme}" data-testid="tide-panel">
	<p class="when" data-testid="tide-when">
		{#if local}<b>{day(t, { weekday: 'long', day: 'numeric', month: 'long' })}</b> · {tideClock(lang, t)}{/if}
	</p>
	<div class="views" role="radiogroup" aria-label={tr('tide.view.label')} data-testid="tide-view-picker">
		{#each TIDE_VIEWS as view (view)}
			<button
				type="button"
				role="radio"
				aria-checked={field.view === view}
				tabindex={field.view === view ? 0 : -1}
				onkeydown={onViewKey}
				onclick={() => field.setView(view)}>{tr(`tide.view.${view}`)}</button
			>
		{/each}
	</div>

	{#if !field.reaches}
		<p class="muted small">{tr('tide.beyond')}</p>
	{:else}
		<p class="say" class:several={inView.length > 1} data-testid="tide-say">
			{#each parts as part, i (i)}{#if i % 2}<b>{part}</b>{:else}{part}{/if}{/each}
		</p>
	{/if}

	<div class="key">
		{#if field.view === 'now'}
			<i class="bar" style:background={keyGradient(theme, 'now')}></i>
			<span class="marks"
				><span>{tr('tide.key.low')}</span><span>{tr('tide.key.mid')}</span><span>{tr('tide.key.high')}</span
				></span
			>
			<p class="help">{tr('tide.key.nowHelp')}</p>
		{:else if field.view === 'when'}
			<i class="bar" style:background={keyGradient(theme, 'when')}></i>
			<span class="marks"
				><span>{isNow ? tr('tide.key.soon') : tr('tide.key.soonAt', { time: tideClock(lang, t) })}</span>
				{#each [6, 12] as n (n)}<span>{tr(isNow ? 'tide.key.in' : 'tide.key.after', { n })}</span
					>{/each}</span
			>
			<p class="help">{tr('tide.key.whenHelp')}</p>
		{:else}
			<i class="bar steps" role="img" aria-label={tr('tide.key.rangeLabel')}
				>{#each TIDE_COLOURS[theme].range as colour (colour)}<u style:background={colour}></u>{/each}</i
			>
			<span class="marks steps" aria-hidden="true"
				>{#each RANGE_STEPS_M as m (m)}<span>{m}</span>{/each}<span>m</span></span
			>
			<p class="help">{tr('tide.key.rangeHelp')}</p>
		{/if}
	</div>

	{#if field.view === 'now' && gaps.length}
		<section data-testid="tide-gaps">
			<h3>{tr('tide.gaps.title', { time: tideClock(lang, Math.max(...gaps.map((g) => g.measured))) })}</h3>
			<ul class="bars">
				{#each gaps as gap (gap.station)}
					<li>
						<span>{gap.station}</span>
						<i><b style:width="{(Math.abs(gap.cm) / gapMost) * 100}%" class:under={gap.cm < 0}></b></i>
						<strong>{signed(gap.cm)}</strong>
					</li>
				{/each}
			</ul>
			<p class="help">{tr('tide.gaps.note')}</p>
		</section>
	{:else if field.view === 'when' && trip.length > 1}
		<section data-testid="tide-trip">
			<h3>{tr('tide.trip.title')}</h3>
			<ol class="trip">
				{#each trip as stop (stop.id)}
					<li class:done={stop.t <= t}>
						<i></i><span>{stop.name}</span><strong>{tideClock(lang, stop.t)}</strong>
					</li>
				{/each}
			</ol>
		</section>
	{:else if field.view === 'range' && ranges.length}
		<section data-testid="tide-ranges">
			<h3>{tr('tide.ports.title')}</h3>
			<ul class="bars range">
				{#each ranges as port (port.name)}
					<li>
						<span>{port.name}</span>
						<i><b style:width="{Math.min(1, port.m / RANGE_MOST) * 100}%"></b></i>
						<strong>{tideMetres(lang, port.m)}</strong>
					</li>
				{/each}
			</ul>
		</section>
	{/if}
	{#if near && field.portsStatus === 'failed' && !data}<p class="muted small">
			{tr('tide.portsFailed')}
		</p>{/if}

	<section class="why" data-testid="tide-why">
		<h3>{tr('tide.why.title')}</h3>
		<TideDial {lang} {t} lon={near ? FRANCE_LON : (field.centreLon ?? 0)} />
		<div>
			{#if coefficient !== null}
				<strong class="big" data-testid="tide-coefficient">{coefficient}</strong>
				<span class="of">{tr('tide.why.coefficient')}</span>
				<span class="force">{tr(`tide.force.${tideForce(coefficient)}`)}</span>
			{:else}
				<span class="force">{phase}</span>
			{/if}
			<p class="legend">
				<span><i class="here"></i>{tr(near ? 'tide.why.france' : 'tide.why.here')}</span>
				<span><i class="moon"></i>{tr('tide.why.moon')}</span>
			</p>
		</div>
		<p class="reason">{tideWhy(lang, t, near)}</p>
	</section>

	{#if days.some((d) => d.value !== null)}
		<section data-testid="tide-days">
			<h3>{tr('tide.days.title')}</h3>
			<ul class="days">
				{#each days as d (d.from)}
					{@const name = day(d.from, { weekday: 'long', day: 'numeric', month: 'long' })}
					{@const at = instantOf(d.from, d.to)}
					{@const moon = tr(`tide.moon.${moonPhase(d.elongation)}`)}
					<li>
						<button
							type="button"
							class:on={t >= d.from && t < d.to}
							aria-current={t >= d.from && t < d.to ? 'date' : undefined}
							aria-disabled={at === null}
							aria-label={d.value === null
								? tr('tide.days.none', { day: name, phase: moon })
								: tr('tide.days.day', { day: name, value: d.value, phase: moon })}
							onclick={() => at !== null && ontime(at)}
						>
							<svg viewBox="-9 -9 18 18" aria-hidden="true"
								><circle r="8" /><path d={moonPath(d.elongation, 8)} /></svg
							>
							{#if d.value !== null}
								<i class={tideForce(d.value)} style:height="{Math.max(3, (d.value - 20) * 0.36)}px"></i>
								<strong>{d.value}</strong>
							{/if}
							<span
								>{shortWeekday(lang, new Date(d.from * 1000))}<br />{day(d.from, {
									day: 'numeric'
								})}</span
							>
						</button>
					</li>
				{/each}
			</ul>
			<p class="help">{tr('tide.days.note')} {tr('tide.coefficientNote')}</p>
		</section>
	{/if}
</div>

<style>
	.tide-panel {
		--tide-water: #4a9ed6;
		--tide-line: #0b5fa8;
		--tide-earth: #8fb08f;
		--tide-moon: #ffe9a8;
		--tide-moon-off: #56646f;
		--tide-here: #e0402c;
		--tide-range: #8b68c4;
		--tide-trip: #0d7f70;
		--tide-mid: #6fa6cd;
		--tide-small: #a9b6bf;
		display: flex;
		flex-direction: column;
		gap: 12px;
		margin: 2px 0 10px;
	}
	.tide-panel.dark {
		--tide-water: #2f93d6;
		--tide-line: #6cc9ff;
		--tide-earth: #5d7a5f;
		--tide-moon: #f2ead3;
		--tide-moon-off: #2a3946;
		--tide-here: #ff6b5a;
		--tide-range: #a874d8;
		--tide-trip: #36ab96;
		--tide-mid: #4a86ad;
		--tide-small: #5a6b78;
	}
	p,
	ul,
	ol {
		margin: 0;
		padding: 0;
	}
	ul,
	ol {
		list-style: none;
	}
	h3 {
		margin: 0 0 6px;
		font: 600 15px/1.25 var(--font-display);
	}
	i {
		font-style: normal;
	}
	.when {
		min-height: 1.45em;
		font-size: 13px;
		color: var(--muted);
	}
	.when b {
		color: var(--ink);
		font-weight: 500;
	}
	.views {
		display: grid;
		grid-template-columns: 1.15fr 1fr 1.05fr;
		gap: 3px;
		padding: 3px;
		border-radius: 10px;
		background: color-mix(in srgb, var(--muted) 20%, transparent);
	}
	.views button {
		min-height: 36px;
		padding: 5px 4px;
		border: 0;
		border-radius: 8px;
		background: none;
		color: var(--ink);
		font: 600 15px/1.2 var(--font-display);
		cursor: pointer;
	}
	.views button[aria-checked='true'] {
		background: var(--island-accent);
		color: var(--island-accent-ink);
	}
	.views button:focus-visible,
	.days button:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.say {
		font-size: 15px;
		line-height: 1.42;
	}
	/* Room for the three lines of several ports: the panel under it keeps still while the time runs. */
	.say.several {
		min-height: 4.26em;
	}
	.say b {
		font-weight: 600;
	}
	.bar {
		display: block;
		height: 13px;
		border-radius: 7px;
	}
	.bar.steps {
		display: grid;
		grid-template-columns: repeat(8, 1fr);
		overflow: hidden;
	}
	.bar u {
		display: block;
	}
	.marks {
		display: flex;
		justify-content: space-between;
		margin-top: 3px;
		font-size: 12px;
		color: var(--muted);
	}
	/* A number stands under the edge between two steps. */
	.marks.steps {
		display: grid;
		grid-template-columns: repeat(8, 1fr);
	}
	.marks.steps span {
		text-align: right;
		transform: translateX(4px);
	}
	.marks.steps span:last-child {
		transform: none;
	}
	.help,
	.reason {
		margin-top: 5px;
		font-size: 12px;
		line-height: 1.4;
		color: var(--muted);
	}
	.bars {
		display: grid;
		gap: 4px;
	}
	.bars li {
		display: grid;
		grid-template-columns: minmax(0, 104px) minmax(0, 1fr) 52px;
		gap: 8px;
		align-items: center;
		font-size: 12.5px;
		line-height: 1.25;
	}
	.bars i {
		height: 8px;
	}
	.bars i b {
		display: block;
		height: 100%;
		min-width: 2px;
		border-radius: 0 4px 4px 0;
		background: var(--tide-line);
	}
	.bars i b.under {
		background: var(--muted);
	}
	.bars.range {
		gap: 2px;
	}
	.bars.range i b {
		background: var(--tide-range);
	}
	.bars strong {
		text-align: right;
		font: 600 14px/1.25 var(--font-display);
		font-variant-numeric: tabular-nums;
	}
	.trip li {
		position: relative;
		display: flex;
		justify-content: space-between;
		padding: 2.5px 0 2.5px 20px;
		font-size: 13px;
	}
	.trip li:not(:last-child)::after {
		content: '';
		position: absolute;
		left: 7px;
		top: 13px;
		width: 2px;
		height: 100%;
		background: var(--tide-trip);
		opacity: 0.6;
	}
	.trip i {
		position: absolute;
		z-index: 1;
		left: 3px;
		top: 8px;
		width: 10px;
		height: 10px;
		border: 2px solid var(--tide-trip);
		border-radius: 50%;
		background: var(--surface);
	}
	.trip .done i {
		background: var(--tide-trip);
	}
	.trip strong {
		font: 600 14.5px/1.4 var(--font-display);
		font-variant-numeric: tabular-nums;
	}
	.why {
		display: grid;
		grid-template-columns: 142px minmax(0, 1fr);
		gap: 4px 12px;
		align-items: center;
		padding-top: 11px;
		border-top: 1px solid var(--line);
	}
	.why h3,
	.why .reason {
		grid-column: 1 / -1;
		margin: 0;
	}
	.big {
		display: block;
		font: 700 46px/1 var(--font-display);
	}
	.of,
	.force {
		display: block;
		font-size: 12px;
		line-height: 1.3;
		color: var(--muted);
	}
	.force {
		font-weight: 500;
		color: var(--ink);
	}
	.legend {
		display: flex;
		flex-wrap: wrap;
		gap: 2px 10px;
		margin-top: 6px;
		font-size: 11.5px;
		color: var(--muted);
	}
	.legend i {
		display: inline-block;
		width: 8px;
		height: 8px;
		margin-right: 4px;
		border-radius: 50%;
	}
	.legend .here {
		background: var(--tide-here);
	}
	.legend .moon {
		background: var(--tide-moon);
		outline: 1px solid var(--muted);
	}
	.days {
		display: grid;
		grid-template-columns: repeat(14, minmax(0, 1fr));
		gap: 1px;
	}
	.days button {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: flex-end;
		gap: 2px;
		width: 100%;
		height: 108px;
		padding: 3px 0;
		border: 0;
		border-radius: 7px;
		background: none;
		color: var(--ink);
		cursor: pointer;
	}
	.days button[aria-disabled='true'] {
		cursor: default;
	}
	.days button.on {
		background: color-mix(in srgb, var(--muted) 24%, transparent);
	}
	.days svg {
		width: 14px;
		height: 14px;
		margin-bottom: auto;
	}
	.days circle {
		fill: var(--tide-moon-off);
		stroke: var(--muted);
		stroke-width: 0.7;
	}
	.days path {
		fill: var(--tide-moon);
	}
	.days i {
		width: 58%;
		border-radius: 4px 4px 0 0;
		background: var(--tide-mid);
	}
	.days i.great {
		background: var(--tide-line);
	}
	.days i.small {
		background: var(--tide-small);
	}
	.days strong {
		font: 600 13px/1 var(--font-display);
	}
	.days span {
		font-size: 10px;
		line-height: 1.15;
		text-align: center;
		color: var(--muted);
	}
</style>
