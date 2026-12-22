<script lang="ts">
	// The surf spots of the API on a map, each coloured by the rating of its current hour; then their list, which opens on the ten nearest
	// to the visitor's place (or the ten best rated without one), each with its rating now and its best slot of the next three days;
	// the others are one tap away. A spot opens its forecast.
	import { onDestroy, tick } from 'svelte';
	import type { FeatureCollection } from 'geojson';
	import { goto } from '$app/navigation';
	import Credits from '#lib/components/Credits.svelte';
	import MapView from '#lib/components/MapView.svelte';
	import OrderedList from '#lib/components/OrderedList.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import SurfSpotRow from '#lib/components/SurfSpotRow.svelte';
	import type { Box } from '#lib/geo.js';
	import { translator } from '#lib/i18n.js';
	import { ofPlace, orderInForce } from '#lib/nearestFirst.js';
	import { PlaceList } from '#lib/placeList.svelte.js';
	import { seaText } from '#lib/sea/text.js';
	import { band, orderSurf, surfText, type SurfOrder, type SurfSpotNow } from '#lib/surf.js';

	let { data } = $props();
	const lang = $derived(data.lang);

	// Without the overview, the plain list: no rating is made up.
	const spots: SurfSpotNow[] = $derived(
		data.overview?.spots ?? (data.spots?.spots ?? []).map((s) => ({ ...s, now: null, best: null }))
	);
	const features = $derived<FeatureCollection>({
		type: 'FeatureCollection',
		features: spots.map((s) => ({
			type: 'Feature',
			geometry: { type: 'Point', coordinates: [s.lon, s.lat] },
			properties: { id: s.id, name: s.name, q: band(s.now?.rating ?? null) ?? -1 }
		}))
	});
	const frame = $derived.by((): Box | null => {
		if (!spots.length) return null;
		const lats = spots.map((s) => s.lat);
		const lons = spots.map((s) => s.lon);
		return [Math.min(...lons), Math.min(...lats), Math.max(...lons), Math.max(...lats)];
	});

	// The list starts from a place (`PlaceList`): the one of the address, else the first followed one, or the visitor's position, asked
	// only on a click and kept in the browser.
	const list = new PlaceList<SurfOrder>('surf-spots');
	const me = $derived(list.place);
	const t = (key: string, vars: Record<string, string | number> = {}) => seaText(lang, key, vars);
	const tr = $derived(translator(lang));
	let locating = $state<'idle' | 'busy' | 'failed'>('idle');
	// A position may come 15 s later: once this page is left, it must not touch the address of another one.
	let left = false;
	onDestroy(() => (left = true));

	/** Another place, or none: the button pressed moves with its section, so the keyboard goes on from the order of the list. */
	async function setPlace(next: typeof me) {
		await list.set(next);
		await tick();
		document.querySelector<HTMLElement>('.surf-page .orders [aria-pressed="true"]')?.focus();
	}
	function locate() {
		if (!('geolocation' in navigator)) {
			locating = 'failed';
			return;
		}
		locating = 'busy';
		navigator.geolocation.getCurrentPosition(
			(p) => {
				if (left) return;
				locating = 'idle';
				list.order = null;
				void setPlace({ lat: p.coords.latitude, lon: p.coords.longitude, name: null, here: true });
			},
			() => (locating = 'failed'),
			{ enableHighAccuracy: false, timeout: 15_000, maximumAge: 600_000 }
		);
	}

	// The nearest spots first with a place, the best rated without one, until the visitor chooses; the plain list has no rating.
	const order = $derived<SurfOrder>(
		data.overview
			? orderInForce(list.order, me != null, 'best')
			: orderInForce(list.order === 'best' ? null : list.order, me != null, 'all')
	);
	const listed = $derived(orderSurf(spots, order, me));
	const orders = $derived<{ id: SurfOrder; label: string }[]>([
		...(me
			? [
					{
						id: 'near' as const,
						label: tr('nearest.near', {
							of: me.name ? ofPlace(lang, me.name) : tr(me.here ? 'nearest.myPosition' : 'nearest.yourPlace')
						})
					}
				]
			: []),
		...(data.overview ? [{ id: 'best' as const, label: t('order.best') }] : []),
		{ id: 'all', label: t('order.all') }
	]);
	const countSaid = (shown: number, total: number) => {
		const key = `${shown < total ? 'count' : 'countAll'}.${order}`;
		return order === 'best' ? surfText(lang, key, { shown, total }) : t(key, { shown, total });
	};
	const BANDS = [3, 2, 1, 0] as const;
