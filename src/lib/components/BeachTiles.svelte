<script lang="ts">
	// The facts of a beach as tiles: its next high and low waters over the drawing of its pill, what is given of its waves, its water
	// or its wind, and the class of its bathing water. Drawn the same in the card of a beach of the home map (`BeachFacts`) and in that of the
	// page of a commune (`BeachSheet`), which find these facts each their own way.
	import type { Snippet } from 'svelte';
	import Credits from '#lib/components/Credits.svelte';
	import type { BeachFact, BeachTide } from '#lib/beachFacts.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { Quality } from '#lib/sea/places.js';
	import { placeBand } from '#lib/townMarkers.js';

	let {
		lang,
		tide = null,
		facts = [],
		bathing = null,
		notes = [],
		credits = [],
		after
	}: {
		lang: Lang;
		tide?: BeachTide | null;
		facts?: readonly { key: string; label: string; value: string; sub: string }[];
		bathing?: (BeachFact & { quality: Quality }) | null;
		/** What the facts are worth, one line each. */
		notes?: readonly string[];
		credits?: readonly (string | null | undefined)[];
		/** Under the notes. */
		after?: Snippet;
	} = $props();
	const tr = $derived(translator(lang));
</script>

<section class="beach" aria-label={tr('towns.atBeach')} data-testid="beach-facts">
	<h3>{tr('towns.atBeach')}</h3>
	<dl>
		{#if tide}
			<div class="tide" data-fact="tide">
				{#if tide.mark}<span class="band" aria-hidden="true"
						>{@html placeBand('beach', { tide: tide.mark })}</span
					>{/if}
				<dt>{tide.label}</dt>
				<dd>
					<b>{tide.value}</b>{#if tide.sub}<small>{tide.sub}</small>{/if}{#if tide.after}<small
							>{tide.after}</small
						>{/if}
				</dd>
			</div>
		{/if}
		{#each facts as fact (fact.key)}
			<div data-fact={fact.key}>
				<dt>{fact.label}</dt>
				<dd>
					<b>{fact.value}</b>{#if fact.sub}<small>{fact.sub}</small>{/if}
				</dd>
			</div>
		{/each}
		{#if bathing}
			<div data-fact="bathing">
				<dt>{bathing.label}</dt>
				<dd><b class="q q-{bathing.quality}">{bathing.value}</b><small>{bathing.sub}</small></dd>
			</div>
		{/if}
	</dl>
	{#each notes as note (note)}<p class="src">{note}</p>{/each}
	{@render after?.()}
	<Credits {lang} credits={[...credits]} />
</section>

<style>
	.beach {
		padding: 10px 14px 12px;
		border-bottom: 1px solid var(--line);
	}
	h3 {
		margin: 0 0 6px;
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	dl {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 6px;
		margin: 0;
	}
	dl > div {
		position: relative;
		padding: 7px 9px 8px;
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: 10px;
		background: var(--island-bg-subtle, var(--surface));
	}
	dt {
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
	}
	dd {
		display: flex;
		flex-direction: column;
		gap: 1px;
		margin: 0;
	}
	dd b {
		font: 700 19px/1.2 var(--font-display);
	}
	dd small,
	.src {
		color: var(--muted);
		font-size: 12px;
		line-height: 1.3;
	}
	.src {
		margin: 7px 0 0;
	}
	/* The tide takes two tiles, the drawing of its pill at its left. */
	.tide {
		grid-column: span 2;
		overflow: hidden;
	}
	.tide:has(.band) {
		padding-left: 58px;
	}
	.band {
		position: absolute;
		inset: 0 auto 0 0;
		display: flex;
		width: 48px;
	}
	.band :global(.pm) {
		position: relative;
		display: flex;
		flex: 1;
		align-items: center;
		justify-content: center;
		gap: 2px;
		overflow: hidden;
		background: linear-gradient(#e9c47c, #d3a052);
	}
	.band :global(.pm > i) {
		position: absolute;
		inset: auto 0 0;
		box-sizing: border-box;
		border-top: 2px solid #eaf6ff;
		background: linear-gradient(#3aa0e6, #1668ae);
	}
	.band :global(.pm > svg) {
		position: relative;
		display: block;
		flex: none;
		fill: none;
	}
	dd b.q {
		font-size: 16px;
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
</style>
