<script module lang="ts">
	import { browser } from '$app/env';
	import { nearWithPlace } from '#lib/earlyPlace.js';
	import { LazyComponent } from '#lib/lazy.svelte.js';

	// The cards of a place: their code comes once a place is chosen (or read from the address), with the place's data, not with
	// the page ($lib/lazy.svelte).
	const lazyPlaceCard = new LazyComponent(() => import('#lib/components/PlaceCard.svelte'));
	// Opened with a place in its address, the page asks for them as its code runs, before it starts (the app's start has
	// already asked for the file, src/hooks.client.ts): the cards are then drawn with the page, not after the map's engine
	// has run (about 60 ms later on a fast connection, 2026-12-18).
	if (browser && nearWithPlace(location.pathname, location.hash)) void lazyPlaceCard.load();
</script>

<script lang="ts">
	import FogLine from '#lib/components/FogLine.svelte';
	import Seo from '#lib/components/Seo.svelte';
	// "Near me": a place by its name, in one sentence, then its rows (PlaceSummary: official warnings, hazards around, weather, sea,
	// tide, sky, air), in the order of the visitor's profile, each opening its card. The place is chosen in the browser (position, search, click
	// on the map, the address of the page, or a followed place) and the matching is done here, on the data every
	// visitor loads; only a position rounded to the weather grid leaves the browser. Followed places are kept in
	// this browser only; the places of an account (its zones that are a point and a radius) come from the
	// account, asked for by the browser, so that the page stays the same for everybody.
	import { onMount, tick as settled } from 'svelte';
	import { page } from '$app/state';
	import { goto } from '$app/navigation';
	import Credits from '#lib/components/Credits.svelte';
	import { HazardsReading } from '#lib/hazardsReading.svelte.js';
	import MapView from '#lib/components/MapView.svelte';
	import PlaceSearch from '#lib/components/PlaceSearch.svelte';
	import PlaceSummary from '#lib/components/PlaceSummary.svelte';
	import { forgetForecasts } from '#lib/forecastKept.js';
	import {
		follow,
		MAX_FOLLOWED,
		readFollowed,
		sameKeptSpot,
		sameSpot,
		unfollow,
		writeFollowed,
		type AccountPlace,
		type FollowedPlace,
		type AccountKept
	} from '#lib/followed.js';
	import { translator, type Key } from '#lib/i18n.js';
	import { parsePlace, placeHash, type Place } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { PlaceNamer } from '#lib/placeNamer.svelte.js';
	import { PlaceState } from '#lib/placeState.svelte.js';
	import { asProfile, PROFILES, type Profile } from '#lib/profiles.js';
	import { ZONE_RADII_KM } from '#lib/zones.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	// The radii of the zones an account can watch, so that a zone opens here with its own radius.
	const RADII = ZONE_RADII_KM;

	let place = $state<Place | null>(null);
	let radiusKm = $state(300);
	let profile = $state<Profile | null>(null);
	let locate = $state<'idle' | 'busy' | 'denied' | 'unsupported'>('idle');
	let followed = $state<FollowedPlace[]>([]);
	let followNote = $state<'full' | 'refused' | null>(null);
	/** The search, the radius and the profile, folded once a place is chosen. */
	let settings = $state(false);
	/** The places of the account signed in; none for a visitor without one. */
	let account = $state<AccountPlace[]>([]);
	/** The places of the account's "My page": read at about 1 km too. */
	let accountKept = $state<AccountKept[]>([]);
	let accountNote = $state<'saveFailed' | null>(null);
	// The time of the page until the first tick in the browser, so that "until" stays right on a long visit.
	let tick = $state<number | null>(null);
	const now = $derived(tick ?? data.now);

	const round3 = (v: number) => Math.round(v * 1000) / 1000 + 0;

	/** The name of a place found by the search or followed by name; a click or a position has none. */
	let placeName = $state<string | null>(null);

	function address() {
		if (place) goto(placeHash(place, radiusKm, profile), { shallow: true, replace: true });
	}

	/** A place followed in this browser, else one of the account. */
	const knownAt = (at: Place) =>
		followed.find((p) => sameSpot(p, at)) ?? account.find((a) => sameKeptSpot(a, at));

	let heading = $state<HTMLElement>();
	let toolsBox = $state<HTMLElement>();
	/** The panel closes under the search or the button just used: the keyboard and a screen reader go on from the place's name.
	 *  A focus that has gone elsewhere meanwhile (a position may take 15 s) is left where it is. */
	async function toHeading() {
		const at = document.activeElement;
		if (at && at !== document.body && !toolsBox?.contains(at)) return;
		await settled();
		heading?.focus();
	}

	function choose(next: Place, name: string | null = null) {
		settings = false;
		place = { lat: round3(next.lat), lon: round3(next.lon) };
		const known = knownAt(place);
		placeName = name ?? known?.name ?? null;
		if (known) {
			radiusKm = known.radiusKm;
			profile = known.profile;
		}
		address();
	}

	function pickFollowed(f: FollowedPlace | AccountPlace) {
		place = { lat: f.lat, lon: f.lon };
		placeName = f.name;
		radiusKm = f.radiusKm;
		profile = f.profile;
		address();
	}

	/** A followed place keeps the radius and the profile chosen for it. */
	function keepSettings() {
		const at = place;
		const known = at ? followed.find((p) => sameSpot(p, at)) : undefined;
		if (known) save(follow(followed, { ...known, radiusKm, profile }));
	}

	function setRadius(km: number) {
		radiusKm = km;
		address();
		keepSettings();
	}

	function setProfile(next: Profile | null) {
		profile = next;
		address();
		keepSettings();
		// A place of the account keeps its profile there; its radius is the zone's, changed in the account only.
		if (inAccount && inAccount.profile !== next) void saveAccountProfile(inAccount, next);
	}

	const inAccount = $derived(place ? (account.find((a) => sameKeptSpot(a, place!)) ?? null) : null);

	async function loadAccount() {
		try {
			const response = await fetch('/account/places.json');
			if (!response.ok) return;
			const body = (await response.json()) as { places: AccountPlace[]; kept?: AccountKept[] };
			account = body.places;
			accountKept = body.kept ?? [];
			// A place opened by its address takes the name the account gives it.
			if (place && !placeName) placeName = knownAt(place)?.name ?? null;
		} catch {
			// Without the account's places, the page works as for any visitor.
		}
	}

	async function saveAccountProfile(at: AccountPlace, next: Profile | null) {
		accountNote = null;
		try {
			const response = await fetch('/account/places.json', {
				method: 'POST',
				headers: { 'content-type': 'application/json' },
				body: JSON.stringify({ id: at.id, profile: next })
			});
			if (!response.ok) throw new Error(String(response.status));
			account = account.map((a) => (a.id === at.id ? { ...a, profile: next } : a));
		} catch {
			accountNote = 'saveFailed';
		}
	}

	function save(list: FollowedPlace[]) {
		followed = list;
		followNote = writeFollowed(list) ? null : 'refused';
	}

	const isFollowed = $derived(!!place && followed.some((p) => sameSpot(p, place!)));

	function toggleFollow() {
		if (!place) return;
		if (isFollowed) {
			save(unfollow(followed, place));
			forgetForecasts(place, [...followed, ...account, ...accountKept]);
		} else if (followed.length >= MAX_FOLLOWED) followNote = 'full';
		else save(follow(followed, { lat: place.lat, lon: place.lon, radiusKm, name: shownName, profile }));
	}

	function readHash() {
		const read = parsePlace(location.hash);
		if (!read) return;
		// The cards' code, asked now with the place's data (PlaceState below), not after it.
		void lazyPlaceCard.load();
		if (!place || place.lat !== read.lat || place.lon !== read.lon) {
			const searched = page.state.searchedPlace;
			placeName = knownAt(read)?.name ?? (searched?.hash === location.hash ? searched.label : null);
		}
		place = { lat: read.lat, lon: read.lon };
		if (read.radiusKm && RADII.includes(read.radiusKm)) radiusKm = read.radiusKm;
		profile = asProfile(read.profile);
	}

	function locateMe() {
		if (!('geolocation' in navigator)) {
			locate = 'unsupported';
			return;
		}
		locate = 'busy';
		navigator.geolocation.getCurrentPosition(
			(position) => {
				locate = 'idle';
				void toHeading();
				choose({ lat: position.coords.latitude, lon: position.coords.longitude });
			},
			() => (locate = 'denied'),
			{
				enableHighAccuracy: false,
				timeout: 15_000,
				maximumAge: 600_000
			}
		);
	}

	onMount(() => {
		// The page's code runs: the room kept for a place from the first paint (src/app.html) is given back first, whatever
		// follows; the place's own room comes with the address read below, in the same frame.
		delete document.documentElement.dataset.nearPlace;
		followed = readFollowed();
		readHash();
		if (data.accounts) void loadAccount();
		window.addEventListener('hashchange', readHash);
		const clock = setInterval(() => (tick = Math.floor(Date.now() / 1000)), 60_000);
		tick = Math.floor(Date.now() / 1000);
		return () => {
			window.removeEventListener('hashchange', readHash);
			clearInterval(clock);
		};
	});

	// The place's own state: its warnings, hazards, weather, tide and surf spots, loaded as the place changes (the same
	// state "my page" makes for each of its places).
	const hazards = new HazardsReading(() => data);
	const s = new PlaceState(() => ({
		place,
		radiusKm,
		profile,
		lang,
		now,
		hazards: hazards.items,
		hazardsAttribution: hazards.attribution,
		hazardsDisclaimer: hazards.disclaimer,
		hazardsFailed: hazards.failed,
		hazardsOldSince: hazards.oldSince,
		served: data.served,
		uncovered: data.uncovered,
		// A place kept in this browser or in the account: read at about 1 km, its rain of the hour every 5 minutes.
		fine: place != null && (knownAt(place) != null || accountKept.some((k) => sameKeptSpot(k, place!)))
	}));
	// A place without a name (a position, a link, a click) is named as the app names it.
	const namer = new PlaceNamer(
		() => (placeName ? null : place),
		() => lang
	);
	const shownName = $derived(placeName ?? namer.name);
	const { where } = $derived(placeFormat(lang));
	// The sentence comes with the warnings and the weather of the place: its line is kept while either is still read.
	const sentenceComing = $derived(
		s.official === 'loading' || s.weather == null || s.weather.status === 'loading'
	);