</script>

<Seo title={surfText(lang, 'page')} description={surfText(lang, 'pageIntro')} />

<div class="page surf-page">
	<header class="intro">
		<h1>{surfText(lang, 'page')}</h1>
		<p class="muted">{surfText(lang, 'pageIntro')}</p>
		<p class="note">{surfText(lang, 'safety')}</p>
	</header>

	{#if spots.length}
		<section class="block">
			<h2>{surfText(lang, 'map')}</h2>
			<div class="map">
				<MapView
					{lang}
					spots={features}
					{frame}
					label={surfText(lang, 'map')}
					onselect={(s) => {
						if (s.kind === 'spot') goto(`/surf/${s.id}`);
					}}
				/>
			</div>
			{#if data.overview}
				<ul class="legend">
					{#each BANDS as q (q)}
						<li><span class="swatch surf-q{q}"></span>{surfText(lang, `band.${q}`)}</li>
					{/each}
					<li><span class="swatch surf-qn"></span>{surfText(lang, 'band.none')}</li>
				</ul>
				<p class="muted small">{surfText(lang, 'mapNote')}</p>
				{#if data.overview.stale}<p class="muted small">{surfText(lang, 'staleNote')}</p>{/if}
			{/if}
		</section>

		<div class="block">
			{#if !me}{@render where()}{/if}
			<OrderedList
				{lang}
				title={t('spots')}
				ordersLabel={t('orders')}
				{orders}
				{order}
				onorder={(next) => list.choose(next)}
				bind:unfolded={list.unfolded}
				items={listed}
				id={(s) => s.id}
				folds={order !== 'all'}
				count={countSaid}
			>
				{#snippet row(s)}<SurfSpotRow {lang} spot={s} km={s.km} />{/snippet}
			</OrderedList>
			{#if me}{@render where()}{/if}
			<p class="muted small">{surfText(lang, 'spotsNote')}</p>
		</div>
	{:else}
		<p class="note">{surfText(lang, 'unavailable')}</p>
	{/if}

	<Credits {lang} credits={[data.overview?.attribution ?? data.spots?.attribution]} />
</div>

{#snippet where()}
	<section class="where" aria-label={t('place', { place: '' })}>
		{#if me}
			<p class="small">
				<b>{t('place', { place: me.name ?? t(me.here ? 'myPosition' : 'yourPlace') })}</b> ·
				<button type="button" class="link" onclick={() => setPlace(null)}>{t('stopLocate')}</button>
			</p>
		{:else}
			<p class="muted small">{t('nobody')}</p>
		{/if}
		<p>
			<button type="button" class="btn quiet" onclick={locate} disabled={locating === 'busy'}
				>{t(locating === 'busy' ? 'locating' : 'locate')}</button
			>
			{#if locating === 'failed'}<span class="muted small">{t('locateFailed')}</span>{/if}
		</p>
		<p class="muted small">{t('locateNote')}</p>
	</section>
{/snippet}

<style>
	.page {
		display: flex;
		flex-direction: column;
		gap: 18px;
		min-width: 0;
	}
	.intro h1 {
		margin: 0 0 4px;
	}
	.block h2 {
		margin: 0 0 8px;
	}
	.map {
		height: min(70vh, 560px);
		border-radius: var(--radius);
		overflow: hidden;
		margin-bottom: 8px;
	}
	.legend {
		list-style: none;
		margin: 0 0 6px;
		padding: 0;
		display: flex;
		flex-wrap: wrap;
		gap: 6px 16px;
		font-size: 14px;
	}
	.legend li {
		display: flex;
		align-items: center;
		gap: 6px;
	}
	.swatch {
		width: 14px;
		height: 14px;
		border-radius: 50%;
		flex: none;
		box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--ink) 25%, transparent);
	}
	.where p {
		margin: 4px 0;
	}
	.where .btn {
		min-height: 44px;
	}
	.link {
		font: inherit;
		background: none;
		border: 0;
		min-height: 44px;
		padding: 0;
		color: var(--accent);
		text-decoration: underline;
		cursor: pointer;
	}
</style>
