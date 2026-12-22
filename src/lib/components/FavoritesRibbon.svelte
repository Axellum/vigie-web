<script lang="ts">
	// The ribbon of the top of the pages: "here", the places this browser follows (one click to go to one), and the search.
	// The places are read from this browser after the page starts (src/lib/followed.ts); their temperature comes from the site's cache of the weather, kept ten minutes in the tab (src/lib/favoritesNow.ts).
	import { rounded } from '#lib/rounded.js';
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { currentAddress } from '#lib/address.js';
	import { FOLLOWED_EVENT, FOLLOWED_KEY, readFollowed, sameSpot, type FollowedPlace } from '#lib/followed.js';
	import {
		cellKey,
		FAVORITES_NOW_KEY,
		FAVORITES_NOW_MAX,
		fromPoint,
		parseStore,
		pointUrl,
		type FavoriteNow
	} from '#lib/favoritesNow.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { parsePlace, placeHash } from '#lib/near.js';
	import { placeTarget } from '#lib/siteNav.js';

	let { lang }: { lang: Lang } = $props();
	const tr = $derived(translator(lang));
	const fmt = $derived(
		new Intl.NumberFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', { maximumFractionDigits: 1 })
	);

	let places = $state<FollowedPlace[] | null>(null);
	let now = $state<Record<string, FavoriteNow>>({});
	let locating = $state(false);
	const path = $derived(page.url.pathname);
	// The place in the address of the page, to mark its chip.
	const shown = $derived(parsePlace(currentAddress().hash));
	const href = (p: FollowedPlace) => placeTarget(path, placeHash(p, p.radiusKm, p.profile));
	const label = (p: FollowedPlace) => p.name ?? `${p.lat.toFixed(2)}, ${p.lon.toFixed(2)}`;

	function save() {
		try {
			sessionStorage.setItem(FAVORITES_NOW_KEY, JSON.stringify(now));
		} catch {
			// A tab that cannot keep them asks again on the next page.
		}
	}

	async function readNow(list: FollowedPlace[]) {
		let kept: Record<string, FavoriteNow> = {};
		try {
			kept = parseStore(sessionStorage.getItem(FAVORITES_NOW_KEY), Date.now());
		} catch {
			// No store: every chip asks.
		}
		now = kept;
		// One question per cell: two places of the same town share the answer.
		const missing = [...new Map(list.slice(0, FAVORITES_NOW_MAX).map((p) => [cellKey(p), p])).entries()]
			.filter(([key]) => !kept[key])
			.map(([, p]) => p);
		await Promise.all(
			missing.map(async (p) => {
				try {
					const response = await fetch(pointUrl(p));
					if (!response.ok) return;
					// Read before the store is copied: the answers come back in any order.
					const reading = fromPoint(await response.json(), Date.now());
					now = { ...now, [cellKey(p)]: reading };
				} catch {
					// The chip keeps its name only.
				}
			})
		);
		if (missing.length) save();
	}

	// The list is read after the page starts, and again when a page of this tab or another tab changes it.
	function load() {
		const list = readFollowed();
		places = list;
		if (list.length) void readNow(list);
	}
	function stored(event: StorageEvent) {
		if (event.key === FOLLOWED_KEY || event.key === null) load();
	}
	onMount(() => {
		load();
		window.addEventListener(FOLLOWED_EVENT, load);
		return () => window.removeEventListener(FOLLOWED_EVENT, load);
	});

	// "Here": the browser's position, rounded as the place's page rounds it, on the page that reads a place, else the home
	// page of the place. When the browser gives none, the place's page says why and offers the search.
	function here() {
		if (!('geolocation' in navigator)) return void goto('/near');
		locating = true;
		navigator.geolocation.getCurrentPosition(
			(position) => {
				locating = false;
				const at = { lat: position.coords.latitude, lon: position.coords.longitude };
				void goto(placeTarget(path, placeHash(at, 300)));
			},
			() => {
				locating = false;
				void goto('/near');
			},
			{ enableHighAccuracy: false, timeout: 15_000, maximumAge: 600_000 }
		);
	}
</script>

<svelte:window onstorage={stored} />

<div class="ribbon">
	<button type="button" class="chip here" onclick={here} aria-busy={locating} data-testid="ribbon-here">
		<svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true">
			<circle cx="12" cy="12" r="3.2" fill="currentColor" />
			<circle cx="12" cy="12" r="7" fill="none" stroke="currentColor" stroke-width="1.8" />
			<path d="M12 2v3M12 19v3M2 12h3M19 12h3" stroke="currentColor" stroke-width="1.8" />
		</svg>
		<span>{tr('nav.here')}</span>
	</button>
	<nav class="places" aria-label={tr('nav.favorites')}>
		{#if places === null}
			<span class="wait" aria-hidden="true"></span>
		{:else if places.length === 0}
			<a class="chip hint" href="/near">{tr('nav.noFavorites')}</a>
		{:else}
			{#each places as p (`${p.lat},${p.lon}`)}
				{@const reading = now[cellKey(p)]}
				<a
					class="chip place"
					href={href(p)}
					aria-current={shown && sameSpot(shown, p) ? 'page' : undefined}
					data-sveltekit-noscroll
				>
					<span class="name">{label(p)}</span>
					{#if reading?.tempC != null}<b class="temp">{fmt.format(rounded(reading.tempC, 1))}°</b>{/if}
				</a>
			{/each}
		{/if}
	</nav>
	<a class="chip find" href="/near" aria-label={tr('nav.find')} data-testid="ribbon-find">
		<svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true">
			<circle cx="10.5" cy="10.5" r="6" fill="none" stroke="currentColor" stroke-width="2" />
			<path d="m15 15 5 5" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
		</svg>
		<span>{tr('nav.find')}</span>
	</a>
</div>

<style>
	.ribbon {
		display: flex;
		align-items: center;
		gap: 8px;
		min-width: 0;
	}
	.places {
		display: flex;
		gap: 8px;
		min-width: 0;
		overflow-x: auto;
		scrollbar-width: none;
		padding-block: 2px;
	}
	.places::-webkit-scrollbar {
		display: none;
	}
	.chip {
		display: inline-flex;
		align-items: center;
		gap: 7px;
		flex: none;
		min-height: 34px;
		padding: 0 13px;
		border-radius: 999px;
		border: 1px solid var(--island-border-outer);
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		font: inherit;
		font-size: 13.5px;
		font-weight: 600;
		text-decoration: none;
		white-space: nowrap;
		cursor: pointer;
	}
	.chip:hover {
		border-color: var(--accent);
	}
	.chip.place[aria-current='page'] {
		background: var(--accent-soft);
		border-color: var(--accent);
		color: var(--ink);
	}
	.here {
		color: var(--accent);
		border-color: color-mix(in srgb, var(--accent) 45%, transparent);
	}
	.find {
		border-style: dashed;
		font-weight: 500;
		color: var(--island-muted);
	}
	.hint {
		font-weight: 500;
		color: var(--island-muted);
	}
	.temp {
		font-family: var(--font-data);
		font-weight: 500;
		color: var(--accent);
	}
	.wait {
		display: block;
		width: 1px;
		height: 34px;
	}
	/* On a phone, "here" and the search are icons on the brand's line (SiteTopBar moves them), the places their own line. */
	@media (max-width: 640px) {
		.chip.here span,
		.chip.find span {
			position: absolute;
			width: 1px;
			height: 1px;
			overflow: hidden;
			clip: rect(0 0 0 0);
		}
		.chip.here,
		.chip.find {
			padding: 0;
			width: 38px;
			justify-content: center;
		}
	}
</style>
