<script lang="ts">
	// The rain radar's card over the map: the time of the image, a button that plays the last half hour (plus optional PIAF +1h
	// rain nowcast on France), a slider, the legend. It folds into a small button. The images are drawn by the map (MapView),
	// the state is the page's (RadarLayer). When the map's ruler of time chooses the image (`radar.ruled`), the card's button and
	// slider step aside, and the card steps aside too when the radar has no image of the instant chosen (it would only say so,
	// over a fifth of a phone's map).
	import { translator, type Lang } from '#lib/i18n.js';
	import { radarLeadMinutes, radarTime, rate } from '#lib/radar.js';
	import type { RadarLayer } from '#lib/radarLayer.svelte.js';

	// `height`: that of the card shown (0 when none is), for what stands over it.
	let { lang, radar, height = $bindable(0) }: { lang: Lang; radar: RadarLayer; height?: number } = $props();
	const tr = $derived(translator(lang));

	const data = $derived(radar.data);
	const frame = $derived(radar.activeFrame);
	const isNowcast = $derived(frame?.kind === 'nowcast');
	const lastObs = $derived(
		radar.observedCount > 0 ? (radar.timeline[radar.observedCount - 1]?.epoch ?? null) : null
	);
	const lead = $derived(
		isNowcast && frame ? (radarLeadMinutes(frame.epoch, lastObs) ?? frame.leadMinutes) : null
	);
	const time = $derived(radar.epoch === null ? '' : radarTime(lang, radar.epoch));
	const totalFrames = $derived(radar.timeline.length);
	// How far the forecast reaches ahead of the last observed frame, in minutes.
	const reach = $derived.by(() => {
		const last = radar.timeline.at(-1);
		if (!last) return 60;
		return Math.round(radarLeadMinutes(last.epoch, lastObs) ?? last.leadMinutes ?? 60);
	});
	// Share of the slider occupied by observed frames (to position the Observed | PIAF boundary cleanly).
	const splitPct = $derived(
		totalFrames > 1 && radar.hasNowcast
			? Math.round(((radar.observedCount - 1) / (totalFrames - 1)) * 100)
			: 100
	);
	// The legend: a bar of the classes, and the rates under four of them (the first, and about each step of the scale).
	const classes = $derived(data?.legend ?? []);
	const marks = $derived.by(() => {
		const n = classes.length;
		const picks = [0, 2, 5, n - 1].filter((i, k, all) => i >= 0 && i < n && all.indexOf(i) === k);
		return picks.map((i) => ({ i, text: rate(lang, classes[i].minMmH) }));
	});
	const legendText = $derived(
		`${tr('radar.legend')}: ${classes.map((c) => `≥ ${rate(lang, c.minMmH)}`).join(', ')}`
	);
</script>

