<script lang="ts">
	// The credits of a page are on /sources, one link away on every page (SourcesAccess). Beside the data stay only those whose
	// licence asks for it there, and the hour the source gives to its data.
	import { creditInLang, creditsBeside } from '#lib/credits.js';
	import type { Lang } from '#lib/i18n.js';

	let { lang, credits }: { lang: Lang; credits: (string | null | undefined)[] } = $props();
	const lines = $derived(creditsBeside(credits).map((line) => creditInLang(lang, line)));
	/** The words and the addresses of a line, in turn: an address is a link. */
	const parts = (line: string) => line.split(/(https:\/\/[^\s),;]*[^\s),;.])/);
</script>

{#if lines.length}
	<div class="credits">
		{#each lines as line (line)}
			<p class="credit" data-testid="credit-beside">
				{#each parts(line) as part, i (i)}{#if i % 2}<a href={part} rel="noopener">{part}</a
						>{:else}{part}{/if}{/each}
			</p>
		{/each}
	</div>
{/if}

<style>
	.credits {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.credits p {
		margin: 0;
	}
</style>
