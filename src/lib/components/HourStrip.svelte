<script lang="ts">
	// The 24 hours of a day in one drawing: the sky every three hours, the curve of the temperature with its lowest and highest,
	// the rain of each hour in its class of rain, the wind every three hours, night and day behind. An hour the answer does
	// not serve stays empty. On the page of a day (`onpick`) it is a slider: a touch, a click, a slide with the button or
	// the finger down, or the arrow keys pick an hour; a mouse on its way to something else does not. On the home page (`href`) every three hours are a link to the page of the day.
	import type { DayHour } from '#lib/dayPage.js';
	import { dateAt, hourAt } from '#lib/dayPage.js';
	import type { placeFormat } from '#lib/placeFormat.js';
	import { WET } from '#lib/rainAhead.js';
	import { rainHeight } from '#lib/timeLoupe.js';
	import { polylinePath } from '#lib/weatherCharts.js';
	import { atNight, rainColour, wmoKind, type BoardPalette } from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { HOUR_STRIP, stripTone, tempTone, toneTheme } from '#lib/widget/stripTones.js';

	let {
		hours,
		start,
		offsetS,
		f,
		P,
		cursor = null,
		label,
		words,
		dayName,
		onpick,
		href
	}: {
		hours: (DayHour | null)[];
		/** The start of the first hour. */
		start: number;
		offsetS: number;
		f: ReturnType<typeof placeFormat>;
		P: BoardPalette;
		cursor?: number | null;
		label: string;
		/** What an hour says, read aloud. */
		words: (i: number) => string;
		/** The short name of a day (« Mer 23 »), written where the strip goes past midnight. */
		dayName: (date: string) => string;
		onpick?: (i: number) => void;
		href?: (i: number) => string;
	} = $props();

	let measured = $state(0);
	const W = $derived(measured || 360);
	const H = 212;
	const N = $derived(hours.length);
	const cw = $derived(W / N);
	const theme = $derived(toneTheme(P.text));
	const TOP = 62,
		LOW = 112,
		RAIN = 164,
		WIND = 184;

	const temps = $derived(hours.flatMap((h) => (h?.tempC != null ? [h.tempC] : [])));
	const lo = $derived(Math.min(...temps));
	const hi = $derived(Math.max(...temps));
	const x = (i: number) => cw * (i + 0.5);
	const y = (c: number) => (hi > lo ? LOW - ((c - lo) / (hi - lo)) * (LOW - TOP) : (TOP + LOW) / 2);
	const curve = $derived(
		polylinePath(
			hours.map((h, i) => ({ i, c: h?.tempC ?? null })),
			(p) => p.i,
			(p) => p.c,
			x,
			y
		)
	);
	/** The colours of the curve from its top: those of its highest and lowest, and of each whole degree between them. */
	const stops = $derived.by(() => {
		if (!(hi > lo)) return [{ at: 0, c: hi }];
		const between = Array.from({ length: Math.floor(hi) - Math.ceil(lo) + 1 }, (_, k) => Math.floor(hi) - k);
		return [hi, ...between.filter((c) => c < hi && c > lo), lo].map((c) => ({ at: (hi - c) / (hi - lo), c }));
	});
	const iLo = $derived(hours.findIndex((h) => h?.tempC === lo));
	const iHi = $derived(hours.findIndex((h) => h?.tempC === hi));
	/** The nights, as runs of columns. */
	const nights = $derived.by(() => {
		const out: { from: number; to: number }[] = [];
		hours.forEach((h, i) => {
			if (!h || h.isDay) return;
			const last = out[out.length - 1];
			if (last?.to === i) last.to = i + 1;
			else out.push({ from: i, to: i + 1 });
		});
		return out;
	});
	const slots = $derived(Array.from({ length: Math.floor(N / 3) }, (_, k) => k * 3 + 1));
	/** The hours written under the strip: 0, 6, 12 and 18 h. */
	const marks = $derived(hours.flatMap((_, i) => (hourAt(start + i * 3600, offsetS) % 6 === 0 ? [i] : [])));
	const first = $derived(dateAt(start, offsetS));
	const inside = (px: number) => Math.min(W - 16, Math.max(16, px));

	let box = $state<HTMLElement>();
	function pick(event: PointerEvent) {
		if (!onpick || !box) return;
		const r = box.getBoundingClientRect();
		const i = Math.min(N - 1, Math.max(0, Math.floor(((event.clientX - r.left) / r.width) * N)));
		if (i !== cursor) onpick(i);
	}
	function move(event: PointerEvent) {
		// Only while it is down (a scroll of the page is not a pick: `touch-action`).
		if (event.buttons > 0) pick(event);
	}
	function key(event: KeyboardEvent) {
		if (!onpick || cursor == null) return;
		const to = {
			ArrowRight: cursor + 1,
			ArrowUp: cursor + 1,
			ArrowLeft: cursor - 1,
			ArrowDown: cursor - 1,
			PageUp: cursor + 3,
			PageDown: cursor - 3,
			Home: 0,
			End: N - 1
		}[event.key];
		if (to == null) return;
		event.preventDefault();
		onpick(Math.min(N - 1, Math.max(0, to)));
	}
</script>

