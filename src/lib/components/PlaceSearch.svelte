<script lang="ts">
	// The search of a place by name: the server keeps the GeoNames places and adds, as a group below them, the
	// localities and resorts of France the IGN names (choice of the owner, sketch B of 2026-11-29); the browser asks
	// after 250 ms without typing. Enter takes the first answer. Changing the query invalidates pending answers.
	import { onMount } from 'svelte';
	import { number } from '#lib/format.js';
	import { countryName, translator, type Lang } from '#lib/i18n.js';
	import type { Place } from '#lib/near.js';
	import { isIgnPlace, ofTown, type IgnPlace } from '#lib/ignPlaces.js';
	import { placeName, placeRegion, type PlaceMatch } from '#lib/places.js';

	let {
		lang,
		id = 'place-search',
		onpick
	}: { lang: Lang; id?: string; onpick: (place: Place, label: string) => void } = $props();
	const tr = $derived(translator(lang));

	let ready = $state(false);
	onMount(() => {
		ready = true;
	});
	let query = $state('');
	let found = $state<PlaceMatch[]>([]);
	let search = $state<'idle' | 'busy' | 'ok' | 'none' | 'failed'>('idle');
	let timer: ReturnType<typeof setTimeout> | undefined;
	let asked = 0;

	function onQuery() {
		clearTimeout(timer);
		const ticket = ++asked;
		found = [];
		const q = query.trim();
		if (q.length < 2) {
			found = [];
			search = 'idle';
			return;
		}
		search = 'busy';
		timer = setTimeout(() => void runSearch(q, ticket), 250);
	}

	async function runSearch(q: string, ticket: number) {
		search = 'busy';
		try {
			const response = await fetch(`/data/places.json?q=${encodeURIComponent(q)}`);
			if (!response.ok) throw new Error(String(response.status));
			const body = (await response.json()) as { places: PlaceMatch[] };
			if (ticket !== asked) return;
			found = body.places;
			search = found.length ? 'ok' : 'none';
		} catch {
			if (ticket === asked) {
				found = [];
				search = 'failed';
			}
		}
	}

	const placeLabel = (p: PlaceMatch) =>
		[placeName(p, lang), placeRegion(p, lang), countryName(lang, p.cc)].filter(Boolean).join(', ');
	// « lieu-dit de Tignes, Savoie, France »; the main place of a small town, which the IGN files as a locality of
	// the town of the same name, says only its department.
	function ignDetail(p: IgnPlace): string {
		const sameTown = p.commune !== null && p.commune === p.name;
		const what =
			p.kind === 'locality' || p.kind === 'district'
				? sameTown
					? null
					: p.commune
						? tr(`near.ign.${p.kind}Of`, { commune: p.commune, ofTown: ofTown(p.commune) })
						: tr(`near.ign.${p.kind}`)
				: [tr(`near.ign.${p.kind}`), p.commune].filter(Boolean).join(', ');
		// « Martinique », not « Martinique, Martinique »: an overseas territory is its own country code.
		const country = countryName(lang, p.cc);
		return [what, p.region, country === p.region ? null : country].filter(Boolean).join(', ');
	}
	const geonames = $derived(found.filter((p) => !isIgnPlace(p)));
	const ign = $derived(found.filter(isIgnPlace));
	const placeDetail = (p: PlaceMatch) =>
		isIgnPlace(p)
			? ignDetail(p)
			: [
					[placeRegion(p, lang), countryName(lang, p.cc)].filter(Boolean).join(', '),
					p.population ? tr('near.inhabitants', { n: number(lang, p.population, 0) }) : null
				]
					.filter(Boolean)
					.join(' · ');

	function pick(p: PlaceMatch) {
		onpick({ lat: p.lat, lon: p.lon }, placeLabel(p));
		query = '';
		found = [];
		search = 'idle';
	}
</script>

<form
	class="search"
	role="search"
	onsubmit={(e) => {
		e.preventDefault();
		if (found[0]) pick(found[0]);
	}}
>
	<label for={id}>{tr('near.search')}</label>
	<input
		{id}
		type="search"
		disabled={!ready}
		autocomplete="off"
		spellcheck="false"
		placeholder={tr('near.searchPlaceholder')}
		bind:value={query}
		oninput={onQuery}
	/>
	{#if found.length && (search === 'ok' || search === 'busy')}
		<ul class="results">
			{#each geonames as p (`${p.name}|${p.region}|${p.cc}|${p.lat}`)}
				<li>
					<button type="button" onclick={() => pick(p)}>
						<strong>{placeName(p, lang)}</strong>
						<span class="muted">{placeDetail(p)}</span>
					</button>
				</li>
			{/each}
			{#if ign.length}
				<li class="group" aria-hidden="true">{tr('near.ignGroup')}</li>
				{#each ign as p (`ign|${p.name}|${p.lat}|${p.lon}`)}
					<li class="ign">
						<button type="button" onclick={() => pick(p)}>
							<strong>{p.name}</strong>
							<span class="muted">{placeDetail(p)}</span>
						</button>
					</li>
				{/each}
			{/if}
		</ul>
		<p class="credit">
			{tr('near.placesCredit')}{#if ign.length}<br />{tr('near.ignCredit')}{/if}
		</p>
	{:else if search === 'busy'}
		<p class="muted small" role="status">{tr('near.searching')}</p>
	{:else if search === 'none'}
		<p class="muted small">{tr('near.searchNone')}</p>
	{:else if search === 'failed'}
		<p class="note">{tr('near.searchFailed')}</p>
	{/if}
</form>

<style>
	.search {
		display: flex;
		flex-direction: column;
		gap: 6px;
		max-width: 560px;
	}
	.search label {
		font-weight: 600;
		font-size: 14px;
	}
	.search input {
		font: inherit;
		padding: 9px 11px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		color: var(--ink);
		min-width: 0;
	}
	.results {
		list-style: none;
		margin: 0;
		padding: 0;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		overflow: hidden;
	}
	.results li + li {
		border-top: 1px solid var(--line);
	}
	.results button {
		display: flex;
		flex-wrap: wrap;
		gap: 2px 8px;
		width: 100%;
		text-align: left;
		padding: 8px 11px;
		border: 0;
		background: none;
		color: inherit;
		font: inherit;
		cursor: pointer;
	}
	.results .group {
		padding: 8px 11px 2px;
		font-size: 12px;
		font-weight: 600;
		letter-spacing: 0.04em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.results .group + li {
		border-top: 0;
	}
	.results button:hover,
	.results button:focus-visible {
		background: var(--accent-soft);
	}
</style>
