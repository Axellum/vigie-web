<script lang="ts">
	// What the nearest coastal station measures, in one line: its wind, its gusts and its air, with where and when. Only for a station
	// near enough to speak for the beach; the rest of it (its humidity, how far the forecast is from it) is in `CoastalStation`.
	import { number } from '#lib/format.js';
	import { colon, type Lang } from '#lib/i18n.js';
	import type { WindUnit } from '#lib/sea/choice.js';
	import { compass, hourLabel, surfText } from '#lib/surf.js';
	import { stationPlace, stationText, stationWindText, type SpotStationReading } from '#lib/stations.js';

	let {
		lang,
		station,
		windUnit = 'kmh'
	}: { lang: Lang; station: SpotStationReading; windUnit?: WindUnit } = $props();

	const m = $derived(station.status === 'ok' && station.comparable ? station.measure : null);
	const figures = $derived(
		m
			? [
					m.windSpeedKmh != null &&
						[
							stationWindText(lang, m.windSpeedKmh, windUnit),
							m.windFromDeg != null && compass(lang, m.windFromDeg)
						]
							.filter(Boolean)
							.join(' '),
					m.windGustKmh != null &&
						`${surfText(lang, 'gusts')} ${stationWindText(lang, m.windGustKmh, windUnit)}`,
					m.airTempC != null && `${number(lang, m.airTempC, 1)}\u00a0°C`
				]
					.filter(Boolean)
					.join(', ')
			: ''
	);
	const when = $derived(
		m?.measuredUtc != null
			? hourLabel(lang, m.measuredUtc)
			: m?.ageMinutes != null
				? stationText(lang, 'ago', { age: number(lang, m.ageMinutes, 0) })
				: null
	);
</script>

{#if station.station && figures}
	<p class="line" data-testid="station-line">
		<b>{stationText(lang, 'measuredIn', { name: stationPlace(station.station.name) })}</b
		>{#if station.distanceKm != null}{` ${stationText(lang, 'away', { km: number(lang, station.distanceKm, 0) })}`}{/if}{when
			? `, ${when}`
			: ''}{colon(lang)}
		{figures}
		{#if station.stale}<span class="muted small">{stationText(lang, 'stale')}</span>{/if}
	</p>
{/if}

<style>
	.line {
		margin: 0;
		padding: 10px 14px;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
	}
</style>
