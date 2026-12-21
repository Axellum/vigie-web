<script lang="ts">
	// Stands where a card whose code is loaded on demand ($lib/lazy.svelte) will be. It starts the load, with the card's data
	// (`warm`, so that both come at once), says that the card loads, and where the load failed offers to try again; when the site
	// was updated meanwhile, the file of the old version is gone, and it offers to reload the page instead.
	import { untrack, type Snippet } from 'svelte';
	import { browser } from '$app/env';
	import { updated } from '$app/state';
	import { translator, type Lang } from '#lib/i18n.js';

	let {
		code,
		lang,
		quiet = false,
		warm,
		room
	}: {
		code: { load(): Promise<unknown> };
		lang: Lang;
		/** Shows nothing (a tip under the pointer): the next time the tip shows, it asks again. */
		quiet?: boolean;
		/** Asks for the card's data now, with its code ($lib/earlyFetch). */
		warm?: () => void;
		/**
		 * Keeps the room of the cards while their code loads (CardSkeleton), not once the load failed. Drawn before the note,
		 * so that the room has the same shape as the one the page drew before its code ran.
		 */
		room?: Snippet;
	} = $props();
	const tr = $derived(translator(lang));

	let status = $state<'loading' | 'failed' | 'updated'>('loading');

	function load() {
		status = 'loading';
		void code.load().then(async (component) => {
			if (component) return;
			status = (await updated.check().catch(() => false)) ? 'updated' : 'failed';
		});
	}

	if (browser)
		untrack(() => {
			warm?.();
			load();
		});
</script>

{#if !quiet}
	{#if status === 'loading'}
		{@render room?.()}
		<p class="lazy muted" role="status" data-testid="lazy-loading">{tr('lazy.loading')}</p>
	{:else}
		<p class="lazy" role="alert" data-testid="lazy-failed">
			{tr(status === 'updated' ? 'lazy.updated' : 'lazy.failed')}
			<button
				type="button"
				class="btn quiet"
				onclick={() => (status === 'updated' ? location.reload() : load())}
			>
				{tr(status === 'updated' ? 'lazy.reload' : 'lazy.retry')}
			</button>
		</p>
	{/if}
{/if}

<style>
	.lazy {
		margin: 0;
		font-size: 14px;
	}
	/* A card that comes at once (its code is small, often cached) should not flash the note. */
	.lazy[role='status'] {
		animation: lazy-in 0.2s 0.2s both;
	}
	@keyframes lazy-in {
		from {
			opacity: 0;
		}
	}
	.lazy .btn {
		margin-left: 6px;
	}
</style>
