<script lang="ts">
	import { creditText } from '#lib/credits.js';
	import { number } from '#lib/format.js';
	import { tOr, translator, type Lang } from '#lib/i18n.js';
	import type { Hazard } from '#lib/types.js';
	import Time from './Time.svelte';

	let {
		lang,
		hazard,
		disclaimer = null
	}: { lang: Lang; hazard: Hazard; disclaimer?: string | null } = $props();
	const tr = $derived(translator(lang));
	const quake = $derived(hazard.category === 'EARTHQUAKE');
	const wildfire = $derived(hazard.category === 'WILDFIRE');
	const hasFireNear = $derived(hazard.nearPlaces?.some((p) => p.kind === 'fire') ?? false);
	const gdacs = $derived(hazard.sources.includes('GDACS'));
</script>

<dl class="facts">
	{#if hazard.value != null}
		<dt>{tr(quake ? 'detail.magnitude' : 'detail.value')}</dt>
		<dd class="data">{quake ? 'M ' : ''}{number(lang, hazard.value)} {hazard.unit ?? ''}</dd>
	{/if}
	{#if hazard.depthKm != null}
		<dt>{tr('detail.depth')}</dt>
		<dd class="data">{number(lang, hazard.depthKm)} km</dd>
	{/if}
	{#if hazard.time != null}
		<dt>{tr('detail.time')}</dt>
		<dd><Time {lang} unix={hazard.time} /></dd>
	{/if}
	<dt>{tr('detail.position')}</dt>
	<dd class="data">{number(lang, hazard.lat, 2)}°, {number(lang, hazard.lon, 2)}°</dd>
	{#if hazard.tsunami}
		<dt>{tr('detail.tsunami')}</dt>
		<dd>{tr('detail.tsunamiYes')}</dd>
	{/if}
	<dt>{tr('detail.severity')}</dt>
	<dd>{tr(quake ? 'detail.severityQuake' : gdacs ? 'detail.severityGdacs' : 'detail.severityOther')}</dd>
	{#if hazard.nearPlaces}
		<dt>{tr('detail.near')}</dt>
		<dd>
			{#if hazard.nearPlaces.length}
				<ul class="near">
					{#each hazard.nearPlaces as place, i (i)}
						<li>
							{place.name}
							<span class="muted"
								>({tOr(lang, `near.kind.${place.kind}`, place.kind)}{#if place.sources?.length}
									· {place.sources.join(', ')}{/if}{#if place.distanceKm != null}, <span class="data"
										>{number(lang, place.distanceKm)} km</span
									>{/if})</span
							>
						</li>
					{/each}
				</ul>
			{:else}
				{tr(wildfire ? 'detail.nearNoneFire' : 'detail.nearNone')}
			{/if}
			<span class="muted small">· {tr(wildfire ? 'detail.nearDerivedFire' : 'detail.nearDerived')}</span>
		</dd>
	{/if}
	<dt>{tr('detail.sources')}</dt>
	<dd>{hazard.sources.join(', ')} · {tOr(lang, `cat1.${hazard.category}`, hazard.category)}</dd>
</dl>
{#if gdacs}
	<p class="credit">{tr('detail.gdacs')}</p>
{/if}
{#if hazard.attribution}
	<p class="credit">{creditText(lang, hazard.attribution)}</p>
{/if}
{#if hasFireNear && disclaimer}
	<p class="credit">{disclaimer}</p>
{/if}

<style>
	.near {
		margin: 0;
		padding: 0;
		list-style: none;
	}
</style>
