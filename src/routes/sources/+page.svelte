<script lang="ts">
	import Seo from '#lib/components/Seo.svelte';
	import { translator } from '#lib/i18n.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	// Lines of 24 by 24, in the colour of the subject; the name of the subject is always beside them.
	const ICONS = {
		rain: 'M7 16a4 4 0 0 1 0-8 5 5 0 0 1 9.6-1A4.5 4.5 0 0 1 17 16M9 18l-1 3M13 18l-1 3M17 18l-1 3',
		weather:
			'M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5 19 19M19 5l-1.5 1.5M6.5 17.5 5 19',
		warnings: 'M12 3 2 20h20zM12 10v4M12 17v.5',
		sea: 'M2 8c3-3 5 3 8 0s5 3 8 0 3 0 4 0M2 14c3-3 5 3 8 0s5 3 8 0 3 0 4 0M2 20c3-3 5 3 8 0s5 3 8 0 3 0 4 0',
		mountain: 'M2 20 9 7l4 7 3-4 6 10z',
		earth: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M3 12h18M12 3c4 5 4 13 0 18M12 3c-4 5-4 13 0 18',
		around: 'M3 11 12 4l9 7M5 10v10h14V10M10 20v-6h4v6',
		travel: 'M4 8h16v12H4zM9 8V5h6v3M9 8v12M15 8v12',
		places: 'M12 21s7-6 7-11a7 7 0 1 0-14 0c0 5 7 11 7 11M12 8a2 2 0 1 0 0 4 2 2 0 0 0 0-4'
	} as const;
</script>

<Seo title={tr('sources.title')} description={tr('sources.intro')} />

<div class="page">
	<header class="intro">
		<h1>{tr('sources.title')}</h1>
		<p class="muted">{tr('sources.intro')}</p>
	</header>

	<div class="subjects" data-testid="sources-subjects">
		{#each data.subjects as subject (subject.key)}
			<section class="subject {subject.key}">
				<h2>
					<svg viewBox="0 0 24 24" width="21" height="21" aria-hidden="true"
						><path d={ICONS[subject.key]} /></svg
					>
					{subject.title}
				</h2>
				<ul>
					{#each subject.sources as source (source.name)}
						<li>
							<span class="who">
								<a href={source.url} rel="noopener">{source.name}</a>
								<span class="what">{source.what}</span>
							</span>
							<span class="where">
								{source.where}
								{#if source.every}<span class="every">{source.every}</span>{/if}
							</span>
						</li>
					{/each}
				</ul>
			</section>
		{/each}
	</div>

	<details class="all" data-testid="sources-all">
		<summary>{tr('sources.all')}</summary>
		<p class="muted small">{tr('sources.once')}</p>
		<section class="block">
			<h2>{tr('sources.state')}</h2>
			{#if data.providers}
				<ul class="providers">
					{#each data.providers as p (p.name)}
						<li>
							<span
								class="dot sev-{p.healthy === true ? 'GREEN' : p.healthy === false ? 'RED' : 'NONE'}"
								aria-hidden="true"
							></span>
							<span class="name">{p.name}</span>
							<span class="muted small"
								>{p.healthy === true
									? tr('sources.healthy')
									: p.healthy === false
										? tr('sources.unhealthy')
										: ''}</span
							>
						</li>
					{/each}
				</ul>
			{:else}
				<p class="muted">{tr('sources.unavailable')}</p>
			{/if}
		</section>

		<section class="block">
			<h2>{tr('sources.credits')}</h2>
			{#each data.credits as c (c)}<p class="credit">{c}</p>{/each}
			<p class="credit">{tr('detail.gdacs')}</p>
			<p class="credit">{tr('detail.derived')}</p>
		</section>

		<section class="block" data-testid="sources-alerts">
			<h2>{tr('sources.alerts')}</h2>
			<p class="credit">{tr('sources.alertsCredit')}</p>
			<p class="credit">
				<a href="https://open-meteo.com/" rel="noopener">Weather data by Open-Meteo.com</a>
			</p>
		</section>

		<section class="block">
			<h2>{tr('sources.basemap')}</h2>
			<p class="credit">{tr('map.credit')}</p>
			{#if data.basemap}<p class="credit">{tr('sources.basemapOwn')}</p>{/if}
			<h2>{tr('sources.places')}</h2>
			<p class="credit">{tr('sources.placesCredit')}</p>
			<h2>{tr('sources.mountains')}</h2>
			<p class="credit" data-testid="sources-mountains">
				{tr('sources.mountainsText')}
				{tr('sources.mountainsFall')}
			</p>
			<h2>{tr('sources.beaches')}</h2>
			<p class="credit" data-testid="sources-beaches">{tr('sources.beachesText')}</p>
		</section>
	</details>
</div>

<style>
	.subjects {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, 310px), 1fr));
		gap: 16px;
	}
	.subject {
		--c: var(--figure);
		padding: 16px 18px 8px;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: 14px;
	}
	.weather,
	.around {
		--c: var(--curve-teal);
	}
	.warnings {
		--c: var(--sev-orange);
	}
	.mountain,
	.travel {
		--c: var(--curve-violet);
	}
	.earth {
		--c: var(--fire);
	}
	.places {
		--c: var(--accent);
	}
	.subject h2 {
		display: flex;
		align-items: center;
		gap: 9px;
		margin: 0 0 6px;
	}
	.subject svg {
		flex: none;
		fill: none;
		stroke: var(--c);
		stroke-width: 1.9;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.subject ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}
	.subject li {
		display: flex;
		justify-content: space-between;
		gap: 12px;
		padding: 9px 0;
		border-top: 1px solid var(--line);
	}
	.who {
		min-width: 0;
	}
	.who a {
		color: var(--ink);
		font-weight: 600;
		text-decoration: none;
	}
	.who a:hover,
	.who a:focus-visible {
		color: var(--accent);
		text-decoration: underline;
	}
	.what,
	.where {
		font-size: 13px;
		color: var(--muted);
	}
	.what {
		display: block;
	}
	.where {
		display: flex;
		flex: none;
		flex-direction: column;
		align-items: flex-end;
		gap: 3px;
		max-width: 42%;
		text-align: right;
	}
	.every {
		padding: 1px 8px;
		border-radius: 99px;
		background: var(--accent-soft);
		color: var(--accent);
		font-size: 12px;
		font-weight: 600;
		white-space: nowrap;
	}
	.all {
		border-top: 1px solid var(--line);
		padding-top: 14px;
	}
	.all summary {
		cursor: pointer;
		color: var(--accent);
		font-weight: 600;
	}
	.all .block {
		margin-top: 26px;
	}
	.all h2,
	.all p {
		margin-bottom: 0;
	}
	.intro {
		display: flex;
		flex-direction: column;
		gap: 8px;
		max-width: 70ch;
	}
	.block {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.providers {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, 340px), 1fr));
		gap: 6px 16px;
	}
	.providers li {
		display: grid;
		grid-template-columns: 12px minmax(0, 1fr) auto;
		align-items: center;
		gap: 10px;
		padding: 8px 10px;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
	}
	.dot {
		width: 10px;
		height: 10px;
		border-radius: 50%;
		background: var(--c);
	}
	.name {
		overflow-wrap: anywhere;
	}
</style>
