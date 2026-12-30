<script lang="ts">
	// The nearest wave buoy of a spot (`GET /v1/surf/buoys`): its name, how far it is, and that Vigie does not read it yet.
	import { activityText, buoySourceLabel, type SpotBuoy } from '#lib/activities.js';
	import { number } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';

	let {
		lang,
		buoy,
		attribution = null,
		maxKm = null
	}: { lang: Lang; buoy: SpotBuoy; attribution?: string | null; maxKm?: number | null } = $props();

	const t = (key: string, vars: Record<string, string | number> = {}) => activityText(lang, key, vars);
	const km = (value: number) => number(lang, value, value < 10 ? 1 : 0);
	const source = $derived(buoySourceLabel(buoy.buoy, attribution));
	const rtSource = $derived(buoySourceLabel(buoy.realTimeBuoy, attribution));
</script>

{#if buoy.buoy}
	<div class="buoy">
		<h4>{t('buoy')}</h4>
		<p class="small">
			{#if buoy.km != null}
				{source
					? t('buoyAtSource', { name: buoy.buoy.name, source, km: km(buoy.km) })
					: t('buoyAt', { name: buoy.buoy.name, km: km(buoy.km) })}
			{/if}
			{#if buoy.realTimeBuoy && buoy.realTimeBuoy.id !== buoy.buoy.id && buoy.realTimeKm != null}
				{rtSource && rtSource !== source
					? t('buoyRealTimeSource', {
							name: buoy.realTimeBuoy.name,
							source: rtSource,
							km: km(buoy.realTimeKm)
						})
					: t('buoyRealTime', { name: buoy.realTimeBuoy.name, km: km(buoy.realTimeKm) })}
			{/if}
			{buoy.comparable ? t('buoyNear') : t('buoyFar', { max: maxKm != null ? number(lang, maxKm, 0) : '30' })}
		</p>
		<p class="muted small">{t('buoyNotRead')}</p>
	</div>
{/if}

<style>
	h4 {
		margin: 0 0 4px;
		font-size: 16px;
	}
	p {
		margin: 2px 0;
	}
</style>
