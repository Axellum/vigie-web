<script lang="ts">
	import type { CloudFieldLayer } from '#lib/cloudFieldLayer.svelte.js';
	import { BEACHES_MIN_ZOOM } from '#lib/beachesMap.js';
	import CloudLegend from '#lib/components/CloudLegend.svelte';
	import FlowScale from '#lib/components/FlowScale.svelte';
	import LayerRow from '#lib/components/LayerRow.svelte';
	import type { LightningLayer } from '#lib/lightningLayer.svelte.js';
	import RainScale from '#lib/components/RainScale.svelte';
	import type { Box } from '#lib/geo.js';
	import { colon, tOr, translator, type Key, type Lang } from '#lib/i18n.js';
	import type { IgnLayers } from '#lib/ignLayers.svelte.js';
	import { LEVELS } from '#lib/levels.js';
	import { formatObservedLatency } from '#lib/observedRain.js';
	import type { ObservedRainLayer } from '#lib/observedRainLayer.svelte.js';
	import { radarTime, rate } from '#lib/radar.js';
	import type { RadarLayer } from '#lib/radarLayer.svelte.js';
	import type { RainFieldLayer } from '#lib/rainFieldLayer.svelte.js';
	import { SKI_MIN_ZOOM } from '#lib/skiAreas.js';
	import type { TownLayer } from '#lib/townLayer.svelte.js';
	import type { FireTile, Level } from '#lib/types.js';
	import { windTime } from '#lib/wind.js';
	import { nearestHour, type WindFieldLayer } from '#lib/windFieldLayer.svelte.js';
	import type { WindLayer } from '#lib/windLayer.svelte.js';
	import type { SvelteSet } from 'svelte/reactivity';

	export type HomeModeKey = 'here' | 'sea' | 'sky' | 'travel' | 'route';

	export interface HomeViewPreset {
		key: Key;
		box: Box;
	}

	let {
		lang,
		open = true,
		pureMap = false,
		dark = false,
		modes,
		onpickmode,
		towns,
		radar,
		lightning = null,
		observedRain,
		rainField,
		clouds,
		flow,
		wind,
		momentIsNow = true,
		zoom = 0,
		tidesOn = false,
		onsettides,
		beachesOn = $bindable(false),
		onsetbeaches,
		beachesRuled = false,
		seaStatus = 'idle',
		beachFlagsOn = $bindable(false),
		onsetbeachflags,
		beachFlagsStatus = 'idle',
		skiOn = $bindable(false),
		onsetski,
		skiStatus = 'idle',
		categories,
		hidden,
		categoryCount,
		levels,
		levelCounts,
		worldLoaded = false,
		showFires = $bindable(false),
		fireOff = false,
		fireFirst = null,
		fireLoading = false,
		fireError = false,
		fireTruncated = false,
		fireCellDeg = null,
		ign,
		views,
		onview,
		onclose
	}: {
		lang: Lang;
		open?: boolean;
		pureMap?: boolean;
		dark?: boolean;
		modes: Record<HomeModeKey, boolean>;
		onpickmode: (mode: HomeModeKey) => void;
		towns: TownLayer;
		radar: RadarLayer;
		/** Null: this server does not show the lightning, its row is not there. */
		lightning?: LightningLayer | null;
		observedRain: ObservedRainLayer;
		rainField: RainFieldLayer;
		clouds: CloudFieldLayer;
		flow: WindFieldLayer;
		wind: WindLayer;
		momentIsNow?: boolean;
		zoom?: number;
		/** The tides of the sea mode: ticked, they are on and the sea mode opens (the page does both). */
		tidesOn?: boolean;
		onsettides?: (on: boolean) => void;
		beachesOn: boolean;
		onsetbeaches?: (on: boolean) => void;
		beachesRuled?: boolean;
		seaStatus?: 'idle' | 'loading' | 'ok' | 'failed';
		beachFlagsOn?: boolean;
		onsetbeachflags?: (on: boolean) => void;
		beachFlagsStatus?: 'idle' | 'loading' | 'ok' | 'failed';
		skiOn?: boolean;
		onsetski?: (on: boolean) => void;
		skiStatus?: 'idle' | 'loading' | 'ok' | 'failed';
		categories: string[];
		hidden: SvelteSet<string>;
		categoryCount: (category: string) => number;
		levels: SvelteSet<Level | 'NONE'>;
		levelCounts: Record<string, number>;
		worldLoaded?: boolean;
		showFires: boolean;
		fireOff?: boolean;
		fireFirst?: FireTile | null;
		fireLoading?: boolean;
		fireError?: boolean;
		fireTruncated?: boolean;
		fireCellDeg?: number | null;
		ign: IgnLayers;
		views: readonly HomeViewPreset[];
		onview: (box: Box) => void;
		onclose: () => void;
	} = $props();

	const tr = $derived(translator(lang));

	const MODE_LIST: readonly { id: HomeModeKey; labelKey: Key }[] = [
		{ id: 'here', labelKey: 'frame.family.here' },
		{ id: 'sea', labelKey: 'frame.family.sea' },
		{ id: 'sky', labelKey: 'frame.family.sky' },
		{ id: 'travel', labelKey: 'frame.family.travel' },
		{ id: 'route', labelKey: 'frame.family.route' }
	];

	const observedRainMarks = $derived.by(() => {
		const classes = observedRain.data?.legend ?? [];
		const n = classes.length;
		const picks = [0, 2, 5, n - 1].filter((i, k, all) => i >= 0 && i < n && all.indexOf(i) === k);
		return picks.map((i) => ({ i, text: rate(lang, classes[i].minMmH) }));
	});
	const observedRainMeta = $derived.by(() => ({
		km: observedRain.data?.resolutionKm ?? null,
		delay:
			observedRain.data?.typicalLatencyMinutes != null
				? formatObservedLatency(observedRain.data.typicalLatencyMinutes)
				: null
	}));

	function toggleCategory(c: string) {
		if (hidden.has(c)) hidden.delete(c);
		else hidden.add(c);
	}

	function toggleLevel(level: Level) {
		if (levels.has(level)) levels.delete(level);
		else levels.add(level);
	}
