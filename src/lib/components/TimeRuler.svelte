<script lang="ts">
	// The ruler of time under the home map (the sketch A chosen on 29/11/2026): ▶, the moment in big letters with how far it
	// is and where its rain comes from, the shortcuts, then a track of four coloured stretches (5 min, 15 min, 1 h, 6 h / 1 d)
	// with its notches and a handle one drags with the mouse, the finger or the keys, and under it the sources of each
	// stretch. Every layer of the map follows the instant it chooses (`MapMoment`). On a phone it takes the whole width and
	// folds the shortcuts.
	import { translator, type Key, type Lang } from '#lib/i18n.js';
	import type { MapMoment } from '#lib/mapMoment.svelte.js';
	import {
		RULER_ZONES,
		fromNow,
		isMajor,
		momentTitle,
		momentValueText,
		nearestNotch,
		positionOf,
		rulerShortcuts,
		rulerTicks,
		sourceKey,
		type RulerZoneKey,
		type ShortcutKey
	} from '#lib/timeRuler.js';

	let {
		lang,
		moment,
		offsetS = undefined,
		source = undefined
	}: {
		lang: Lang;
		moment: MapMoment;
		/** The place's offset from UTC, in seconds; the visitor's clock without it. */
		offsetS?: number;
		/** What draws the map at the instant, when the page knows better than the stretch (a layer's own source). */
		source?: string;
	} = $props();
	const tr = $derived(translator(lang));

	const offset = $derived(offsetS ?? -new Date(moment.now * 1000).getTimezoneOffset() * 60);
	const anchor = $derived(moment.notches[0]?.t ?? moment.now);
	const at = (t: number) => positionOf(t, anchor) * 100;

	let width = $state(1000);
	// A label needs about 46 pixels of its own, and room for its text.
	const ticks = $derived(
		rulerTicks(lang, moment.now, offset, Math.min(0.2, 46 / Math.max(width, 1)), Math.max(width, 1))
	);
	const shortcuts = $derived(rulerShortcuts(moment.notches, moment.now, offset));
	const label: Record<ShortcutKey, Key> = {
		now: 'ruler.shortcut.now',
		inOneHour: 'ruler.shortcut.inOneHour',
		tomorrowMorning: 'ruler.shortcut.tomorrowMorning',
		tomorrowAfternoon: 'ruler.shortcut.tomorrowAfternoon',
		d3: 'ruler.shortcut.d3',
		d7: 'ruler.shortcut.d7',
		d14: 'ruler.shortcut.d14'
	};
	const colour: Record<RulerZoneKey, string> = {
		nowcast: 'var(--ruler-5)',
		short: 'var(--ruler-15)',
		hourly: 'var(--ruler-60)',
		extended: 'var(--ruler-ext)'
	};
	const zoneText: Record<RulerZoneKey, [Key, Key]> = {
		nowcast: ['ruler.zone.nowcast', 'ruler.zoneShort.nowcast'],
		short: ['ruler.zone.short', 'ruler.zoneShort.short'],
		hourly: ['ruler.zone.hourly', 'ruler.zoneShort.hourly'],
		extended: ['ruler.zone.extended', 'ruler.zoneShort.extended']
	};
	const outOfRange = $derived(moment.t > moment.now + 48 * 3600);

	let unfolded = $state(false);
	let track: HTMLDivElement | undefined = $state();
	let dragging = $state(false);

	function pickAt(clientX: number) {
		if (!track) return;
		const box = track.getBoundingClientRect();
		const i = nearestNotch(moment.notches, (clientX - box.left) / Math.max(box.width, 1));
		if (i >= 0 && i !== moment.index) moment.select(i);
	}

	function down(e: PointerEvent) {
		if (e.button !== 0) return;
		moment.pause();
		dragging = true;
		track?.setPointerCapture(e.pointerId);
		track?.focus({ preventScroll: true });
		pickAt(e.clientX);
	}
	function move(e: PointerEvent) {
		if (dragging) pickAt(e.clientX);
	}
	function up(e: PointerEvent) {
		dragging = false;
		if (track?.hasPointerCapture(e.pointerId)) track.releasePointerCapture(e.pointerId);
	}

	function key(e: KeyboardEvent) {
		const moves: Record<string, () => void> = {
			ArrowRight: () => moment.step(1),
			ArrowUp: () => moment.step(1),
			ArrowLeft: () => moment.step(-1),
			ArrowDown: () => moment.step(-1),
			PageUp: () => moment.stepZone(1),
			PageDown: () => moment.stepZone(-1),
			Home: () => moment.select(0),
			End: () => moment.select(moment.notches.length - 1)
		};
		const go = moves[e.key];
		if (!go) return;
		e.preventDefault();
		moment.pause();
		go();
	}

	function jump(index: number) {
		moment.pause();
		moment.select(index);
		unfolded = false;
	}
