<script lang="ts">
	// The mountain view: the ski areas the snow model of Météo-France covers, each with the snow the model gives at its foot and top.
	// First the nearest ones to the place in the address, else to the first place this browser follows; without a place, those
	// with the most snow; or all of them by massif. The date of the model is said above the list: it can be days old.
	import { onMount } from 'svelte';
	import Credits from '#lib/components/Credits.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import OrderedList from '#lib/components/OrderedList.svelte';
	import { FOLLOWED_EVENT } from '#lib/followed.js';
	import { firstOfMonth, number } from '#lib/format.js';
	import { translator } from '#lib/i18n.js';
	import { LOCALE } from '#lib/langRules.js';
	import { flatAreas, mostSnowFirst } from '#lib/mountain.js';
	import { nearestFirst, ofPlace, orderInForce } from '#lib/nearestFirst.js';
	import { PlaceList } from '#lib/placeList.svelte.js';
	import { snowDepths } from '#lib/skiAreas.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	type Order = 'near' | 'snow' | 'az';
	// The place of the address (a followed place chosen in the ribbon puts it there), else the first place followed.
	const list = new PlaceList<Order>('ski-areas');
	const place = $derived(list.place);
	onMount(() => {
		const read = () => list.followed();
		addEventListener(FOLLOWED_EVENT, read);
		addEventListener('storage', read);
		return () => {
			removeEventListener(FOLLOWED_EVENT, read);
			removeEventListener('storage', read);
		};
	});

	const order = $derived<Order>(orderInForce(list.order, place != null, 'snow'));
	const areas = $derived(flatAreas(data.massifs));
	// The distance is said in every order once a place is known, as on the sea page.
	const placed = $derived<((typeof areas)[number] & { km?: number })[]>(
		place ? nearestFirst(areas, place) : areas
	);
	const kmOf = $derived(new Map(placed.map((a) => [a.id, a.km])));
	const listed = $derived(order === 'snow' ? mostSnowFirst(placed) : placed);
	const orders = $derived<{ id: Order; label: string }[]>([
		...(place
			? [
					{
						id: 'near' as const,
						label: tr('nearest.near', {
							of: place.name ? ofPlace(lang, place.name) : tr('nearest.yourPlace')
						})
					}
				]
			: []),
		{ id: 'snow', label: tr('mountain.bySnow') },
		{ id: 'az', label: tr('mountain.byName') }
	]);
	const countSaid = (shown: number, total: number) =>
		order === 'az'
			? tr('mountain.countAll.az', { total })
			: tr(`mountain.${shown < total ? 'count' : 'countAll'}.${order}`, { shown, total });
	const km = (v: number) => `${number(lang, v, v < 10 ? 1 : 0)}\u00a0km`;

	const modelDate = $derived(
		data.modelDate
			? firstOfMonth(
					lang,
					new Intl.DateTimeFormat(LOCALE[lang], {
						day: 'numeric',
						month: 'long',
						year: 'numeric',
						timeZone: 'UTC'
					}).format(new Date(`${data.modelDate}T12:00:00Z`))
				)
			: null
	);
	// The snow from the foot to the top; one known depth alone, named; nothing when neither is known.
	const depth = (a: { footDepthCm: number | null; topDepthCm: number | null }) => snowDepths(lang, a);
</script>

<Seo title={tr('mountain.title')} description={tr('mountain.lead')} noindex={data.failed} />

<div class="page">
	<div class="lead">
		<h1>{tr('mountain.title')}</h1>
		<p class="muted">{tr('mountain.lead')}</p>
		<p class="note">{tr('ski.disclaimer')}</p>
	</div>

	{#if data.failed}
		<p class="muted">{tr('mountain.failed')}</p>
	{:else}
		<OrderedList
			{lang}
			title={tr('mountain.list')}
			ordersLabel={tr('mountain.orders')}
			{orders}
			{order}
			onorder={(next) => list.choose(next)}
			bind:unfolded={list.unfolded}
			items={listed}
			id={(a) => a.id}
			folds={order !== 'az'}
			count={countSaid}
			groups={order === 'az' ? massifs : undefined}
		>
			{#snippet note()}
				{#if modelDate}<p class="muted small">
						{tr(data.modelStopped ? 'mountain.modelListStopped' : 'mountain.modelList', { date: modelDate })}
					</p>{/if}
			{/snippet}
			{#snippet row(a)}
				<div class="row">
					<a href="/mountain/{encodeURIComponent(a.id)}">{a.name}</a>
					<span class="data end">{depth(a)}</span>
					<span class="muted small">{a.massif}</span>
					{#if a.km != null}<span class="muted small end">{km(a.km)}</span>{/if}
				</div>
			{/snippet}
		</OrderedList>
		{#if modelDate}<p class="muted small">
				{tr(data.modelStopped ? 'mountain.modelListStopped' : 'mountain.modelList', { date: modelDate })}
			</p>{/if}
	{/if}
	<Credits {lang} credits={[data.attribution]} />
</div>

{#snippet massifs()}
	<div class="massifs">
		{#each data.massifs as g, i (g.name)}
			<section aria-labelledby="massif-{i}">
				<h3 class="eyebrow" id="massif-{i}">{g.name}</h3>
				<ul>
					{#each g.areas as a (a.id)}
						{@const away = kmOf.get(a.id)}
						<li class="row">
							<a href="/mountain/{encodeURIComponent(a.id)}">{a.name}</a>
							<span class="data muted end">{depth(a)}</span>
							{#if away != null}<span class="muted small end away">{km(away)}</span>{/if}
						</li>
					{/each}
				</ul>
			</section>
		{/each}
	</div>
{/snippet}

<style>
	.page {
		max-width: 1320px;
		--row-min: 320px;
	}
	.lead {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.note {
		background: color-mix(in srgb, var(--figure) 10%, var(--surface));
		border-radius: var(--radius);
		padding: 8px 12px;
		font-size: 14px;
	}
	/* One area: its name is the link and the whole row its target. */
	.row {
		position: relative;
		display: grid;
		grid-template-columns: minmax(0, 1fr) auto;
		align-items: baseline;
		align-content: center;
		gap: 0 12px;
		min-height: 44px;
		padding: 8px 12px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
	}
	.row:hover {
		border-color: var(--accent);
	}
	.row a {
		color: inherit;
		font-weight: 600;
		text-decoration: none;
	}
	.row a::after {
		content: '';
		position: absolute;
		inset: 0;
	}
	.row .end {
		text-align: right;
		white-space: nowrap;
	}
	.row .away {
		grid-column: 2;
	}
	.massifs {
		columns: 3 280px;
		column-gap: 24px;
		margin-top: 14px;
	}
	.massifs section {
		break-inside: avoid;
		margin-bottom: 18px;
	}
	.massifs h3 {
		margin: 0 0 2px;
	}
	.massifs ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}
	.massifs .row {
		border-width: 0 0 1px;
		border-radius: 0;
		background: none;
		padding: 4px 0;
	}
</style>