</script>

{#if open && !pureMap}
	<section
		id="home-layers"
		class="layers-popover"
		data-testid="layers-drawer"
		aria-label={tr('shell.layers')}
	>
		<header class="popover-head">
			<h2>{tr('shell.layers')}</h2>
			<button type="button" class="close-btn" aria-label={tr('frame.close')} onclick={onclose}>
				<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
			</button>
		</header>

		<div class="group">
			<h3 class="eyebrow">{tr('shell.modes')}</h3>
			<div class="chips" role="group" aria-label={tr('shell.modes')}>
				{#each MODE_LIST as m (m.id)}
					<button type="button" class="chip" aria-pressed={modes[m.id]} onclick={() => onpickmode(m.id)}>
						{tr(m.labelKey)}
					</button>
				{/each}
			</div>
			<!-- Under the modes, in sight as the panel opens (on a phone, the way to the tides). -->
			<LayerRow
				name={tr('frame.tides')}
				source={tr('frame.tidesSub')}
				testid="tides-open-toggle"
				bind:checked={() => tidesOn, (v) => onsettides?.(v)}
			/>
		</div>

		<div class="group">
			<h3 class="eyebrow">{tr('frame.family.weather')}</h3>
			<LayerRow
				name={tr('towns.layer')}
				source={tr('towns.layerSub')}
				testid="towns-toggle"
				bind:checked={towns.on}
			/>
			{#if towns.on}
				<p class="muted small">{towns.near ? tr('towns.hint') : tr('towns.zoomIn')}</p>
				{#if towns.paused}<p class="muted small">{tr('towns.paused')}</p>{/if}
				{#if towns.failed}<p class="muted small">{tr('towns.failed')}</p>{/if}
			{/if}

			<LayerRow
				name={tr('frame.radar')}
				source={tr('frame.radarSub')}
				testid="radar-toggle"
				bind:checked={radar.open}
			/>
			{#if radar.open}
				<p class="muted small" data-testid="radar-coverage">
					{tr(radar.reaches ? 'frame.radarHint' : 'frame.radarNone')}
				</p>
			{/if}

			{#if lightning}
				<LayerRow
					name={tr('lightning.layer')}
					source={tr('lightning.layerSub')}
					testid="lightning-toggle"
					bind:checked={lightning.on}
				/>
				{#if lightning.on}
					{#if lightning.state === null}<p class="muted small">{tr('lightning.loading')}</p>{/if}
					{#if lightning.state === 'unknown'}<p class="muted small">{tr('lightning.unknown')}</p>{/if}
					<p class="muted small" data-testid="lightning-hint">{tr('lightning.hint')}</p>
				{/if}
			{/if}

			<LayerRow
				name={tr('frame.observed')}
				source={tr('frame.observedSub')}
				testid="observed-rain-toggle"
				bind:checked={observedRain.on}
			/>
			{#if observedRain.on}
				{#if observedRain.data?.status === 'off'}
					<p class="muted small">{tr('observedRain.off')}</p>
				{:else if observedRain.data?.status === 'unavailable' || (observedRain.status === 'failed' && !observedRain.data)}
					<p class="muted small">{tr('observedRain.failed')}</p>
				{:else if observedRain.activeFrame && observedRain.data}
					<div
						class="chips observed-frames"
						role="group"
						aria-label={tr('observedRain.frames')}
						data-testid="observed-rain-frames"
					>
						{#each observedRain.frames as f (f.stamp)}
							<button
								type="button"
								class="chip"
								aria-pressed={observedRain.activeFrame.stamp === f.stamp}
								data-stamp={f.stamp}
								onclick={() => observedRain.selectFrame(f.stamp)}
							>
								{radarTime(lang, f.timeUtc)}
							</button>
						{/each}
					</div>
					<p class="muted small" data-testid="observed-rain-legend">
						{#if observedRainMeta.km !== null && observedRainMeta.delay !== null}
							{tr('observedRain.legendMeta', {
								time: radarTime(lang, observedRain.activeFrame.timeUtc),
								km: observedRainMeta.km,
								delay: observedRainMeta.delay
							})}
						{:else}
							{tr('observedRain.legend', {
								time: radarTime(lang, observedRain.activeFrame.timeUtc)
							})}
						{/if}
					</p>
					{#if observedRain.data.legend.length}
						{@const hasSnow = observedRain.data.snowLegend.length > 0}
						<div class="rf-scale" class:with-label={hasSnow} data-testid="observed-rain-scale">
							{#if hasSnow}
								<div class="rf-scale-row">
									<span class="rf-scale-label">{tr('observedRain.rainScale')}</span>
									<div
										class="rf-bar"
										role="img"
										aria-label="{tr('observedRain.rainScale')}{colon(lang)} {observedRain.data.legend
											.map((c) => `≥ ${rate(lang, c.minMmH)}`)
											.join(', ')}"
									>
										{#each observedRain.data.legend as c (c.minMmH)}<i style:background={c.color}></i>{/each}
									</div>
								</div>
								<div class="rf-scale-row">
									<span class="rf-scale-label">{tr('observedRain.snowScale')}</span>
									<div
										class="rf-bar"
										role="img"
										aria-label="{tr('observedRain.snowScale')}{colon(lang)} {observedRain.data.snowLegend
											.map((c) => `≥ ${rate(lang, c.minMmH)}`)
											.join(', ')}"
									>
										{#each observedRain.data.snowLegend as c (c.minMmH)}<i style:background={c.color}
											></i>{/each}
									</div>
								</div>
								<div class="rf-scale-row">
									<span class="rf-scale-label" aria-hidden="true"></span>
									<div class="rf-marks" style:--n={observedRain.data.legend.length} aria-hidden="true">
										{#each observedRainMarks as m (m.i)}
											<span
												class:last={m.i === observedRain.data.legend.length - 1}
												style:grid-column={m.i === observedRain.data.legend.length - 1
													? `${Math.max(1, m.i - 1)} / ${m.i + 2}`
													: m.i + 1}
												>{m.text}{m.i === observedRain.data.legend.length - 1
													? ` ${tr('radar.unit')}`
													: ''}</span
											>
										{/each}
									</div>
								</div>
							{:else}
								<div
									class="rf-bar"
									role="img"
									aria-label="{tr('radar.legend')}{colon(lang)} {observedRain.data.legend
										.map((c) => `≥ ${rate(lang, c.minMmH)}`)
										.join(', ')}"
								>
									{#each observedRain.data.legend as c (c.minMmH)}<i style:background={c.color}></i>{/each}
								</div>
								<div class="rf-marks" style:--n={observedRain.data.legend.length} aria-hidden="true">
									{#each observedRainMarks as m (m.i)}
										<span
											class:last={m.i === observedRain.data.legend.length - 1}
											style:grid-column={m.i === observedRain.data.legend.length - 1
												? `${Math.max(1, m.i - 1)} / ${m.i + 2}`
												: m.i + 1}
											>{m.text}{m.i === observedRain.data.legend.length - 1
												? ` ${tr('radar.unit')}`
												: ''}</span
										>
									{/each}
								</div>
							{/if}
						</div>
					{/if}
					<p class="muted small" data-testid="observed-rain-disclaimer">
						{#if observedRainMeta.km !== null && observedRainMeta.delay !== null}
							{tr('observedRain.notRadar', {
								km: observedRainMeta.km,
								delay: observedRainMeta.delay
							})}
						{:else}
							{tr('observedRain.notRadarPlain')}
						{/if}
					</p>
				{:else}
					<p class="muted small">{tr('observedRain.loading')}</p>
				{/if}
			{/if}

			<LayerRow
				name={tr('frame.rainField')}
				source={tr('frame.rainFieldSub')}
				testid="rain-field-toggle"
				bind:checked={rainField.on}
			/>
			{#if rainField.on}
				{#if rainField.field?.status === 'off'}
					<p class="muted small">{tr('rainField.off')}</p>
				{:else if rainField.field?.status === 'unavailable' || (rainField.status === 'failed' && !rainField.field)}
					<p class="muted small">{tr('rainField.failed')}</p>
				{:else if rainField.none && rainField.field}
					<p class="muted small" data-testid="rain-field-no-frame">{tr('rainField.noFrame')}</p>
					<p class="muted small">{tr('rainField.ruled')}</p>
				{:else if rainField.active && rainField.field}
					<p class="muted small" data-testid="rain-field-legend">
						{tr(rainField.legendKey, {
							model: rainField.active.level.model,
							time: windTime(lang, rainField.active.frame.validUtc),
							lead: rainField.active.frame.leadHours
						})}
					</p>
					<RainScale {lang} legend={rainField.field.legend} testid="rain-field-scale" />
					<p class="muted small" data-testid="rain-field-disclaimer">{tr('rainField.notRadarShort')}</p>
				{:else}
					<p class="muted small">{tr('rainField.loading')}</p>
				{/if}
			{/if}

			<LayerRow
				name={tr('clouds.layer')}
				source={tr('clouds.layerSub')}
				testid="clouds-toggle"
				bind:checked={clouds.on}
			/>
			{#if clouds.on}
				<CloudLegend
					{lang}
					field={clouds.field}
					frame={clouds.frame}
					tiers={clouds.tiers}
					theme={dark ? 'dark' : 'light'}
					status={clouds.status}
					ontoggle={(tier, on) => clouds.setTier(tier, on)}
				/>
			{/if}

			<LayerRow
				name={tr('frame.flow')}
				source={tr('frame.flowSub')}
				testid="flow-toggle"
				bind:checked={flow.on}
			/>
			{#if flow.on}
				{#if flow.field?.status === 'off'}
					<p class="muted small">{tr('flow.off')}</p>
				{:else if flow.field?.status === 'unavailable' || (flow.status === 'failed' && !flow.field)}
					<p class="muted small">{tr('flow.failed')}</p>
				{:else if flow.none}
					<p class="muted small" data-testid="flow-no-frame">{tr('flow.noFrame')}</p>
				{:else if flow.valid !== null}
					<p class="muted small" data-testid="flow-legend">
						{tr(
							flow.field?.stale || (momentIsNow && flow.valid !== nearestHour(Date.now()))
								? 'flow.legendOld'
								: 'flow.legend',
							{
								time: windTime(lang, flow.valid)
							}
						)}
					</p>
					<FlowScale {lang} unit={wind.unit} />
					<p class="muted small">{tr('flow.note')}</p>
				{:else}
					<p class="muted small">{tr('flow.loading')}</p>
				{/if}
			{/if}

			<LayerRow
				name={tr('frame.measured')}
				source={tr('frame.measuredSub')}
				testid="wind-toggle"
				bind:checked={wind.on}
			/>
			{#if wind.on}
				<p class="muted small">{tr('wind.hint')}</p>
				<p class="muted small">{tr('wind.note')}</p>
			{/if}
		</div>

		<div class="group">
			<h3 class="eyebrow">{tr('nav.sea')}</h3>
			<LayerRow
				name={tr('calques.seaSpots')}
				source={tr('beaches.layerSub')}
				testid="beaches-toggle"
				bind:checked={
					() => beachesOn,
					(v) => {
						beachesOn = v;
						onsetbeaches?.(v);
					}
				}
			/>
			{#if beachesOn}
				<p class="muted small">
					{seaStatus === 'failed' ? tr('beaches.failed') : tr('beaches.hint')}
				</p>
				{#if beachesRuled}
					<p class="muted small" data-testid="beaches-not-ruled">{tr('beaches.notRuled')}</p>
				{/if}
			{/if}

			<LayerRow
				name={tr('calques.beachesCatalog')}
				source="OpenStreetMap · IGN"
				testid="beach-flags-toggle"
				bind:checked={
					() => beachFlagsOn,
					(v) => {
						beachFlagsOn = v;
						onsetbeachflags?.(v);
					}
				}
			/>
			{#if beachFlagsOn}
				{#if beachFlagsStatus === 'loading'}
					<p class="muted small">{tr('detail.loading')}</p>
				{:else if beachFlagsStatus === 'failed'}
					<p class="muted small">{tr('beaches.failed')}</p>
				{:else if zoom < BEACHES_MIN_ZOOM}
					<p class="muted small" data-testid="beach-flags-zoom-hint">{tr('beaches.zoomIn')}</p>
				{/if}
			{/if}
		</div>

		<div class="group">
			<h3 class="eyebrow">{tr('calques.mountainGroup')}</h3>
			<LayerRow
				name={tr('calques.skiAreas')}
				source="Météo-France · OpenStreetMap · IGN"
				testid="ski-toggle"
				bind:checked={
					() => skiOn,
					(v) => {
						skiOn = v;
						onsetski?.(v);
					}
				}
			/>
			{#if skiOn}
				{#if skiStatus === 'loading'}
					<p class="muted small">{tr('detail.loading')}</p>
				{:else if skiStatus === 'failed'}
					<p class="muted small">{tr('ski.unavailable')}</p>
				{:else if zoom < SKI_MIN_ZOOM}
					<p class="muted small" data-testid="ski-zoom-hint">{tr('ski.zoomIn')}</p>
				{/if}
			{/if}
		</div>

		<div class="group">
			<h3 class="eyebrow">{tr('frame.family.alerts')}</h3>
			<div class="levels" role="group" aria-label={tr('levels.title')}>
				{#each LEVELS.filter((l) => l !== 'GREEN') as level (level)}
					<button
						type="button"
						class="level-chip sev-{level}"
						aria-pressed={levels.has(level)}
						title={tr('levels.toggle', { level: tr(`level.${level}` as Key) })}
						onclick={() => toggleLevel(level)}
					>
						<i class="dot" aria-hidden="true"></i>
						<span>{tr(`level.${level}` as Key)}</span>
						<span class="n data">{worldLoaded ? (levelCounts[level] ?? 0) : ''}</span>
					</button>
				{/each}
			</div>
			<div class="chips" role="group" aria-label={tr('frame.types')}>
				{#each categories as c (c)}
					<button type="button" class="chip" aria-pressed={!hidden.has(c)} onclick={() => toggleCategory(c)}>
						{tOr(lang, `cat.${c}`, c)} <span class="count">{categoryCount(c)}</span>
					</button>
				{/each}
			</div>
			<LayerRow
				name={tr('frame.fires')}
				source={tr('frame.firesSub')}
				testid="fires-toggle"
				bind:checked={showFires}
			/>
			{#if showFires}
				{#if fireOff}
					<p class="muted small">{tr('fires.off')}</p>
				{:else}
					<p class="muted small">
						{tr('fires.legend', { h: fireFirst?.windowHours ?? 24 })}
						{#if fireCellDeg != null}{tr('fires.zoomIn')}{/if}
					</p>
					{#if fireLoading}<p class="muted small">{tr('fires.loading')}</p>{/if}
					{#if fireError}<p class="muted small">{tr('fires.failed')}</p>{/if}
					{#if fireTruncated}<p class="muted small">{tr('fires.truncated')}</p>{/if}
					<p class="muted small">{tr('fires.notAlert')}</p>
				{/if}
			{/if}
		</div>

		<div class="group">
			<h3 class="eyebrow">{tr('frame.family.map')}</h3>
			<LayerRow
				name={tr('frame.relief')}
				source={tr('frame.reliefSub')}
				testid="relief-toggle"
				bind:checked={ign.on}
			/>
			<LayerRow
				name={tr('frame.contours')}
				source={tr('frame.contoursSub')}
				testid="contours-toggle"
				disabled={!ign.on}
				bind:checked={ign.contours}
			/>
			<LayerRow
				name={tr('frame.photo')}
				source={tr('frame.photoSub')}
				testid="photo-toggle"
				bind:checked={ign.photo}
			/>
			<LayerRow
				name={tr('frame.details')}
				source={tr('frame.detailsSub')}
				testid="details-toggle"
				bind:checked={ign.details}
			/>
			<p class="muted small">{tr('relief.note')}</p>

			<h4 class="eyebrow views-title">{tr('shell.views')}</h4>
			<div class="chips" role="group" aria-label={tr('views.title')}>
				{#each views as v (v.key)}
					<button
						type="button"
						class="chip"
						onclick={() => {
							onview(v.box);
						}}
					>
						{tr(v.key)}
					</button>
				{/each}
			</div>
		</div>
	</section>
{/if}

<style>
	.layers-popover {
		position: absolute;
		top: max(62px, calc(env(safe-area-inset-top, 10px) + 52px), calc(env(titlebar-area-y, 0px) + 56px));
		right: max(
			12px,
			env(safe-area-inset-right, 12px),
			calc(100vw - env(titlebar-area-x, 0px) - env(titlebar-area-width, 100vw) + 12px)
		);
		z-index: 36;
		width: min(350px, calc(100vw - 24px));
		max-height: calc(100dvh - 140px);
		overflow-y: auto;
		scroll-padding-top: 52px;
		padding: 0 14px 16px;
		background: var(--island-bg-strong);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: var(--island-radius);
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		display: flex;
		flex-direction: column;
		gap: 12px;
		pointer-events: auto;
	}
	@media (max-width: 639px) {
		.layers-popover {
			top: max(110px, calc(env(safe-area-inset-top, 10px) + 100px));
			max-height: calc(100dvh - 180px);
		}
	}
	.popover-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		position: sticky;
		top: 0;
		margin: 0 -14px;
		padding: 10px 14px 8px;
		background: var(--island-bg-strong);
		border-bottom: 1px solid var(--island-border);
		z-index: 2;
	}
	.popover-head h2 {
		font-size: 17px;
	}
	.close-btn {
		flex: none;
		width: 30px;
		height: 30px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border);
		border-radius: 50%;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		cursor: pointer;
	}
	.close-btn svg {
		width: 12px;
		height: 12px;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
	}
	.group {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding-top: 10px;
		border-top: 1px solid var(--island-border);
	}
	.group:first-of-type {
		padding-top: 0;
		border-top: 0;
	}
	.views-title {
		margin-top: 6px;
	}
	.levels {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}
	.level-chip {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		padding: 4px 9px;
		border: 1px solid var(--line);
		border-radius: 999px;
		background: var(--surface);
		color: var(--ink);
		font-size: 12.5px;
		font-weight: 600;
		cursor: pointer;
	}
	.level-chip .dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		background: var(--c);
	}
	.level-chip[aria-pressed='false'] {
		opacity: 0.45;
		text-decoration: line-through;
	}
	.observed-frames .chip {
		padding: 3px 8px;
		font-size: 12px;
		font-family: var(--font-data);
	}
	.rf-scale {
		display: flex;
		flex-direction: column;
		gap: 3px;
	}
	.rf-scale-row {
		display: grid;
		grid-template-columns: 3.1rem minmax(0, 1fr);
		align-items: center;
		gap: 6px;
	}
	.rf-scale-label {
		font-size: 11px;
		color: var(--muted);
		line-height: 1.2;
	}
	.rf-bar {
		display: flex;
		height: 9px;
		border-radius: 5px;
		overflow: hidden;
		border: 1px solid var(--line);
	}
	.rf-bar i {
		flex: 1;
	}
	.rf-marks {
		display: grid;
		grid-template-columns: repeat(var(--n, 9), 1fr);
		font-size: 11px;
		color: var(--muted);
		line-height: 1.2;
	}
	.rf-marks .last {
		text-align: right;
		white-space: nowrap;
	}
</style>