</script>

<Seo title={tr('near.title')} description={tr('near.description')} />

<div class="page near">
	{#snippet chip(f: FollowedPlace | AccountPlace)}
		<a
			class="chip"
			href={placeHash(f, f.radiusKm, f.profile)}
			aria-current={place && sameSpot(f, place) ? 'true' : undefined}
			onclick={(e) => {
				e.preventDefault();
				pickFollowed(f);
			}}>{f.name ?? where(f)}</a
		>
	{/snippet}
	{#snippet saidRoom()}
		<!-- The line of the sentence, kept for it until it comes. -->
		<div class="said" aria-hidden="true">
			<p class="sentence">
				<span class="bone text"></span><span class="rest"><span class="bone note"></span></span>
			</p>
			<p class="small"><span class="bone note"></span></p>
		</div>
	{/snippet}
	{#snippet tools()}
		<div class="tools" bind:this={toolsBox}>
			<div class="search">
				<PlaceSearch
					{lang}
					onpick={(p, label) => {
						void toHeading();
						choose(p, label);
					}}
				/>
			</div>
			<button type="button" class="btn quiet" onclick={locateMe} disabled={locate === 'busy'}>
				{locate === 'busy' ? tr('near.locating') : tr('near.locate')}
			</button>
			<label class="field">
				<span>{tr('near.radius')}</span>
				<select value={radiusKm} onchange={(e) => setRadius(Number(e.currentTarget.value))}>
					{#each RADII as r (r)}<option value={r}>{r} km</option>{/each}
				</select>
			</label>
			{#if place}
				<label class="field">
					<span>{tr('profile.label')}</span>
					<select value={profile ?? ''} onchange={(e) => setProfile(asProfile(e.currentTarget.value))}>
						<option value="">{tr('profile.none')}</option>
						{#each PROFILES as p (p)}<option value={p}>{tr(`profile.${p}` as Key)}</option>{/each}
					</select>
				</label>
			{/if}
		</div>
		{#if locate === 'denied'}
			<p class="note">{tr('near.denied')}</p>
		{:else if locate === 'unsupported'}
			<p class="note">{tr('near.unsupported')}</p>
		{/if}
	{/snippet}

	<header class="intro">
		<div class="title">
			<!-- The place's name once there is one: "Near me" only while none is chosen. -->
			<h1 bind:this={heading} tabindex="-1">
				<span class="name">{place ? (shownName ?? where(place)) : tr('near.title')}</span>
			</h1>
			<!-- A zone of the account is followed already: following it in the browser too would show it twice. -->
			{#if place && (!inAccount || isFollowed)}
				<button type="button" class="btn quiet" aria-pressed={isFollowed} onclick={toggleFollow}>
					{isFollowed ? tr('near.unfollow') : tr('near.follow')}
				</button>
			{/if}
		</div>
		{#if data.apiDown && hazards.failed}<p class="note">{tr('error.api')}</p>{/if}
		{#if place}
			{#if s.sentence.length}
				<div class="said">
					<p class="sentence">
						{s.sentence[0]}
						{#if s.sentence.length > 1}<span class="rest">{s.sentence.slice(1).join(' ')}</span
							>{:else if sentenceComing}<span class="rest" aria-hidden="true"
								><span class="bone note"></span></span
							>{/if}
					</p>
					<p class="muted small">{tr('near.sentenceNote')}</p>
					<FogLine {lang} weather={s.w} place={s.place} />
				</div>
			{:else if sentenceComing}
				{@render saidRoom()}
			{/if}
			{#if followNote === 'full'}
				<p class="note">{tr('near.followFull', { n: MAX_FOLLOWED })}</p>
			{:else if followNote === 'refused'}
				<p class="note">{tr('near.followRefused')}</p>
			{/if}
			{#if inAccount}
				<p class="muted small">
					{tr('near.accountHere')}
					<a href="/account#zones">{tr('near.manage')}</a>
				</p>
			{/if}
			{#if accountNote === 'saveFailed'}<p class="note">{tr('near.profileSaveFailed')}</p>{/if}
		{:else}
			<div class="coming">{@render saidRoom()}</div>
		{/if}
	</header>

	{#if followed.length || account.length}
		<nav class="followed" aria-label={tr('near.followed')}>
			<span class="small muted">{tr('near.followed')}</span>
			{#if account.length}
				<span class="group small">{tr('near.inAccount')}</span>
				{#each account as a (a.id)}{@render chip(a)}{/each}
				{#if followed.length}<span class="group small">{tr('near.inBrowser')}</span>{/if}
			{/if}
			{#each followed as f (`${f.lat},${f.lon}`)}{@render chip(f)}{/each}
		</nav>
	{/if}

	<!-- Before a place is chosen, how to choose it is the page; then it is one line. -->
	{#if place}
		<details class="fold settings" bind:open={settings}>
			<summary>
				<span class="label">{tr('near.change')}</span>
				<span class="muted small"
					>{radiusKm} km{#if profile}&nbsp;· {tr(`profile.${profile}` as Key)}{/if}</span
				>
			</summary>
			<div class="inner">
				{@render tools()}
				<div class="about small">
					<p>{tr(`profile.about.${profile ?? 'none'}` as Key)}</p>
					<p class="muted">{tr('profile.rule')}</p>
				</div>
			</div>
		</details>
	{:else}
		<div class="first">{@render tools()}</div>
		<div class="coming" aria-hidden="true"><span class="bone line"></span></div>
	{/if}

	<div class="layout">
		<div class="main">
			{#if place}
				<PlaceSummary {lang} state={s} card={lazyPlaceCard} opened={page.url.searchParams.get('open')} />
			{:else}
				<p class="card choose">{tr('near.choose')}</p>
				<!-- Opened with a place in its address, the page is marked by src/app.html before its first paint: the room of the
				     place's sentence and rows stands here until its code has read the address, so that the map and what follows do
				     not move then. Never shown otherwise. -->
				<div class="coming" aria-hidden="true">
					<PlaceSummary {lang} state={null} card={lazyPlaceCard} />
				</div>
			{/if}
		</div>

		<aside class="side">
			<div class="map">
				<MapView
					{lang}
					zones={s.zones}
					hazards={s.near.map((h) => h.hazard)}
					frame={s.frame}
					place={s.mapPlace}
					onpick={choose}
					label={tr('near.title')}
				/>
			</div>
			<p class="muted small">{tr('near.pickHint')}</p>
			{#if place}
				{#if data.accounts && !inAccount}
					<p class="small">
						<a href="/account/zones/new{placeHash(place, radiusKm, profile)}" rel="nofollow"
							>{tr('zones.watchHere', { km: radiusKm })}</a
						>
					</p>
					<p class="small">
						<a href="/me/places{placeHash(place, radiusKm, profile)}" rel="nofollow">{tr('me.addHere')}</a>
					</p>
				{/if}
			{/if}
		</aside>
	</div>

	<details class="fold">
		<summary><span class="label">{tr('near.privacyTitle')}</span></summary>
		<div class="inner small">
			<p>{tr('near.privacy')}</p>
			<p>{tr('near.followedNote')}</p>
		</div>
	</details>

	{#if place}
		<!-- The credits of what the page shows: the warnings found here, the hazards around, the weather, the tide. -->
		<Credits {lang} credits={s.credits} />
	{/if}
</div>

<style>
	/* Wider than the reading pages: the rows and the map side by side. */
	.page.near {
		max-width: 1120px;
		gap: 16px;
	}
	.intro {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.title {
		display: flex;
		gap: 10px 14px;
		align-items: center;
		justify-content: space-between;
	}
	h1 {
		min-width: 0;
		overflow-wrap: anywhere;
	}
	.title .btn {
		flex: none;
	}
	/* A phone whose text is twice as large: the name keeps its words whole, the button goes under it. */
	@media (max-width: 280px) {
		.title {
			flex-wrap: wrap;
		}
	}
	.near .btn {
		min-height: 44px;
	}
	.followed {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		align-items: center;
	}
	.followed .group {
		font-weight: 600;
		margin-left: 4px;
	}
	.followed .chip {
		min-height: 44px;
		padding-inline: 14px;
	}
	.followed .chip[aria-current='true'] {
		background: var(--accent-soft);
		border-color: var(--accent);
		color: var(--accent);
	}
	/* What stays at hand without taking the page: the place, the radius and the profile, and what is said of privacy. */
	.fold {
		border-block: 1px solid var(--line);
	}
	.fold > summary {
		display: flex;
		gap: 12px;
		align-items: center;
		min-height: 44px;
		cursor: pointer;
		list-style: none;
		font-size: 14px;
	}
	.fold > summary::-webkit-details-marker {
		display: none;
	}
	.fold > summary .label {
		margin-right: auto;
		color: var(--accent);
	}
	.fold > summary::after {
		content: '›';
		width: 10px;
		color: var(--accent);
		font-size: 20px;
		line-height: 1;
	}
	.fold[open] > summary::after {
		transform: rotate(90deg);
	}
	.fold .inner {
		display: flex;
		flex-direction: column;
		gap: 10px;
		padding: 4px 0 16px;
	}
	.tools {
		display: flex;
		flex-wrap: wrap;
		gap: 10px 14px;
		align-items: flex-end;
	}
	.tools .search {
		flex: 1 1 280px;
		max-width: 460px;
		min-width: 0;
	}
	.field {
		display: flex;
		gap: 8px;
		align-items: center;
		font-size: 14px;
	}
	.field select {
		font: inherit;
		min-height: 44px;
		padding: 6px 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		color: var(--ink);
	}
	.layout {
		display: grid;
		gap: 20px;
		align-items: start;
	}
	/* The room of a place opened by its address: shown from the first paint, when src/app.html marks the page, until the page
	   has read the address (onMount); what invites to choose a place stands in its stead otherwise. */
	.coming {
		display: none;
	}
	:global(html[data-near-place]) .coming {
		display: contents;
	}
	:global(html[data-near-place]) :is(.choose, .first) {
		display: none;
	}
	:global(html[data-near-place]) .name {
		visibility: hidden;
	}
	.bone {
		display: inline-block;
		vertical-align: middle;
		height: 1em;
		border-radius: 4px;
		background: var(--line);
	}
	.bone.text {
		width: 70%;
	}
	.bone.note {
		width: 50%;
	}
	/* The size of the folded line of the settings. */
	.bone.line {
		display: block;
		height: 46px;
	}
	/* The size of the button to follow the place. */
	:global(html[data-near-place]) .title {
		min-height: 44px;
	}
	@media (min-width: 960px) {
		.layout {
			grid-template-columns: minmax(0, 1fr) 360px;
		}
		.side {
			position: sticky;
			/* Under the sticky header of the site. */
			top: calc(var(--site-top, 0px) + 12px);
		}
	}
	.main,
	.side {
		display: flex;
		flex-direction: column;
		gap: 14px;
		min-width: 0;
	}
	.said {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.sentence {
		font-family: var(--font-display);
		font-weight: 600;
		font-size: clamp(20px, 2.6vw, 25px);
		line-height: 1.25;
		text-wrap: pretty;
	}
	.sentence .rest {
		display: block;
		font-family: var(--font-body);
		font-weight: 400;
		font-size: 16px;
		line-height: 1.5;
	}
	.map {
		height: 300px;
		border: 1px solid var(--line);
		border-radius: 12px;
		overflow: hidden;
	}
	.about {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
</style>