{#snippet drawing()}
	<svg
		viewBox="0 0 {W} {H}"
		height={H}
		aria-hidden="true"
		style:--day="{HOUR_STRIP.day.ink}
		{HOUR_STRIP.day.share * 100}%"
		style:--night="{HOUR_STRIP.night.ink}
		{HOUR_STRIP.night.share * 100}%"
	>
		<rect class="ground" width={W} height="194" rx="12" />
		<clipPath id="strip-{start}"><rect width={W} height="194" rx="12" /></clipPath>
		<g clip-path="url(#strip-{start})">
			{#each nights as n (n.from)}<rect
					class="night"
					x={n.from * cw}
					width={(n.to - n.from) * cw}
					height="194"
				/>{/each}
		</g>
		{#each hours as h, i (i)}
			{#if h?.mm != null && h.mm >= WET}
				{@const bar = rainHeight(h.mm, 40)}
				<rect
					x={i * cw + 1}
					y={RAIN - bar}
					width={Math.max(2, cw - 2)}
					height={bar}
					rx="2"
					fill={rainColour(P, h.mm)}
				/>
			{/if}
		{/each}
		{#if curve}
			<linearGradient id="strip-t-{start}" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1={TOP} y2={LOW}>
				{#each stops as s (s.at)}<stop offset={s.at} stop-color={tempTone(theme, s.c, 'strip')} />{/each}
			</linearGradient>
			<path class="curve" d={curve} stroke="url(#strip-t-{start})" />
		{/if}
		{#if temps.length > 1}
			{#each hi > lo ? [{ i: iHi, c: hi, dy: -9 }, { i: iLo, c: lo, dy: 18 }] : [{ i: iHi, c: hi, dy: -9 }] as m (m.dy)}
				<text class="temp" x={inside(x(m.i))} y={y(m.c) + m.dy} fill={tempTone(theme, m.c, 'strip')}
					>{f.deg(m.c)}°</text
				>
			{/each}
		{/if}
		{#each slots as i (i)}
			{@const h = hours[i]}
			{#if h}
				{@html iconSvg(P, atNight(wmoKind(h.code), h.isDay), 28, { x: x(i), y: 24 })}
				{#if h.windKmh != null}<text
						class="wind"
						x={x(i)}
						y={WIND}
						fill={stripTone(theme, 'wind', h.windKmh, 'column') ?? P.t2}
						>{f.wind(h.windKmh).split(/\s/)[0]}</text
					>{/if}
			{/if}
		{/each}
		{#each marks as i (i)}
			{@const t = start + i * 3600}
			{@const next = dateAt(t, offsetS) !== first && hourAt(t, offsetS) === 0}
			{#if next}<line class="midnight" x1={i * cw} x2={i * cw} y1="0" y2="194" />{/if}
			<text
				class="hour"
				class:next
				x={Math.min(W - 30, Math.max(2, i * cw + (next ? 3 : 0)))}
				y={H - 4}
				text-anchor="start">{next ? dayName(dateAt(t, offsetS)) : f.hour(t, offsetS)}</text
			>
		{/each}
		{#if cursor != null}<rect
				class="cursor"
				x={Math.max(1, cursor * cw)}
				y="1"
				width={Math.min(cw, W - 1 - cursor * cw)}
				height="192"
				rx="5"
			/>{/if}
	</svg>
{/snippet}

{#if onpick}
	<div
		class="strip pick"
		role="slider"
		tabindex="0"
		aria-label={label}
		aria-valuemin={0}
		aria-valuemax={N - 1}
		aria-valuenow={cursor ?? 0}
		aria-valuetext={words(cursor ?? 0)}
		bind:clientWidth={measured}
		bind:this={box}
		onpointerdown={pick}
		onpointermove={move}
		onkeydown={key}
	>
		{@render drawing()}
	</div>
{:else}
	<div class="strip" bind:clientWidth={measured}>
		{@render drawing()}
		{#if href}
			<ul aria-label={label}>
				{#each slots as i (i)}<li><a href={href(i)} aria-label={words(i)}></a></li>{/each}
			</ul>
		{/if}
	</div>
{/if}

<style>
	.strip {
		position: relative;
		min-height: 212px;
	}
	.pick {
		cursor: pointer;
		touch-action: pan-y;
		border-radius: 12px;
		user-select: none;
	}
	.strip:focus-visible,
	a:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	svg {
		display: block;
		width: 100%;
	}
	.ground {
		fill: color-mix(in srgb, var(--day), var(--surface));
	}
	.night {
		fill: color-mix(in srgb, var(--night), var(--surface));
	}
	.curve {
		fill: none;
		stroke-width: 3;
		stroke-linejoin: round;
		stroke-linecap: round;
	}
	text {
		font-family: var(--font-data);
		text-anchor: middle;
	}
	.temp {
		font-size: 15px;
		font-weight: 700;
	}
	.wind {
		font-size: 12px;
		font-weight: 600;
	}
	.hour {
		font-size: 11px;
		fill: var(--muted);
		text-anchor: start;
	}
	.hour.next {
		fill: var(--ink);
		font-weight: 700;
	}
	.midnight {
		stroke: var(--muted);
		stroke-width: 1;
		opacity: 0.6;
	}
	.cursor {
		fill: color-mix(in srgb, var(--accent) 18%, transparent);
		stroke: var(--accent);
		stroke-width: 2;
	}
	ul {
		position: absolute;
		inset: 0;
		display: grid;
		grid-auto-flow: column;
		grid-auto-columns: minmax(0, 1fr);
		list-style: none;
		margin: 0;
		padding: 0;
	}
	li {
		display: flex;
	}
	a {
		flex: 1;
		border-radius: 12px;
	}
	a:hover {
		background: color-mix(in srgb, var(--accent) 14%, transparent);
	}
</style>
