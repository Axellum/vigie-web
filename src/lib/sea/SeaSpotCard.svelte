<script lang="ts">
	// One of the best spots in the sea board of the home map: the verdict as the colour of its edge and as a word (never the colour
	// alone), the figures of the hour with where the swell and the wind come from, the surf's rating as a ring, then its best slot
	// on the next 24 hours and in words, the one reason that holds it back and the official warnings. Every figure is the API's;
	// what it did not give is left out.
	import { activityText, reasonText, type ActivityId } from '#lib/activities.js';
	import { number, clockOf } from '#lib/format.js';
	import { colon, type Lang } from '#lib/i18n.js';
	import { hourLabel, slotLabel, surfText, tideWay, type SurfNow } from '#lib/surf.js';
	import { ringArc, slotOnTrack, trackTicks } from './board.js';
	import type { WindUnit } from './choice.js';
	import { pinText } from './map.js';
	import type { SeaRow } from './overview.js';
	import { seaText } from './text.js';
	import VerdictChip from './VerdictChip.svelte';

	let {
		lang,
		row,
		now,
		activity,
		unit,
		from,
		at
	}: {
		lang: Lang;
		row: SeaRow;
		/** The current hour of the spot (`/v1/surf/overview`), or null when the wave model gave nothing. */
		now: SurfNow | null;
		activity: ActivityId;
		unit: WindUnit;
		/** When the verdicts were made: the start of the track. */
		from: number;
		/** Now: the tide turns within the hour of the figures. */
		at: number;
	} = $props();

	const t = (key: string, vars: Record<string, string | number> = {}) => seaText(lang, key, vars);
	const verdict = $derived(row.activity.verdict);
	const why = $derived(reasonText(lang, row.activity.reason));
	const where = $derived(
		[row.spot.place, row.km != null ? t('away', { km: number(lang, row.km, row.km < 10 ? 1 : 0) }) : null]
			.filter(Boolean)
			.join(' · ')
	);
	const warning = $derived(
		row.spot.coastalLevel === 'RED'
			? t('warnRed')
			: row.spot.coastalLevel === 'ORANGE'
				? t('warnOrange')
				: null
	);

	// The figures: the swell on the surf and the boat, the wind on every activity, the tide last (its third on shore fishing).
	const swell = $derived(
		(activity === 'surf' || activity === 'boat') && now ? pinText(lang, 'surf', now, unit) : null
	);
	const wind = $derived(now ? pinText(lang, 'kite', now, unit) : null);
	const windRel = $derived(now?.wind.relative ? surfText(lang, `relative.${now.wind.relative}`) : null);
	const tide = $derived(now?.tide ?? null);
	const way = $derived(tideWay(tide, at));
	const windFirst = $derived(activity === 'kite' || activity === 'boat');

	const rating = $derived(activity === 'surf' ? (now?.rating ?? null) : null);
	const R = 13;

	const slot = $derived(slotOnTrack(row.activity.slot, from));
	const ticks = $derived(trackTicks(from));
	const hh = (h: number) => clockOf(lang, h);
</script>

