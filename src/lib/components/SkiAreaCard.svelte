<script lang="ts">
	import { untrack } from 'svelte';
	import Credits from './Credits.svelte';
	import { calendarDay, number, percent } from '#lib/format.js';
	import { agreed, countryName, translator, type Lang, inLang } from '#lib/i18n.js';
	import { inSentence } from '#lib/langRules.js';
	import { placeHash, snapToGrid } from '#lib/near.js';
	import { areaWind } from '#lib/skiAreas.js';
	import type { PointWeather, SkiAreaSummary } from '#lib/types.js';
	import { skyLabel } from '#lib/weather.js';

	let {
		lang,
		area,
		modelDate = null,
		attribution = null,
		note = null,
		hasPistes = false,
		onopenpistes,
		onsummitcredit,
		onclose
	}: {
		lang: Lang;
		area: SkiAreaSummary;
		modelDate?: string | null;
		attribution?: string | null;
		note?: string | null;
		hasPistes?: boolean;
		onopenpistes?: () => void;
		/** The credit of the weather of the summit once read, for the window of the sources. */
		onsummitcredit?: (credit: string | null) => void;
		onclose?: () => void;
	} = $props();

	const tr = $derived(translator(lang));
	const countryLabel = $derived(area.country ? countryName(lang, area.country) : null);
	const altRange = $derived(
		area.footM != null && area.topM != null
			? tr('ski.altitudeRange', { foot: Math.round(area.footM), top: Math.round(area.topM) })
			: area.topM != null
				? `${Math.round(area.topM)} m`
				: area.footM != null
					? `${Math.round(area.footM)} m`
					: ''
	);

	const liftBreakdown = $derived.by(() => {
		const k = area.liftKinds;
		if (!k) return [];
		const parts: string[] = [];
		if (k.gondola > 0) parts.push(`${k.gondola} ${inSentence(lang, tr('details.gondola'))}`);
		if (k.chair > 0) parts.push(`${k.chair} ${inSentence(lang, tr('details.chairlift'))}`);
		if (k.drag > 0)
			parts.push(`${k.drag} ${agreed(lang, inLang(lang, { fr: 'téléski(s)', en: 'drag lift(s)' }), k.drag)}`);
		if (k.other > 0)
			parts.push(`${k.other} ${agreed(lang, inLang(lang, { fr: 'autre(s)', en: 'other' }), k.other)}`);
		return parts;
	});

	const fillRatio = $derived(
		area.snowModelStatus === 'available' && area.snowFillRatio !== null && Number.isFinite(area.snowFillRatio)
			? Math.max(0, Math.min(1, area.snowFillRatio))
			: null
	);
	// SVG mountain snow clip height (summit at y=4, base at y=36 -> height 32)
	const snowClipHeight = $derived(fillRatio === null ? 0 : 4 + 32 * fillRatio);

	type SummitState =
		| { status: 'idle' }
		| { status: 'loading' }
		| { status: 'budget' }
		| { status: 'error' }
		| { status: 'ok'; data: PointWeather };

	let summit = $state<SummitState>({ status: 'idle' });
	let summitAbort: AbortController | null = null;

	$effect(() => {
		void area.id;
		untrack(() => {
			summitAbort?.abort();
			summitAbort = null;
			summit = { status: 'idle' };
			onsummitcredit?.(null);
		});
	});

	async function loadSummitWeather() {
		if (area.topM == null || summit.status === 'loading') return;
		summitAbort?.abort();
		const controller = new AbortController();
		summitAbort = controller;
		summit = { status: 'loading' };
		try {
			const grid = snapToGrid({ lat: area.lat, lon: area.lon });
			const ele = Math.max(0, Math.min(4800, Math.round(area.topM)));
			const res = await fetch(`/data/point.json?lat=${grid.lat}&lon=${grid.lon}&elevation=${ele}`, {
				signal: controller.signal
			});
			if (controller.signal.aborted) return;
			if (res.status === 503) {
				const body = await res.json().catch(() => ({}));
				if (body?.reason === 'budget') {
					summit = { status: 'budget' };
					return;
				}
			}
			if (!res.ok) throw new Error(String(res.status));
			// `/data/point.json` answers the weather already read from the API (as `TownBubble` and the widget read it): read again
			// as an answer of the API, every figure was lost and the block stayed empty.
			const parsed = (await res.json()) as PointWeather;
			if (controller.signal.aborted) return;
			summit = { status: 'ok', data: parsed };
			onsummitcredit?.(parsed.attribution ?? null);
		} catch (e) {
			if ((e as { name?: string })?.name === 'AbortError') return;
			summit = { status: 'error' };
		}
	}

	const nearHref = $derived(`/near${placeHash({ lat: area.lat, lon: area.lon }, 15)}`);
	const uniqueNotes = $derived([
		...new Set([tr('ski.disclaimer'), note?.trim() || null].filter((x): x is string => Boolean(x)))
	]);