</script>

<div class="ruler" data-testid="time-ruler" bind:clientWidth={width}>
	<div class="head">
		<button
			type="button"
			class="play"
			aria-label={moment.playing ? tr('ruler.pause') : tr('ruler.play')}
			aria-pressed={moment.playing}
			onclick={() => moment.toggle()}
		>
			{#if moment.playing}
				<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 2h3v12H4zM9 2h3v12H9z" /></svg>
			{:else}
				<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 2l10 6-10 6z" /></svg>
			{/if}
		</button>
		<p class="when" aria-live="off">
			<strong>{momentTitle(lang, moment.t, moment.now, offset)}</strong>
			<small>{fromNow(lang, moment.t, moment.now)} · {source ?? tr(sourceKey(moment.t, moment.now))}</small>
		</p>
		<button
			type="button"
			class="fold"
			aria-expanded={unfolded}
			aria-controls="ruler-jumps"
			onclick={() => (unfolded = !unfolded)}
		>
			{tr('ruler.more')}
		</button>
		<div class="jumps" id="ruler-jumps" class:unfolded role="group" aria-label={tr('ruler.shortcuts')}>
			{#each shortcuts as s (s.key)}
				<button type="button" aria-pressed={moment.index === s.index} onclick={() => jump(s.index)}>
					{tr(label[s.key])}
				</button>
			{/each}
		</div>
	</div>

	<div
		class="track"
		class:dragging
		bind:this={track}
		role="slider"
		tabindex="0"
		aria-label={tr('ruler.label')}
		aria-orientation="horizontal"
		aria-valuemin={0}
		aria-valuemax={moment.notches.length - 1}
		aria-valuenow={moment.index}
		aria-valuetext={momentValueText(lang, moment.t, moment.now, offset)}
		onpointerdown={down}
		onpointermove={move}
		onpointerup={up}
		onpointercancel={up}
		onkeydown={key}
	>
		<div class="zones" aria-hidden="true">
			{#each RULER_ZONES as z (z.key)}
				<i style:width="{z.share * 100}%" style:background={colour[z.key]}></i>
			{/each}
		</div>
		<div class="notches" aria-hidden="true">
			{#each moment.notches as n (n.t)}
				<i class:major={isMajor(n, offset, anchor)} style:left="{at(n.t)}%"></i>
			{/each}
		</div>
		{#each ticks as k (k.t)}
			<span
				class="tick"
				class:first={k.pos === 0}
				class:last={k.pos === 1}
				style:left="{k.pos * 100}%"
				aria-hidden="true">{k.text}</span
			>
		{/each}
		<div class="handle" style:left="{at(moment.t)}%" aria-hidden="true"></div>
	</div>

	<div class="sources">
		{#each RULER_ZONES as z (z.key)}
			<p style:width="{z.share * 100}%" style:border-color={colour[z.key]}>
				<span class="long">{tr(zoneText[z.key][0])}</span><span class="short">{tr(zoneText[z.key][1])}</span>
			</p>
		{/each}
	</div>

	{#if outOfRange}
		<p class="out-of-range" data-testid="ruler-out-of-range" role="status">{tr('ruler.outOfRange')}</p>
	{/if}
</div>

<style>
	.ruler {
		/* The four stretches: the site's blue, two colours of the curves, and emerald for medium-range, never a level colour. */
		--ruler-5: var(--figure);
		--ruler-15: var(--curve-violet);
		--ruler-60: var(--curve-green);
		--ruler-ext: #059669;
		padding: 10px 18px 12px;
		background: var(--surface);
		border-top: 1px solid var(--line);
		color: var(--ink);
		font-family: var(--font-body);
		user-select: none;
	}
	.head {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 8px 12px;
		margin-bottom: 4px;
	}
	.play {
		flex: none;
		display: grid;
		place-items: center;
		width: 38px;
		height: 38px;
		padding: 0;
		border: 0;
		border-radius: 50%;
		background: var(--accent);
		color: var(--surface);
		cursor: pointer;
	}
	.play svg {
		width: 15px;
		height: 15px;
		fill: currentColor;
	}
	.play:focus-visible,
	.jumps button:focus-visible,
	.fold:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.when {
		flex: 1 1 200px;
		min-width: 0;
		margin: 0;
		display: flex;
		align-items: baseline;
		flex-wrap: wrap;
		column-gap: 8px;
	}
	.when strong {
		font-size: 20px;
		font-weight: 700;
		white-space: nowrap;
		font-variant-numeric: tabular-nums;
	}
	.when small {
		color: var(--muted);
		font-size: 13px;
		font-weight: 500;
	}
	.jumps {
		margin-left: auto;
		display: flex;
		flex-wrap: wrap;
		justify-content: flex-end;
		gap: 4px;
	}
	.jumps button,
	.fold {
		padding: 3px 9px;
		border: 1px solid var(--line);
		border-radius: 14px;
		background: none;
		color: var(--muted);
		font: 500 12px/1.2 var(--font-body);
		white-space: nowrap;
		cursor: pointer;
	}
	.jumps button:hover,
	.fold:hover {
		border-color: var(--accent);
		color: var(--ink);
	}
	.jumps button[aria-pressed='true'] {
		border-color: var(--accent);
		background: var(--accent-soft);
		color: var(--ink);
	}
	.fold {
		display: none;
		margin-left: auto;
	}

	.track {
		position: relative;
		height: 56px;
		/* A sideways drag moves the handle; an upward one still scrolls the page. */
		touch-action: pan-y;
		cursor: pointer;
		border-radius: 6px;
	}
	.track:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.zones {
		position: absolute;
		left: 0;
		right: 0;
		top: 16px;
		height: 10px;
		display: flex;
		border-radius: 5px;
		overflow: hidden;
		opacity: 0.6;
	}
	.zones i {
		height: 100%;
	}
	.notches {
		position: absolute;
		left: 0;
		right: 0;
		top: 12px;
		height: 18px;
	}
	.notches i {
		position: absolute;
		top: 5px;
		width: 1px;
		height: 8px;
		background: color-mix(in srgb, var(--ink) 25%, transparent);
	}
	.notches i.major {
		top: 0;
		height: 18px;
		background: color-mix(in srgb, var(--ink) 45%, transparent);
	}
	.tick {
		position: absolute;
		top: 34px;
		transform: translateX(-50%);
		color: var(--muted);
		font-size: 11.5px;
		white-space: nowrap;
		font-variant-numeric: tabular-nums;
	}
	.tick.first {
		transform: none;
	}
	.tick.last {
		transform: translateX(-100%);
	}
	.handle {
		position: absolute;
		top: 4px;
		width: 16px;
		height: 34px;
		margin-left: -8px;
		border-radius: 8px;
		background: var(--ink);
		box-shadow:
			0 0 0 3px color-mix(in srgb, var(--accent) 60%, transparent),
			0 2px 6px rgba(0, 0, 0, 0.35);
		pointer-events: none;
		transition: left 0.12s ease-out;
	}
	.track.dragging .handle {
		transition: none;
	}
	.sources {
		display: flex;
	}
	.sources p {
		min-width: 0;
		margin: 0;
		padding: 3px 6px 0 0;
		border-top: 2px solid;
		color: var(--muted);
		font-size: 11.5px;
		line-height: 1.3;
		overflow-wrap: break-word;
	}
	.sources .short {
		display: none;
	}
	.out-of-range {
		margin: 6px 0 0;
		padding: 4px 9px;
		border: 1px solid color-mix(in srgb, var(--ruler-ext) 42%, transparent);
		border-radius: 8px;
		background: color-mix(in srgb, var(--ruler-ext) 10%, transparent);
		color: var(--ink);
		font-size: 11.5px;
		line-height: 1.3;
	}

	@media (max-width: 640px) {
		.ruler {
			padding: 8px 12px 10px;
		}
		.head {
			flex-wrap: wrap;
			gap: 8px 10px;
		}
		.when {
			flex: 1 1 0;
		}
		.when strong {
			font-size: 17px;
		}
		.when small {
			font-size: 12px;
		}
		.fold {
			display: block;
		}
		.jumps {
			display: none;
			order: 3;
			flex-basis: 100%;
			flex-wrap: wrap;
			justify-content: flex-start;
			margin-left: 0;
		}
		.jumps.unfolded {
			display: flex;
		}
		.sources .long {
			display: none;
		}
		.sources .short {
			display: inline;
		}
		.sources p {
			font-size: 10.5px;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		.handle {
			transition: none;
		}
	}
</style>
