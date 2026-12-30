<script lang="ts">
	// The weather of a place in its row of the page « Le Lieu »: now, the rain to come, the next days; the rest in folded rows, each
	// thing said once. A calm place has one card instead of bars at zero (`calmPlace`); the bars, the chance of rain and the model's next
	// hours come back by themselves as soon as they have something to say.
	import type { Snippet } from 'svelte';
	import MoreRow from '#lib/components/MoreRow.svelte';
	import MoreRows from '#lib/components/MoreRows.svelte';
	import PointWeather from '#lib/components/PointWeather.svelte';
	import Time from '#lib/components/Time.svelte';
	import WeatherCharts from '#lib/components/WeatherCharts.svelte';
	import { calmPlace, calmWords } from '#lib/calmPlace.js';
	import { daySky } from '#lib/dayPage.js';
	import { number } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { sourceName } from '#lib/sourceNames.js';
	import { highOf, lowOf } from '#lib/timeLoupe.js';
	import type { PointWeather as Weather } from '#lib/types.js';
	import type { Units } from '#lib/units.js';
	import { availableTabs, type MeasuredComparison } from '#lib/weatherCharts.js';
	import { boardPalette, wmoKind } from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { dayRainColour, saidDry, wetDay } from '#lib/widget/stripTones.js';

	let {
		lang,
		weather: w,
		units,
		measured,
		now,
		fine,
		node
	}: {
		lang: Lang;
		weather: Weather & { stale?: boolean };
		units: Units;
		measured: MeasuredComparison | null;
		now: number;
		/** A place the visitor keeps, read at about 1 km. */
		fine: boolean;
		/** Where that weather was read. */
		node: Snippet;
	} = $props();
	const tr = $derived(translator(lang));
	const fmt = $derived(placeFormat(lang, units));
	const tone = $derived(siteTheme.tone);
	const P = $derived(boardPalette(tone === 'dark' ? 'dark' : 'light'));
	const calm = $derived(calmPlace(w, now));
	const words = $derived(calm && calmWords(calm, now, w.utcOffsetS ?? 0, lang, fmt));
	const c = $derived(w.current);
	const figures = $derived(
		[
			{ name: tr('w.humidity'), value: c?.humidityPct == null ? null : fmt.unit(c.humidityPct, '%', 0) },
			{ name: tr('w.pressure'), value: c?.pressureHpa == null ? null : fmt.unit(c.pressureHpa, 'hPa', 0) },
			{ name: tr('w.uv'), value: c?.uv == null ? null : number(lang, c.uv) }
		].filter((x) => x.value != null)
	);
	const charted = $derived(availableTabs(w, measured, w.generated ?? now).length > 0);
</script>

<PointWeather {lang} {units} weather={w} {now} {fine} parts={['now']} brief />

