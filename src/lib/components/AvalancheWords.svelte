<script lang="ts">
	// What an avalanche bulletin says beyond its level: its problems with their altitude and aspects, the texts of the service as it
	// wrote them, folded, and the link to the whole of it.
	import {
		aspectLabel,
		avalancheProblemLabel,
		avalancheServiceUrl,
		avalancheText,
		elevationText,
		originalLabel,
		type AvalanchesResponse
	} from '#lib/avalanches.js';
	import type { Lang } from '#lib/i18n.js';

	let {
		lang,
		bulletin: b,
		withTendency = true
	}: {
		lang: Lang;
		bulletin: AvalanchesResponse['bulletins'][number];
		/** False where the page says the tendency itself. */
		withTendency?: boolean;
	} = $props();
	const tendency = $derived(withTendency ? b.tendency : null);
	const texts = $derived([
		...new Set(b.problems.map((p) => p.comment).filter((t): t is string => t != null))
	]);
</script>

{#if b.problems.length}
	<ul class="problems">
		{#each b.problems as p, i (i)}
			{@const band = elevationText(lang, p)}
			<li>
				<strong>{avalancheProblemLabel(lang, p.type)}</strong>
				{#if band || p.aspects.length}
					<span class="muted small">
						· {[
							band,
							p.aspects.length
								? avalancheText(lang, 'aspects', {
										list: p.aspects.map((a) => aspectLabel(lang, a)).join(', ')
									})
								: null
						]
							.filter(Boolean)
							.join(', ')}
					</span>
				{/if}
			</li>
		{/each}
	</ul>
{/if}
{#if texts.length || b.activity || b.snowpack || tendency}
	<details class="texts">
		<summary class="small">{originalLabel(lang, b.lang)}</summary>
		<div class="body small" lang={b.lang ?? undefined}>
			{#each texts as t (t)}<p>{t}</p>{/each}
			{#if b.activity}
				<p><strong>{avalancheText(lang, 'activity')}.</strong> {b.activity}</p>
			{/if}
			{#if b.snowpackTitle || b.snowpack}
				<p>
					<strong>{avalancheText(lang, 'snowpack')}.</strong>
					{#if b.snowpackTitle}<em>{b.snowpackTitle}</em>{/if}
					{b.snowpack ?? ''}
				</p>
			{/if}
			{#if tendency}
				<p><strong>{avalancheText(lang, 'tendency')}.</strong> {tendency}</p>
			{/if}
		</div>
	</details>
{/if}
<p class="small">
	<a href={b.url ?? avalancheServiceUrl(b.source)} target="_blank" rel="noopener noreferrer"
		>{avalancheText(lang, 'official')}</a
	>
</p>

<style>
	.body p {
		white-space: pre-line;
	}
	.problems {
		margin: 0;
		padding-left: 18px;
		display: flex;
		flex-direction: column;
		gap: 3px;
	}
	.texts summary {
		cursor: pointer;
		color: var(--muted);
	}
	.body {
		display: flex;
		flex-direction: column;
		gap: 6px;
		margin-top: 6px;
	}
	p {
		margin: 0;
	}
</style>
