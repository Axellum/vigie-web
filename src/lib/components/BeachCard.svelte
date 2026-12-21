<script lang="ts">
	import { creditInLang, creditLines } from '#lib/credits.js';
	import { number } from '#lib/format.js';
	import { countryName, translator, type Lang } from '#lib/i18n.js';
	import { distanceKm, placeHash } from '#lib/near.js';
	import { BEACH_FLAG_COLORS } from '#lib/poiIcons.js';
	import type { SeaSpot } from '#lib/sea/overview.js';
	import type { BeachFlag, BeachMapEntry } from '#lib/types.js';

	const NEAREST_SPOT_KM = 15;

	let {
		lang,
		beach,
		seaSpots = null,
		attribution = null,
		note = null,
		onclose
	}: {
		lang: Lang;
		beach: BeachMapEntry;
		seaSpots?: readonly Pick<SeaSpot, 'id' | 'name' | 'lat' | 'lon'>[] | null;
		attribution?: string | null;
		note?: string | null;
		onclose?: () => void;
	} = $props();

	const tr = $derived(translator(lang));
	const isSea = $derived(beach.water === 'sea');
	const waterLabel = $derived(tr(isSea ? 'beaches.waterSea' : 'beaches.waterInland'));
	const countryLabel = $derived(beach.country ? countryName(lang, beach.country) : null);

	const flagColor = $derived(beach.flag ? BEACH_FLAG_COLORS[beach.flag] : BEACH_FLAG_COLORS.none);
	function flagLabel(flag: BeachFlag): string {
		if (flag === 'green') return tr('level.GREEN');
		if (flag === 'yellow') return tr('level.YELLOW');
		if (flag === 'red') return tr('level.RED');
		return lang === 'fr' ? 'Violet' : 'Purple';
	}

	const nearestSpot = $derived.by(() => {
		if (!seaSpots?.length) return null;
		let best: { spot: Pick<SeaSpot, 'id' | 'name' | 'lat' | 'lon'>; km: number } | null = null;
		for (const spot of seaSpots) {
			const km = distanceKm(beach, spot);
			if (km < NEAREST_SPOT_KM && (!best || km < best.km)) {
				best = { spot, km };
			}
		}
		return best;
	});

	const nearHref = $derived(`/near${placeHash({ lat: beach.lat, lon: beach.lon }, 15)}`);
	const credits = $derived(creditLines([attribution]).map((line) => creditInLang(lang, line)));
</script>

<article class="beach-card" data-testid="beach-card">
	<header class="card-head">
		<span class="water-badge" class:sea={isSea}>{waterLabel}</span>
		{#if onclose}
			<button type="button" class="close-btn" aria-label={tr('shell.close')} onclick={onclose}>
				<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
			</button>
		{/if}
	</header>

	<div class="title-block">
		<h2>{beach.name || tr('beach.unnamed')}</h2>
		<p class="muted small meta">
			{#if countryLabel}{countryLabel} ·
			{/if}<span class="data">{beach.lat.toFixed(4)}, {beach.lon.toFixed(4)}</span>
		</p>
	</div>

	<div class="flag-box" class:unknown={beach.flag === null}>
		<div class="flag-badge" style:--fc={flagColor}>
			<svg viewBox="0 0 20 20" width="16" height="16" aria-hidden="true">
				<path d="M5 17V3" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
				<path d="M6 3.5L16.5 7.5L6 11.5Z" fill="var(--fc)" stroke="currentColor" stroke-width="1" />
			</svg>
			<span>{beach.flag ? flagLabel(beach.flag) : tr('beaches.offSeason')}</span>
		</div>
		{#if beach.flag === null}
			<p class="muted small">{tr('beaches.surveillanceUnknown')}</p>
		{/if}
	</div>

	<div class="links">
		{#if nearestSpot}
			<a class="card-link" href="/surf/{nearestSpot.spot.id}">
				{tr('beaches.nearestSpot', {
					name: nearestSpot.spot.name,
					km: number(lang, nearestSpot.km, 1)
				})}
			</a>
		{/if}
		<a class="card-link" href={nearHref}>{tr('ski.openNear')}</a>
	</div>

	{#if note || credits.length}
		<footer class="card-foot">
			{#if note}<p class="muted small">{note}</p>{/if}
			{#each credits as line (line)}
				<p class="muted small">{line}</p>
			{/each}
		</footer>
	{/if}
</article>

<style>
	.beach-card {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.card-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.water-badge {
		display: inline-flex;
		align-items: center;
		padding: 2px 8px;
		border-radius: 999px;
		border: 1px solid var(--island-border, var(--line));
		background: var(--island-bg-subtle, var(--bg));
		color: var(--island-ink, var(--ink));
		font-size: 11.5px;
		font-weight: 600;
	}
	.water-badge.sea {
		border-color: var(--island-accent, var(--accent));
		color: var(--island-accent, var(--accent));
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
	.meta {
		margin-top: 2px;
	}
	.flag-box {
		display: flex;
		flex-direction: column;
		gap: 5px;
		padding: 8px 10px;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 10px;
		background: var(--island-bg-subtle, var(--bg));
	}
	.flag-badge {
		display: inline-flex;
		align-items: center;
		gap: 7px;
		font-size: 13px;
		font-weight: 600;
		color: var(--island-ink, var(--ink));
	}
	.links {
		display: flex;
		flex-direction: column;
		gap: 6px;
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
		gap: 3px;
		padding-top: 8px;
		border-top: 1px solid var(--island-border, var(--line));
	}
	.card-foot p {
		margin: 0;
	}
</style>
