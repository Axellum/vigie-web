<script lang="ts">
	// The mountain view: the ski areas the snow model of Météo-France covers, by massif, each with the snow the model gives at its
	// foot and top; the nearest areas to the place in the address, else to the first place this browser follows, at the top.
	import { onMount } from 'svelte';
	import { afterNavigate } from '$app/navigation';
	import Credits from '#lib/components/Credits.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import { FOLLOWED_EVENT, readFollowed } from '#lib/followed.js';
	import { translator } from '#lib/i18n.js';
	import { nearestAreas } from '#lib/mountain.js';
	import { parsePlace } from '#lib/near.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	let place = $state<{ lat: number; lon: number; name: string | null } | null>(null);
	/** The place of the address (a followed place chosen in the ribbon puts it there), else the first place followed. */
	function read() {
		const hashed = parsePlace(location.hash);
		const first = readFollowed()[0];
		place = hashed ? { lat: hashed.lat, lon: hashed.lon, name: null } : first ? { ...first } : null;
	}
	afterNavigate(read);
	onMount(() => {
		addEventListener('hashchange', read);
		addEventListener(FOLLOWED_EVENT, read);
		addEventListener('storage', read);
		return () => {
			removeEventListener('hashchange', read);
			removeEventListener(FOLLOWED_EVENT, read);
			removeEventListener('storage', read);
		};
	});
	const near = $derived(place ? nearestAreas(data.massifs, place) : []);
	const modelDate = $derived(
		data.modelDate
			? new Intl.DateTimeFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', {
					day: 'numeric',
					month: 'long',
					year: 'numeric',
					timeZone: 'UTC'
				}).format(new Date(`${data.modelDate}T12:00:00Z`))
			: null
	);
	// The snow from the foot to the top; one known depth alone; nothing when neither is known.
	const depth = (a: { footDepthCm: number | null; topDepthCm: number | null }) =>
		a.footDepthCm != null && a.topDepthCm != null
			? `${a.footDepthCm} → ${a.topDepthCm} cm`
			: a.footDepthCm != null || a.topDepthCm != null
				? `${a.topDepthCm ?? a.footDepthCm} cm`
				: '';
</script>

<Seo title={tr('mountain.title')} description={tr('mountain.lead')} noindex={data.failed} />

<div class="page">
	<h1>{tr('mountain.title')}</h1>
	<p class="muted">{tr('mountain.lead')}</p>
	<p class="note">{tr('ski.disclaimer')}</p>

	{#if near.length}
		<section class="near" aria-labelledby="m-near">
			<h2 id="m-near">{place?.name ? tr('mountain.nearOf', { place: place.name }) : tr('mountain.near')}</h2>
			<ul>
				{#each near as a (a.id)}
					<li>
						<a href="/mountain/{encodeURIComponent(a.id)}">{a.name}</a>
						<span class="data">{depth(a)}</span>
						<span class="muted small data">{Math.round(a.km)} km</span>
					</li>
				{/each}
			</ul>
		</section>
	{/if}

	{#if data.failed}
		<p class="muted">{tr('mountain.failed')}</p>
	{:else}
		<div class="massifs">
			{#each data.massifs as g, i (g.name)}
				<section aria-labelledby="massif-{i}">
					<h2 id="massif-{i}">{g.name}</h2>
					<ul>
						{#each g.areas as a (a.id)}
							<li>
								<a href="/mountain/{encodeURIComponent(a.id)}">{a.name}</a>
								<span class="data muted">{depth(a)}</span>
							</li>
						{/each}
					</ul>
				</section>
			{/each}
		</div>
		{#if modelDate}<p class="muted small">{tr('mountain.modelList', { date: modelDate })}</p>{/if}
	{/if}
	<Credits {lang} credits={[data.attribution]} />
</div>

<style>
	.page {
		max-width: 1320px;
		margin: 0 auto;
		padding: 16px 20px 32px;
	}
	.note {
		background: color-mix(in srgb, var(--accent) 10%, var(--surface));
		border-radius: var(--radius);
		padding: 8px 12px;
		font-size: 14px;
	}
	.near {
		background: var(--surface);
		border: 1px solid var(--accent);
		border-radius: var(--radius);
		padding: 12px 16px;
		margin: 14px 0;
	}
	.near h2 {
		margin: 0 0 8px;
		font-size: 16px;
	}
	.near ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		gap: 6px;
	}
	.near li {
		display: flex;
		gap: 12px;
		align-items: baseline;
		flex-wrap: wrap;
	}
	.massifs {
		columns: 3 280px;
		column-gap: 20px;
		margin-top: 14px;
	}
	.massifs section {
		break-inside: avoid;
		margin-bottom: 14px;
	}
	.massifs h2 {
		font-size: 15px;
		margin: 0 0 4px;
	}
	.massifs ul {
		list-style: none;
		margin: 0;
		padding: 0;
		font-size: 14px;
	}
	.massifs li {
		padding: 2px 0;
	}
	.small {
		font-size: 12px;
	}
</style>
