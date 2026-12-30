<script lang="ts">
	// The coastal warnings in force at a spot, one line at the top of its page, never folded: who gives it and its level, and in words
	// when they could not be read. Nothing when they were read and there is none (the row of the activities says it).
	import { activityText, levelSaid, type ActivitiesForecast } from '#lib/activities.js';
	import type { Lang } from '#lib/i18n.js';
	import { sourceName } from '#lib/sourceNames.js';

	let { lang, vigilance }: { lang: Lang; vigilance: ActivitiesForecast['vigilance'] } = $props();
	const RANK = ['green', 'yellow', 'orange', 'red'];
	/** The colour of the highest level given; none for a level that is not known. */
	const tone = $derived(
		RANK[Math.max(...vigilance.alerts.map((a) => RANK.indexOf(a.level?.toLowerCase() ?? '')))] ?? 'none'
	);
</script>

{#if vigilance.status === 'unknown'}
	<p class="note small" data-testid="coastal-warning">{activityText(lang, 'vigilanceUnknown')}</p>
{:else if vigilance.alerts.length}
	<p class="warning" style:--tone="var(--sev-{tone})" data-testid="coastal-warning">
		<b>{activityText(lang, 'vigilanceIn')}</b>
		{#each vigilance.alerts as al (al.id)}
			· {sourceName(lang, al.source)}{#if al.level}, {activityText(lang, 'level', {
					level: levelSaid(lang, al.level)
				})}{/if}
		{/each}
	</p>
{/if}

<style>
	.warning {
		margin: 0;
		padding: 8px 12px;
		background: var(--surface);
		border-left: 4px solid var(--tone);
		border-radius: 8px;
		font-size: 14px;
	}
	.note {
		margin: 0;
	}
</style>
