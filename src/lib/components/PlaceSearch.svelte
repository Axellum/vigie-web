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
		compact = false,
		onpick
	}: {
		lang: Lang;
		id?: string;
		compact?: boolean;
		onpick: (place: Place, label: string) => void;
	} = $props();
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
			const response = await fetch(
				`/data/places.json?q=${encodeURIComponent(q)}${lang === 'fr' ? '&first=fr' : ''}`
			);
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
	// The village that has the very name asked, put first by the server (`inOrder`): above the others, in no group.
	const village = $derived(geonames.length > 0 && ign[0] === found[0] ? ign[0] : null);
	const localities = $derived(village ? ign.slice(1) : ign);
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

	function onKeyDown(e: KeyboardEvent) {
		if (compact && e.key === 'Escape' && (found.length > 0 || search !== 'idle')) {
			e.stopPropagation();
			found = [];
			search = 'idle';
			document.getElementById(id)?.focus();
		}
	}
</script>

<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<form
	class="search"
	class:compact
	role="search"
	onkeydown={onKeyDown}
	onsubmit={(e) => {
		e.preventDefault();
		if (found[0]) pick(found[0]);
	}}
>
	<label for={id} class:sr-only={compact}>{tr('near.search')}</label>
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
			{#if village}
				<li>
					<button type="button" onclick={() => pick(village)}>
						<strong>{village.name}</strong>
						<span class="muted">{placeDetail(village)}</span>
					</button>
				</li>
			{/if}
			{#each geonames as p (`${p.name}|${p.region}|${p.cc}|${p.lat}`)}
				<li>
					<button type="button" onclick={() => pick(p)}>
						<strong>{placeName(p, lang)}</strong>
						<span class="muted">{placeDetail(p)}</span>
					</button>
				</li>
			{/each}
			{#if localities.length}
				<li class="group" aria-hidden="true">{tr('near.ignGroup')}</li>
				{#each localities as p (`ign|${p.name}|${p.lat}|${p.lon}`)}
					<li class="ign">
						<button type="button" onclick={() => pick(p)}>
							<strong>{p.name}</strong>
							<span class="muted">{placeDetail(p)}</span>
						</button>
					</li>
				{/each}
			{/if}
		</ul>
	{:else if search === 'busy'}
		{#if compact}
			<div class="status-dropdown" role="status">
				<p class="muted small">{tr('near.searching')}</p>
			</div>
		{:else}
			<p class="muted small" role="status">{tr('near.searching')}</p>
		{/if}
	{:else if search === 'none'}
		{#if compact}
			<div class="status-dropdown">
				<p class="muted small">{tr('near.searchNone')}</p>
			</div>
		{:else}
			<p class="muted small">{tr('near.searchNone')}</p>
		{/if}
	{:else if search === 'failed'}
		{#if compact}
			<div class="status-dropdown">
				<p class="note">{tr('near.searchFailed')}</p>
			</div>
		{:else}
			<p class="note">{tr('near.searchFailed')}</p>
		{/if}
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
	.search label.sr-only {
		position: absolute;
		width: 1px;
		height: 1px;
		padding: 0;
		margin: -1px;
		overflow: hidden;
		clip: rect(0 0 0 0);
		white-space: nowrap;
		border: 0;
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
	/* A phone whose text is twice as large: no wider than what holds it. */
	@media (max-width: 280px) {
		.search:not(.compact),
		.search:not(.compact) input {
			box-sizing: border-box;
			width: 100%;
			min-width: 0;
		}
	}
	.search.compact {
		position: static;
		flex-direction: row;
		align-items: center;
		gap: 0;
		max-width: none;
		flex: 1;
		min-width: 0;
	}
	.search.compact input {
		width: 0;
		min-width: 72px;
		flex: 1;
		background: transparent;
		border: none;
		border-radius: 999px;
		padding: 4px 6px;
		color: var(--island-ink, var(--ink));
		font-size: 13.5px;
	}
	.search.compact input::placeholder {
		color: var(--island-muted, var(--muted));
		opacity: 0.85;
	}
	.search.compact .results {
		position: absolute;
		top: calc(100% + 10px);
		left: 0;
		width: min(360px, calc(100vw - 24px));
		max-height: 50dvh;
		overflow-y: auto;
		z-index: 35;
		background: var(--island-bg-strong, var(--surface));
		border: 1px solid var(--island-border, var(--line));
		border-radius: var(--island-radius, 14px);
		box-shadow: var(--island-shadow, 0 8px 24px rgba(0, 0, 0, 0.22));
		color: var(--island-ink, var(--ink));
	}
	.status-dropdown {
		position: absolute;
		top: calc(100% + 10px);
		left: 0;
		width: min(320px, calc(100vw - 24px));
		z-index: 35;
		padding: 9px 12px;
		background: var(--island-bg-strong, var(--surface));
		border: 1px solid var(--island-border, var(--line));
		border-radius: var(--island-radius, 14px);
		box-shadow: var(--island-shadow, 0 8px 24px rgba(0, 0, 0, 0.22));
		color: var(--island-ink, var(--ink));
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
