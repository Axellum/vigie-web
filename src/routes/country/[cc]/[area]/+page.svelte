<script lang="ts">
	import Seo from '#lib/components/Seo.svelte';
	import AlertRow from '#lib/components/AlertRow.svelte';
	import CountryWarnings from '#lib/components/CountryWarnings.svelte';
	import Credits from '#lib/components/Credits.svelte';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import { dateTimeWords } from '#lib/format.js';
	import { CountryReading } from '#lib/countryReading.svelte.js';
	import { countryName, translator } from '#lib/i18n.js';
	import { byLevelThenTime } from '#lib/levels.js';
	import { warningRow } from '#lib/rows.js';
	import { slug } from '#lib/transform.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	const name = $derived(countryName(lang, data.cc));
	const country = new CountryReading(() => data);
	/** Not read by the API, or not read again by the page for too long: an empty list then says nothing. Past that bound, the
	 *  warnings still in force stay, with when they were read. */
	const notRead = $derived(country.notRead);
	const now = $derived(country.now);
	const warnings = $derived(
		(country.data?.warnings ?? []).filter((w) => w.area && slug(w.area) === data.slug)
	);
	const rows = $derived(warnings.map(warningRow).sort(byLevelThenTime));
	const lastRead = $derived(
		country.old && rows.length && country.readAt ? dateTimeWords(lang, country.readAt) : null
	);
</script>

<Seo
	title={tr('area.title', { area: data.area, country: name })}
	description={rows.length
		? tr('area.description', { area: data.area, country: name, n: rows.length })
		: tr('area.title', { area: data.area, country: name })}
	noindex={rows.length === 0}
/>

<div class="page">
	<header class="intro">
		<p class="eyebrow">
			<a href="/countries">{tr('nav.countries')}</a> · <a href="/country/{data.cc.toLowerCase()}">{name}</a>
		</p>
		<h1>{tr('area.title', { area: data.area, country: name })}</h1>
		{#if data.accounts}
			<p class="small">
				<a href="/account/zones/new?country={data.cc}&area={encodeURIComponent(data.area)}" rel="nofollow"
					>{tr('zones.watchArea')}</a
				>
			</p>
		{/if}
	</header>
	{#if notRead}
		<p class="note">
			{tr('list.failedWarnings', { countries: name })}
			{#if lastRead}{tr('point.lastRead', { time: lastRead })}{/if}
		</p>
	{:else}
		<StaleWarnings {lang} countries={country.stale} />
	{/if}
	{#if rows.length === 0}
		{#if !notRead}<p>{tr('country.none')}</p>{/if}
	{:else}
		{#key `${data.cc}/${data.slug}`}
			<CountryWarnings {lang} cc={data.cc} {warnings} frame={data.box} {now} since={country.data?.shapes} />
		{/key}
		<div class="list">
			{#each rows as row (row.key)}
				<AlertRow {lang} {row} {now} />
			{/each}
		</div>
		<Credits {lang} credits={[...(country.data?.attributions ?? []), country.data?.disclaimer]} />
	{/if}
</div>

<style>
	.intro {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.list {
		display: flex;
		flex-direction: column;
		border-top: 1px solid var(--line);
	}
</style>
