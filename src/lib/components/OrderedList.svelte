<script lang="ts" generics="T, O extends string">
	// A list that opens on what is near the visitor's place: its orders as buttons, its title with how many rows are shown and in
	// what order (said to screen readers when it changes), its first rows, and the others one tap away. The server writes every
	// row, so a search engine and a browser without scripts have the whole list; only a browser that runs scripts folds it.
	import { tick, type Snippet } from 'svelte';
	import { translator, type Lang } from '#lib/i18n.js';
	import { FIRST_ROWS } from '#lib/nearestFirst.js';

	let {
		lang,
		title,
		ordersLabel,
		orders,
		order,
		onorder,
		items,
		id,
		folds,
		count,
		row,
		groups,
		note
	}: {
		lang: Lang;
		title: string;
		/** What the group of orders is, for screen readers. */
		ordersLabel: string;
		orders: { id: O; label: string }[];
		order: O;
		onorder: (order: O) => void;
		items: T[];
		id: (item: T) => string;
		/** Whether this order opens with its first rows only. */
		folds: boolean;
		/** The sentence of how many rows are shown, and in what order. */
		count: (shown: number, total: number) => string;
		row: Snippet<[T]>;
		/** Drawn in the place of the rows, for an order with groups of its own. */
		groups?: Snippet;
		/** What the reader must know before the rows. */
		note?: Snippet;
	} = $props();
	const tr = $derived(translator(lang));
	const uid = $props.id();

	let mounted = $state(false);
	let unfolded = $state(false);
	let list = $state<HTMLUListElement>();
	$effect(() => {
		mounted = true;
	});
	// Another order starts folded again, whether it was chosen or came with a place.
	$effect(() => {
		void order;
		unfolded = false;
	});

	const rest = $derived(folds && !unfolded ? Math.max(0, items.length - FIRST_ROWS) : 0);
	const shown = $derived(mounted ? items.length - rest : items.length);

	async function unfold() {
		unfolded = true;
		await tick();
		// The button is gone: the keyboard goes on from the first row it showed.
		list?.children[FIRST_ROWS]?.querySelector<HTMLElement>('a')?.focus({ preventScroll: true });
	}
</script>

<section class="block" aria-labelledby="{uid}-title">
	<div class="orders" role="group" aria-label={ordersLabel}>
		{#each orders as o (o.id)}
			<button type="button" class="chip" aria-pressed={o.id === order} onclick={() => onorder(o.id)}>
				<span>{o.label}</span>
			</button>
		{/each}
	</div>
	<div class="head">
		<h2 class="eyebrow" id="{uid}-title">{title}</h2>
		<p class="muted small" aria-live="polite" data-testid="list-count">{count(shown, items.length)}</p>
	</div>
	{@render note?.()}
	{#if groups}
		{@render groups()}
	{:else}
		<ul class="spots" bind:this={list}>
			{#each items as item, i (id(item))}
				{@const late = i >= items.length - rest}
				<li class:late hidden={mounted && late}>{@render row(item)}</li>
			{/each}
		</ul>
		{#if rest}
			<button type="button" class="unfold" onclick={unfold}>
				{rest === 1 ? tr('nearest.moreOne') : tr('nearest.more', { count: rest })}
			</button>
		{/if}
	{/if}
</section>

<style>
	.block {
		min-width: 0;
	}
	.orders {
		display: flex;
		flex-wrap: wrap;
		gap: 8px 6px;
	}
	.chip {
		min-height: 44px;
		max-width: 100%;
		padding: 0 11px;
		font-weight: 600;
	}
	.chip span {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.chip:hover {
		border-color: var(--accent);
	}
	.head {
		margin: 16px 0 6px;
		display: flex;
		flex-wrap: wrap;
		align-items: baseline;
		justify-content: space-between;
		gap: 2px 14px;
	}
	.spots {
		list-style: none;
		padding: 0;
		margin: 8px 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, var(--row-min, 280px)), 1fr));
		gap: 8px;
	}
	.unfold {
		display: block;
		width: 100%;
		min-height: 44px;
		border: 0;
		background: none;
		color: var(--accent);
		font-size: 15px;
		font-weight: 600;
		cursor: pointer;
	}
	.unfold:hover {
		text-decoration: underline;
	}
	/* Before the page's script runs, its list is already folded, so that nothing jumps; without scripts it stays whole, and the
	   buttons that would do nothing are not shown. */
	@media (scripting: enabled) {
		.late {
			display: none;
		}
	}
	@media (scripting: none) {
		.orders,
		.unfold {
			display: none;
		}
	}
</style>