{#if words}
	<section class="calm" data-testid="calm-place">
		<p class="title">{words.title}</p>
		<p class="muted">{words.line}</p>
	</section>
{:else}
	<PointWeather {lang} {units} weather={w} {now} {fine} parts={['rain', 'ensemble']} brief />
{/if}

{#if w.daily.length}
	<section class="days" aria-labelledby="place-days">
		<h3 id="place-days">{tr('w.days')}</h3>
		<table>
			<thead>
				<tr>
					<th scope="col">{tr('w.day')}</th>
					<th scope="col"><span class="visually-hidden">{tr('w.sky')}</span></th>
					<th scope="col" class="num">{tr('w.min')}</th>
					<th scope="col" class="num">{tr('w.max')}</th>
					<th scope="col" class="num">{tr('w.rain')}</th>
					<th scope="col" class="num">{tr('w.windMax')}</th>
				</tr>
			</thead>
			<tbody>
				{#each w.daily as d (d.date)}
					{@const sky = d.code == null ? null : daySky(lang, w, d, now)}
					{@const low = lowOf(d)}
					{@const high = highOf(d)}
					<tr>
						<th scope="row">{fmt.day(d.date)}</th>
						<td class="sky" title={sky}
							>{#if sky}<span aria-hidden="true">{@html iconSvg(P, wmoKind(d.code), 26)}</span><span
									class="visually-hidden">{sky}</span
								>{/if}</td
						>
						<td class="num data">{low == null ? '' : `${fmt.deg(low)}°`}</td>
						<td class="num data">{high == null ? '' : `${fmt.deg(high)}°`}</td>
						<td class="num data" style:color={dayRainColour(tone, d)}
							>{#if wetDay(d.rainMm)}{fmt.unit(
									d.rainMm,
									'mm'
								)}{:else if saidDry(d.rainMm, d.rainProbabilityPct) && !d.snowfallCm}{tr(
									'day.dry'
								)}{:else if d.rainMm != null && d.rainProbabilityPct != null && !d.snowfallCm}<!-- No amount, and rain likely all the same: its chance, or the day would look unknown. -->{fmt.unit(
									d.rainProbabilityPct,
									'%',
									0
								)}{/if}</td
						>
						<td class="num data">{fmt.wind(d.windMaxKmh)}</td>
					</tr>
				{/each}
			</tbody>
		</table>
	</section>
{/if}
{#if w.provider || w.generated != null}
	<p class="weather-origin muted small">
		{#if w.provider}<span>{sourceName(lang, w.provider)}</span>{/if}
		{#if w.generated != null}<span>{tr('home.asOf')} <Time {lang} unix={w.generated} /></span>{/if}
	</p>
{/if}

<MoreRows {lang}>
	{#if calm && w.probabilities?.windows.length && w.utcOffsetS != null}
		<MoreRow id="weather.chance" title={tr('w.row.chance')} hint={tr('w.row.chanceHint')}>
			<PointWeather {lang} {units} weather={w} {now} parts={['ensemble']} brief />
		</MoreRow>
	{/if}
	{#if charted}
		<MoreRow id="weather.charts" title={tr('w.row.charts')} hint={tr('w.row.chartsHint')} lazy>
			<WeatherCharts {lang} weather={w} {units} {measured} {now} />
		</MoreRow>
	{/if}
	<MoreRow
		id="weather.figures"
		title={tr(figures.length ? 'w.row.figures' : 'w.row.about')}
		hint={c?.humidityPct == null ? '' : fmt.unit(c.humidityPct, '%', 0)}
	>
		{#if figures.length}
			<dl class="facts">
				{#each figures as x (x.name)}
					<dt>{x.name}</dt>
					<dd class="data">{x.value}</dd>
				{/each}
			</dl>
		{/if}
		{@render node()}
		<p class="muted small">{tr('w.daysNote')}</p>
		<p class="muted small">{tr('w.skyNote')}</p>
	</MoreRow>
</MoreRows>

<style>
	p {
		margin: 0;
	}
	.calm {
		padding: 14px 16px;
		border: 1px solid var(--line);
		border-left: 5px solid var(--accent);
		border-radius: var(--radius);
		background: var(--surface);
	}
	.calm .title {
		margin-bottom: 4px;
		font-size: 19px;
		font-weight: 700;
		line-height: 1.3;
	}
	.days h3 {
		margin: 0 0 6px;
		font-size: 16px;
	}
	table {
		width: 100%;
		border-collapse: collapse;
		font-size: 14px;
	}
	th,
	td {
		padding: 6px 8px 6px 0;
		text-align: left;
		border-bottom: 1px solid var(--line);
		white-space: nowrap;
	}
	thead th {
		font-size: 12.5px;
		color: var(--muted);
		font-weight: 600;
	}
	th.num,
	td.num {
		text-align: right;
	}
	td.num:last-child,
	th.num:last-child {
		padding-right: 0;
	}
	td.sky {
		padding: 2px;
		text-align: center;
	}
	td.sky > span:first-child {
		display: inline-flex;
		vertical-align: middle;
	}
	.weather-origin {
		display: flex;
		flex-wrap: wrap;
		gap: 0 12px;
	}
</style>
