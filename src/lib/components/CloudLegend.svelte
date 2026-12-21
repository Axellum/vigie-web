<script lang="ts">
	// The legend of the forecast clouds ($lib/cloudField): three boxes, one per tier (low below 2 km, medium from 2 to 6 km, high
	// above), each a switch that shows or hides its tier; the hour shown, and the credit of Météo-France with the run.
	import { translator, type Lang } from '#lib/i18n.js';
	import {
		CLOUD_TIERS,
		cloudRunLabel,
		type CloudField,
		type CloudFieldFrame,
		type CloudTier
	} from '#lib/cloudField.js';
	import { CLOUD_STYLES, type CloudTheme } from '#lib/cloudFieldPainter.js';
	import { windTime } from '#lib/wind.js';

	let {
		lang,
		field,
		frame,
		tiers,
		theme = 'dark',
		status = 'ok',
		ontoggle
	}: {
		lang: Lang;
		field: CloudField | null;
		frame: CloudFieldFrame | null;
		tiers: Record<CloudTier, boolean>;
		theme?: CloudTheme;
		status?: 'idle' | 'loading' | 'ok' | 'failed';
		ontoggle: (tier: CloudTier, on: boolean) => void;
	} = $props();

	const tr = $derived(translator(lang));
	const HEIGHT = {
		low: 'clouds.lowHeight',
		medium: 'clouds.mediumHeight',
		high: 'clouds.highHeight'
	} as const;
	const swatch = (tier: CloudTier) => {
		const { color, opacity } = CLOUD_STYLES[theme][tier];
		return `rgba(${color.map((c) => Math.round(c * 255)).join(', ')}, ${Math.min(1, opacity + 0.3)})`;
	};
	const model = $derived(field?.model || 'AROME');
</script>

<section class="clouds" data-testid="cloud-legend" aria-label={tr('clouds.title')}>
	<h3>{tr('clouds.title')}</h3>
	<div class="tiers" role="group" aria-label={tr('clouds.tiers')}>
		{#each CLOUD_TIERS as tier (tier)}
			<button
				type="button"
				class="tier"
				aria-pressed={tiers[tier]}
				data-tier={tier}
				onclick={() => ontoggle(tier, !tiers[tier])}
			>
				<i style:background={swatch(tier)} aria-hidden="true"></i>
				<span class="name">{tr(`clouds.${tier}`)}</span>
				<span class="height">{tr(HEIGHT[tier])}</span>
			</button>
		{/each}
	</div>
	{#if status === 'loading' && !field}
		<p class="note">{tr('clouds.loading')}</p>
	{:else if status === 'failed'}
		<p class="note">{tr('clouds.failed')}</p>
	{:else if field && field.status !== 'ok'}
		<p class="note">{tr('clouds.off')}</p>
	{:else if field}
		<p class="note" data-testid="cloud-hour">
			{frame ? tr('clouds.at', { model, time: windTime(lang, frame.validUtc) }) : tr('clouds.none')}
		</p>
		<p class="note">{tr('clouds.notSatellite')}</p>
		<p class="credit" title={field.attribution ?? undefined}>
			{field.runUtc !== null
				? tr('clouds.credit', { model, run: cloudRunLabel(lang, field.runUtc) })
				: tr('clouds.creditNoRun', { model })}
		</p>
	{/if}
</section>

<style>
	.clouds {
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 13px;
	}
	h3 {
		margin: 0;
		font-size: 14px;
	}
	.tiers {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		gap: 6px;
	}
	.tier {
		display: grid;
		grid-template-columns: auto 1fr;
		grid-template-rows: auto auto;
		column-gap: 6px;
		align-items: center;
		padding: 6px 8px;
		border: 1px solid var(--line);
		border-radius: 8px;
		background: var(--surface);
		color: var(--ink);
		font: inherit;
		text-align: left;
		cursor: pointer;
	}
	.tier[aria-pressed='false'] {
		opacity: 0.55;
	}
	.tier[aria-pressed='false'] i {
		background: transparent !important;
	}
	.tier[aria-pressed='true'] {
		border-color: var(--accent);
	}
	.tier i {
		grid-row: 1 / 3;
		width: 18px;
		height: 18px;
		border-radius: 4px;
		border: 1px solid var(--line);
	}
	.name {
		font-weight: 600;
	}
	.height {
		font-size: 11px;
		color: var(--muted);
	}
	.note,
	.credit {
		margin: 0;
		color: var(--muted);
		font-size: 12px;
	}
</style>
