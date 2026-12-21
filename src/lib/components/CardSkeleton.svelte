<script lang="ts">
	// Stands where a card of a place will be while what decides it is not there yet: the place itself (read from the address
	// once the page's code runs), the cards' code, or the answer that says whether the card is shown. A box of a card's size,
	// without a word or a figure, so that what follows does not move when the card comes. Hidden from screen readers: the page
	// says in words what loads (LazyNote).
	let { lines = 3 }: { lines?: number } = $props();
	const rows = $derived(Array.from({ length: lines }, (_, i) => i));
</script>

<div class="card skeleton" aria-hidden="true" data-testid="card-skeleton">
	<span class="bone head"></span>
	{#each rows as i (i)}<span class="bone line"></span>{/each}
</div>

<style>
	.skeleton {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.bone {
		display: block;
		height: 14px;
		border-radius: 4px;
		background: var(--line);
	}
	.head {
		height: 22px;
		width: 55%;
		margin-bottom: 4px;
	}
	.line:nth-child(odd) {
		width: 80%;
	}
</style>
