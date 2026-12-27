<script lang="ts">
	import Seo from '#lib/components/Seo.svelte';
	import AlertRow from '#lib/components/AlertRow.svelte';
	import CountryWarnings from '#lib/components/CountryWarnings.svelte';
	import Credits from '#lib/components/Credits.svelte';
	import Time from '#lib/components/Time.svelte';
	import { coverageCount, sourceName } from '#lib/credits.js';
	import { countryName, t, translator, type Key } from '#lib/i18n.js';
	import { byLevelThenTime, LEVELS, maxLevel, rank } from '#lib/levels.js';
	import StaleCopy from '#lib/components/StaleCopy.svelte';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import { hazardRow, warningRow } from '#lib/rows.js';
	import { slug } from '#lib/transform.js';
	import { travel } from '#lib/travel.js';
	import { CountryReading } from '#lib/countryReading.svelte.js';
	import { HazardsReading } from '#lib/hazardsReading.svelte.js';
	import { pointInBox } from '#lib/geo.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	const name = $derived(countryName(lang, data.cc));
	const country = new CountryReading(() => data);
	const warnings = $derived(country.data?.warnings ?? []);
	/** The API answered without having read the country's sources, or the page could not read them again for too long: an empty list
	 *  then says nothing. */
	const notRead = $derived(country.notRead);

	const counts = $derived(
		Object.fromEntries(LEVELS.map((l) => [l, warnings.filter((w) => w.level === l).length]))
	);
	/** Not read, a level without a warning is not known to have none: it is left out, never counted 0. */
	const counted = $derived(notRead ? LEVELS.filter((l) => counts[l] > 0) : LEVELS);
	const areas = $derived.by(() => {
		const map = new Map<string, typeof warnings>();
		for (const w of warnings) {
			// The warnings without an area together, under words that say so ('' is their key, never written).
			const area = w.area ?? '';
			map.set(area, [...(map.get(area) ?? []), w]);
		}
		return [...map.entries()]
			.map(([area, list]) => ({
				area,
				level: maxLevel(list.map((w) => w.level)),
				rows: list.map(warningRow).sort(byLevelThenTime)
			}))
			.sort((a, b) => rank(b.level) - rank(a.level) || a.area.localeCompare(b.area, lang));
	});
	const hazardsRead = new HazardsReading(() => data);
	const hazards = $derived.by(() => {
		const box = data.box;
		return box ? hazardsRead.items.filter((h) => pointInBox(box, h.lon, h.lat)) : [];
	});
	/** Not read, or not for too long: without a word, the section that goes would say that there is none. Said once when nothing of
	 *  the page could be read. */
	const hazardsUnread = $derived(data.box != null && hazardsRead.failed && country.data != null);
	const hazardRows = $derived(hazards.map(hazardRow).sort(byLevelThenTime));
</script>

<!-- Without an answer from the API the number of warnings is unknown: the description does not give one. -->
<Seo
	title={tr('country.title', { country: name })}
	description={!country.data || (notRead && !warnings.length)
		? tr('country.title', { country: name })
		: warnings.length
			? tr('country.description', { country: name, n: warnings.length })
			: tr('country.descriptionNone', { country: name })}
/>