<a class="card v-{verdict ?? 'none'}" href="/surf/{row.spot.id}">
	<span class="head">
		<span class="name">
			<strong>{row.spot.name}</strong>
			{#if where}<span class="muted small">{where}</span>{/if}
		</span>
		<VerdictChip {lang} {verdict} />
		{#if rating}
			<span class="ring" title={surfText(lang, 'rating')}>
				<svg viewBox="0 0 34 34" aria-hidden="true">
					<circle class="track-ring" cx="17" cy="17" r={R} />
					<circle
						class="arc"
						cx="17"
						cy="17"
						r={R}
						stroke-dasharray="{ringArc(rating.points, rating.outOf, R)} 999"
						transform="rotate(-90 17 17)"
					/>
					<text x="17" y="21.5" text-anchor="middle">{rating.points}</text>
				</svg>
				<span class="visually-hidden"
					>{t('board.rating', { points: rating.points, outOf: rating.outOf })}</span
				>
			</span>
		{/if}
	</span>

	{#if swell || wind || tide}
		<span class="figures small">
			{#snippet swellFig()}
				{#if swell}
					<span class="fig">
						{#if now?.swell.from != null}
							<svg class="arrow swell" viewBox="0 0 16 16" aria-hidden="true"
								><path
									d="M8 2l4.5 11L8 10.5 3.5 13z"
									transform="rotate({Math.round(now.swell.from + 180)} 8 8)"
								/></svg
							>
						{/if}
						<b>{swell}</b>
					</span>
				{/if}
			{/snippet}
			{#snippet windFig()}
				{#if wind}
					<span class="fig">
						{#if now?.wind.from != null}
							<svg class="arrow wind" viewBox="0 0 16 16" aria-hidden="true"
								><path
									d="M8 13V3M4 7l4-4 4 4"
									transform="rotate({Math.round(now.wind.from + 180)} 8 8)"
								/></svg
							>
						{/if}
						<b>{wind}</b>{#if windRel}<span class="muted">&nbsp;{windRel}</span>{/if}
					</span>
				{/if}
			{/snippet}
			{#if windFirst}{@render windFig()}{@render swellFig()}{:else}{@render swellFig()}{@render windFig()}{/if}
			{#if tide && way}
				<span class="fig muted">
					<svg class="arrow tide" viewBox="0 0 16 16" aria-hidden="true">
						<path d="M1.5 14c1.6-1.2 3-1.2 4.4 0s2.8 1.2 4.2 0 2.8-1.2 4.4 0" />
						{#if way === 'rising'}<path d="M8 10.5V2.5M5 5.5l3-3 3 3" />{:else}<path
								d="M8 2.5v8M5 7.5l3 3 3-3"
							/>{/if}
					</svg>
					{activity === 'shore_fishing' && tide.stage
						? surfText(lang, `stage.${tide.stage}`)
						: t(`pin.tide.${way}`)}
				</span>
			{/if}
		</span>
	{/if}

	<span class="timeline" role="img" aria-label={t('board.track')}>
		<span class="bar">
			{#each ticks as tick (tick.x)}<span class="tick" style="left:{tick.x * 100}%"></span>{/each}
			{#if slot}<span class="slot" style="left:{slot.x * 100}%;width:{slot.w * 100}%"></span>{/if}
		</span>
		<span class="hours" aria-hidden="true">
			{#each ticks as tick (tick.x)}{#if tick.x > 0.05 && tick.x < 0.95}<span style="left:{tick.x * 100}%"
						>{hh(tick.hour)}</span
					>{/if}{/each}
		</span>
	</span>

	{#if row.activity.slot}
		<span class="small"
			><b>{activityText(lang, 'slot')}</b>
			{slotLabel(lang, row.activity.slot.start)} – {hourLabel(lang, row.activity.slot.end)}</span
		>
	{:else if verdict && verdict !== 'poor'}
		<span class="small">{activityText(lang, 'noSlot')}</span>
	{/if}
	{#if why}<span class="muted small"><b>{activityText(lang, 'why')}</b> · {why}</span>{/if}
	{#if row.activity.now && row.activity.now !== verdict}
		<span class="muted small"
			>{t('now')}{colon(lang)} {activityText(lang, `verdict.${row.activity.now}`).toLowerCase()}</span
		>
	{/if}
	{#if warning}<span class="small warn">{warning}</span>{/if}
	{#if row.spot.warnings === 'unknown'}
		<span class="muted small" title={t('warnUnknownTitle')}>{t('warnUnknown')}</span>
	{/if}
</a>

<style>
	.card {
		--vc: var(--sev-none);
		display: flex;
		flex-direction: column;
		gap: 5px;
		padding: 9px 11px 9px 13px;
		border: 1px solid var(--line);
		border-left: 6px solid var(--vc);
		border-radius: var(--radius);
		background: var(--surface);
		color: inherit;
		text-decoration: none;
		min-width: 0;
	}
	.card:hover {
		border-color: var(--accent);
		border-left-color: var(--vc);
	}
	.v-good {
		--vc: var(--sev-green);
	}
	.v-possible {
		--vc: var(--sev-yellow);
	}
	.v-poor {
		--vc: var(--sev-red);
	}
	.v-none {
		border-left-style: dashed;
	}
	.head {
		display: flex;
		align-items: center;
		gap: 8px;
		min-width: 0;
	}
	.name {
		display: flex;
		flex-direction: column;
		flex: 1;
		min-width: 0;
	}
	.name strong {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	/* The chip keeps the width of its word here (the list of the sea page aligns them). */
	.head :global(.chip) {
		flex: none;
		min-width: 0;
		font-size: 13px;
	}
	.ring {
		flex: none;
		width: 34px;
		height: 34px;
	}
	.ring svg {
		width: 34px;
		height: 34px;
		display: block;
	}
	.track-ring,
	.arc {
		fill: none;
		stroke-width: 4;
	}
	.track-ring {
		stroke: color-mix(in srgb, var(--ink) 15%, transparent);
	}
	.arc {
		stroke: var(--vc);
		stroke-linecap: round;
	}
	.ring text {
		fill: var(--ink);
		font: 700 12px var(--font-body);
	}
	.figures {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 14px;
		font-variant-numeric: tabular-nums;
	}
	.fig {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		white-space: nowrap;
	}
	.arrow {
		flex: none;
		width: 15px;
		height: 15px;
	}
	.arrow.swell {
		fill: var(--figure);
	}
	.arrow.wind,
	.arrow.tide {
		fill: none;
		stroke: currentColor;
		stroke-width: 2.2;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.arrow.tide {
		stroke: var(--figure);
	}
	/* The next 24 hours: the best slot in the colour of the verdict, a line every six hours of the spots' time zone. */
	.timeline {
		display: flex;
		flex-direction: column;
		gap: 2px;
		margin-top: 2px;
	}
	.bar {
		position: relative;
		height: 12px;
		border-radius: 0 4px 4px 0;
		background: color-mix(in srgb, var(--ink) 9%, transparent);
		overflow: hidden;
	}
	/* Now: the start of the track. */
	.bar::before {
		content: '';
		position: absolute;
		left: 0;
		top: 0;
		bottom: 0;
		width: 2px;
		background: var(--ink);
		z-index: 1;
	}
	.tick {
		position: absolute;
		top: 0;
		bottom: 0;
		width: 1px;
		background: color-mix(in srgb, var(--ink) 22%, transparent);
	}
	.slot {
		position: absolute;
		top: 1px;
		bottom: 1px;
		min-width: 4px;
		border-radius: 3px;
		background: var(--vc);
	}
	.hours {
		position: relative;
		height: 13px;
		font-size: 10.5px;
		color: var(--muted);
	}
	.hours span {
		position: absolute;
		transform: translateX(-50%);
		white-space: nowrap;
	}
	.warn {
		font-weight: 600;
	}
</style>