</script>

<article class="ski-card" data-testid="ski-card">
	<header class="card-head">
		<p class="eyebrow meta-line">
			{[countryLabel, area.massifName].filter(Boolean).join(' · ') || tr('calques.skiAreas')}
		</p>
		{#if onclose}
			<button type="button" class="close-btn" aria-label={tr('shell.close')} onclick={onclose}>
				<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
			</button>
		{/if}
	</header>

	<div class="title-block">
		<h2>{area.name}</h2>
		{#if altRange}<p class="muted small data">{altRange}</p>{/if}
		{#if area.lifts != null}
			<p class="muted small">
				{tr('ski.lifts', { count: area.lifts })}{#if liftBreakdown.length}
					· {liftBreakdown.join(', ')}{/if}
			</p>
		{/if}
	</div>

	<section class="snow-box" aria-label={tr('calques.mountainGroup')}>
		{#if area.snowModelStatus === 'available'}
			<div class="snow-summary">
				<svg
					class="snow-gauge"
					viewBox="0 0 40 40"
					width="40"
					height="40"
					role="img"
					aria-label={fillRatio !== null ? percent(lang, fillRatio * 100) : tr('calques.mountainGroup')}
				>
					<defs>
						<clipPath id="ski-mtn-clip-{area.id}">
							<polygon points="20,4 36,36 4,36" />
						</clipPath>
					</defs>
					<polygon points="20,4 36,36 4,36" class="mtn-rock" />
					{#if fillRatio !== null && fillRatio > 0}
						<rect
							x="0"
							y="0"
							width="40"
							height={snowClipHeight}
							class="mtn-snow"
							clip-path="url(#ski-mtn-clip-{area.id})"
						/>
					{/if}
					<polygon points="20,4 36,36 4,36" class="mtn-stroke" />
				</svg>
				<div class="snow-facts">
					{#if area.snowlineM != null}
						<p class="snow-line">{tr('ski.snowline', { m: Math.round(area.snowlineM) })}</p>
					{/if}
					{#if area.footM != null && area.footDepthCm != null}
						<p class="small">
							{tr('ski.snowFoot', { m: Math.round(area.footM), cm: Math.round(area.footDepthCm) })}
						</p>
					{/if}
					{#if area.topM != null && area.topDepthCm != null}
						<p class="small">
							{tr('ski.snowTop', { m: Math.round(area.topM), cm: Math.round(area.topDepthCm) })}
						</p>
					{/if}
					{#if modelDate}
						<p class="muted small">{calendarDay(lang, modelDate)}</p>
					{/if}
				</div>
			</div>
		{:else if area.snowModelStatus === 'outside_coverage'}
			<p class="muted small" data-testid="ski-outside-coverage">{tr('ski.outsideCoverage')}</p>
		{:else}
			<p class="muted small" data-testid="ski-unavailable">{tr('ski.unavailable')}</p>
		{/if}

		{#if area.snowfall24hCm != null || area.snowfall48hCm != null}
			<div class="fresh-snow">
				{#if area.snowfall24hCm != null}
					<span class="snow-chip">{tr('ski.freshSnow24', { cm: number(lang, area.snowfall24hCm, 1) })}</span>
				{/if}
				{#if area.snowfall48hCm != null}
					<span class="snow-chip">{tr('ski.freshSnow48', { cm: number(lang, area.snowfall48hCm, 1) })}</span>
				{/if}
			</div>
		{/if}
	</section>

	{#if area.topM != null}
		<div class="summit-section">
			<button
				type="button"
				class="btn summit-btn"
				data-testid="ski-summit-weather-btn"
				disabled={summit.status === 'loading'}
				onclick={loadSummitWeather}
			>
				{tr('ski.summitWeather', { m: Math.round(area.topM) })}
			</button>

			{#if summit.status === 'loading'}
				<p class="muted small">{tr('ski.summitLoading')}</p>
			{:else if summit.status === 'budget'}
				<p class="muted small">{tr('near.weatherBudget')}</p>
			{:else if summit.status === 'error'}
				<p class="muted small">{tr('ski.summitFailed')}</p>
			{:else if summit.status === 'ok'}
				{@const cur = summit.data.current}
				{@const wind = cur ? areaWind(lang, cur) : ''}
				<div class="summit-weather" data-testid="ski-summit-weather">
					{#if cur}
						<p class="summit-temp">
							<!-- An unknown figure is left out with its words, never a dash (« aucun tiret pour une valeur inconnue »). -->
							{#if cur.tempC != null}<strong class="data">{number(lang, cur.tempC, 0)}°C</strong>{/if}
							{#if cur.code != null}<span>{skyLabel(lang, cur.code)}</span>{/if}
						</p>
						<p class="muted small">
							{#if cur.feelsLikeC != null}
								{tr('w.feels', {
									t: `${number(lang, cur.feelsLikeC, 0)}°`
								})}{#if wind}{' · '}{/if}
							{/if}
							{wind}
						</p>
					{:else}
						<p class="muted small">{tr('ski.summitFailed')}</p>
					{/if}
				</div>
			{/if}
		</div>
	{/if}

	{#if hasPistes && onopenpistes}
		<button type="button" class="btn pistes-btn" data-testid="ski-open-pistes-btn" onclick={onopenpistes}>
			{tr('ski.pistes.open')}
		</button>
	{/if}

	<a class="card-link" href={nearHref}>{tr('ski.openNear')}</a>

	<footer class="card-foot">
		{#each uniqueNotes as text (text)}
			<p class="muted small">{text}</p>
		{/each}
		<Credits {lang} credits={[attribution]} />
	</footer>
</article>

<style>
	.ski-card {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.pistes-btn {
		width: 100%;
		padding: 9px 12px;
		border-radius: 10px;
		border: 1px solid var(--accent);
		background: var(--accent);
		color: var(--surface);
		font-weight: 600;
		font-size: 13px;
		cursor: pointer;
	}
	.pistes-btn:hover {
		filter: brightness(1.06);
	}
	.card-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.meta-line {
		margin: 0;
	}
	.close-btn {
		flex: none;
		width: 28px;
		height: 28px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 50%;
		background: var(--island-bg-subtle, var(--surface));
		color: var(--island-ink, var(--ink));
		cursor: pointer;
	}
	.close-btn svg {
		width: 11px;
		height: 11px;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
	}
	.title-block h2 {
		font-size: 18px;
		line-height: 1.2;
		overflow-wrap: anywhere;
	}
	.title-block p {
		margin: 2px 0 0;
	}
	.snow-box {
		display: flex;
		flex-direction: column;
		gap: 8px;
		padding: 9px 10px;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 10px;
		background: var(--island-bg-subtle, var(--bg));
	}
	.snow-summary {
		display: flex;
		align-items: center;
		gap: 10px;
	}
	.snow-gauge {
		flex: none;
	}
	.mtn-rock {
		fill: #64748b;
	}
	.mtn-snow {
		fill: #ffffff;
	}
	.mtn-stroke {
		fill: none;
		stroke: var(--island-ink, var(--ink));
		stroke-width: 2;
		stroke-linejoin: round;
	}
	.snow-facts {
		display: flex;
		flex-direction: column;
		gap: 2px;
		min-width: 0;
	}
	.snow-facts p {
		margin: 0;
	}
	.snow-line {
		font-size: 13px;
		font-weight: 600;
	}
	.fresh-snow {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}
	.snow-chip {
		display: inline-flex;
		align-items: center;
		padding: 2px 8px;
		border-radius: 999px;
		border: 1px solid var(--island-border, var(--line));
		background: var(--surface);
		font-size: 12px;
		font-weight: 600;
	}
	.summit-section {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.summit-btn {
		align-self: flex-start;
		padding: 6px 11px;
		border: 1px solid var(--island-accent, var(--accent));
		border-radius: 999px;
		background: var(--island-bg-subtle, var(--surface));
		color: var(--island-accent, var(--accent));
		font-size: 12.5px;
		font-weight: 600;
		cursor: pointer;
	}
	.summit-btn:hover:not(:disabled) {
		background: var(--island-accent, var(--accent));
		color: var(--island-accent-ink, #ffffff);
	}
	.summit-btn:disabled {
		opacity: 0.6;
		cursor: default;
	}
	.summit-weather {
		display: flex;
		flex-direction: column;
		gap: 3px;
		padding: 8px 10px;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 10px;
		background: var(--island-bg-subtle, var(--bg));
	}
	.summit-weather p {
		margin: 0;
	}
	.summit-temp {
		display: flex;
		align-items: baseline;
		gap: 8px;
		font-size: 14px;
	}
	.summit-temp strong {
		font-size: 17px;
	}
	.card-link {
		font-size: 13px;
		font-weight: 600;
		color: var(--island-accent, var(--accent));
		text-decoration: none;
	}
	.card-link:hover {
		text-decoration: underline;
	}
	.card-foot {
		display: flex;
		flex-direction: column;
		gap: 4px;
		padding-top: 8px;
		border-top: 1px solid var(--island-border, var(--line));
	}
	.card-foot p {
		margin: 0;
	}
</style>
