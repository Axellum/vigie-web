<script lang="ts">
	// The beaches of a commune: a map to touch, the same beaches in a list, and the card of the one chosen, which has an address of its
	// own (`#la-graviere-0480`) so that the way back of the phone closes it. Without a script or without the map, the list stays, each beach a
	// link to its page. A catalogue and a weather, never a leave to bathe: the page says so.
	import { onMount, tick } from 'svelte';
	import { afterNavigate, goto } from '$app/navigation';
	import { page } from '$app/state';
	import BeachesMap from '#lib/components/BeachesMap.svelte';
	import Credits from '#lib/components/Credits.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import { beachWater } from '#lib/beachFacts.js';
	import { distanceKm } from '#lib/near.js';
	import { minuteClock } from '#lib/nowClock.svelte.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { pillLine, tideMark } from '#lib/placeMarks.js';
	import BeachSheet from '#lib/sea/BeachSheet.svelte';
	import {
		communeText,
		namesText,
		ofCommune,
		qualityText,
		slotText,
		surfAnswer,
		type CommuneKey
	} from '#lib/sea/communes-text.js';
	import { byExposure, freshWeather, SAME_SEA_KM, type CommuneBeach } from '#lib/sea/communes.js';
	import { placesText } from '#lib/sea/places-text.js';
	import { seaText } from '#lib/sea/text.js';
	import { placeBand, type TownPill } from '#lib/townMarkers.js';
	import type { PointWeather } from '#lib/types.js';

	import type { PageData } from './$types';

	let { data }: { data: PageData } = $props();
	const lang = $derived(data.lang);
	const t = (key: CommuneKey, vars: Record<string, string | number> = {}) => communeText(lang, key, vars);
	const f = $derived(placeFormat(lang));
	const commune = $derived(data.commune);
	const beaches = $derived<CommuneBeach[]>(data.beaches);
	const groups = $derived(byExposure(beaches));
	const quality = $derived(qualityText(lang, beaches));
	const about = $derived({
		of: ofCommune(lang, commune.name),
		department: commune.department,
		count: beaches.length
	});
	const now = $derived(minuteClock.now);

	// --- the sea: one reading for the whole page ------------------------------------------------------------------------------
	/** A page kept open reads the sea again: waves of the morning are not those of the evening. */
	const SEA_AGAIN_S = 3600;
	/** Without a network, as on a computer that wakes up, the sea is tried again sooner. Not after an answer: the server counts its readings. */
	const SEA_RETRY_MS = 60_000;
	let offline = $state(0);
	let sea = $state<PointWeather | 'loading' | null>('loading');
	let seaFor: string | null = null;
	const opened = Math.floor(Date.now() / 1000);
	const turn = $derived(Math.floor((now - opened) / SEA_AGAIN_S));
	const seaAt = $derived(beaches.find((b) => b.id === data.sea) ?? null);
	$effect(() => {
		const at = seaAt;
		void turn;
		void offline;
		// Read again at the same place, the last values stay until the answer, which takes them away when it fails.
		if (seaFor !== (at?.id ?? null) || !at) sea = at ? 'loading' : null;
		seaFor = at?.id ?? null;
		if (!at) return;
		let gone = false;
		let retry: ReturnType<typeof setTimeout> | undefined;
		const round = (v: number) => (Math.round(v * 20) / 20).toFixed(2);
		fetch(`/data/point.json?lat=${round(at.lat)}&lon=${round(at.lon)}&marine=1`, {
			signal: AbortSignal.timeout(20_000)
		})
			.then((r) => (r.ok ? (r.json() as Promise<PointWeather>) : null))
			.then((w) => !gone && (sea = w))
			.catch((e) => {
				if (gone) return;
				sea = null;
				if (e instanceof TypeError) retry = setTimeout(() => offline++, SEA_RETRY_MS);
			});
		return () => {
			gone = true;
			clearTimeout(retry);
		};
	});
	const seaOf = (b: CommuneBeach) =>
		b.exposure === 'open' && seaAt && distanceKm(b, seaAt) <= SAME_SEA_KM ? sea : null;
	const waves = (b: CommuneBeach): string | null => {
		const s = seaOf(b);
		if (!s || s === 'loading') return null;
		return beachWater(lang, s, now, true).find((w) => w.key === 'waves')?.value ?? null;
	};

	// --- what a row and a pill show -------------------------------------------------------------------------------------------
	const tideOf = (b: CommuneBeach) => tideMark(b.turns ?? undefined, now);
	const lineOf = (b: CommuneBeach): string => {
		const wave = waves(b);
		const wind = freshWeather(b, now)?.windKmh;
		return [
			wave ? t('wavesShort', { waves: wave }) : null,
			b.surf ? slotText(lang, { ...b.surf, slot: null }) : null,
			!wave && !b.surf && wind != null ? t('windShort', { wind: f.wind(wind) }) : null
		]
			.filter(Boolean)
			.join(' · ');
	};
	const pills = $derived(
		groups
			.flatMap((g) => g.beaches)
			.map((b): TownPill => {
				const tide = tideOf(b);
				return {
					id: b.id,
					name: b.name,
					raw: '',
					lat: b.lat,
					lon: b.lon,
					kind: 'beach',
					bare: true,
					reading: freshWeather(b, now)?.reading ?? null,
					tide,
					line: pillLine(lang, { lat: b.lat, lon: b.lon, tide }),
					label: t('openCard', { name: b.name }),
					open: b.id === current
				};
			})
	);

	// --- the card, by the address of the page ---------------------------------------------------------------------------------
	let current = $state<string | null>(null);
	const chosen = $derived(beaches.find((b) => b.id === current) ?? null);
	/** Opened from this page: the way back leads to the page without its card. */
	let pushed = false;
	let from: 'list' | 'map' = 'map';
	let scroll = 0;
	let sheetHeight = $state(0);
	let narrow = $state(false);
	let mapFailed = $state(false);
	let mapBox = $state<HTMLElement>();
	let list = $state<HTMLElement>();
	let board = $state<HTMLElement>();

	onMount(() => {
		const query = matchMedia('(max-width: 899px)');
		const read = () => (narrow = query.matches);
		read();
		query.addEventListener('change', read);
		return () => query.removeEventListener('change', read);
	});

	async function show(id: string | null) {
		const before = current;
		if (before === id) return;
		if (before === null) scroll = window.scrollY;
		current = id;
		await tick();
		if (id) {
			// On a phone the card covers the bottom of the screen: the map comes above it, whatever the place of the list.
			if (narrow && mapBox && !mapFailed)
				window.scrollTo({ top: mapBox.getBoundingClientRect().top + window.scrollY - headerHeight() });
			else if (!narrow && board) {
				// On a computer the card takes the place of the list: from the bottom of a long list, its top would be above the screen.
				const top = board.getBoundingClientRect().top - headerHeight();
				if (top < 0) window.scrollTo({ top: top + window.scrollY });
			}
			return;
		}
		window.scrollTo({ top: scroll });
		const back =
			from === 'list'
				? list?.querySelector<HTMLElement>(`[data-beach="${before}"]`)
				: [...(mapBox?.querySelectorAll<HTMLElement>('button.vigie-town') ?? [])].find(
						(el) => el.dataset.town === beaches.find((b) => b.id === before)?.name
					);
		(back ?? list?.querySelector<HTMLElement>(`[data-beach="${before}"]`))?.focus({ preventScroll: true });
	}
	const headerHeight = () =>
		parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--site-top')) || 0;

	afterNavigate((navigation) => {
		if (navigation.type === 'enter') pushed = false;
		// The slugs are plain letters: nothing to decode, and a hash that is none of them opens nothing.
		const slug = location.hash.slice(1);
		void show(beaches.find((b) => b.slug === slug)?.id ?? null);
	});

	function open(id: string, where: 'list' | 'map') {
		const beach = beaches.find((b) => b.id === id);
		if (!beach || id === current) return;
		if (current === null) from = where;
		const replace = current !== null;
		if (!replace) pushed = true;
		void goto(`#${beach.slug}`, { reset: false, replace });
	}
	function close() {
		if (current === null) return;
		if (pushed) {
			pushed = false;
			history.back();
		} else void goto(page.url.pathname + page.url.search, { reset: false, replace: true });
	}
	/** A plain click opens the card; with a key held, or without a script, the link leads to the page of the beach. */
	function onrow(event: MouseEvent, id: string) {
		if (
			event.defaultPrevented ||
			event.button ||
			event.metaKey ||
			event.ctrlKey ||
			event.shiftKey ||
			event.altKey
		)
			return;
		event.preventDefault();
		open(id, 'list');
	}