<div class="page">
	<header class="intro">
		<p class="eyebrow"><a href="/countries">{tr('nav.countries')}</a></p>
		<h1>{tr('country.title', { country: name })}</h1>
		{#if country.readAt}
			<p class="muted small">{tr('updated', { time: '' })} <Time {lang} unix={country.readAt} sentence /></p>
		{/if}
		{#if data.apiDown && !country.data}
			<p class="note">{tr('error.api')}</p>
		{/if}
		{#if data.accounts}
			<p class="small">
				<a href="/account/zones/new?country={data.cc}" rel="nofollow">{tr('zones.watchCountry')}</a>
			</p>
		{/if}
		<p class="small">
			<a href="/travel/{data.cc.toLowerCase()}">{travel(lang, 'countryTitle', { country: name })}</a>
		</p>
	</header>

	{#if country.data}
		{#if counted.length}
			<div class="summary">
				{#each counted as level (level)}
					<div class="count sev-{level}">
						<span class="n data">{counts[level]}</span>
						<span class="t">{t(lang, `level.${level}` as Key)}</span>
					</div>
				{/each}
			</div>
		{/if}

		<!-- Its map keeps the outlines and the frame of the country it opened with. -->
		{#key data.cc}
			<CountryWarnings
				{lang}
				cc={data.cc}
				{warnings}
				{hazards}
				frame={data.box}
				now={country.now}
				since={country.data.shapes}
			/>
		{/key}

		{#if notRead}
			<p class="note">{tr('list.failedWarnings', { countries: name })}</p>
		{:else}
			<StaleWarnings {lang} countries={country.stale} />
		{/if}
		{#if warnings.length === 0}
			{#if !notRead}<p>{tr('country.none')}</p>{/if}
		{:else}
			<section class="block">
				<h2>{tr('country.areas')}</h2>
				<div class="areas">
					{#each areas as group (group.area)}
						<div class="area card">
							<h3>
								{#if group.area !== ''}
									<a href="/country/{data.cc.toLowerCase()}/{slug(group.area)}">{group.area}</a>
								{:else}
									{tr('country.noArea')}
								{/if}
							</h3>
							<div class="list">
								{#each group.rows as row (row.key)}
									<AlertRow {lang} {row} now={country.now} />
								{/each}
							</div>
						</div>
					{/each}
				</div>
			</section>
		{/if}

		<section class="block">
			<h2>{tr('country.coverage')}</h2>
			<ul class="coverage">
				{#each country.data.coverage as c (c.source + c.country)}
					{@const count = coverageCount(lang, c, country.sinceS)}
					<li>
						<strong>{sourceName(lang, c.source)}</strong>
						{#if c.status === 'unavailable'}
							<span class="note">{tr('country.unavailable')}</span>
						{:else if c.status === 'stale'}
							<span class="note">{tr('country.staleSource')}</span>
						{/if}
						{#if count}<span class="muted small">· {count}</span>{/if}
					</li>
				{/each}
			</ul>
		</section>
	{/if}

	{#if hazardRows.length || hazardsUnread}
		<section class="block" data-testid="country-hazards">
			<h2>{tr('country.hazards')}</h2>
			{#if hazardsUnread}
				<p class="note">{tr('error.api')}</p>
			{:else}
				<!-- The time of the page is that of its warnings: a list of hazards that could not be read again has its own. -->
				<StaleCopy {lang} stale={hazardsRead.oldSince != null} at={hazardsRead.oldSince} />
				<div class="list">
					{#each hazardRows as row (row.key)}
						<AlertRow {lang} {row} now={country.now} />
					{/each}
				</div>
			{/if}
		</section>
	{/if}

	<Credits
		{lang}
		credits={[
			...(country.data?.attributions ?? []),
			country.data?.disclaimer,
			hazardRows.length ? hazardsRead.attribution : null
		]}
	/>
</div>

<style>
	.intro {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.note {
		background: var(--figure-soft);
		border-radius: var(--radius);
		padding: 8px 10px;
		font-size: 14px;
	}
	.summary {
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: 8px;
		max-width: 520px;
	}
	.count {
		position: relative;
		overflow: hidden;
		display: flex;
		flex-direction: column;
		padding: 10px 10px 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
	}
	.count::before {
		content: '';
		position: absolute;
		inset: 0 0 auto 0;
		height: 4px;
		background: var(--c);
	}
	.count .n {
		font-size: 24px;
	}
	.count .t {
		font-size: 12.5px;
		color: var(--muted);
	}
	.block {
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.areas {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, 320px), 1fr));
		gap: 12px;
	}
	.area {
		display: flex;
		flex-direction: column;
		gap: 6px;
		min-width: 0;
	}
	.area h3 {
		font-size: 18px;
	}
	.list {
		display: flex;
		flex-direction: column;
		border-top: 1px solid var(--line);
	}
	.coverage {
		margin: 0;
		padding-left: 18px;
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.coverage .note {
		margin-left: 6px;
		padding: 2px 6px;
	}
</style>
