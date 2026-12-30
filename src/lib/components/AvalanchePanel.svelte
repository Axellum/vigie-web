<script lang="ts">
	// The official avalanche bulletin of a place (`GET /v1/avalanches`: SLF, Avalanche.report, Météo-France): the danger
	// level on the European scale (per band of altitude when it changes with it, with its part of the day when it changes during
	// the day: "first" and "then", never an hour), the problems with their altitude and
	// aspects, and the service's own texts as it wrote them. Off season it says there is no current bulletin; outside the
	// services' areas it is not shown.
	import AvalancheWords from '#lib/components/AvalancheWords.svelte';
	import {
		avalancheLevelLabel,
		avalancheServiceUrl,
		avalancheText,
		avalancheTone,
		bandText,
		changesInTheDay,
		ratingBands,
		type AvalanchesResponse
	} from '#lib/avalanches.js';
	import { dateTimeWords } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';

	let { lang, value }: { lang: Lang; value: AvalanchesResponse } = $props();
	const until = (iso: string | null) => (iso ? dateTimeWords(lang, Date.parse(iso) / 1000) : null);
</script>

<section class="avalanche" aria-labelledby="avalanche-heading">
	<div class="head">
		<h3 id="avalanche-heading">{avalancheText(lang, 'title')}</h3>
		{#if value.maxLevel}
			<span class="pill sev-{avalancheTone(value.maxLevel)}">{avalancheLevelLabel(lang, value.maxLevel)}</span
			>
		{/if}
	</div>
	{#if value.regionName}
		<p class="small">{avalancheText(lang, 'region', { name: value.regionName })}</p>
	{/if}
	{#if value.stale}
		<p class="note small">{avalancheText(lang, 'stale')}</p>
	{/if}
	{#if value.status === 'active' && value.bulletins.length}
		{#each value.bulletins as b (b.id)}
			{#if until(b.validUntil)}
				<p class="muted small">{avalancheText(lang, 'valid', { date: until(b.validUntil) ?? '' })}</p>
			{/if}
			{@const bands = ratingBands(b)}
			{#if bands.length}
				<!-- A level that changes during the day: one line per band, in the order of the day ("2 d’abord, …", "3 puis, …"). -->
				<p class="bands small" class:day={changesInTheDay(bands)}>
					{#each bands as r, i (i)}
						<span class="band"
							><span class="pill sev-{avalancheTone(r.level)}">{r.level}</span>
							{bandText(lang, r)}</span
						>
					{/each}
				</p>
			{/if}
			{#if b.highlights}
				<p class="small" lang={b.lang ?? undefined}>{b.highlights}</p>
			{/if}
			<AvalancheWords {lang} bulletin={b} />
		{/each}
		<p class="muted small">{avalancheText(lang, 'advice')}</p>
	{:else}
		<p class="muted small">{avalancheText(lang, 'none')}</p>
		<p class="small">
			<a href={avalancheServiceUrl(value.coveredBy)} target="_blank" rel="noopener noreferrer"
				>{avalancheText(lang, 'official')}</a
			>
		</p>
	{/if}
</section>

<style>
	.avalanche {
		display: flex;
		flex-direction: column;
		gap: 6px;
		margin-top: 10px;
		padding-top: 10px;
		border-top: 1px solid var(--line);
	}
	.head {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	h3 {
		margin: 0;
		font-size: 16px;
	}
	.bands {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 14px;
	}
	.bands.day {
		flex-direction: column;
	}
	.band .pill {
		margin-right: 4px;
	}
	p {
		margin: 0;
	}
</style>