</script>

<svelte:window onkeydown={(e) => e.key === 'Escape' && close()} />

<Seo
	title={t('head', about)}
	description={t('meta', { ...about, names: namesText(beaches), quality: quality ?? '' }).trim()}
/>

<div class="page" class:opened={chosen}>
	<header class="intro">
		<p class="above">{t('above', about)}</p>
		<h1>{t('title', about)}</h1>
		{#if data.surf}<p class="answer">{surfAnswer(lang, data.surf)}</p>{/if}
		{#if data.surfStale}<p class="note small">{seaText(lang, 'stale')}</p>{/if}
		{#if quality}<p class="muted">{quality}</p>{/if}
	</header>

	<div class="board" bind:this={board}>
		<div class="left">
			<div class="map" class:failed={mapFailed} bind:this={mapBox}>
				{#if mapFailed}
					<p class="note" role="status">{t('mapFailed')}</p>
				{:else}
					<BeachesMap
						{lang}
						label={t('map', about)}
						all={t('mapAll')}
						{pills}
						selected={current}
						room={{ bottom: narrow && chosen ? sheetHeight : 0 }}
						onpick={(id) => open(id, 'map')}
						onfail={() => (mapFailed = true)}
					/>
				{/if}
			</div>
			<p class="muted small">{t('legend')}</p>
		</div>

		<div class="side">
			{#if chosen}
				<BeachSheet
					{lang}
					beach={chosen}
					{now}
					sea={seaOf(chosen)}
					coefficients={data.coefficients}
					credits={data.credits}
					bind:height={sheetHeight}
					onclose={close}
				/>
			{/if}
			<section class="list" aria-labelledby="beaches-title" bind:this={list}>
				<h2 id="beaches-title">{t('list', about)}</h2>
				{#each groups as group (group.exposure)}
					<h3>
						{t(
							group.exposure
								? `group.${group.exposure}`
								: groups.length > 1
									? 'group.others'
									: 'group.unknown'
						)}<span>{t('water')}</span>
					</h3>
					<ul>
						{#each group.beaches as beach (beach.id)}
							{@const line = lineOf(beach)}
							<li>
								<a
									class="row"
									href="/sea/places/{beach.id}"
									data-beach={beach.id}
									aria-current={beach.id === current ? 'true' : undefined}
									onclick={(e) => onrow(e, beach.id)}
								>
									<span class="vigie-town band" data-place-kind="beach" aria-hidden="true"
										>{@html placeBand('beach', { tide: tideOf(beach) })}</span
									>
									<span class="name"
										><b>{beach.name}</b>{#if line}<small>{line}</small>{/if}</span
									>
									<span class="q q-{beach.quality ?? 'unclassified'}"
										>{beach.quality && beach.quality !== 'unclassified'
											? placesText(lang, `quality.${beach.quality}`)
											: t('noClass')}</span
									>
									<svg class="chev" viewBox="0 0 9 14" aria-hidden="true"
										><path d="M1.5 1.5 7 7l-5.5 5.5" /></svg
									>
								</a>
							</li>
						{/each}
					</ul>
				{/each}
				{#if data.ports.length}
					<h3>{t('ports')}</h3>
					<ul>
						{#each data.ports as port (port.id)}
							<li>
								<a class="row port" href="/sea/places/{port.id}">
									<span class="anchor" aria-hidden="true"
										><svg viewBox="0 0 24 24"
											><circle cx="12" cy="5" r="2" /><path
												d="M12 7v13M8 10.5h8M4.5 14c.5 4 4 6 7.5 6s7-2 7.5-6"
											/></svg
										></span
									>
									<span class="name"><b>{port.name}</b></span>
									<svg class="chev" viewBox="0 0 9 14" aria-hidden="true"
										><path d="M1.5 1.5 7 7l-5.5 5.5" /></svg
									>
								</a>
							</li>
						{/each}
					</ul>
				{/if}
			</section>
		</div>
	</div>

	<footer>
		<p class="note">{t('safety')}</p>
		<p class="small">{t('qualityNote')}</p>
		<p class="small"><a href="/sea/places">{t('places')}</a></p>
		<Credits
			{lang}
			credits={[
				...Object.values(data.credits),
				beaches.some(waves) && sea && sea !== 'loading' ? sea.marine?.attribution : null
			]}
		/>
	</footer>
</div>

<style>
	.page {
		display: flex;
		flex-direction: column;
		gap: 14px;
		min-width: 0;
	}
	.intro {
		display: grid;
		gap: 4px;
	}
	.intro p,
	.left p,
	footer p {
		margin: 0;
	}
	h1 {
		margin: 0;
	}
	.above {
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	.answer {
		font-weight: 600;
		font-size: 16px;
	}
	.board {
		display: grid;
		gap: 14px;
	}
	.left {
		display: grid;
		gap: 8px;
		align-content: start;
		min-width: 0;
	}
	.map {
		height: min(592px, 60dvh);
		overflow: hidden;
		border: 1px solid var(--line);
		border-radius: 16px;
	}
	.map.failed {
		height: auto;
		padding: 14px;
	}
	.list {
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: 16px;
		overflow: hidden;
	}
	.list h2 {
		margin: 0;
		padding: 14px 14px 4px;
	}
	.list h3 {
		display: flex;
		justify-content: space-between;
		gap: 8px;
		margin: 0;
		padding: 12px 14px 6px;
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}
	.row {
		display: grid;
		grid-template-columns: 44px minmax(0, 1fr) auto 9px;
		align-items: center;
		gap: 12px;
		min-height: 58px;
		box-sizing: border-box;
		padding: 8px 14px;
		border-top: 1px solid var(--line);
		color: inherit;
		text-decoration: none;
	}
	.row.port {
		grid-template-columns: 44px minmax(0, 1fr) 9px;
	}
	.row:hover,
	.row[aria-current] {
		background: var(--accent-soft);
	}
	.row:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: -2px;
	}
	.name b {
		display: block;
		font-weight: 600;
		overflow-wrap: anywhere;
	}
	.name small {
		color: var(--muted);
		font-size: 13px;
	}
	.band {
		display: block;
	}
	.band :global(.pm.pm) {
		width: 44px;
		height: 38px;
		padding: 0;
		border-radius: 10px;
	}
	.anchor {
		height: 38px;
		display: grid;
		place-items: center;
		border-radius: 10px;
		background: var(--figure-soft);
		color: var(--figure);
	}
	.anchor svg {
		width: 22px;
		height: 22px;
		fill: none;
		stroke: currentColor;
		stroke-width: 1.8;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.chev {
		width: 9px;
		height: 14px;
		fill: none;
		stroke: var(--muted);
		stroke-width: 2;
		stroke-linecap: round;
	}
	.q {
		font-weight: 600;
		font-size: 14px;
		white-space: nowrap;
	}
	.q::before {
		content: '';
		display: inline-block;
		width: 9px;
		height: 9px;
		margin-right: 5px;
		border-radius: 50%;
		background: var(--sev-none);
		vertical-align: 1px;
	}
	.q-excellent::before,
	.q-good::before {
		background: var(--sev-green);
	}
	.q-sufficient::before {
		background: var(--sev-yellow);
	}
	.q-poor::before {
		background: var(--sev-red);
	}
	footer {
		display: grid;
		gap: 6px;
	}
	/* Without a script there is no map to touch: the list alone, each beach a link to its page. */
	@media (scripting: none) {
		.left {
			display: none;
		}
	}
	/* A computer: the map beside the list, and the card in the place of the list. */
	@media (min-width: 900px) {
		.board {
			grid-template-columns: minmax(0, 1fr) 380px;
			align-items: start;
		}
		.left {
			position: sticky;
			top: calc(var(--site-top, 0px) + 12px);
		}
		.map {
			height: min(640px, 72dvh);
		}
		.opened .list {
			display: none;
		}
	}
</style>
