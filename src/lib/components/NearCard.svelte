<script lang="ts">
	// One card of a place: a title, what it says in a few words, and its detail folded under one line.
	import type { Snippet } from 'svelte';

	let {
		title,
		context,
		badge,
		summary,
		details,
		detailsLabel,
		open = false,
		onopen
	}: {
		title: string;
		/** Where the card is when the page shows several places: "Weather · Beach". */
		context?: string;
		badge?: Snippet;
		summary: Snippet;
		details?: Snippet;
		detailsLabel: string;
		open?: boolean;
		/** Told when the detail is open (at first, or by the visitor): what only the detail draws is asked for then. */
		onopen?: () => void;
	} = $props();
	$effect(() => {
		if (open && details) onopen?.();
	});
</script>

<section class="card near-card" aria-label={context ? `${title} · ${context}` : title}>
	<header>
		<h3>
			{title}{#if context}<span class="where">&nbsp;· {context}</span>{/if}
		</h3>
		{#if badge}{@render badge()}{/if}
	</header>
	{@render summary()}
	{#if details}
		<details
			{open}
			ontoggle={(e) => {
				if (e.currentTarget.open) onopen?.();
			}}
		>
			<summary>{detailsLabel}</summary>
			<div class="inner">{@render details()}</div>
		</details>
	{/if}
</section>

<style>
	.near-card {
		display: flex;
		flex-direction: column;
		gap: 10px;
		min-width: 0;
	}
	header {
		display: flex;
		align-items: center;
		gap: 8px;
		justify-content: space-between;
	}
	h3 {
		font-size: 18px;
	}
	.where {
		font-weight: 400;
		color: var(--muted);
	}
	details {
		border-top: 1px solid var(--line);
		padding-top: 8px;
		margin-top: auto;
	}
	summary {
		cursor: pointer;
		font-size: 13.5px;
		color: var(--accent);
	}
	.inner {
		padding-top: 10px;
		display: flex;
		flex-direction: column;
		gap: 10px;
		min-width: 0;
	}
</style>
