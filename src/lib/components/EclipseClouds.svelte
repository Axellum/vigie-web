<script lang="ts">
	// The clouds of an eclipse at a place, at the hour of its maximum, beyond the 48 hours of the hourly forecast:
	// one bar for the scenarios of the ECMWF ensemble (within about 14 days), one for the same hours of past years.
	// Each bar is clear, in between, cloudy; no single "chance" is made up (a cloud cover does not say whether the
	// Sun shows through thin high clouds).
	import { cloudParts, eclipseText, type CloudOdds } from '#lib/eclipse.js';
	import { percent } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';

	let {
		lang,
		ensemble,
		pastYears,
		ensembleLater = false,
		hourly = false
	}: {
		lang: Lang;
		ensemble: CloudOdds | null;
		pastYears: CloudOdds | null;
		/** The ensemble does not reach the eclipse yet: say when it will. */
		ensembleLater?: boolean;
		/** The hourly forecast of the 48 hours is shown too. */
		hourly?: boolean;
	} = $props();

	const pct = (share: number) => percent(lang, share * 100);
	const count = (share: number, n: number) => Math.round(share * n);
</script>

<div class="clouds">
	<h3>{eclipseText(lang, 'odds.title')}</h3>
	{#if ensemble}
		{@const parts = cloudParts(ensemble)}
		{@const n = ensemble.samples}
		<div class="row">
			<div class="label">
				<span>{eclipseText(lang, 'odds.ensemble', { n })}</span>
				<span>{eclipseText(lang, 'odds.ensembleClear', { k: count(parts.clear, n), n })}</span>
			</div>
			<div
				class="bar"
				role="img"
				aria-label={eclipseText(lang, 'odds.barEnsemble', {
					n,
					clear: count(parts.clear, n),
					between: count(parts.between, n),
					cloudy: count(parts.cloudy, n)
				})}
			>
				<span class="clear" style:width={`${parts.clear * 100}%`}></span>
				<span class="between" style:width={`${parts.between * 100}%`}></span>
				<span class="cloudy" style:width={`${parts.cloudy * 100}%`}></span>
			</div>
		</div>
	{/if}
	{#if pastYears}
		{@const parts = cloudParts(pastYears)}
		<div class="row">
			<div class="label">
				<span>{eclipseText(lang, 'odds.past', { years: pastYears.years ?? '' })}</span>
				<span>{eclipseText(lang, 'odds.pastClear', { pct: pct(parts.clear) })}</span>
			</div>
			<div
				class="bar"
				role="img"
				aria-label={eclipseText(lang, 'odds.barPast', {
					clear: pct(parts.clear),
					between: pct(parts.between),
					cloudy: pct(parts.cloudy)
				})}
			>
				<span class="clear" style:width={`${parts.clear * 100}%`}></span>
				<span class="between" style:width={`${parts.between * 100}%`}></span>
				<span class="cloudy" style:width={`${parts.cloudy * 100}%`}></span>
			</div>
		</div>
	{/if}
	<div class="legend muted small">
		<span><i class="clear"></i>{eclipseText(lang, 'odds.clear')}</span>
		<span><i class="between"></i>{eclipseText(lang, 'odds.between')}</span>
		<span><i class="cloudy"></i>{eclipseText(lang, 'odds.cloudy')}</span>
	</div>
	{#if ensembleLater}
		<p class="muted small">{eclipseText(lang, 'odds.later')}</p>
	{:else if ensemble && !hourly}
		<p class="muted small">{eclipseText(lang, 'odds.uncertain')}</p>
	{/if}
</div>

<style>
	.clouds {
		display: flex;
		flex-direction: column;
		gap: 8px;
		min-width: 0;
		max-width: 560px;
	}
	h3 {
		margin: 8px 0 0;
		font-size: 16px;
	}
	.row {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.label {
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		gap: 2px 12px;
		font-size: 14px;
	}
	.bar {
		display: flex;
		height: 16px;
		border-radius: 3px;
		overflow: hidden;
	}
	.bar span {
		display: block;
		height: 100%;
	}
	.legend {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 14px;
	}
	.legend i {
		display: inline-block;
		width: 10px;
		height: 10px;
		border-radius: 2px;
		margin-right: 5px;
		vertical-align: -1px;
	}
	.clear {
		background: var(--sky-clear);
	}
	.between {
		background: var(--sky-between);
	}
	.cloudy {
		background: var(--sky-cloudy);
	}
	p {
		margin: 0;
	}
</style>