{#if radar.shown && !(radar.ruled && radar.none)}
	{#if !radar.open}
		<button type="button" class="fold" bind:offsetHeight={height} onclick={() => (radar.open = true)}
			>{tr('radar.show')}</button
		>
	{:else if radar.status === 'failed' && !data}
		<div class="card" role="status" bind:offsetHeight={height}>
			<p class="note">{tr('radar.failed')}</p>
		</div>
	{:else if data}
		<section
			class="card"
			aria-label={tr('radar.title')}
			data-testid="radar-card"
			data-kind={frame?.kind}
			data-playing={radar.playing ? '' : undefined}
			bind:offsetHeight={height}
		>
			<div class="head">
				<h2 class="eyebrow">
					{#if isNowcast && lead != null}
						{tr('radar.nowcastAt', { time, min: lead })}
					{:else}
						{tr('radar.at', { time })}
					{/if}
				</h2>
				<button
					type="button"
					class="close"
					onclick={() => (radar.open = false)}
					aria-label={tr('radar.hide')}
				>
					<svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true"
						><path
							d="M6 6l12 12M18 6L6 18"
							stroke="currentColor"
							stroke-width="2.4"
							stroke-linecap="round"
						/></svg
					>
				</button>
			</div>
			{#if radar.hasNowcast && !radar.ruled}
				<div class="phase" data-testid="radar-phase">
					<button
						type="button"
						class="phase-part"
						class:active={!isNowcast}
						onclick={() => {
							radar.pause();
							radar.choose(radar.observedCount - 1);
						}}
					>
						{tr('radar.phaseObserved')}
					</button>
					<span class="phase-sep" aria-hidden="true">|</span>
					<button
						type="button"
						class="phase-part fc"
						class:active={isNowcast}
						onclick={() => {
							radar.pause();
							radar.choose(radar.observedCount);
						}}
					>
						{tr('radar.phaseNowcast', { min: reach })}
					</button>
				</div>
			{/if}
			{#if !radar.ruled}<div class="controls">
					<button type="button" class="play" onclick={() => radar.toggle()} aria-pressed={radar.playing}>
						{radar.playing ? tr('radar.pause') : tr('radar.play')}
					</button>
					<div class="slider-wrap">
						<input
							type="range"
							min="0"
							max={Math.max(0, totalFrames - 1)}
							step="1"
							value={radar.index}
							aria-label={tr('radar.slider')}
							aria-valuetext={isNowcast && lead != null ? `${time} (+${lead} min)` : time}
							oninput={(e) => {
								radar.pause();
								radar.choose(Number(e.currentTarget.value));
							}}
						/>
						{#if radar.hasNowcast}
							<span class="split-mark" style:left="{splitPct}%" aria-hidden="true"></span>
						{/if}
					</div>
				</div>{/if}
			<div class="bar" role="img" aria-label={legendText}>
				{#each classes as c (c.minMmH)}<i style:background={c.color}></i>{/each}
			</div>
			<div class="marks" style:--n={classes.length} aria-hidden="true">
				{#each marks as m (m.i)}
					<span
						class:last={m.i === classes.length - 1}
						style:grid-column={m.i === classes.length - 1 ? `${Math.max(1, m.i - 1)} / ${m.i + 2}` : m.i + 1}
						>{m.text}{m.i === classes.length - 1 ? ` ${tr('radar.unit')}` : ''}</span
					>
				{/each}
			</div>
			{#if radar.playing && radar.hasComputed && !isNowcast}
				<!-- Said for the whole of the measured part, on a phone too: the images change too fast to say it of each. -->
				<p class="note computed" data-testid="radar-computed">
					{tr('radar.computedNote', { min: data.intervalMinutes })}
				</p>
			{:else}
				<p class="note">{tr(isNowcast ? 'radar.nowcastNote' : 'radar.measured')}</p>
			{/if}
			<!-- Out at sea the nowcast is not held by any radar: there it shows more rain, and over more of the sea, than is seen
			     (four to five times, over the Bay of Biscay). Nothing is hidden; the forecast images say so, on a phone too. -->
			{#if isNowcast}<p class="note offshore">{tr('radar.nowcastOffshore')}</p>{/if}
		</section>
	{/if}
{/if}

<style>
	.card {
		position: absolute;
		left: var(--radar-left, 10px);
		right: var(--radar-right, auto);
		/* Over the bar of the moments of the towns' weather when the page shows it (`--map-foot`). */
		bottom: var(--radar-bottom, calc(34px + var(--map-foot, 0px)));
		z-index: 3;
		width: min(300px, calc(100% - 20px));
		box-sizing: border-box;
		padding: 7px 10px;
		background: color-mix(in srgb, var(--surface) 93%, transparent);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		box-shadow: 0 1px 4px rgba(0, 0, 0, 0.25);
		display: flex;
		flex-direction: column;
		gap: 5px;
	}
	/* On a phone, upright or sideways, the card keeps the time, the player and the colours: the numbers of the scale and the note give way, so that the
	   rain stays in sight (the scale is still said by the colours' label). */
	@media (max-width: 520px) {
		.card {
			bottom: var(--radar-bottom, calc(54px + var(--map-foot, 0px) + var(--map-lip, 0px)));
		}
	}
	@media (max-width: 520px), (max-height: 480px) and (orientation: landscape) {
		.card {
			gap: 4px;
		}
		.card .marks,
		section.card > .note:not(.offshore, .computed) {
			display: none;
		}
	}
	.head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.head .eyebrow {
		margin: 0;
	}
	.phase {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 11.5px;
	}
	.phase-part {
		border: 1px solid transparent;
		background: none;
		padding: 1px 6px;
		border-radius: 999px;
		color: var(--muted);
		cursor: pointer;
		font-size: 11.5px;
	}
	.phase-part.active {
		background: var(--accent-soft);
		border-color: var(--accent);
		color: var(--accent);
		font-weight: 600;
	}
	.phase-part.fc.active {
		border-style: dashed;
	}
	.phase-sep {
		color: var(--line);
	}
	.controls {
		display: flex;
		align-items: center;
		gap: 10px;
	}
	.slider-wrap {
		position: relative;
		flex: 1;
		min-width: 0;
		display: flex;
		align-items: center;
	}
	.slider-wrap input {
		width: 100%;
		min-width: 0;
		accent-color: var(--accent);
	}
	.split-mark {
		position: absolute;
		top: 0;
		bottom: 0;
		width: 2px;
		background: var(--ink);
		opacity: 0.45;
		pointer-events: none;
	}
	.play {
		min-width: 72px;
		padding: 5px 10px;
		border: 0;
		border-radius: var(--radius);
		background: var(--accent);
		color: var(--surface);
		font-weight: 600;
		cursor: pointer;
	}
	.close {
		display: grid;
		place-items: center;
		width: 24px;
		height: 24px;
		padding: 0;
		border: 0;
		background: none;
		color: var(--muted);
		cursor: pointer;
	}
	.bar {
		display: flex;
		height: 10px;
		border-radius: 5px;
		overflow: hidden;
		border: 1px solid var(--line);
	}
	.bar i {
		flex: 1;
	}
	.marks {
		display: grid;
		grid-template-columns: repeat(var(--n, 9), 1fr);
		font-size: 11px;
		color: var(--muted);
		line-height: 1.2;
	}
	.marks .last {
		text-align: right;
		white-space: nowrap;
	}
	.note {
		margin: 0;
		padding: 0;
		background: none;
		font-size: 11.5px;
		line-height: 1.3;
		color: var(--muted);
	}
	.fold {
		position: absolute;
		left: var(--radar-left, 10px);
		right: var(--radar-right, auto);
		bottom: var(--radar-bottom, calc(26px + var(--map-foot, 0px)));
		z-index: 3;
		padding: 5px 10px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		color: var(--ink);
		font-size: 12px;
		font-weight: 600;
		cursor: pointer;
	}
	@media (max-width: 520px) {
		/* On a phone the credits of the map take the whole foot and the bar of the moments stands over them (54px): with the bar,
		   the button stands where the card does; without it (`--map-foot` unset), where it always stood (26px). */
		.fold {
			bottom: var(--radar-bottom, calc(54px + var(--map-foot, -28px)));
		}
	}
</style>
