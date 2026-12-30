<script lang="ts">
	// One folded row at the end of a page: its title, a few words of what it holds, and the whole of it when it is opened. A native
	// `<details>`, as the rows of a place (`PlaceSummary`): the keyboard and a screen reader know it, and it opens without JavaScript.
	// A row left open stays open on the next page (`openRows`).
	import { onMount, type Snippet } from 'svelte';
	import { openRows } from '#lib/openRows.svelte.js';

	let {
		id,
		title,
		hint = '',
		lazy = false,
		children
	}: {
		/** The name the row is kept under, the same on every page of its kind (`surf.hours`). */
		id: string;
		title: string;
		hint?: string;
		/** What it holds is made when it opens, not before: charts that measure their width. */
		lazy?: boolean;
		children: Snippet;
	} = $props();

	let row: HTMLDetailsElement;
	const open = $derived(openRows.has(id));
	onMount(() => {
		// Opened before the page was up: its state is written below only, never while the page comes alive.
		const touched = row.open;
		openRows.start();
		if (touched) openRows.set(id, true);
	});
	$effect(() => {
		row.open = open;
	});
</script>

<details bind:this={row} data-row={id} ontoggle={(e) => openRows.set(id, e.currentTarget.open)}>
	<summary>
		<h3>{title}</h3>
		<span class="hint">{hint}</span>
		<span class="chevron" aria-hidden="true">›</span>
	</summary>
	{#if !lazy || open}<div class="detail">{@render children()}</div>{/if}
</details>

<style>
	details + :global(details) {
		border-top: 1px solid var(--line);
	}
	summary {
		display: grid;
		grid-template-columns: auto minmax(0, 1fr) 10px;
		column-gap: 12px;
		align-items: center;
		min-height: 48px;
		/* The whole width of the card answers the finger. */
		margin: 0 -16px;
		padding: 8px 16px;
		cursor: pointer;
		list-style: none;
	}
	summary::-webkit-details-marker {
		display: none;
	}
	summary:focus-visible {
		outline-offset: -2px;
		border-radius: 8px;
	}
	@media (hover: hover) {
		summary:hover {
			background: color-mix(in srgb, var(--ink) 5%, transparent);
		}
	}
	h3 {
		margin: 0;
		font-family: var(--font-body);
		font-size: 15.5px;
		font-weight: 600;
		line-height: 1.3;
	}
	.hint {
		color: var(--muted);
		font-size: 14px;
		line-height: 1.3;
		text-align: right;
	}
	.chevron {
		color: var(--accent);
		font-size: 20px;
		line-height: 1;
		transition: transform 0.15s;
	}
	details[open] > summary .chevron {
		transform: rotate(90deg);
	}
	@media (prefers-reduced-motion: reduce) {
		.chevron {
			transition: none;
		}
	}
	/* A phone whose text is twice as large: the title takes the line. */
	@media (max-width: 280px) {
		.hint {
			display: none;
		}
	}
	.detail {
		display: flex;
		flex-direction: column;
		gap: 12px;
		padding: 6px 0 16px;
		min-width: 0;
	}
</style>
