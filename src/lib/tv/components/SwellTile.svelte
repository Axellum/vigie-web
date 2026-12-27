<script lang="ts">
	import { number } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';
	import { height, heightLabel, type Units } from '#lib/units.js';
	import type { TvSwell } from '../model.js';
	import { tvText } from '../text.js';
	import Bars from './Bars.svelte';

	let {
		swell,
		lang,
		waves = false,
		unit = 'm',
		calm = false
	}: {
		swell: TvSwell | null;
		lang: Lang;
		waves?: boolean;
		unit?: Units['height'];
		calm?: boolean;
	} = $props();
</script>

<div class="tv-card tv-tile">
	<div class="tv-cap">{tvText(lang, waves ? 'waves' : 'swell')}</div>
	{#if swell && swell.m != null}
		<div class="tv-swell-main tv-nowrap">
			<span class="tv-num tv-n150">{number(lang, height(swell.m, unit), 1)}</span>
			<span class="tv-unit">{heightLabel(unit)}</span>
		</div>
		<!-- The period and the direction, each left out when unknown; the separator only between two. -->
		{#if swell.periodS != null || swell.from}
			<div class="tv-line">
				{#if swell.periodS != null}<b>{number(lang, swell.periodS, 0)} s</b
					>{/if}{#if swell.periodS != null && swell.from}{' · '}{/if}{#if swell.from}{swell.from}{/if}
			</div>
		{/if}
		{#if swell.bars.length}<div class="tv-grow tv-bars-box"><Bars bars={swell.bars} /></div>{/if}
	{:else}
		<div class="tv-nodata"><span>{tvText(lang, calm ? 'calm' : 'noData')}</span></div>
	{/if}
</div>
