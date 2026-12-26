<script lang="ts">
	// The legend of the discs in the corner of the icons of the days, under a list that has one.
	import { translator, type Lang } from '#lib/i18n.js';
	import { discSvg, TIMES_OF_3, type Unsure } from '#lib/widget/iconCertainty.js';

	/** `mark`: the grey of the discs in the icons. */
	let { lang, mark }: { lang: Lang; mark: string } = $props();
	const tr = $derived(translator(lang));
	const steps: Unsure[] = ['low', 'medium'];
</script>

<p data-testid="certainty">
	<span>{tr('certainty.legend')}</span>
	{#each steps as step, i (step)}
		<!-- The comma is for screen readers: « 1 fois sur 3 » and « 2 fois sur 3 » must not be read as one. -->
		{#if i}<span class="visually-hidden">, </span>{/if}
		<span class="step"
			><i style:color={mark}>{@html discSvg(step, 13)}</i>{tr(`certainty.times${TIMES_OF_3[step]}`)}</span
		>
	{/each}
</p>

<style>
	p {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 2px 12px;
		margin: 0;
		color: var(--muted);
		font-size: 13px;
		line-height: 1.3;
	}
	.step {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		white-space: nowrap;
	}
	i {
		display: inline-flex;
	}
</style>
