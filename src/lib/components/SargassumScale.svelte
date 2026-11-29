<script lang="ts">
	// Madininair's five levels of the sargassum gases as a bar, the level of the bulletin stronger than the others.
	import type { Lang } from '#lib/i18n.js';
	import { levelLabel, sargassumColour, sargassumText, type SargassumLevel } from '#lib/sargassum.js';

	let { lang, level }: { lang: Lang; level: SargassumLevel | null } = $props();
	const LEVELS: SargassumLevel[] = [1, 2, 3, 4, 5];
</script>

<div class="scale" aria-hidden="true">
	<div class="bar">
		{#each LEVELS as l (l)}
			<span style:background={sargassumColour(l)} class:on={l === level}></span>
		{/each}
	</div>
	<div class="words">
		<span>{sargassumText(lang, 'scaleLow')}</span>
		{#if level && level > 1 && level < 5}<span class="now">{levelLabel(lang, level)}</span>{/if}
		<span>{sargassumText(lang, 'scaleHigh')}</span>
	</div>
</div>

<style>
	.scale {
		margin-top: 6px;
	}
	.bar {
		display: flex;
		gap: 4px;
	}
	.bar span {
		flex: 1;
		height: 7px;
		border-radius: 4px;
		opacity: 0.35;
	}
	.bar span.on {
		opacity: 1;
	}
	.words {
		display: flex;
		justify-content: space-between;
		margin-top: 2px;
		font-size: 12px;
		color: var(--muted);
	}
	.now {
		color: var(--ink);
	}
</style>
